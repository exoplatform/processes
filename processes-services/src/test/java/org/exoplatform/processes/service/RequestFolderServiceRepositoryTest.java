/*
 * Copyright (C) 2026 eXo Platform SAS
 *
 *  This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <gnu.org/licenses>.
 */
package org.exoplatform.processes.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.AccessControlException;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.processes.constant.ProjectSyncKind;
import org.exoplatform.processes.dao.ProjectFolderDAO;
import org.exoplatform.processes.dao.ProjectLockDAO;
import org.exoplatform.processes.dao.ProjectSyncDAO;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.dao.TestDatabase;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.ProjectFolderEntity;
import org.exoplatform.processes.entity.ProjectLockEntity;
import org.exoplatform.processes.entity.ProjectSyncEntity;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.storage.ProjectDrive;
import org.exoplatform.processes.storage.RequestFolderStorage;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.core.nodetype.ExtendedNodeTypeManager;
import org.exoplatform.services.jcr.impl.core.UserSessions;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dao.ProjectQuery;
import org.exoplatform.task.dao.condition.AggregateCondition;
import org.exoplatform.task.dao.condition.Condition;
import org.exoplatform.task.dao.condition.Conditions;
import org.exoplatform.task.dao.condition.SingleCondition;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.dto.StatusDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.TaskService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

/**
 * The folder of a new request and the works that finish it, on a real
 * repository with its access control and the schema of the changelog on HSQLDB.
 * Task, the spaces, the drives and the links between files and entities are
 * replaced; the transactions are those the platform's aspect opens.
 */
public class RequestFolderServiceRepositoryTest {

  private static final String               WORKSPACE            = "collaboration";

  private static final long                 REQUESTER_ID         = 5L;

  /** What the ids of the project of another space, and of one with no space, add to the project's */
  private static final long                 SALES                = 300L;

  private static final long                 PERSONAL             = 400L;

  private static final Identity             SALES_MEMBER         =
                                                         new Identity("seller",
                                                                      List.of(new MembershipEntry("/spaces/sales", "member")));

  private static final Identity             REQUESTER            = new Identity("requester");

  private static final Identity             MEMBER               =
                                                   new Identity("member", List.of(new MembershipEntry("/spaces/hr", "member")));

  private static final AtomicLong           IDS                  = new AtomicLong(1000);

  private static final String               HIDDENABLE           = """
      <nodeTypes xmlns:nt="http://www.jcp.org/jcr/nt/1.0" xmlns:mix="http://www.jcp.org/jcr/mix/1.0"
                 xmlns:jcr="http://www.jcp.org/jcr/1.0">
        <nodeType name="exo:hiddenable" isMixin="true" hasOrderableChildNodes="false" primaryItemName=""/>
      </nodeTypes>
      """;

  private static RepositoryService          repositoryService;

  private static ManageableRepository       repository;

  private final AttachmentService           attachmentService    = mock(AttachmentService.class);

  private final WorkFlowDAO                 workFlowDAO          = mock(WorkFlowDAO.class);

  private final ProjectService              projectService       = mock(ProjectService.class);

  private final ManageDriveService          manageDriveService   = mock(ManageDriveService.class);

  private final SpaceService                spaceService         = mock(SpaceService.class);

  private final Authenticator               authenticator        = mock(Authenticator.class);

  private final TaskService                 taskService          = mock(TaskService.class);

  private final Map<String, Set<String>>    links                = new TreeMap<>();

  private final List<Runnable>              submitted            = new ArrayList<>();

  private final List<List<Long>>            retried              = new ArrayList<>();

  private final ProjectSyncDAO              projectSyncDAO       = new ProjectSyncDAO();

  private final ProjectFolderDAO            projectFolderDAO     = new ProjectFolderDAO();

  private final ProjectLockDAO              projectLockDAO       = spy(new ProjectLockDAO());

  private final RequestDAO                  requestDAO           = new RequestDAO();

  private RequestFolderStorage              storage;

  private RequestFolderService              service;

  private TestDatabase                      database;

  private org.exoplatform.social.core.identity.model.Identity requester;

  private Connection                        connection;

  private EntityManagerFactory              entityManagerFactory;

  private EntityManager                     entityManager;

  private MockedStatic<EntityManagerHolder> entityManagerHolder;

  private MockedStatic<RequestLifeCycle>    requestLifeCycle;

  /** A field: the platform keeps a weak reference to the current container */
  private final PortalContainer             container            = mock(PortalContainer.class);

  private ExoContainer                      formerContainer;

  private String                            driveRoot;

  private long                              projectId;

  private long                              taskId;

  private long                              draftId;

