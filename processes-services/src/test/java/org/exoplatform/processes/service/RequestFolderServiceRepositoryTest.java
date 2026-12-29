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
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.AccessControlException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.hibernate.jpa.HibernatePersistenceConfiguration;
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
import org.exoplatform.processes.entity.ProjectFolderEntity;
import org.exoplatform.processes.entity.ProjectLockEntity;
import org.exoplatform.processes.entity.ProjectSyncEntity;
import org.exoplatform.processes.entity.RequestEntity;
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
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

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

  private final ProjectService              projectService       = mock(ProjectService.class);

  private final SpaceService                spaceService         = mock(SpaceService.class);

  private final Authenticator               authenticator        = mock(Authenticator.class);

  private final TaskService                 taskService          = mock(TaskService.class);

  private final Map<String, Set<String>>    links                = new TreeMap<>();

  private final List<Runnable>              submitted            = new ArrayList<>();

  private final List<List<Long>>            retried              = new ArrayList<>();

  private final ProjectSyncDAO              projectSyncDAO       = new ProjectSyncDAO();

  private final ProjectFolderDAO            projectFolderDAO     = new ProjectFolderDAO();

  private final RequestDAO                  requestDAO           = new RequestDAO();

  private RequestFolderStorage              storage;

  private RequestFolderService              service;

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
                                       projectSyncDAO,
                                       new ProjectLockDAO(),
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
    connection.close();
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
    try (var statement = connection.createStatement()) {
      statement.executeUpdate("DROP TABLE PROCESSES_PROJECT_SYNC");
      connection.commit();
    }

    record(draftId);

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
    String url = "jdbc:hsqldb:mem:request-folders-" + projectId + ";hsqldb.tx=mvcc";
    connection = DriverManager.getConnection(url, "SA", "");
    new Liquibase("db/changelog/processes-rdbms.db.changelog-master.xml",
                  new ClassLoaderResourceAccessor(),
                  DatabaseFactory.getInstance()
                                 .findCorrectDatabaseImplementation(new JdbcConnection(connection))).update(new Contexts(),
                                                                                                            new LabelExpression());
    try (var statement = connection.createStatement()) {
      statement.executeUpdate("INSERT INTO PROCESSES_WORK_FLOW (WORK_FLOW_ID, TITLE, DESCRIPTION, SUMMARY, PROJECT_ID) VALUES (1, 't', 'd', 's', 10)");
      connection.commit();
    }
    entityManagerFactory = new HibernatePersistenceConfiguration("request-folders-test").managedClass(ProjectSyncEntity.class)
                                                                                        .managedClass(ProjectLockEntity.class)
                                                                                        .managedClass(ProjectFolderEntity.class)
                                                                                        .managedClass(RequestEntity.class)
                                                                                        .property("jakarta.persistence.jdbc.url", url)
                                                                                        .property("jakarta.persistence.jdbc.user", "SA")
                                                                                        .property("jakarta.persistence.jdbc.password", "")
                                                                                        .property("hibernate.hbm2ddl.auto", "none")
                                                                                        .createEntityManagerFactory();
    entityManager = entityManagerFactory.createEntityManager();
    entityManagerHolder = mockStatic(EntityManagerHolder.class);
    entityManagerHolder.when(EntityManagerHolder::get).thenReturn(entityManager);
    EntityManagerService entityManagerService = mock(EntityManagerService.class);
    when(entityManagerService.getEntityManager()).thenReturn(entityManager);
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
    ManageDriveService manageDriveService = mock(ManageDriveService.class);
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
    org.exoplatform.social.core.identity.model.Identity requester =
                                                                  new org.exoplatform.social.core.identity.model.Identity("organization",
                                                                                                                          "requester");
    Profile profile = new Profile(requester);
    profile.setProperty(Profile.FULL_NAME, "The Requester");
    requester.setProfile(profile);
    IdentityManager identityManager = mock(IdentityManager.class);
    when(identityManager.getIdentity(String.valueOf(REQUESTER_ID))).thenReturn(requester);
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