  @BeforeClass
  public static void startRepository() throws Exception {
    repositoryService = JcrAclContainer.startWithoutCache().getComponentInstanceOfType(RepositoryService.class);
    repository = repositoryService.getDefaultRepository();
    repositoryService.setCurrentRepositoryName(repository.getConfiguration().getName());
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ((ExtendedNodeTypeManager) session.getWorkspace()
                                        .getNodeTypeManager()).registerNodeTypes(new ByteArrayInputStream(HIDDENABLE.getBytes(StandardCharsets.UTF_8)),
                                                                                 ExtendedNodeTypeManager.IGNORE_IF_EXISTS,
                                                                                 "text/xml");
    } finally {
      session.logout();
    }
  }

  @Before
  public void setUp() throws Exception {
    projectId = IDS.incrementAndGet();
    taskId = IDS.incrementAndGet();
    draftId = IDS.incrementAndGet();
    driveRoot = "/drive" + projectId + "/spaces/hr";
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      Node spaces = session.getRootNode().addNode("drive" + projectId, "nt:unstructured").addNode("spaces", "nt:unstructured");
      spaces.addNode("hr", "nt:unstructured").addNode("workdraft", "nt:folder").addNode(String.valueOf(draftId), "nt:folder");
      spaces.addNode("sales", "nt:unstructured");
      spaces.addNode("bin", "nt:unstructured");
      session.save();
    } finally {
      session.logout();
    }
    openDatabase();
    mockLinks();
    when(authenticator.createIdentity(anyString())).thenAnswer(call -> new Identity(call.<String> getArgument(0)));
    storage = spy(new RequestFolderStorage(repositoryService, authenticator));
    service = new RequestFolderService(storage,
                                       requestDAO,
                                       workFlowDAO,
                                       projectSyncDAO,
                                       projectLockDAO,
                                       projectFolderDAO,
                                       attachmentService,
                                       drives(),
                                       repositoryService,
                                       projects(),
                                       taskService,
                                       spaces(),
                                       identities(),
                                       bin(),
                                       authenticator,
                                       null);
    service.setExecutor(submitted::add);
    service.setInsertExecutor(Runnable::run);
    service.setRecorder((project, task, draft) -> retried.add(List.of(project, task, draft)));
  }

  @After
  public void tearDown() throws Exception {
    ExoContainerContext.setCurrentContainer(formerContainer);
    requestLifeCycle.close();
    entityManagerHolder.close();
    if (entityManager.getTransaction().isActive()) {
      entityManager.getTransaction().rollback();
    }
    entityManager.close();
    entityManagerFactory.close();
    database.close();
  }

  /**
   * The first request of a project: its file is linked to the task and lies in
   * the request's folder, its requester alone reads it until the work of the
   * creation writes the project's list, right after. Mutation: end the
   * creation without its work, or leave the link to the draft, and this test
   * fails.
   */
  @Test
  public void aNewRequestsFilesFollowItsProject() throws Exception {
    String file = draftFile("form.docx");
    record(draftId);

    service.createRequestFolder(taskId, projectId, draftId, REQUESTER_ID, List.of(attachment(file, false)));

    String folder = driveRoot + "/processes-requests/" + projectId + "/" + taskId;
    assertEquals(folder + "/form.docx", pathOf(file));
    assertEquals(Set.of(file), links("task", taskId));
    assertEquals(Set.of(), links("workdraft", draftId));
    assertEquals(idOf(folder), requestDAO.findFolderId(taskId));
    assertFalse(exists(driveRoot + "/workdraft/" + draftId));
    assertTrue(holds(REQUESTER, file, PermissionType.REMOVE));
    assertFalse(holds(MEMBER, file, PermissionType.READ));

    runSubmitted();

    assertTrue(holds(MEMBER, file, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * The next request of a project, whose list is written, leaves no work.
   * Mutation: hand every creation's work on and this test fails.
   */
  @Test
  public void theNextRequestLeavesNoWork() throws Exception {
    record(draftId);
    service.createRequestFolder(taskId, projectId, draftId, REQUESTER_ID, List.of());
    runSubmitted();
    long next = IDS.incrementAndGet();
    task(next, projectId);
    taskId = next;
    record(IDS.incrementAndGet());

    service.createRequestFolder(next, projectId, draftId, REQUESTER_ID, null);

    assertEquals(List.of(), works());
    assertEquals(List.of(), submitted);
    assertTrue(holdsAt(MEMBER, driveRoot + "/processes-requests/" + projectId + "/" + next, PermissionType.READ));
    assertEquals(1, projectFolderDAO.findByProjectId(projectId).size());
  }

  /**
   * A file picked from a drive is copied into the draft's folder before the
   * request exists, takes its place on the draft, and its original is left
   * alone. Mutation: move it, keep the original's link, or don't write the
   * folder's list, and this test fails.
   */
  @Test
  public void aPickedFileIsCopied() throws Exception {
    String picked = file(driveRoot, "report.docx");
    links("workdraft", draftId).add(picked);

    List<Attachment> files = service.bringFiles(draftId, projectId, REQUESTER_ID, List.of(attachment(picked, true)));

    assertEquals(driveRoot + "/report.docx", pathOf(picked));
    String copy = idOf(driveRoot + "/workdraft/" + draftId + "/report.docx");
    assertEquals(List.of(copy), files.stream().map(Attachment::getId).toList());
    assertEquals(Set.of(copy), links("workdraft", draftId));
    assertTrue(holds(REQUESTER, copy, PermissionType.REMOVE));
    assertTrue(holds(MEMBER, copy, PermissionType.READ));
    assertFalse("the folder has its project's list", holds(new Identity("stranger"), copy, PermissionType.READ));
  }

  /**
   * An uploaded file that lies elsewhere is moved, under a free name; one the
   * draft no longer links, and one whose copy can't replace it, are left out
   * with nothing left behind. Mutation: skip the read of the link, or keep the
   * copy, and this test fails.
   */
  @Test
  public void aFileThatCantBeBroughtIsLeftOut() throws Exception {
    String present = draftFile("form.docx");
    String uploaded = file(driveRoot, "form.docx");
    String detached = file(driveRoot, "detached.docx");
    String raced = file(driveRoot, "raced.docx");
    links("workdraft", draftId).addAll(List.of(uploaded, raced));
    doReturn(false).when(attachmentService).replaceEntityAttachmentLink(anyLong(), anyString(), eq(raced), anyString(), any());

    List<Attachment> files = service.bringFiles(draftId,
                                                projectId,
                                                REQUESTER_ID,
                                                List.of(attachment(present, false),
                                                        attachment(uploaded, false),
                                                        attachment(detached, false),
                                                        attachment(raced, true)));

    assertEquals(List.of(present, uploaded), files.stream().map(Attachment::getId).toList());
    assertEquals(driveRoot + "/workdraft/" + draftId + "/form (1).docx", pathOf(uploaded));
    assertEquals(driveRoot + "/detached.docx", pathOf(detached));
    assertFalse(exists(driveRoot + "/workdraft/" + draftId + "/raced.docx"));
  }

  /**
   * A folder a member named as a draft's, elsewhere in the drive, is no draft's
   * folder: its file is not taken by the work. Mutation: trust the names and
   * this test fails.
   */
  @Test
  public void aFolderNamedAsADraftsIsNotOne() throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ((Node) session.getItem(driveRoot)).addNode("mine", "nt:folder")
                                         .addNode("workdraft", "nt:folder")
                                         .addNode(String.valueOf(draftId), "nt:folder");
      session.save();
    } finally {
      session.logout();
    }
    String forged = file(driveRoot + "/mine/workdraft/" + draftId, "plan.docx");
    links("workdraft", draftId).add(forged);
    record(draftId);
    expireLeases();

    sweep();

    assertEquals(driveRoot + "/mine/workdraft/" + draftId + "/plan.docx", pathOf(forged));
    assertEquals(Set.of(), links("task", taskId));
  }

  /**
   * A task that left its project during the creation gets the work that moves
   * its folder. Mutation: end the work without it and this test fails.
   */
  @Test
  public void aTaskMovedMeanwhileGetsItsMove() throws Exception {
    record(draftId);
    task(taskId, projectId + 500);

    service.createRequestFolder(taskId, projectId, draftId, REQUESTER_ID, List.of());
    runSubmitted();

    ProjectSyncEntity move = works().get(0);
    assertEquals(ProjectSyncKind.TASK, move.getKind());
    assertEquals(projectId, move.getProjectId().longValue());
    assertEquals(1, works().size());
  }

  /**
   * A creation whose folder could not be made doesn't fail the submission; the
   * job makes it and moves the draft's file into it. Mutation: let the failure
   * escape, delete the work, or select no file of the draft, and this test
   * fails.
   */
  @Test
  public void aStoppedCreationIsFinishedByTheJob() throws Exception {
    String file = draftFile("form.docx");
    record(draftId);
    doThrow(new RepositoryException("stopped")).doCallRealMethod()
                                               .when(storage)
                                               .getOrCreateProjectFolder(any(), anyLong(), any(), any());

    service.createRequestFolder(taskId, projectId, draftId, REQUESTER_ID, List.of(attachment(file, false)));

    assertEquals(driveRoot + "/workdraft/" + draftId + "/form.docx", pathOf(file));
    assertEquals(1, works().size());

    sweep();

    assertEquals(driveRoot + "/processes-requests/" + projectId + "/" + taskId + "/form.docx", pathOf(file));
    assertTrue(holds(MEMBER, file, PermissionType.READ));
    assertTrue(holds(REQUESTER, file, PermissionType.REMOVE));
    assertEquals(List.of(), works());
  }

  /**
   * A node that stopped before linking anything: the work links the file of
   * the draft's folder, and leaves one that lies elsewhere. Mutation: move
   * every file the draft links and this test fails.
   */
  @Test
  public void theWorkOfADeadNodeLinksTheDraftsFiles() throws Exception {
    String file = draftFile("form.docx");
    String elsewhere = file(driveRoot, "report.docx");
    links("workdraft", draftId).add(elsewhere);
    record(draftId);

    sweep();
    assertEquals("held by the creation until its lease expires", 1, works().size());
    expireLeases();
    sweep();

    assertEquals(Set.of(file), links("task", taskId));
    assertEquals(driveRoot + "/report.docx", pathOf(elsewhere));
    assertEquals(driveRoot + "/processes-requests/" + projectId + "/" + taskId + "/form.docx", pathOf(file));
    assertEquals(List.of(), works());
  }

  /**
   * A work that fails is kept and its failures counted. Mutation: delete it, or
   * count nothing, and this test fails.
   */
  @Test
  public void aFailedWorkIsKept() throws Exception {
    record(draftId);
    expireLeases();
    doThrow(new RepositoryException("down")).when(storage).getOrCreateProjectFolder(any(), anyLong(), any(), any());

    sweep();

    ProjectSyncEntity work = works().get(0);
    assertEquals(1, work.getAttempts());
    assertNull(work.getOwner());
  }

  /**
   * The work of a request whose task is gone makes no folder and ends.
   * Mutation: skip the read of the task and this test fails.
   */
  @Test
  public void theWorkOfADeletedTaskMakesNoFolder() throws Exception {
    record(draftId);
    expireLeases();
    when(taskService.getTask(taskId)).thenThrow(new EntityNotFoundException(taskId, TaskDto.class));

    sweep();

    assertEquals(List.of(), works());
    assertFalse(exists(driveRoot + "/processes-requests"));
  }

  /**
   * A request whose work can't be recorded is recorded alone, and its files
   * still follow it. Mutation: let the failure escape, or don't try its work
   * again, and this test fails.
   */
  @Test
  public void aRequestIsRecordedWithoutItsWork() throws Exception {
    String file = draftFile("form.docx");
    renameTable("PROCESSES_PROJECT_SYNC", "PROCESSES_PROJECT_SYNC_ASIDE");
    try {
      record(draftId);
    } finally {
      renameTable("PROCESSES_PROJECT_SYNC_ASIDE", "PROCESSES_PROJECT_SYNC");
    }

    entityManager.clear();
    assertNotNull(requestDAO.find(taskId));
    service.createRequestFolder(taskId, projectId, draftId, REQUESTER_ID, List.of(attachment(file, false)));
    assertEquals(Set.of(file), links("task", taskId));
    assertEquals(List.of(List.of(projectId, taskId, draftId)), retried);
  }

  /**
   * A request made with no draft has no folder and no work. Mutation: record a
   * work for it and this test fails.
   */
  @Test
  public void aRequestWithoutADraftHasNoFolder() {
    record(null);

    assertEquals(RequestEntity.NO_FOLDER, requestDAO.findFolderId(taskId));
    assertEquals(List.of(), works());
  }

  /**
   * The folder of a request follows its task into another space's project: its
   * new members read the files, the former ones no longer do, and the requester
   * keeps every right. Mutation: move nothing, or don't write the new project's
   * list, and this test fails.
   */
  @Test
  public void aMovedTasksFilesFollowIt() throws Exception {
    String file = createRequest();

    moveTask(projectId + SALES);
    runSubmitted();

    assertEquals("/drive" + projectId + "/spaces/sales/processes-requests/" + (projectId + SALES) + "/" + taskId + "/form.docx",
                 pathOf(file));
    assertTrue(holds(SALES_MEMBER, file, PermissionType.READ));
    assertFalse(holds(MEMBER, file, PermissionType.READ));
    assertTrue(holds(REQUESTER, file, PermissionType.REMOVE));
    assertEquals(List.of(), works());

    moveTask(projectId);
    runSubmitted();
    assertEquals(driveRoot + "/processes-requests/" + projectId + "/" + taskId + "/form.docx", pathOf(file));
  }

  /**
   * A project with no space, and no project at all, keep the folder in the
   * drive it is in; with no project, only the requester and the platform read
   * it. Mutation: resolve the drive of the new project and this test fails.
   */
  @Test
  public void aFolderWithNoSpaceToGoToStaysInItsDrive() throws Exception {
    String file = createRequest();

    moveTask(projectId + PERSONAL);
    runSubmitted();
    assertEquals(driveRoot + "/processes-requests/" + (projectId + PERSONAL) + "/" + taskId + "/form.docx", pathOf(file));
    assertTrue(holds(new Identity("paul"), file, PermissionType.READ));
    assertFalse(holds(MEMBER, file, PermissionType.READ));

    moveTask(0);
    runSubmitted();
    assertEquals(driveRoot + "/processes-requests/none/" + taskId + "/form.docx", pathOf(file));
    assertFalse(holds(new Identity("paul"), file, PermissionType.READ));
    assertTrue(holds(REQUESTER, file, PermissionType.REMOVE));
  }

  /**
   * A task in its project whose move was never told has its folder moved, once,
   * whatever the number of times it is looked after. Mutation: record nothing,
   * or a second move while one waits, and this test fails.
   */
  @Test
  public void aFolderLeftBehindFollowsItsTask() throws Exception {
    String file = createRequest();
    task(taskId, projectId + SALES);

    service.followTaskInProject(taskId, projectId + SALES);
    service.followTaskInProject(taskId, projectId + SALES);
    assertEquals(List.of(ProjectSyncKind.TASK), works().stream().map(ProjectSyncEntity::getKind).toList());
    assertEquals("the first one is handed over once committed", 1, submitted.size());
    runSubmitted();

    assertEquals("/drive" + projectId + "/spaces/sales/processes-requests/" + (projectId + SALES) + "/" + taskId + "/form.docx",
                 pathOf(file));
    service.followTaskInProject(taskId, projectId + SALES);
    assertEquals("nothing is left to move", List.of(), works());
  }

  /**
   * A folder that can't be read has its move recorded, which leaves it where it
   * is when that is its place. Mutation: take it for one in its place, or let the
   * failure escape, and this test fails.
   */
  @Test
  public void aFolderThatCantBeReadIsLookedAfterAgain() throws Exception {
    String file = createRequest();
    String path = pathOf(file);
    doThrow(new RepositoryException("down")).doCallRealMethod().when(storage).getPath(anyString());

    service.followTaskInProject(taskId, projectId);
    assertEquals(1, works().size());
    runSubmitted();

    assertEquals(path, pathOf(file));
    assertTrue(holds(MEMBER, file, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * A request with no folder, one whose folder is not made yet, was left by the
   * upgrade or no longer exists, has nothing to move. Mutation: drop one of the
   * cases and this test fails.
   */
  @Test
  public void aRequestWithNoFolderOfItsOwnIsLeftAlone() throws Exception {
    RequestEntity request = new RequestEntity(taskId, 1L, REQUESTER_ID, false, false);
    entityManager.getTransaction().begin();
    entityManager.persist(request);
    entityManager.getTransaction().commit();
    service.followTaskInProject(taskId, projectId);
    for (String folderId : List.of(RequestEntity.NO_FOLDER, RequestEntity.getLegacyFolder(projectId), "a node that is gone")) {
      try (var statement = connection.createStatement()) {
        statement.executeUpdate("UPDATE PROCESSES_REQUEST SET FOLDER_ID = '" + folderId + "' WHERE TASK_ID = " + taskId);
        connection.commit();
      }
      service.followTaskInProject(taskId, projectId);
    }
    assertEquals(List.of(), works());
    // Neither mark is read as the identifier of a node
    verify(storage, times(1)).getPath(anyString());
    verify(storage).getPath("a node that is gone");
  }

  /**
   * A creation stopped, then its project's space deleted with every file: its
   * work ends and makes no folder in anyone's drive. Mutation: make a folder
   * whose files are gone and this test fails.
   */
  @Test
  public void aFolderDeletedWithItsSpaceIsNotMadeAgain() throws Exception {
    draftFile("form.docx");
    record(draftId);
    expireLeases();
    removeSpace();
    publicFolderOf("requester");

    sweep();

    assertEquals(List.of(), works());
    assertFalse(exists("/drive" + projectId + "/requester/Public/processes-requests"));
  }

  /**
   * A request sent once its project's space was deleted has its files in a
   * user's Public folder: a stopped creation is still finished there. Mutation:
   * end every work of a project whose space is deleted and this test fails.
   */
  @Test
  public void aRequestSentAfterItsSpaceWasDeletedIsFinished() throws Exception {
    removeSpace();
    String home = publicFolderOf("requester");
    addDraftFolder(home);
    String file = file(home + "/workdraft/" + draftId, "form.docx");
    links("workdraft", draftId).add(file);
    record(draftId);
    expireLeases();

    sweep();

    assertEquals(home + "/processes-requests/" + projectId + "/" + taskId + "/form.docx", pathOf(file));
    assertEquals(List.of(), works());
  }

  /**
   * A request folder deleted with the user whose Public folder held it is not
   * made again in the next user's, and one deleted alone is. Mutation: make a
   * folder again whatever became of its project's, or of its drive, and this
   * test fails.
   */
  @Test
  public void aFolderDeletedWithItsUserIsNotMadeAgain() throws Exception {
    removeSpace();
    String home = publicFolderOf("requester");
    addDraftFolder(home);
    links("workdraft", draftId).add(file(home + "/workdraft/" + draftId, "form.docx"));
    record(draftId);
    expireLeases();
    sweep();
    String folder = home + "/processes-requests/" + projectId + "/" + taskId;
    assertTrue(exists(folder));

    remove(folder);
    service.recordWork(projectId, taskId, draftId);
    runSubmitted();
    assertTrue("the folder deleted alone is made again", exists(folder));

    remove(home + "/processes-requests");
    service.recordWork(projectId, taskId, draftId);
    runSubmitted();
    assertTrue("the drive still exists", exists(folder));

    removeRequester();
    service.recordWork(projectId, taskId, draftId);
    runSubmitted();
    assertEquals("no drive is left for the project", List.of(), works());

    String next = publicFolderOf("bob");
    projectService.getProject(projectId).setManager(Set.of("bob"));
    service.recordWork(projectId, taskId, draftId);
    runSubmitted();
    assertFalse(exists(next + "/processes-requests"));
    assertEquals(List.of(), works());
  }

  /**
   * A creation stopped, then its requester deleted with the draft, or with no
   * file ever sent: its work ends, though the project has no drive left.
   * Mutation: look for a drive first, or for the files alone, and this test
   * fails.
   */
  @Test
  public void aCreationWhoseRequesterIsDeletedEnds() throws Exception {
    removeSpace();
    String home = publicFolderOf("requester");
    record(draftId);
    addDraftFolder(home);
    removeRequester();
    expireLeases();
    sweep();
    assertEquals(List.of(), works());

    links("workdraft", draftId).add("a file that is gone");
    service.recordWork(projectId, taskId, draftId);
    runSubmitted();
    assertEquals(List.of(), works());
  }

  /**
   * A folder deleted with its space is not made again once another request of
   * the project has its own in a user's Public folder. Mutation: look at the
   * drive the project's requests now go to and this test fails.
   */
  @Test
  public void aFolderDeletedWithItsSpaceIsNotMadeBesideANewerOne() throws Exception {
    createRequest();
    long firstTaskId = taskId;
    long firstDraftId = draftId;
    removeSpace();
    String home = publicFolderOf("requester");
    taskId = IDS.incrementAndGet();
    draftId = IDS.incrementAndGet();
    task(taskId, projectId);
    record(draftId);
    expireLeases();
    sweep();
    String requests = home + "/processes-requests/" + projectId + "/";
    assertTrue(exists(requests + taskId));

    service.recordWork(projectId, firstTaskId, firstDraftId);
    runSubmitted();

    assertFalse(exists(requests + firstTaskId));
    assertEquals(List.of(), works());
  }

  /**
   * A request folder moved out of every drive, whose project's space is then
   * deleted, still exists and is brought back. Mutation: don't look whether it
   * exists and this test fails.
   */
  @Test
  public void aFolderMovedOutOfEveryDriveIsNotTakenForADeletedOne() throws Exception {
    String file = createRequest();
    moveNode(pathOf(requestDAO.findFolderId(taskId)), "/drive" + projectId + "/elsewhere");
    removeSpace();
    String home = publicFolderOf("requester");

    service.recordWork(projectId, taskId, draftId);
    while (!submitted.isEmpty()) {
      runSubmitted();
    }

    assertEquals(home + "/processes-requests/" + projectId + "/" + taskId + "/form.docx", pathOf(file));
    assertEquals(List.of(), works());
  }

  /**
   * A request folder deleted alone is made again, in the drive the project's
   * requests now go to, while the one that held it still exists. Mutation: end
   * the work of every folder that is gone and this test fails.
   */
  @Test
  public void aFolderDeletedAloneIsMadeInTheCurrentDrive() throws Exception {
    removeSpace();
    String home = publicFolderOf("requester");
    addDraftFolder(home);
    links("workdraft", draftId).add(file(home + "/workdraft/" + draftId, "form.docx"));
    record(draftId);
    expireLeases();
    sweep();
    remove(home + "/processes-requests/" + projectId + "/" + taskId);
    String next = publicFolderOf("bob");
    projectService.getProject(projectId).setManager(Set.of("bob"));

    service.recordWork(projectId, taskId, draftId);
    runSubmitted();

    assertTrue(exists(next + "/processes-requests/" + projectId + "/" + taskId));
  }

  /**
   * A request sent with no file once its project's space was deleted has its
   * folder made in a user's Public folder. Mutation: take a request with no file
   * for one whose files are gone and this test fails.
   */
  @Test
  public void aRequestWithNoFileSentAfterItsSpaceWasDeletedIsFinished() throws Exception {
    removeSpace();
    String home = publicFolderOf("requester");
    record(draftId);
    expireLeases();

    sweep();

    assertTrue(exists(home + "/processes-requests/" + projectId + "/" + taskId));
    assertEquals(List.of(), works());
  }

  /**
   * Two tasks that swap projects at once: each folder ends under its task's
   * project, with no deadlock. Each mover waits, after its first lock, for the
   * other's. Mutation: lock the projects in another order than their ids' and
   * this test fails, on an engine that locks rows.
   */
  @Test
  public void twoOppositeMovesBothEnd() throws Exception {
    assumeTrue("needs an engine that locks rows", TestDatabase.isReal());
    String sales = "/drive" + projectId + "/spaces/sales";
    String first = createRequest();
    long firstTaskId = taskId;
    taskId = IDS.incrementAndGet();
    draftId = IDS.incrementAndGet();
    task(taskId, projectId);
    addDraftFolder(driveRoot);
    String second = createRequest();
    moveTask(projectId + SALES);
    runSubmitted();
    assertEquals(sales + "/processes-requests/" + (projectId + SALES) + "/" + taskId + "/form.docx", pathOf(second));

    CountDownLatch firstLocks = new CountDownLatch(2);
    ThreadLocal<Boolean> locked = ThreadLocal.withInitial(() -> false);
    doAnswer(call -> {
      Object result = call.callRealMethod();
      if (!locked.get()) {
        locked.set(true);
        firstLocks.countDown();
        firstLocks.await(2, TimeUnit.SECONDS);
      }
      return result;
    }).when(projectLockDAO).lock(anyLong());
    moveTask(projectId);
    task(firstTaskId, projectId + SALES);
    service.taskMoved(firstTaskId, projectId);
    runTogether();

    assertEquals(List.of(), works());
    assertEquals(driveRoot + "/processes-requests/" + projectId + "/" + taskId + "/form.docx", pathOf(second));
    assertEquals(sales + "/processes-requests/" + (projectId + SALES) + "/" + firstTaskId + "/form.docx", pathOf(first));
  }

  /**
   * A move that comes while a creation is being finished waits for it, and the
   * folder ends on its new project's list. The first writer is held inside its
   * lock. Mutation: finish the folder without its project's lock and this test
   * fails.
   */
  @Test
  public void aMoveWaitsForARepair() throws Exception {
    assumeTrue("needs an engine that locks rows", TestDatabase.isReal());
    String file = createRequest();
    service.recordWork(projectId, taskId, draftId);
    CountDownLatch repairing = new CountDownLatch(1);
    CountDownLatch moving = new CountDownLatch(1);
    List<String> steps = Collections.synchronizedList(new ArrayList<>());
    AtomicBoolean held = new AtomicBoolean();
    doAnswer(call -> {
      if (held.compareAndSet(false, true)) {
        repairing.countDown();
        moving.await(2, TimeUnit.SECONDS);
        steps.add("repaired");
      }
      return call.callRealMethod();
    }).when(storage).putChildrenBackOnInheritance(anyString());
    doAnswer(call -> {
      steps.add("moved");
      moving.countDown();
      return call.callRealMethod();
    }).when(storage).moveRequestFolder(anyString(), anyString(), anyLong());
    Runnable repair = submitted.remove(0);
    moveTask(projectId + SALES);
    Runnable move = submitted.remove(0);
    submitted.add(repair);
    submitted.add(() -> {
      try {
        assertTrue(repairing.await(10, TimeUnit.SECONDS));
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      move.run();
    });
    runTogether();
    while (!submitted.isEmpty()) {
      runSubmitted();
    }

    assertEquals(List.of("repaired", "moved"), steps.subList(0, 2));
    assertEquals(List.of(), works());
    assertEquals("/drive" + projectId + "/spaces/sales/processes-requests/" + (projectId + SALES) + "/" + taskId + "/form.docx",
                 pathOf(file));
    assertTrue(holds(SALES_MEMBER, file, PermissionType.READ));
    assertFalse(holds(MEMBER, file, PermissionType.READ));
  }

  /**
   * A task that changes project again before its folder's locks are taken
   * takes the folder to the last one. Mutation: trust the project read before
   * the locks and this test fails.
   */
  @Test
  public void aTaskMovedTwiceTakesItsFolderToTheLastProject() throws Exception {
    String file = createRequest();
    moveTask(projectId + PERSONAL);
    TaskDto first = taskService.getTask(taskId);
    task(taskId, projectId + SALES);
    TaskDto last = taskService.getTask(taskId);
    when(taskService.getTask(taskId)).thenReturn(first, last);

    runSubmitted();

    assertEquals("/drive" + projectId + "/spaces/sales/processes-requests/" + (projectId + SALES) + "/" + taskId + "/form.docx",
                 pathOf(file));
  }

  /**
   * A folder in the recycle bin isn't moved out of it: its work waits, no
   * failure counted, and once restored the folder goes to its task's project,
   * with no list of its own. Mutation: move it, count a failure, or leave a
   * restored folder where it is, and this test fails.
   */
  @Test
  public void aFolderInTheBinWaitsForItsRestore() throws Exception {
    String file = createRequest();
    String folder = requestDAO.findFolderId(taskId);
    String bin = "/drive" + projectId + "/spaces/bin/" + taskId;
    moveNode(pathOf(folder), bin);
    moveTask(projectId + SALES);
    runSubmitted();
    assertEquals(bin + "/form.docx", pathOf(file));
    assertEquals(0, works().get(0).getAttempts());
    clearWorks();

    moveNode(bin, driveRoot + "/" + taskId);
    service.nodeRestored(folder);
    while (!submitted.isEmpty()) {
      runSubmitted();
    }

    assertEquals("/drive" + projectId + "/spaces/sales/processes-requests/" + (projectId + SALES) + "/" + taskId + "/form.docx",
                 pathOf(file));
    assertFalse(holds(MEMBER, file, PermissionType.READ));
    assertTrue(holds(SALES_MEMBER, file, PermissionType.READ));
    assertTrue(holds(REQUESTER, file, PermissionType.REMOVE));
  }

  /**
   * A task that is no request's records nothing; a request with no folder
   * says so, unless its folder is still being made. Mutation: record a work for
   * any task, or write it while the creation runs, and this test fails.
   */
  @Test
  public void aTaskWithNoFolderHasNothingToMove() throws Exception {
    service.taskMoved(taskId, projectId);
    assertEquals(List.of(), works());

    record(draftId);
    moveTask(projectId + SALES);
    runSubmitted();
    assertNull("its creation is in flight", requestDAO.findFolderId(taskId));
    assertEquals("the move waits for it", 2, works().size());

    clearWorks();
    moveTask(projectId + PERSONAL);
    runSubmitted();
    assertEquals(RequestEntity.NO_FOLDER, requestDAO.findFolderId(taskId));
  }

  /**
   * A user a project names by id loses the files when they leave its space, and
   * has them back when they join again; the projects of other spaces that name
   * them are left alone. Mutation: write nothing, or read the members from the
   * former list, and this test fails.
   */
  @Test
  public void aNamedUserLosesTheFilesWithTheSpace() throws Exception {
    Identity john = new Identity("john", List.of(new MembershipEntry("/spaces/hr", "member")));
    when(authenticator.createIdentity("john")).thenReturn(john);
    ProjectDto project = project(projectId);
    project.setParticipator(Set.of("john"));
    when(projectService.getProject(projectId)).thenReturn(project);
    String file = createRequest();
    recordLaterProject();
    Identity left = new Identity("john");
    assertTrue(holds(left, file, PermissionType.READ));

    when(authenticator.createIdentity("john")).thenReturn(left);
    service.spaceChanged(ProjectSyncKind.LEAVE, "/spaces/sales", "john");
    runSubmitted();
    assertTrue("another space changes nothing", holds(left, file, PermissionType.READ));
    service.spaceChanged(ProjectSyncKind.LEAVE, "/spaces/hr", "john");
    runSubmitted();
    assertFalse(holds(left, file, PermissionType.READ));
    assertTrue(holds(REQUESTER, file, PermissionType.REMOVE));

    when(authenticator.createIdentity("john")).thenReturn(john);
    service.spaceChanged(ProjectSyncKind.JOIN, "/spaces/hr", "john");
    runSubmitted();
    assertTrue(holds(left, file, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * The members of a project change: one write of its folder gives or takes the
   * files of all its requests, one in the recycle bin included. Mutation: write
   * the first folder only, or skip the write, and this test fails.
   */
  @Test
  public void aProjectsFilesFollowItsMembers() throws Exception {
    String file = createRequest();
    String folderInBin = addProjectFolderInBin();
    storage.writeProjectFolderPermissions(folderInBin, Map.of("mary", new String[] { PermissionType.READ }));
    projectFolderDAO.record(new ProjectFolderEntity(projectId, "another", folderInBin, WORKSPACE), null);
    ProjectDto project = project(projectId);
    project.setManager(Set.of("*:/spaces/hr", "mary"));
    project.setParticipator(Set.of("paul"));
    when(authenticator.createIdentity("paul")).thenReturn(new Identity("paul",
                                                                       List.of(new MembershipEntry("/spaces/hr", "member"))));
    when(projectService.getProject(projectId)).thenReturn(project);

    service.projectMembersChanged(projectId);
    runSubmitted();

    assertTrue(holds(new Identity("paul"), file, PermissionType.READ));
    assertFalse("she is no member of the space", holds(new Identity("mary"), file, PermissionType.READ));
    assertTrue(holds(new Identity("paul"), folderInBin, PermissionType.READ));
    assertFalse(holds(new Identity("mary"), folderInBin, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * Once a space has redactors, its members keep the read only; once it is
   * deleted, they have nothing left. Mutation: find no project of the space and
   * this test fails.
   */
  @Test
  public void aSpacesProjectsFollowItsRedactors() throws Exception {
    String file = createRequest();
    recordLaterProject();
    assertTrue(holds(MEMBER, file, PermissionType.REMOVE));

    spaceService.getSpaceByGroupId("/spaces/hr").setRedactors(new String[] { "editor" });
    service.spaceChanged(ProjectSyncKind.REDACTOR, "/spaces/hr", null);
    runSubmitted();
    assertFalse(holds(MEMBER, file, PermissionType.REMOVE));
    assertTrue(holds(MEMBER, file, PermissionType.READ));

    ProjectDto project = project(projectId);
    project.setParticipator(Set.of());
    when(projectService.getProject(projectId)).thenReturn(project);
    when(spaceService.getSpaceByGroupId("/spaces/hr")).thenReturn(null);
    service.spaceChanged(ProjectSyncKind.SPACE_REMOVED, "/spaces/hr", null);
    runSubmitted();
    assertFalse(holds(MEMBER, file, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * Task answers no project when its query fails: the change waits for the next
   * run instead of being taken as done. Mutation: trust an empty answer and this
   * test fails.
   */
  @Test
  public void aFailedLookupOfProjectsIsRetried() throws Exception {
    String file = createRequest();
    spaceService.getSpaceByGroupId("/spaces/hr").setRedactors(new String[] { "editor" });
    List<ProjectDto> projects = List.of(readProject(projectId));
    when(projectService.findProjects(any(ProjectQuery.class), anyInt(), anyInt())).thenReturn(List.of()).thenReturn(projects);

    service.spaceChanged(ProjectSyncKind.REDACTOR, "/spaces/hr", null);
    runSubmitted();
    assertEquals(1, works().get(0).getAttempts());
    assertTrue(holds(MEMBER, file, PermissionType.REMOVE));

    sweep();
    assertFalse(holds(MEMBER, file, PermissionType.REMOVE));
    assertEquals(List.of(), works());
  }

  /**
   * The folder of a request made before the project folders goes under its
   * task's project: its members read the files, those its own list named no
   * longer do, and its requester owns it. Mutation: leave its list, or a file's,
   * and this test fails.
   */
  @Test
  public void anExistingRequestsFolderGoesUnderItsProject() throws Exception {
    String file = legacyRequest(driveRoot);
    Identity former = new Identity("former");
    assertTrue(holds(former, file, PermissionType.READ));
    assertFalse(holds(MEMBER, file, PermissionType.READ));

    restructure(projectId);
    runSubmitted();

    String folder = driveRoot + "/processes-requests/" + projectId + "/" + taskId;
    assertEquals(folder + "/form.docx", pathOf(file));
    assertEquals(idOf(folder), requestDAO.findFolderId(taskId));
    assertFalse(holds(former, file, PermissionType.READ));
    assertTrue(holds(MEMBER, file, PermissionType.READ));
    assertTrue(holds(REQUESTER, file, PermissionType.REMOVE));
    assertEquals(List.of(), works());
  }

  /**
   * A folder that stopped between its move and its rights is finished at the
   * next run, and a request that fails leaves the next one's turn. Mutation: end
   * at the first failure, delete the work, or finish only a folder that moves,
   * and this test fails.
   */
  @Test
  public void aStoppedRestructuringIsFinished() throws Exception {
    String file = legacyRequest(driveRoot);
    long firstTask = taskId;
    taskId = IDS.incrementAndGet();
    task(taskId, projectId);
    String nextFile = legacyRequest(driveRoot);
    doThrow(new RepositoryException("down")).doCallRealMethod().when(storage).finishRequestFolder(anyString(), anyString());

    restructure(projectId);
    runSubmitted();
    assertEquals(driveRoot + "/processes-requests/" + projectId + "/" + firstTask + "/form.docx", pathOf(file));
    assertTrue("its rights are not written yet", holds(new Identity("former"), file, PermissionType.READ));
    assertTrue(holds(MEMBER, nextFile, PermissionType.READ));
    assertEquals(1, works().get(0).getAttempts());

    sweep();
    assertFalse(holds(new Identity("former"), file, PermissionType.READ));
    assertTrue(holds(MEMBER, file, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * A folder a member made under the name of a request is not taken, and the
   * request has none. Mutation: take any folder of that name and this test
   * fails.
   */
  @Test
  public void aMembersFolderIsNotTakenForARequests() throws Exception {
    String file = legacyRequest(driveRoot);
    own(driveRoot + "/task/" + taskId, "mary");

    restructure(projectId);
    runSubmitted();

    assertEquals(driveRoot + "/task/" + taskId + "/form.docx", pathOf(file));
    assertEquals(RequestEntity.NO_FOLDER, requestDAO.findFolderId(taskId));
    assertEquals(List.of(), works());
  }

  /**
   * A process that changed project before its requests were restructured: the
   * work of the project it left still finds them, and so does the move of each
   * task. Mutation: look for the requests of the project's processes only, or
   * for a folder in the task's project, and this test fails.
   */
  @Test
  public void anExistingRequestFollowsItsProcessToAnotherProject() throws Exception {
    String file = legacyRequest(driveRoot);
    long firstTask = taskId;
    task(firstTask, projectId + SALES);
    taskId = IDS.incrementAndGet();
    task(taskId, projectId);
    String movedFile = legacyRequest(driveRoot);
    moveTask(projectId + SALES);
    runSubmitted();
    String sales = "/drive" + projectId + "/spaces/sales/processes-requests/" + (projectId + SALES) + "/";
    assertEquals(sales + taskId + "/form.docx", pathOf(movedFile));

    restructure(projectId);
    when(workFlowDAO.findWorkFlowIdsByProjectId(projectId)).thenReturn(List.of());
    runSubmitted();

    assertEquals(sales + firstTask + "/form.docx", pathOf(file));
    assertTrue(holds(SALES_MEMBER, file, PermissionType.READ));
    assertFalse(holds(new Identity("former"), file, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * An existing request whose task has no project any more keeps its folder in
   * the drive it is in. Mutation: resolve another drive and this test fails.
   */
  @Test
  public void anExistingRequestWithNoProjectStaysInItsDrive() throws Exception {
    String file = legacyRequest(driveRoot);
    task(taskId, 0);

    restructure(projectId);
    runSubmitted();

    assertEquals(driveRoot + "/processes-requests/none/" + taskId + "/form.docx", pathOf(file));
    assertTrue(holds(REQUESTER, file, PermissionType.REMOVE));
  }

  /**
   * A folder a member made beforehand under the task id of the next request
   * isn't the request's: its maker has no right on the request's files, and its
   * requester has theirs. Mutation: take the folder found and this test fails.
   */
  @Test
  public void aFolderAMemberMadeFirstIsSetAside() throws Exception {
    task(taskId, projectId);
    createRequest();
    String projectFolder = driveRoot + "/processes-requests/" + projectId;
    taskId = IDS.incrementAndGet();
    task(taskId, projectId);
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ((Node) session.getItem(projectFolder)).addNode(String.valueOf(taskId), "nt:folder");
      session.save();
    } finally {
      session.logout();
    }
    own(projectFolder + "/" + taskId, "paul");
    String madeFirst = idOf(projectFolder + "/" + taskId);
    storage.getOrCreateDraftFolder(driveRoot, draftId);

    String file = createRequest();

    assertEquals(projectFolder + "/" + taskId + "/form.docx", pathOf(file));
    assertFalse(holds(new Identity("paul"), file, PermissionType.READ));
    assertTrue(holds(REQUESTER, file, PermissionType.REMOVE));
    assertFalse("nor on the folder set aside", holds(new Identity("paul"), madeFirst, PermissionType.READ));
  }

  /**
   * A member who had the files by their space alone, that no project names,
   * loses those they added when they leave it. Mutation: follow the projects
   * that name them only and this test fails.
   */
  @Test
  public void whoeverLeavesTheSpaceLosesTheFilesTheyAdded() throws Exception {
    createRequest();
    recordLaterProject();
    String folder = driveRoot + "/processes-requests/" + projectId + "/" + taskId;
    String added = addedByPaul(folder);
    assertTrue(holds(new Identity("paul"), added, PermissionType.REMOVE));

    service.spaceChanged(ProjectSyncKind.LEAVE, "/spaces/hr", "paul");
    runSubmitted();

    assertFalse(holds(new Identity("paul"), added, PermissionType.REMOVE));
  }

  /**
   * Whoever made the folder of the drafts has no right on the files sent
   * through it. Mutation: leave its owner and this test fails.
   */
  @Test
  public void theMakerOfTheDraftsFolderHasNoRightOnTheFiles() throws Exception {
    String file = draftFile("form.docx");
    own(driveRoot + "/workdraft", "paul");

    service.bringFiles(draftId, projectId, REQUESTER_ID, List.of(attachment(file, false)));

    assertFalse(holds(new Identity("paul"), file, PermissionType.REMOVE));
    assertTrue(holds(REQUESTER, file, PermissionType.READ));
  }

  /**
   * A directory that doesn't answer withdraws no one: the work is run again.
   * Mutation: take the user for one who left and this test fails.
   */
  @Test
  public void aDirectoryThatFailsWithdrawsNoOne() throws Exception {
    Identity john = new Identity("john", List.of(new MembershipEntry("/spaces/hr", "member")));
    when(authenticator.createIdentity("john")).thenReturn(john);
    ProjectDto project = project(projectId);
    project.setParticipator(Set.of("john"));
    when(projectService.getProject(projectId)).thenReturn(project);
    String file = createRequest();
    when(authenticator.createIdentity("john")).thenThrow(new IllegalStateException("down")).thenReturn(john);

    service.projectMembersChanged(projectId);
    runSubmitted();
    assertEquals(1, works().get(0).getAttempts());
    assertTrue(holds(new Identity("john"), file, PermissionType.READ));

    sweep();
    assertTrue(holds(new Identity("john"), file, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * The work of another project than the one the folder was made in keeps it in
   * its drive too, even run again after a failure, and when a manager has no
   * drive. Mutation: know the drive of the work's project only, or record the
   * folder as soon as it is found, and this test fails.
   */
  @Test
  public void anExistingRequestTakenByAnotherProjectsWorkStaysInItsDrive() throws Exception {
    String file = legacyRequest(driveRoot);
    task(taskId, projectId + PERSONAL);

    doThrow(new RepositoryException("down")).doCallRealMethod()
                                            .when(storage)
                                            .getOrCreateProjectFolder(any(), anyLong(), any(), any());

    restructure(projectId + PERSONAL);
    runSubmitted();
    assertEquals(driveRoot + "/task/" + taskId + "/form.docx", pathOf(file));
    sweep();

    assertEquals(driveRoot + "/processes-requests/" + (projectId + PERSONAL) + "/" + taskId + "/form.docx", pathOf(file));
  }

  /**
   * A directory that doesn't answer keeps no file out of a request, in a
   * project with no space as in any other. Mutation: read the directory as the
   * works do, for a project with no space too, and this test fails.
   */
  @Test
  public void aDirectoryThatFailsKeepsNoFileOutOfARequest() throws Exception {
    DriveData personal = new DriveData();
    personal.setName("Personal Documents");
    personal.setHomePath(driveRoot);
    when(manageDriveService.getUserDrive("mary")).thenReturn(personal);
    when(authenticator.createIdentity(anyString())).thenThrow(new IllegalStateException("down"));
    String file = file(driveRoot, "picked.docx");
    links("workdraft", draftId).add(file);

    List<Attachment> files = service.bringFiles(draftId,
                                                projectId + PERSONAL,
                                                REQUESTER_ID,
                                                List.of(attachment(file, true)));

    assertEquals(1, files.size());
    assertTrue(pathOf(files.get(0).getId()).startsWith(driveRoot + "/workdraft/" + draftId + "/"));
  }

  /**
   * A project whose access can't be written holds back no other: whoever leaves
   * the space loses the files they added in the next one. Mutation: stop at the
   * first failure and this test fails.
   */
  @Test
  public void aProjectThatFailsHoldsBackNoOther() throws Exception {
    projectService.getProject(projectId + SALES).setManager(Set.of("manager:/spaces/hr"));
    createRequest();
    String firstFolder = idOf(driveRoot + "/processes-requests/" + projectId);
    moveTask(projectId + SALES);
    runSubmitted();
    String added = addedByPaul(driveRoot + "/processes-requests/" + (projectId + SALES) + "/" + taskId);
    doThrow(new RepositoryException("down")).when(storage).removeOwnersBelowRequestFolders(firstFolder);

    service.spaceChanged(ProjectSyncKind.LEAVE, "/spaces/hr", "paul");
    runSubmitted();

    assertFalse(holds(new Identity("paul"), added, PermissionType.REMOVE));
    assertEquals("the one that failed is run again", 1, works().get(0).getAttempts());
  }

  /**
   * A project with no space puts its requests with its first manager who has a
   * personal drive, and the directory is read once per manager for it. Mutation:
   * take the first manager, or read them all for each one, and this test fails.
   */
  @Test
  public void theFirstManagerWithADriveHoldsTheRequests() throws Exception {
    ProjectDto personal = projectService.getProject(projectId + PERSONAL);
    personal.setManager(Set.of("ann", "bob", "carl", "dora"));
    personal.setParticipator(Set.of());
    DriveData drive = new DriveData();
    drive.setName("Personal Documents");
    drive.setHomePath(driveRoot);
    when(manageDriveService.getUserDrive("carl")).thenReturn(drive);
    String file = file(driveRoot, "picked.docx");
    links("workdraft", draftId).add(file);

    assertEquals(1, service.bringFiles(draftId, projectId + PERSONAL, REQUESTER_ID, List.of(attachment(file, true))).size());

    // For the drive, then for the folder's list
    verify(authenticator, times(2)).createIdentity("dora");
  }

  /**
   * The restored folder of a project with no space stays in the drive it was
   * restored in. Mutation: resolve the drive of its project and this test fails.
   */
  @Test
  public void aRestoredFolderWithNoSpaceStaysInItsDrive() throws Exception {
    assertStaysInItsDriveOnceRestored(false);
  }

  /**
   * The same when the project's folder is restored to the drive's root, with its
   * requests. Mutation: count the levels above the request's folder and this
   * test fails.
   */
  @Test
  public void aRestoredProjectFolderWithNoSpaceStaysInItsDrive() throws Exception {
    assertStaysInItsDriveOnceRestored(true);
  }

  /**
   * A folder kept in the drive of a former space stays there once that space is
   * deleted. Mutation: know the drives of existing spaces only and this test
   * fails.
   */
  @Test
  public void aFolderStaysInTheDriveOfADeletedSpace() throws Exception {
    String file = createRequest();
    moveTask(projectId + PERSONAL);
    runSubmitted();
    when(spaceService.getSpaceByGroupId("/spaces/hr")).thenReturn(null);

    moveTask(0);
    runSubmitted();

    assertEquals(driveRoot + "/processes-requests/none/" + taskId + "/form.docx", pathOf(file));
  }

  /**
   * A folder restored to the root of a user's drive, their Private folder, goes
   * back to that user's Public folder, not to its project's manager's. Mutation:
   * know the Public folders only and this test fails.
   */
  @Test
  public void aFolderRestoredToAUsersRootStaysWithThatUser() throws Exception {
    String home = "/drive" + projectId + "/mary";
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      Node user = ((Node) session.getItem("/drive" + projectId)).addNode("mary", "nt:folder");
      user.addNode("Private", "nt:folder");
      user.addNode("Public", "nt:folder");
      session.save();
    } finally {
      session.logout();
    }
    DriveData mary = new DriveData();
    mary.setName("Personal Documents");
    mary.setHomePath(home + "/Private");
    when(manageDriveService.getUserDrive("mary")).thenReturn(mary);
    DriveData bob = new DriveData();
    bob.setName("Personal Documents");
    bob.setHomePath("/drive" + projectId + "/spaces/sales");
    when(manageDriveService.getUserDrive("bob")).thenReturn(bob);
    projectService.getProject(projectId + PERSONAL).setManager(Set.of("bob"));
    String file = createRequest();
    String folder = requestDAO.findFolderId(taskId);
    moveTask(projectId + PERSONAL);
    runSubmitted();
    clearWorks();

    moveNode(pathOf(folder), home + "/Private/" + taskId);
    service.nodeRestored(folder);
    while (!submitted.isEmpty()) {
      runSubmitted();
    }

    assertEquals(home + "/Public/processes-requests/" + (projectId + PERSONAL) + "/" + taskId + "/form.docx", pathOf(file));
  }

  /**
   * A member's folder that has the look of a user's one, inside a space's drive,
   * is never taken for a drive: asking for it would make a home for a user who
   * doesn't exist. Mutation: look from the innermost folder and this test fails.
   */
  @Test
  public void aFolderNamedAsAUsersIsNoDrive() throws Exception {
    ProjectDrive found = new DriveRoots(manageDriveService, spaceService).findDrive(driveRoot + "/budget/Public/" + taskId);

    assertEquals(driveRoot, found.rootPath());
    verify(manageDriveService, never()).getUserDrive("budget");
  }

  private void assertStaysInItsDriveOnceRestored(boolean project) throws Exception {
    DriveData drive = new DriveData();
    drive.setName("Personal Documents");
    drive.setHomePath("/drive" + projectId + "/spaces/sales");
    when(manageDriveService.getUserDrive("mary")).thenReturn(drive);
    String file = createRequest();
    String folder = requestDAO.findFolderId(taskId);
    moveTask(projectId + PERSONAL);
    runSubmitted();
    clearWorks();

    String restored = project ? idOf(driveRoot + "/processes-requests/" + (projectId + PERSONAL)) : folder;
    moveNode(pathOf(restored), driveRoot + "/" + (project ? projectId + PERSONAL : taskId));
    service.nodeRestored(restored);
    while (!submitted.isEmpty()) {
      runSubmitted();
    }

    assertFalse(exists("/drive" + projectId + "/spaces/processes-requests"));
    assertEquals(driveRoot + "/processes-requests/" + (projectId + PERSONAL) + "/" + taskId + "/form.docx", pathOf(file));
    assertFalse(exists("/drive" + projectId + "/spaces/sales/processes-requests"));
  }

  private void restructure(long id) {
    when(workFlowDAO.findWorkFlowIdsByProjectId(id)).thenReturn(List.of(1L));
    ProjectSyncEntity work = new ProjectSyncEntity(ProjectSyncKind.RESTRUCTURE);
    work.setProjectId(id);
    entityManager.getTransaction().begin();
    entityManager.persist(work);
    entityManager.getTransaction().commit();
    long workId = work.getId();
    submitted.add(() -> service.run(workId));
  }

  /**
   * Makes a request as the upgrade records it, its folder and its file read by
   * a user its project no longer has.
   */
  private String legacyRequest(String drive) throws Exception {
    RequestEntity request = new RequestEntity(taskId, 1L, REQUESTER_ID, false, false);
    request.setFolderId(RequestEntity.getLegacyFolder(projectId));
    entityManager.getTransaction().begin();
    entityManager.persist(request);
    entityManager.getTransaction().commit();
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      Node root = (Node) session.getItem(drive);
      Node tasks = root.hasNode("task") ? root.getNode("task") : root.addNode("task", "nt:folder");
      grantFormer(tasks.addNode(String.valueOf(taskId), "nt:folder"));
      session.save();
    } finally {
      session.logout();
    }
    String file = file(drive + "/task/" + taskId, "form.docx");
    session = repository.getSystemSession(WORKSPACE);
    try {
      grantFormer((Node) session.getItem(drive + "/task/" + taskId + "/form.docx"));
      session.save();
    } finally {
      session.logout();
    }
    return file;
  }

  private static void grantFormer(Node node) throws Exception {
    node.addMixin("exo:privilegeable");
    ((ExtendedNode) node).setPermissions(Map.of("former", new String[] { PermissionType.READ }));
  }

  /**
   * Adds a file to a request's folder as Documents does: its maker owns it, and
   * it has no list of its own.
   */
  private String addedByPaul(String folder) throws Exception {
    String added = file(folder, "added.docx");
    own(folder + "/added.docx", "paul");
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ((Node) session.getItem(folder + "/added.docx")).removeMixin("exo:privilegeable");
      session.save();
    } finally {
      session.logout();
    }
    return added;
  }

  private void own(String path, String user) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ExtendedNode node = (ExtendedNode) session.getItem(path);
      if (node.canAddMixin("exo:privilegeable")) {
        node.addMixin("exo:privilegeable");
      }
      node.setPermission(user, PermissionType.ALL);
      session.save();
    } finally {
      session.logout();
    }
    ConversationState callerState = ConversationState.getCurrent();
    ConversationState.setCurrent(new ConversationState(new Identity(user)));
    session = repository.login(WORKSPACE);
    try {
      ((Node) session.getItem(path)).addMixin("exo:owneable");
      session.save();
    } finally {
      session.logout();
      ConversationState.setCurrent(callerState);
    }
  }

  /**
   * Records the folder of a later project of another space, the one the lookups
   * expect in Task's answer: the space's own project is found by its members.
   */
  private void recordLaterProject() {
    projectFolderDAO.record(new ProjectFolderEntity(projectId + SALES, ".spaces.sales", "missing", WORKSPACE), null);
  }

  private String addProjectFolderInBin() throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ExtendedNode folder = (ExtendedNode) ((Node) session.getItem("/drive" + projectId + "/spaces/bin")).addNode("former", "nt:folder");
      session.save();
      return folder.getIdentifier();
    } finally {
      session.logout();
    }
  }

  private ProjectDto readProject(long id) {
    try {
      return projectService.getProject(id);
    } catch (EntityNotFoundException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Answers Task's query as its DAO does, on the entries of the managers and
   * the participants.
   */
  private static boolean selects(Condition condition, ProjectDto project) {
    if (condition instanceof AggregateCondition any) {
      return any.getConditions().stream().anyMatch(one -> selects(one, project));
    }
    SingleCondition<?> single = (SingleCondition<?>) condition;
    if (Conditions.ID.equals(single.getField())) {
      return ((List<?>) single.getValue()).contains(project.getId());
    }
    Set<String> entries = Conditions.MANAGER.equals(single.getField()) ? project.getManager() : project.getParticipator();
    return ((List<?>) single.getValue()).stream().anyMatch(entries::contains);
  }

  /**
   * A task that changes project while its folder is made, the creation reading
   * the project it left: the move waits for the folder. Mutation: end the move
   * when the request has no folder yet and this test fails.
   */
  @Test
  public void aMoveWaitsForTheFolderBeingMade() throws Exception {
    String file = draftFile("form.docx");
    record(draftId);
    TaskDto former = taskService.getTask(taskId);
    moveTask(projectId + SALES);
    TaskDto moved = taskService.getTask(taskId);
    runSubmitted();
    when(taskService.getTask(taskId)).thenReturn(former);
    service.createRequestFolder(taskId, projectId, draftId, REQUESTER_ID, List.of(attachment(file, false)));
    submitted.clear();
    when(taskService.getTask(taskId)).thenReturn(moved);

    sweep();

    assertEquals("/drive" + projectId + "/spaces/sales/processes-requests/" + (projectId + SALES) + "/" + taskId + "/form.docx",
                 pathOf(file));
    assertFalse(holds(MEMBER, file, PermissionType.READ));
  }

  /**
   * A member owns the file they add to a request's folder: they lose it when
   * they leave the project, and the requester keeps their folder. Mutation:
   * keep the owners, or remove the request folder's, and this test fails.
   */
  @Test
  public void aFormerMemberLosesTheFilesTheyAdded() throws Exception {
    createRequest();
    String folder = driveRoot + "/processes-requests/" + projectId + "/" + taskId;
    String added = addedByPaul(folder);
    assertTrue(holds(new Identity("paul"), added, PermissionType.REMOVE));

    service.projectMembersChanged(projectId);
    runSubmitted();

    assertFalse(holds(new Identity("paul"), added, PermissionType.READ));
    assertTrue(holds(MEMBER, added, PermissionType.READ));
    assertTrue(holds(REQUESTER, added, PermissionType.REMOVE));
  }

  private String createRequest() throws Exception {
    String file = draftFile("form.docx");
    record(draftId);
    service.createRequestFolder(taskId, projectId, draftId, REQUESTER_ID, List.of(attachment(file, false)));
    runSubmitted();
    return file;
  }

  private void moveTask(long newProjectId) throws Exception {
    TaskDto former = taskService.getTask(taskId);
    task(taskId, newProjectId);
    long formerProjectId = former.getStatus() == null ? 0 : former.getStatus().getProject().getId();
    service.taskMoved(taskId, formerProjectId);
  }

  private void removeSpace() throws Exception {
    when(spaceService.getSpaceByGroupId("/spaces/hr")).thenReturn(null);
    remove(driveRoot);
  }

  private void removeRequester() throws Exception {
    remove("/drive" + projectId + "/requester");
    when(manageDriveService.getUserDrive("requester")).thenReturn(null);
    requester.setDeleted(true);
  }

  private void remove(String path) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      session.getItem(path).remove();
      session.save();
    } finally {
      session.logout();
    }
  }

  /**
   * @return the path of the Public folder made for the user
   */
  private String publicFolderOf(String user) throws Exception {
    String home = "/drive" + projectId + "/" + user;
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      Node folder = ((Node) session.getItem("/drive" + projectId)).addNode(user, "nt:folder");
      folder.addNode("Private", "nt:folder");
      folder.addNode("Public", "nt:folder");
      session.save();
    } finally {
      session.logout();
    }
    DriveData drive = new DriveData();
    drive.setName("Personal Documents");
    drive.setHomePath(home + "/Private");
    when(manageDriveService.getUserDrive(user)).thenReturn(drive);
    return home + "/Public";
  }

  private void renameTable(String name, String newName) throws Exception {
    try (var statement = connection.createStatement()) {
      statement.executeUpdate("ALTER TABLE " + name + " RENAME TO " + newName);
      connection.commit();
    }
  }

  private void clearWorks() throws Exception {
    try (var statement = connection.createStatement()) {
      statement.executeUpdate("DELETE FROM PROCESSES_PROJECT_SYNC");
      connection.commit();
    }
    submitted.clear();
  }

  private void moveNode(String from, String to) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      session.getWorkspace().move(from, to);
    } finally {
      session.logout();
    }
  }

  private TrashService bin() throws Exception {
    Node home = mock(Node.class);
    when(home.getPath()).thenReturn("/drive" + projectId + "/spaces/bin");
    TrashService trashService = mock(TrashService.class);
    when(trashService.getTrashHomeNode()).thenReturn(home);
    return trashService;
  }

  private void record(Long draft) {
    service.recordRequest(new RequestEntity(taskId, 1L, REQUESTER_ID, false, false), projectId, draft);
  }

  private void runSubmitted() {
    entityManager.clear();
    List<Runnable> works = new ArrayList<>(submitted);
    submitted.clear();
    works.forEach(Runnable::run);
    entityManager.clear();
  }

  /**
   * Runs the submitted works at once, each on a thread that has its entity
   * manager, as on the platform's executor.
   */
  private void runTogether() throws Exception {
    entityManager.clear();
    List<Runnable> works = new ArrayList<>(submitted);
    submitted.clear();
    List<CompletableFuture<Void>> runs = works.stream()
                                              .map(work -> CompletableFuture.runAsync(() -> runOnItsOwn(work),
                                                                                      task -> new Thread(task).start()))
                                              .toList();
    for (CompletableFuture<Void> run : runs) {
      run.get(60, TimeUnit.SECONDS);
    }
    entityManager.clear();
  }

  private void runOnItsOwn(Runnable work) {
    ExoContainerContext.setCurrentContainer(container);
    // A static mock is seen by the thread that made it only
    try (EntityManager own = entityManagerFactory.createEntityManager();
        MockedStatic<EntityManagerHolder> holder = mockStatic(EntityManagerHolder.class);
        MockedStatic<RequestLifeCycle> lifeCycle = mockStatic(RequestLifeCycle.class)) {
      holder.when(EntityManagerHolder::get).thenReturn(own);
      lifeCycle.when(RequestLifeCycle::restartTransaction).thenAnswer(call -> {
        own.clear();
        return null;
      });
      work.run();
    }
  }

  private void addDraftFolder(String root) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      Node drafts = session.itemExists(root + "/workdraft") ? (Node) session.getItem(root + "/workdraft")
                                                            : ((Node) session.getItem(root)).addNode("workdraft", "nt:folder");
      drafts.addNode(String.valueOf(draftId), "nt:folder");
      session.save();
    } finally {
      session.logout();
    }
  }

  private void sweep() {
    entityManager.clear();
    service.sweep();
    entityManager.clear();
  }

  private List<ProjectSyncEntity> works() {
    entityManager.clear();
    return projectSyncDAO.findAll();
  }

  private void expireLeases() throws Exception {
    try (var statement = connection.createStatement()) {
      statement.executeUpdate("UPDATE PROCESSES_PROJECT_SYNC SET LEASE_UNTIL = 1");
      connection.commit();
    }
  }

  private void openDatabase() throws Exception {
    database = new TestDatabase("jdbc:hsqldb:mem:request-folders-" + projectId + ";hsqldb.tx=mvcc");
    connection = database.getConnection();
    try (var statement = connection.createStatement()) {
      statement.executeUpdate("INSERT INTO PROCESSES_WORK_FLOW (WORK_FLOW_ID, TITLE, DESCRIPTION, SUMMARY, PROJECT_ID) VALUES (1, 't', 'd', 's', 10)");
      connection.commit();
    }
    entityManagerFactory = database.createEntityManagerFactory("request-folders-test",
                                                               ProjectSyncEntity.class,
                                                               ProjectLockEntity.class,
                                                               ProjectFolderEntity.class,
                                                               RequestEntity.class);
    entityManager = entityManagerFactory.createEntityManager();
    entityManagerHolder = mockStatic(EntityManagerHolder.class);
    entityManagerHolder.when(EntityManagerHolder::get).thenReturn(entityManager);
    EntityManagerService entityManagerService = mock(EntityManagerService.class);
    // Each thread has its own, as on the platform
    when(entityManagerService.getEntityManager()).thenAnswer(call -> EntityManagerHolder.get());
    when(entityManagerService.getEntityManagerFactory()).thenReturn(entityManagerFactory);
    when(container.getComponentInstanceOfType(EntityManagerService.class)).thenReturn(entityManagerService);
    formerContainer = ExoContainerContext.getCurrentContainerIfPresent();
    ExoContainerContext.setCurrentContainer(container);
    requestLifeCycle = mockStatic(RequestLifeCycle.class);
    requestLifeCycle.when(RequestLifeCycle::restartTransaction).thenAnswer(call -> {
      entityManager.clear();
      return null;
    });
  }

  private void mockLinks() {
    doAnswer(call -> links(call.getArgument(1), call.getArgument(0)).add(call.getArgument(2))).when(attachmentService)
                                                                                              .addEntityAttachmentLink(anyLong(),
                                                                                                                       anyString(),
                                                                                                                       anyString());
    doAnswer(call -> links(call.getArgument(1), call.getArgument(0)).remove(call.getArgument(2))).when(attachmentService)
                                                                                                 .removeEntityAttachmentLink(anyLong(),
                                                                                                                             anyString(),
                                                                                                                             anyString());
    doAnswer(call -> {
      Set<String> draftLinks = links(call.getArgument(1), call.getArgument(0));
      return draftLinks.remove(call.<String> getArgument(2)) && draftLinks.add(call.getArgument(3));
    }).when(attachmentService).replaceEntityAttachmentLink(anyLong(), anyString(), anyString(), anyString(), any());
    when(attachmentService.getEntityAttachmentLinks(anyLong(), anyString())).thenAnswer(call -> {
      long entityId = call.getArgument(0);
      String type = call.getArgument(1);
      return links(type, entityId).stream().map(id -> new AttachmentLink(1, id, entityId, type)).toList();
    });
  }

  private Set<String> links(String type, long entityId) {
    return links.computeIfAbsent(type + entityId, key -> new LinkedHashSet<>());
  }

  private ManageDriveService drives() throws Exception {
    DriveData drive = new DriveData();
    drive.setName(".spaces.hr");
    drive.setHomePath(driveRoot);
    when(manageDriveService.getGroupDrive("/spaces/hr")).thenReturn(drive);
    DriveData sales = new DriveData();
    sales.setName(".spaces.sales");
    sales.setHomePath("/drive" + projectId + "/spaces/sales");
    when(manageDriveService.getGroupDrive("/spaces/sales")).thenReturn(sales);
    DriveData template = new DriveData();
    template.setHomePath("/drive" + projectId + "${groupId}");
    when(manageDriveService.getGroupDriveTemplate()).thenReturn(template);
    return manageDriveService;
  }

  private ProjectService projects() throws Exception {
    when(projectService.findProjects(any(ProjectQuery.class), anyInt(), anyInt())).thenAnswer(call -> {
      Condition condition = call.<ProjectQuery> getArgument(0).getCondition();
      return Stream.of(projectId, projectId + SALES, projectId + PERSONAL).map(this::readProject).filter(project -> selects(condition, project)).toList();
    });
    when(projectService.getProject(projectId)).thenReturn(project(projectId));
    ProjectDto sales = project(projectId + SALES);
    sales.setManager(Set.of("manager:/spaces/sales"));
    sales.setParticipator(Set.of("member:/spaces/sales"));
    when(projectService.getProject(projectId + SALES)).thenReturn(sales);
    ProjectDto personal = project(projectId + PERSONAL);
    personal.setManager(Set.of("mary"));
    personal.setParticipator(Set.of("paul"));
    when(projectService.getProject(projectId + PERSONAL)).thenReturn(personal);
    task(taskId, projectId);
    return projectService;
  }

  private void task(long id, long project) throws Exception {
    TaskDto task = new TaskDto();
    task.setId(id);
    if (project > 0) {
      StatusDto status = new StatusDto();
      status.setProject(project(project));
      task.setStatus(status);
    }
    when(taskService.getTask(id)).thenReturn(task);
  }

  private ProjectDto project(long id) {
    ProjectDto project = new ProjectDto();
    project.setId(id);
    project.setManager(Set.of("manager:/spaces/hr"));
    project.setParticipator(Set.of("member:/spaces/hr"));
    return project;
  }

  private SpaceService spaces() {
    Space space = new Space();
    space.setId("3");
    space.setGroupId("/spaces/hr");
    when(spaceService.getSpaceByGroupId("/spaces/hr")).thenReturn(space);
    Space sales = new Space();
    sales.setId("4");
    sales.setGroupId("/spaces/sales");
    when(spaceService.getSpaceByGroupId("/spaces/sales")).thenReturn(sales);
    return spaceService;
  }

  private IdentityManager identities() {
    requester = new org.exoplatform.social.core.identity.model.Identity("organization", "requester");
    Profile profile = new Profile(requester);
    profile.setProperty(Profile.FULL_NAME, "The Requester");
    requester.setProfile(profile);
    IdentityManager identityManager = mock(IdentityManager.class);
    when(identityManager.getIdentity(String.valueOf(REQUESTER_ID))).thenReturn(requester);
    when(identityManager.getOrCreateUserIdentity("requester")).thenReturn(requester);
    return identityManager;
  }

  private static Attachment attachment(String id, boolean picked) {
    Attachment attachment = new Attachment();
    attachment.setId(id);
    attachment.setEXoDrive(picked);
    return attachment;
  }

  private String draftFile(String name) throws Exception {
    String id = file(driveRoot + "/workdraft/" + draftId, name);
    links("workdraft", draftId).add(id);
    return id;
  }

  private String file(String parentPath, String name) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ExtendedNode file = (ExtendedNode) ((Node) session.getItem(parentPath)).addNode(name, "nt:file");
      Node content = file.addNode("jcr:content", "nt:resource");
      content.setProperty("jcr:data", new ByteArrayInputStream("text".getBytes(StandardCharsets.UTF_8)));
      content.setProperty("jcr:mimeType", "text/plain");
      content.setProperty("jcr:lastModified", Calendar.getInstance());
      session.save();
      return file.getIdentifier();
    } finally {
      session.logout();
    }
  }

  private boolean exists(String path) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      return session.itemExists(path);
    } finally {
      session.logout();
    }
  }

  private String idOf(String path) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      return ((ExtendedNode) session.getItem(path)).getIdentifier();
    } finally {
      session.logout();
    }
  }

  private String pathOf(String id) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      return ((ExtendedSession) session).getNodeByIdentifier(id).getPath();
    } finally {
      session.logout();
    }
  }

  private boolean holds(Identity user, String id, String permission) throws Exception {
    return holdsAt(user, pathOf(id), permission);
  }

  private boolean holdsAt(Identity user, String path, String permission) throws Exception {
    Session session = UserSessions.of(repository, WORKSPACE, user);
    try {
      session.checkPermission(path, permission);
      return true;
    } catch (AccessControlException e) {
      return false;
    } finally {
      session.logout();
    }
  }

}
