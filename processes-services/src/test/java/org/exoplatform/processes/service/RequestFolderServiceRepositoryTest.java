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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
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
import java.util.stream.Collectors;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.slf4j.LoggerFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.documents.service.PublicDocumentAccessService;
import org.exoplatform.processes.constant.ProjectSyncKind;
import org.exoplatform.processes.dao.ProjectFolderDAO;
import org.exoplatform.processes.dao.ProjectLockDAO;
import org.exoplatform.processes.dao.ProjectSyncDAO;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.dao.TestDatabase;
import org.exoplatform.processes.dao.WorkDraftCopyOriginDAO;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.ProjectFolderEntity;
import org.exoplatform.processes.entity.ProjectLockEntity;
import org.exoplatform.processes.entity.ProjectSyncEntity;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.entity.WorkDraftCopyOriginEntity;
import org.exoplatform.processes.job.RequestFolderWriteListener;
import org.exoplatform.processes.storage.ProjectDrive;
import org.exoplatform.processes.model.RequestFile;
import org.exoplatform.processes.model.RequestFiles;
import org.exoplatform.processes.storage.LinkedFile;
import org.exoplatform.processes.storage.DraftCopyOriginStorage;
import org.exoplatform.processes.storage.RequestFileReader;
import org.exoplatform.processes.storage.RequestFolderStorage;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.core.nodetype.ExtendedNodeTypeManager;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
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

import io.meeds.social.space.security.exception.SpaceSecurityRefusedException;
import io.meeds.social.space.security.model.SpaceSecuritySettings;
import io.meeds.social.space.security.service.SpaceSecurityService;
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
        <nodeType name="exo:symlink" isMixin="false" hasOrderableChildNodes="false" primaryItemName="">
          <supertypes><supertype>nt:hierarchyNode</supertype></supertypes>
          <propertyDefinitions>
            <propertyDefinition name="exo:uuid" requiredType="String" autoCreated="false" mandatory="true"
                                onParentVersion="COPY" protected="false" multiple="false"><valueConstraints/></propertyDefinition>
          </propertyDefinitions>
        </nodeType>
      </nodeTypes>
      """;

  private static RepositoryService          repositoryService;

  private static ManageableRepository       repository;

  private final AttachmentService           attachmentService    = mock(AttachmentService.class);

  private final WorkFlowDAO                 workFlowDAO          = mock(WorkFlowDAO.class);

  private final ProjectService              projectService       = mock(ProjectService.class);

  private final ManageDriveService          manageDriveService   = mock(ManageDriveService.class);

  private final SpaceService                spaceService         = mock(SpaceService.class);

  private final SpaceSecurityService        spaceSecurityService = mock(SpaceSecurityService.class);

  private final KeptInsideRule              keptInsideRule       = spy(KeptInsideRuleTest.rule(spaceSecurityService));

  private final Authenticator               authenticator        = mock(Authenticator.class);

  private final TaskService                 taskService          = mock(TaskService.class);

  private final PublicDocumentAccessService publicLinks          = mock(PublicDocumentAccessService.class);

  private final Map<String, Set<String>>    links                = new TreeMap<>();

  private final List<Runnable>              submitted            = new ArrayList<>();

  private final List<List<Long>>            retried              = new ArrayList<>();

  private final ProjectSyncDAO              projectSyncDAO       = spy(new ProjectSyncDAO());

  private final ProjectFolderDAO            projectFolderDAO     = spy(new ProjectFolderDAO());

  private final ProjectLockDAO              projectLockDAO       = spy(new ProjectLockDAO());

  private final RequestDAO                  requestDAO           = new RequestDAO();

  private final DraftCopyOriginStorage      origins              = spy(new DraftCopyOriginStorage(new WorkDraftCopyOriginDAO()));

  private RequestFolderStorage              storage;

  private TrashService                      trash;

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

  private RequestFolderWriteListener        writeListener;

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
    trash = bin();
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
                                       trash,
                                       authenticator,
                                       reader(),
                                       keptInsideRule,
                                       origins,
                                       publicLinks,
                                       null);
    ConversationState.setCurrent(new ConversationState(REQUESTER));
    service.setExecutor(submitted::add);
    service.setInsertExecutor(Runnable::run);
    service.setRecorder((project, task, draft) -> retried.add(List.of(project, task, draft)));
  }

  @After
  public void tearDown() throws Exception {
    if (writeListener != null) {
      Session session = repository.getSystemSession(WORKSPACE);
      session.getWorkspace().getObservationManager().removeEventListener(writeListener);
      session.logout();
    }
    ConversationState.setCurrent(null);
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

    List<Attachment> files = service.bringFiles(draftId, projectId, REQUESTER_ID, selected(picked(picked)));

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
    links("workdraft", draftId).addAll(List.of(present, uploaded, raced));
    doReturn(false).when(attachmentService).replaceEntityAttachmentLink(anyLong(), anyString(), eq(raced), anyString(), any());

    List<Attachment> files = service.bringFiles(draftId,
                                                projectId,
                                                REQUESTER_ID,
                                                selected(uploaded(present),
                                                         uploaded(uploaded),
                                                         uploaded(detached),
                                                         picked(raced)));

    assertEquals(List.of(present, uploaded), files.stream().map(Attachment::getId).toList());
    assertEquals(driveRoot + "/workdraft/" + draftId + "/form (1).docx", pathOf(uploaded));
    assertEquals(driveRoot + "/detached.docx", pathOf(detached));
    assertFalse(exists(driveRoot + "/workdraft/" + draftId + "/raced.docx"));
  }

  /**
   * A file that is no longer available when its turn comes is counted, stays
   * where it is and stays linked to its draft; the next one is brought.
   * Mutation: trust the selection, or drop one of the reader's four cases, and
   * this test fails.
   */
  @Test
  public void aFileThatBecameUnavailableIsCounted() throws Exception {
    String deleted = file(driveRoot, "deleted.docx");
    String binned = file(driveRoot, "binned.docx");
    String quarantined = file(driveRoot, "quarantined.docx");
    String closed = file(driveRoot, "closed.docx");
    String kept = file(driveRoot, "kept.docx");
    links("workdraft", draftId).addAll(List.of(deleted, binned, quarantined, closed, kept));
    RequestFiles files = selected(picked(deleted), uploaded(binned), picked(quarantined), uploaded(closed), picked(kept));
    remove(driveRoot + "/deleted.docx");
    String bin = "/drive" + projectId + "/spaces/bin/binned.docx";
    moveNode(driveRoot + "/binned.docx", bin);
    String quarantine = quarantine("quarantined.docx");
    close(closed);

    List<Attachment> brought = service.bringFiles(draftId, projectId, REQUESTER_ID, files);

    assertEquals(List.of(idOf(driveRoot + "/workdraft/" + draftId + "/kept.docx")), ids(brought));
    assertEquals(4, files.getUnavailableCount());
    assertEquals(List.of(), files.getFailedNames());
    assertEquals(bin, pathOf(binned));
    assertEquals(quarantine, pathOf(quarantined));
    assertEquals(driveRoot + "/closed.docx", pathOf(closed));
    assertTrue(links("workdraft", draftId).containsAll(List.of(deleted, binned, quarantined, closed)));
  }

  /**
   * A file the platform fails to bring is named, and the next one is brought;
   * one the requester may not read is counted, its name kept from them.
   * Mutation: name both, count both, or let the failure stop the sending, and
   * this test fails.
   */
  @Test
  public void aFileThatFailsIsNamedOnlyToWhoMayReadIt() throws Exception {
    String failing = file(driveRoot, "failing.docx");
    String secret = file(driveRoot, "secret.docx");
    String kept = file(driveRoot, "kept.docx");
    close(secret);
    links("workdraft", draftId).addAll(List.of(failing, secret, kept));
    doThrow(new RepositoryException("down")).when(storage).copyFile(eq(failing), anyString(), any());
    doThrow(new RepositoryException("down")).when(storage).copyFile(eq(secret), anyString(), any());
    RequestFiles files = selected(picked(failing), new RequestFile(secret, null, true, false), picked(kept));

    List<Attachment> brought = service.bringFiles(draftId, projectId, REQUESTER_ID, files);

    assertEquals(1, brought.size());
    assertEquals(List.of("title of " + failing), files.getFailedNames());
    assertEquals(1, files.getUnavailableCount());
    assertEquals(driveRoot + "/failing.docx", pathOf(failing));
  }

  /**
   * A file whose new read fails, the recycle bin that can't be read included, is
   * left out, stays where it is and is named, and the next one is brought.
   * Mutation: count it, let the read's failure escape, or take a file for being
   * out of a bin that can't be read, and this test fails.
   */
  @Test
  public void aFileThatCantBeReadAgainIsNamed() throws Exception {
    String unread = file(driveRoot, "unread.docx");
    String kept = file(driveRoot, "kept.docx");
    links("workdraft", draftId).addAll(List.of(unread, kept));
    Node home = trash.getTrashHomeNode();
    when(trash.getTrashHomeNode()).thenReturn(null).thenReturn(home);
    RequestFiles files = selected(picked(unread), picked(kept));

    assertEquals(1, service.bringFiles(draftId, projectId, REQUESTER_ID, files).size());

    assertEquals(List.of("title of " + unread), files.getFailedNames());
    assertEquals(0, files.getUnavailableCount());
    assertEquals(driveRoot + "/unread.docx", pathOf(unread));
  }

  /**
   * A file detached in another tab is neither brought nor told. Mutation: count
   * or name it and this test fails.
   */
  @Test
  public void aDetachedFileIsNotTold() throws Exception {
    String detached = file(driveRoot, "detached.docx");
    RequestFiles files = selected(picked(detached));

    assertEquals(List.of(), service.bringFiles(draftId, projectId, REQUESTER_ID, files));

    assertEquals(0, files.getUnavailableCount());
    assertEquals(List.of(), files.getFailedNames());
  }

  /**
   * A file moved into the draft's folder whose properties then fail to be
   * written is in the request: left out, it would be nowhere its owner looks.
   * Mutation: leave out whatever fails and this test fails.
   */
  @Test
  public void aFileMovedBeforeAFailureIsInTheRequest() throws Exception {
    String uploaded = file(driveRoot, "uploaded.docx");
    links("workdraft", draftId).add(uploaded);
    doAnswer(call -> {
      call.callRealMethod();
      throw new RepositoryException("down");
    }).when(storage).moveFile(eq(uploaded), anyString());
    RequestFiles files = selected(uploaded(uploaded));

    assertEquals(List.of(uploaded), ids(service.bringFiles(draftId, projectId, REQUESTER_ID, files)));

    assertEquals(List.of(), files.getFailedNames());
  }

  /**
   * An uploaded file the requester may no longer remove is copied and stays
   * where it is. Mutation: move whatever the submission names as uploaded and
   * this test fails.
   */
  @Test
  public void anUploadTheRequesterMayNotRemoveIsCopied() throws Exception {
    String uploaded = file(driveRoot, "uploaded.docx");
    grant(uploaded, Map.of("requester", new String[] { PermissionType.READ }));
    links("workdraft", draftId).add(uploaded);

    List<Attachment> brought = service.bringFiles(draftId, projectId, REQUESTER_ID, selected(uploaded(uploaded)));

    assertEquals(List.of(idOf(driveRoot + "/workdraft/" + draftId + "/uploaded.docx")), ids(brought));
    assertEquals(driveRoot + "/uploaded.docx", pathOf(uploaded));
  }

  /**
   * A shortcut has the title of the file it leads to, as in the form's list: its
   * own is the one that file had when the shortcut was made. Mutation: read the
   * shortcut's and this test fails.
   */
  @Test
  public void aShortcutHasTheTitleOfItsFile() throws Exception {
    String shortcut = shortcut("former name.docx", file(driveRoot, "new name.docx"));

    assertEquals("new name.docx", reader().read(shortcut, "requester").title());
  }

  /**
   * A file is read as the current user, whose session it is: another user is
   * refused, and the title of a file its reader may not read isn't given.
   * Mutation: drop the check, or give the title, and this test fails.
   */
  @Test
  public void aFileIsReadAsTheCurrentUserOnly() throws Exception {
    RequestFileReader reader = reader();
    String closed = file(driveRoot, "closed.docx");
    assertEquals("closed.docx", reader.read(closed, "requester").title());
    close(closed);

    assertEquals(new LinkedFile(null, null, true, true, false, false, spaceService.getSpaceByGroupId("/spaces/hr")),
                 reader.read(closed, "requester"));
    assertThrows(IllegalStateException.class, () -> reader.read(closed, "john"));
    ConversationState.setCurrent(null);
    assertThrows(IllegalStateException.class, () -> reader.read(closed, "requester"));
  }

  /**
   * A shortcut brings a copy of the file it leads to, but for one the process
   * holds, which stays a shortcut, whether or not the requester reads the file.
   * Mutation: copy the first as it is, follow the second, or ask for the read of
   * the second's file, and this test fails.
   */
  @Test
  public void aShortcutBringsItsFile() throws Exception {
    String report = file(driveRoot, "report.docx");
    String secret = file(driveRoot, "secret.docx");
    close(secret);
    String shortcut = shortcut("to report", report);
    String processShortcut = shortcut("to secret", secret);
    links("workdraft", draftId).addAll(List.of(shortcut, processShortcut));
    RequestFiles files = selected(picked(shortcut), new RequestFile(processShortcut, null, true, false));

    List<Attachment> brought = service.bringFiles(draftId, projectId, REQUESTER_ID, files);

    String folder = driveRoot + "/workdraft/" + draftId;
    assertEquals(List.of(idOf(folder + "/report.docx"), idOf(folder + "/to secret")), ids(brought));
    assertTrue(isShortcut(folder + "/to secret"));
    assertEquals(0, files.getUnavailableCount());
  }

  /**
   * A document whose own space began to keep it inside after the selection is
   * left out at its turn, and so is a shortcut to it: no copy is made, the
   * original stays, and it is neither named nor counted. One of the process's
   * that the requester can't open is counted. One that already lies in the
   * draft's folder is in the request. Mutation: drop the decision, or make it
   * before the folder's test, and this test fails.
   */
  @Test
  public void aDocumentKeptInsideSinceTheSelectionIsNotBrought() throws Exception {
    String own = file(driveRoot, "own.docx");
    String target = file(driveRoot, "target.docx");
    String shortcut = shortcut("to target", target);
    String closed = file(driveRoot, "closed.docx");
    close(closed);
    String brought = file(driveRoot + "/workdraft/" + draftId, "brought.docx");
    links("workdraft", draftId).addAll(List.of(own, shortcut, closed, brought));
    keepInside();
    RequestFiles files = selected(picked(own), picked(shortcut), new RequestFile(closed, null, true, false), picked(brought));

    assertEquals(List.of(brought), ids(service.bringFiles(draftId, projectId, REQUESTER_ID, files)));

    assertTrue(files.isDocumentKeptInside());
    assertEquals(1, files.getUnavailableCount());
    assertEquals(List.of(), files.getFailedNames());
    assertEquals(driveRoot + "/own.docx", pathOf(own));
    verify(storage, never()).copyFile(anyString(), anyString(), anyString());
    verify(keptInsideRule).report(any(), eq(target), eq("requester"));
    verify(keptInsideRule, never()).report(any(), eq(closed), any());
  }

  /**
   * One that another space keeps inside since the selection refuses the request
   * at its turn, before its task exists, a shortcut by the space of its target;
   * the draft still links every file. Mutation: leave it out, take the refusal
   * for a failure, or decide by the shortcut's own place, and this test fails.
   */
  @Test
  public void aDocumentKeptInAnotherSpaceSinceTheSelectionRefusesTheRequest() throws Exception {
    String foreign = file("/drive" + projectId + "/spaces/sales", "foreign.docx");
    String shortcut = shortcut("to foreign", foreign);
    links("workdraft", draftId).addAll(List.of(foreign, shortcut));
    keepInside();

    for (String id : List.of(foreign, shortcut)) {
      RequestFiles files = selected(picked(id));
      assertThrows(SpaceSecurityRefusedException.class, () -> service.bringFiles(draftId, projectId, REQUESTER_ID, files));
      assertEquals(List.of(), files.getFailedNames());
    }

    assertEquals(Set.of(foreign, shortcut), links("workdraft", draftId));
    verify(storage, never()).copyFile(anyString(), anyString(), anyString());
    verify(keptInsideRule, times(2)).report(any(), eq(foreign), eq("requester"));
  }

  /**
   * Each file brought into the draft's folder has its origin recorded: the space
   * of the document a copy was made from, a shortcut's target's, and none for a
   * file that is moved, recorded before its move. Mutation: record the copy's
   * own space, or nothing for a moved file, and this test fails.
   */
  @Test
  public void theOriginOfAFileBroughtIsRecorded() throws Exception {
    String sales = "/drive" + projectId + "/spaces/sales";
    String own = file(driveRoot, "own.docx");
    String shortcut = shortcut("to foreign", file(sales, "foreign.docx"));
    String upload = file(driveRoot, "upload.docx");
    String personal = file("/drive" + projectId, "personal.docx");
    links("workdraft", draftId).addAll(List.of(own, shortcut, upload, personal));

    service.bringFiles(draftId, projectId, REQUESTER_ID, selected(picked(own), picked(shortcut), uploaded(upload), picked(personal)));

    String folder = driveRoot + "/workdraft/" + draftId;
    assertEquals(Map.of(idOf(folder + "/own.docx"), 3L, idOf(folder + "/foreign.docx"), 4L, upload, 0L, idOf(folder + "/personal.docx"), 0L),
                 origins.getOrigins(draftId));
    InOrder order = inOrder(origins, storage);
    order.verify(origins).save(draftId, upload, null);
    order.verify(storage).moveFile(eq(upload), anyString());
  }

  /**
   * A copy that its requester moved out of the draft's folder keeps its origin,
   * whether it is moved back or copied, and is decided by it at its turn.
   * Mutation: record its new place, or decide by it alone, and this test fails.
   */
  @Test
  public void theOriginOfACopyMovedOutOfTheDraftIsKept() throws Exception {
    Space sales = spaceService.getSpaceByGroupId("/spaces/sales");
    when(spaceService.getSpaceById("4")).thenReturn(sales);
    String moved = file("/drive" + projectId, "moved.docx");
    String copied = file("/drive" + projectId, "copied.docx");
    origins.save(draftId, moved, sales);
    origins.save(draftId, copied, sales);
    links("workdraft", draftId).addAll(List.of(moved, copied));

    service.bringFiles(draftId, projectId, REQUESTER_ID, selected(uploaded(moved), picked(copied)));

    String copy = idOf(driveRoot + "/workdraft/" + draftId + "/copied.docx");
    assertEquals(driveRoot + "/workdraft/" + draftId + "/moved.docx", pathOf(moved));
    entityManager.clear();
    assertEquals(Map.of(moved, 4L, copied, 4L, copy, 4L), origins.getOrigins(draftId));

    String kept = file("/drive" + projectId, "kept.docx");
    origins.save(draftId, kept, sales);
    links("workdraft", draftId).add(kept);
    keepInside();
    RequestFiles files = selected(uploaded(kept));
    assertThrows(SpaceSecurityRefusedException.class, () -> service.bringFiles(draftId, projectId, REQUESTER_ID, files));
    assertEquals("/drive" + projectId + "/kept.docx", pathOf(kept));
    verify(keptInsideRule).report(sales, kept, "requester");
  }

  /**
   * The copy that a shortcut to a draft's detached copy brings has the origin of
   * that copy, by which the shortcut is decided at its turn. Mutation: read the
   * shortcut's own record only and this test fails.
   */
  @Test
  public void aShortcutToADraftsCopyKeepsItsOrigin() throws Exception {
    Space sales = spaceService.getSpaceByGroupId("/spaces/sales");
    when(spaceService.getSpaceById("4")).thenReturn(sales);
    String copy = file(driveRoot + "/workdraft/" + draftId, "copy.docx");
    origins.save(draftId, copy, sales);
    String shortcut = shortcut("to copy", copy);
    links("workdraft", draftId).add(shortcut);

    List<Attachment> brought = service.bringFiles(draftId, projectId, REQUESTER_ID, selected(picked(shortcut)));

    assertEquals(4L, origins.getOrigins(draftId).get(brought.get(0).getId()).longValue());

    String other = shortcut("to copy again", copy);
    links("workdraft", draftId).add(other);
    keepInside();
    RequestFiles files = selected(picked(other));
    assertThrows(SpaceSecurityRefusedException.class, () -> service.bringFiles(draftId, projectId, REQUESTER_ID, files));
    verify(keptInsideRule).report(sales, copy, "requester");
  }

  /**
   * A file whose origin can't be recorded isn't brought: it is named, its
   * original stays linked, a copy already made is deleted, and an upload isn't
   * moved. Mutation: bring it without its record and this test fails.
   */
  @Test
  public void aFileWhoseOriginCantBeRecordedIsNotBrought() throws Exception {
    String report = file(driveRoot, "report.docx");
    String upload = file(driveRoot, "upload.docx");
    links("workdraft", draftId).addAll(List.of(report, upload));
    doThrow(new IllegalStateException("down")).when(origins).save(anyLong(), anyString(), any());
    RequestFiles files = selected(picked(report), uploaded(upload));

    assertEquals(List.of(), service.bringFiles(draftId, projectId, REQUESTER_ID, files));

    assertEquals(List.of("title of " + report, "title of " + upload), files.getFailedNames());
    assertEquals(Set.of(report, upload), links("workdraft", draftId));
    assertFalse(exists(driveRoot + "/workdraft/" + draftId + "/report.docx"));
    assertEquals(driveRoot + "/upload.docx", pathOf(upload));
  }

  /**
   * A copy that takes no original's place is deleted with its record. Mutation:
   * leave the record and this test fails.
   */
  @Test
  public void theOriginOfACopyThatIsRemovedGoes() throws Exception {
    String report = file(driveRoot, "report.docx");
    links("workdraft", draftId).add(report);
    doReturn(false).when(attachmentService).replaceEntityAttachmentLink(anyLong(), anyString(), anyString(), anyString(), any());

    service.bringFiles(draftId, projectId, REQUESTER_ID, selected(picked(report)));

    assertEquals(Map.of(), origins.getOrigins(draftId));
  }

  /**
   * A draft's copy that the selection left out is deleted before the task
   * exists, even when the request takes no other file, and its record stays; the
   * request's other files, and a file left out that no copy was made of, stay.
   * Mutation: leave the copy, delete a file without a record, or delete only
   * when another file is taken, and this test fails.
   */
  @Test
  public void aDraftsCopyLeftOutIsDeleted() throws Exception {
    String folder = driveRoot + "/workdraft/" + draftId;
    String copy = file(folder, "kept.docx");
    String unrecorded = file(folder, "unrecorded.docx");
    String outside = file(driveRoot, "outside.docx");
    String taken = file(folder, "taken.docx");
    origins.save(draftId, copy, spaceService.getSpaceByGroupId("/spaces/hr"));
    origins.save(draftId, outside, null);
    origins.save(draftId, taken, spaceService.getSpaceByGroupId("/spaces/hr"));
    links("workdraft", draftId).addAll(List.of(copy, unrecorded, outside, taken));
    RequestFiles files = new RequestFiles(new ArrayList<>(List.of(picked(taken))), Set.of(copy, unrecorded, outside, taken));

    assertEquals(List.of(taken), ids(service.bringFiles(draftId, projectId, REQUESTER_ID, files)));

    assertFalse(exists(folder + "/kept.docx"));
    assertTrue(exists(folder + "/unrecorded.docx"));
    assertTrue(exists(driveRoot + "/outside.docx"));
    assertTrue(origins.getOrigins(draftId).containsKey(copy));

    service.bringFiles(draftId, projectId, REQUESTER_ID, new RequestFiles(new ArrayList<>(), Set.of(taken)));
    assertFalse(exists(folder + "/taken.docx"));
  }

  /**
   * One that can't be deleted is no longer linked to the draft: the work of a
   * creation that stops would give it to the request. Mutation: keep the link
   * and this test fails.
   */
  @Test
  public void aDraftsCopyLeftOutThatCantBeDeletedIsNoLongerLinked() throws Exception {
    String copy = file(driveRoot + "/workdraft/" + draftId, "kept.docx");
    origins.save(draftId, copy, spaceService.getSpaceByGroupId("/spaces/hr"));
    links("workdraft", draftId).add(copy);
    doThrow(new RepositoryException("down")).when(storage).removeFile(copy);

    service.bringFiles(draftId, projectId, REQUESTER_ID, new RequestFiles(new ArrayList<>(), Set.of(copy)));

    assertEquals(Set.of(), links("workdraft", draftId));
  }

  /**
   * A shortcut in the draft's folder, to a draft's copy moved out of it, that the
   * selection left out is no longer linked to the draft before the task exists:
   * the work of a creation that stops doesn't give it to the request. It isn't
   * deleted, and a file left out that lies elsewhere keeps its link. Mutation:
   * unlink the recorded copies only, delete the shortcut, or unlink the files
   * that lie elsewhere, and this test fails.
   */
  @Test
  public void aShortcutLeftOutOfTheDraftFolderIsNoLongerLinked() throws Exception {
    String folder = driveRoot + "/workdraft/" + draftId;
    String copy = file(driveRoot, "moved.docx");
    origins.save(draftId, copy, spaceService.getSpaceByGroupId("/spaces/hr"));
    String shortcut = shortcut("to moved", copy);
    moveNode(driveRoot + "/to moved", folder + "/to moved");
    String outside = file(driveRoot, "outside.docx");
    links("workdraft", draftId).addAll(List.of(shortcut, copy, outside));

    service.bringFiles(draftId,
                       projectId,
                       REQUESTER_ID,
                       new RequestFiles(new ArrayList<>(), Set.of(shortcut, copy, outside)));

    assertEquals(Set.of(copy, outside), links("workdraft", draftId));
    assertEquals(folder + "/to moved", pathOf(shortcut));
    record(draftId);
    expireLeases();
    sweep();
    assertEquals(Set.of(), links("task", taskId));
    assertEquals(folder + "/to moved", pathOf(shortcut));
  }

  /**
   * A file left out whose place can't be read, or that lies in the draft's folder
   * and can't be unlinked, refuses the request before its task exists, and the
   * draft keeps every link. Mutation: unlink the first, skip it, unlink a file
   * before the place of all is read, or go on after the second, and this test
   * fails.
   */
  @Test
  public void aFileLeftOutThatCantBeTakenAwayRefusesTheRequest() throws Exception {
    String lost = file(driveRoot, "lost.docx");
    String stuck = file(driveRoot + "/workdraft/" + draftId, "stuck.docx");
    String first = file(driveRoot + "/workdraft/" + draftId, "first.docx");
    links("workdraft", draftId).addAll(List.of(first, lost, stuck));
    doThrow(new RepositoryException("down")).when(storage).getDraftFolderRoot(lost, draftId);
    doThrow(new IllegalStateException("down")).when(attachmentService).removeEntityAttachmentLink(draftId, "workdraft", stuck);
    // The one that lies in the draft's folder comes first
    RequestFiles unread = new RequestFiles(new ArrayList<>(), new LinkedHashSet<>(List.of(first, lost)));
    RequestFiles linked = new RequestFiles(new ArrayList<>(), Set.of(stuck));

    assertThrows(IllegalStateException.class, () -> service.bringFiles(draftId, projectId, REQUESTER_ID, unread));
    assertThrows(IllegalStateException.class, () -> service.bringFiles(draftId, projectId, REQUESTER_ID, linked));

    assertEquals(Set.of(first, lost, stuck), links("workdraft", draftId));
  }

  /**
   * A shortcut that lies in the draft's folder at its turn, taken in the place of
   * its detached file, stays linked to the draft. Mutation: take away every file
   * but those selected and this test fails.
   */
  @Test
  public void aShortcutTakenForItsFileStaysLinked() throws Exception {
    String report = file(driveRoot, "report.docx");
    String shortcut = shortcut("to report", report);
    moveNode(driveRoot + "/to report", driveRoot + "/workdraft/" + draftId + "/to report");
    links("workdraft", draftId).add(shortcut);
    RequestFile selected = picked(report);
    selected.getShortcuts().add(picked(shortcut));
    RequestFiles files = new RequestFiles(new ArrayList<>(List.of(selected)), Set.of(report, shortcut));

    assertEquals(List.of(shortcut), ids(service.bringFiles(draftId, projectId, REQUESTER_ID, files)));

    assertEquals(Set.of(shortcut), links("workdraft", draftId));
  }

  /**
   * A draft saved before its process moved has its folder in the former space's
   * drive: a document the request's space keeps inside is brought into a folder
   * of that space's own drive, never into the former one. Without that setting,
   * the draft's folder is used where it is. Whoever owned the former one, or was
   * on its access list, has no right left on the file it holds. Mutation: use
   * the former folder, never use it, or write the new one's access list only,
   * and this test fails.
   */
  @Test
  public void aKeptDocumentIsNotBroughtIntoTheSpaceTheProcessLeft() throws Exception {
    String sales = "/drive" + projectId + "/spaces/sales";
    addDraftFolder(sales);
    String former = file(sales + "/workdraft/" + draftId, "former.docx");
    String free = file(driveRoot, "free.docx");
    links("workdraft", draftId).addAll(List.of(former, free));
    service.bringFiles(draftId, projectId, REQUESTER_ID, selected(picked(former), picked(free)));
    assertTrue(exists(sales + "/workdraft/" + draftId + "/free.docx"));
    String kept = file(driveRoot, "kept.docx");
    links("workdraft", draftId).add(kept);
    SpaceSecuritySettings settings = mock(SpaceSecuritySettings.class);
    when(spaceSecurityService.getSettings(3)).thenReturn(settings);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(true);
    when(spaceSecurityService.getCommittedMembers(3, List.of("requester"))).thenReturn(Set.of("requester"));
    own(sales + "/workdraft", "paul");
    grant(idOf(sales + "/workdraft/" + draftId), Map.of("seller", PermissionType.ALL));
    assertTrue(holds(new Identity("paul"), former, PermissionType.REMOVE));
    assertTrue(holds(new Identity("seller"), former, PermissionType.READ));

    List<Attachment> brought = service.bringFiles(draftId, projectId, REQUESTER_ID, selected(picked(former), picked(kept)));

    assertEquals(List.of(former, idOf(driveRoot + "/workdraft/" + draftId + "/kept.docx")), ids(brought));
    assertFalse(exists(sales + "/workdraft/" + draftId + "/kept.docx"));
    assertFalse(holds(new Identity("paul"), former, PermissionType.REMOVE));
    assertFalse(holds(new Identity("seller"), former, PermissionType.READ));
    assertTrue(holds(REQUESTER, former, PermissionType.READ));
  }

  /**
   * A file is read with the space whose drive holds it, a shortcut with its
   * target's. Mutation: read the shortcut's own place and this test fails.
   */
  @Test
  public void aFileIsReadWithItsSpace() throws Exception {
    String foreign = file("/drive" + projectId + "/spaces/sales", "foreign.docx");

    assertEquals(4, reader().read(foreign, "requester").space().getSpaceId());
    assertEquals(4, reader().read(shortcut("to foreign", foreign), "requester").space().getSpaceId());
    assertEquals(3, reader().read(file(driveRoot, "own.docx"), "requester").space().getSpaceId());
  }

  /**
   * A shortcut exists even when the file it leads to doesn't. Mutation: ask for
   * its target and this test fails.
   */
  @Test
  public void aFileExistsWhateverItLeadsTo() throws Exception {
    String target = file(driveRoot, "target.docx");
    String shortcut = shortcut("to target", target);
    storage.removeFile(target);

    assertFalse(reader().exists(target));
    assertTrue(reader().exists(shortcut));
  }

  /**
   * A shortcut the submission names as uploaded brings a copy of its file too:
   * neither is moved. Mutation: move whatever is named and this test fails.
   */
  @Test
  public void aShortcutNamedAsUploadedIsNotMoved() throws Exception {
    String report = file(driveRoot, "report.docx");
    String shortcut = shortcut("to report", report);
    links("workdraft", draftId).add(shortcut);

    List<Attachment> brought = service.bringFiles(draftId, projectId, REQUESTER_ID, selected(uploaded(shortcut)));

    assertEquals(List.of(idOf(driveRoot + "/workdraft/" + draftId + "/report.docx")), ids(brought));
    assertEquals(driveRoot + "/report.docx", pathOf(report));
    assertEquals(driveRoot + "/to report", pathOf(shortcut));
  }

  /**
   * A folder, or a shortcut to one, is no document, and nothing of it is copied,
   * even when it took a file's place since the selection. Mutation: copy it and
   * this test fails.
   */
  @Test
  public void aFolderIsNeverCopied() throws Exception {
    file(driveRoot + "/workdraft", "secret.docx");
    String folder = idOf(driveRoot + "/workdraft");
    String shortcut = shortcut("to folder", folder);
    links("workdraft", draftId).addAll(List.of(folder, shortcut));
    RequestFileReader reader = reader();
    assertFalse(reader.read(folder, "requester").document());
    assertFalse(reader.read(shortcut, "requester").document());
    assertTrue(reader.read(file(driveRoot, "report.docx"), "requester").document());
    RequestFiles files = selected(picked(folder), picked(shortcut));

    assertEquals(List.of(), service.bringFiles(draftId, projectId, REQUESTER_ID, files));

    assertEquals(2, files.getFailedNames().size());
    assertFalse(exists(driveRoot + "/workdraft/" + draftId + "/workdraft"));
  }

  /**
   * A file of the draft's folder detached while the request is sent hands over
   * to its shortcut, as one that lies elsewhere does. Mutation: take what lies in
   * the draft's folder before reading its link and this test fails.
   */
  @Test
  public void aDetachedFileOfTheDraftFolderHandsOverToItsShortcut() throws Exception {
    String form = draftFile("form.docx");
    String shortcut = shortcut("to form", form);
    links("workdraft", draftId).clear();
    links("workdraft", draftId).add(shortcut);
    RequestFile original = picked(form);
    original.getShortcuts().add(picked(shortcut));

    List<Attachment> brought = service.bringFiles(draftId, projectId, REQUESTER_ID, selected(original));

    assertEquals(List.of(idOf(driveRoot + "/workdraft/" + draftId + "/form (1).docx")), ids(brought));
    assertEquals(Set.of(brought.get(0).getId()), links("workdraft", draftId));
  }

  /**
   * A shortcut to a file that is gone, in the recycle bin or closed to the
   * requester is counted. Mutation: read the shortcut alone and this test fails.
   */
  @Test
  public void aShortcutToAnUnavailableFileIsCounted() throws Exception {
    String gone = shortcut("to gone", file(driveRoot, "gone.docx"));
    String binned = shortcut("to binned", file(driveRoot, "binned.docx"));
    String closedFile = file(driveRoot, "closed.docx");
    String closed = shortcut("to closed", closedFile);
    links("workdraft", draftId).addAll(List.of(gone, binned, closed));
    remove(driveRoot + "/gone.docx");
    moveNode(driveRoot + "/binned.docx", "/drive" + projectId + "/spaces/bin/binned.docx");
    close(closedFile);
    RequestFiles files = selected(picked(gone), picked(binned), picked(closed));

    assertEquals(List.of(), service.bringFiles(draftId, projectId, REQUESTER_ID, files));

    assertEquals(3, files.getUnavailableCount());
  }

  /**
   * The copy of a file stands for the shortcuts left out for it: their links go
   * with its original's, so that a second sending doesn't send them beside it.
   * When the file was detached meanwhile, the first of them brings it, once.
   * Mutation: keep their links, or give up on the detached file, and this test
   * fails.
   */
  @Test
  public void aCopyStandsForTheShortcutsToItsFile() throws Exception {
    String report = file(driveRoot, "report.docx");
    String first = shortcut("first", report);
    String second = shortcut("second", report);
    links("workdraft", draftId).addAll(List.of(report, first, second));
    RequestFile original = picked(report);
    original.getShortcuts().addAll(List.of(picked(first), picked(second)));

    String copy = ids(service.bringFiles(draftId, projectId, REQUESTER_ID, selected(original))).get(0);

    assertEquals(Set.of(copy), links("workdraft", draftId));

    links("workdraft", draftId).clear();
    links("workdraft", draftId).addAll(List.of(first, second));
    RequestFiles files = selected(original);
    copy = ids(service.bringFiles(draftId, projectId, REQUESTER_ID, files)).get(0);

    assertEquals(driveRoot + "/workdraft/" + draftId + "/report (1).docx", pathOf(copy));
    assertEquals(Set.of(copy), links("workdraft", draftId));
    assertEquals(0, files.getUnavailableCount());
  }

  /**
   * Once the request exists, its draft loses the links of the files it was sent
   * without, and of no other; one that can't be removed holds back no other.
   * Mutation: remove those of the files brought, or stop at the first failure,
   * and this test fails.
   */
  @Test
  public void theFilesLeftOutLoseTheirLinkOnceTheRequestExists() {
    links("workdraft", draftId).addAll(List.of("brought", "stuck", "leftOut"));
    doThrow(new IllegalStateException("down")).when(attachmentService).removeEntityAttachmentLink(draftId, "workdraft", "stuck");
    RequestFiles files = new RequestFiles(List.of(), new LinkedHashSet<>(List.of("brought", "stuck", "leftOut")));

    service.removeLeftOutLinks(draftId, files, List.of(attachment("brought", false)));
    service.removeLeftOutLinks(draftId, null, null);

    assertEquals(Set.of("brought", "stuck"), links("workdraft", draftId));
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
   * A deleted folder isn't put back while the recycle bin can't be read: the
   * write fails, to be tried again, and the folder stays in the bin. Mutation:
   * take a folder for being out of a bin that can't be read and this test fails.
   */
  @Test
  public void aDeletedFolderStaysInABinThatCantBeRead() throws Exception {
    createRequest();
    String folder = idOf(driveRoot + "/processes-requests/" + projectId);
    String bin = "/drive" + projectId + "/spaces/bin/" + projectId;
    moveNode(pathOf(folder), bin);
    Node home = trash.getTrashHomeNode();
    when(trash.getTrashHomeNode()).thenReturn(null);

    assertThrows(RepositoryException.class, () -> service.writeLists(projectId));
    assertEquals(bin, pathOf(folder));

    when(trash.getTrashHomeNode()).thenReturn(home);
    service.writeLists(projectId);
    assertEquals(bin, pathOf(folder));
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
   * The upgrade removes the shortcuts and the public links given on a request's
   * folder and files, those of other files being left. Mutation: leave the
   * folder's, or remove any shortcut, and this test fails.
   */
  @Test
  public void whatWasSharedOfAnExistingRequestIsRemoved() throws Exception {
    String file = legacyRequest(driveRoot);
    String folder = idOf(driveRoot + "/task/" + taskId);
    String other = file(driveRoot, "other.docx");
    shortcut("to-file", file);
    shortcut("to-file-again", file);
    shortcut("to-folder", folder);
    shortcut("to-other", other);

    restructure(projectId);
    runSubmitted();

    assertFalse(exists(driveRoot + "/to-file"));
    assertFalse(exists(driveRoot + "/to-file-again"));
    assertFalse(exists(driveRoot + "/to-folder"));
    assertTrue(isShortcut(driveRoot + "/to-other"));
    verify(publicLinks).removeDocumentPublicAccess(file);
    verify(publicLinks).removeDocumentPublicAccess(folder);
    verify(publicLinks, never()).removeDocumentPublicAccess(other);
    assertEquals(driveRoot + "/processes-requests/" + projectId + "/" + taskId + "/form.docx", pathOf(file));
    assertEquals(List.of(), works());
  }

  /**
   * A task that lists a shortcut in place of its request's file lists the file
   * once the shortcut is removed. Mutation: remove the shortcut only and this
   * test fails.
   */
  @Test
  public void aTaskKeepsTheFileItListedByAShortcut() throws Exception {
    String file = legacyRequest(driveRoot);
    String listed = shortcut("listed", file);
    String kept = file(driveRoot, "kept.docx");
    links("task", taskId).addAll(List.of(listed, kept));
    shortcut("not-listed", file);

    restructure(projectId);
    runSubmitted();

    assertEquals(Set.of(file, kept), links("task", taskId));
    assertFalse(exists(driveRoot + "/listed"));
    assertFalse(exists(driveRoot + "/not-listed"));
  }

  /**
   * A file moved out of its request's folder while the upgrade removes what was
   * shared keeps its shortcut and its public link. Mutation: look for the files
   * once only and this test fails.
   */
  @Test
  public void aFileMovedOutMeanwhileKeepsWhatWasShared() throws Exception {
    String file = legacyRequest(driveRoot);
    String folder = idOf(driveRoot + "/task/" + taskId);
    shortcut("to-file", file);
    doAnswer(invocation -> {
      moveNode(pathOf(file), driveRoot + "/moved-out.docx");
      return null;
    }).when(publicLinks).removeDocumentPublicAccess(folder);

    restructure(projectId);
    runSubmitted();

    assertEquals(driveRoot + "/moved-out.docx", pathOf(file));
    assertTrue(isShortcut(driveRoot + "/to-file"));
    verify(publicLinks, never()).removeDocumentPublicAccess(file);
    assertEquals(List.of(), works());
  }

  /**
   * A removal that fails is tried again before the folder moves. Mutation: end
   * the work on the failure and this test fails.
   */
  @Test
  public void aStoppedRemovalIsFinished() throws Exception {
    String file = legacyRequest(driveRoot);
    shortcut("to-file", file);
    doThrow(new IllegalStateException("down")).doNothing().when(publicLinks).removeDocumentPublicAccess(file);
    doThrow(new RepositoryException("down")).doCallRealMethod().when(storage).removeShortcut(anyString());
    doThrow(new RepositoryException("down")).doCallRealMethod().when(storage).getAncestors(file);

    restructure(projectId);
    runSubmitted();
    assertTrue(isShortcut(driveRoot + "/to-file"));
    assertEquals(1, works().get(0).getAttempts());

    sweep();
    assertEquals(driveRoot + "/task/" + taskId + "/form.docx", pathOf(file));
    assertTrue(isShortcut(driveRoot + "/to-file"));
    assertEquals(2, works().get(0).getAttempts());

    sweep();
    assertFalse(exists(driveRoot + "/to-file"));
    assertEquals(3, works().get(0).getAttempts());

    sweep();
    verify(publicLinks, times(2)).removeDocumentPublicAccess(file);
    assertEquals(driveRoot + "/processes-requests/" + projectId + "/" + taskId + "/form.docx", pathOf(file));
    assertEquals(List.of(), works());
  }

  /**
   * What was shared of a request is removed too when its process leaves the
   * project meanwhile, whichever work moves its folder. Mutation: remove it in
   * the project's work only, or once the folder has moved, and this test fails.
   */
  @Test
  public void whatWasSharedIsRemovedWhenTheProcessLeavesTheProject() throws Exception {
    long firstTask = taskId;
    String file = legacyRequest(driveRoot);
    shortcut("to-file", file);
    taskId = IDS.incrementAndGet();
    task(taskId, projectId);
    String movedFile = legacyRequest(driveRoot);
    shortcut("to-moved-file", movedFile);
    doThrow(new IllegalStateException("down")).doNothing().when(publicLinks).removeDocumentPublicAccess(file);

    moveTask(projectId + SALES);
    runSubmitted();
    assertFalse(exists(driveRoot + "/to-moved-file"));
    verify(publicLinks).removeDocumentPublicAccess(movedFile);

    restructure(projectId);
    runSubmitted();
    task(firstTask, projectId + SALES);
    when(workFlowDAO.findWorkFlowIdsByProjectId(projectId)).thenReturn(List.of());
    sweep();

    assertFalse(exists(driveRoot + "/to-file"));
    verify(publicLinks, times(2)).removeDocumentPublicAccess(file);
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

    service.bringFiles(draftId, projectId, REQUESTER_ID, selected(uploaded(file)));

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
                                                selected(picked(file)));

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
    doThrow(new RepositoryException("down")).when(storage).removeOwnAccessBelowRequestFolders(firstFolder);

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

    assertEquals(1, service.bringFiles(draftId, projectId + PERSONAL, REQUESTER_ID, selected(picked(file))).size());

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

  /**
   * A list written around the platform's refusal, on a file, on the folder of
   * its request or on a node beside it, goes at the project's next change of
   * members. Mutation: leave the lists of the files, or those right under the
   * project's folder, and this test fails.
   */
  @Test
  public void aShareFoundOnARequestsFilesIsRemoved() throws Exception {
    String file = createRequest();
    String projectFolder = driveRoot + "/processes-requests/" + projectId;
    String requestFolder = idOf(projectFolder + "/" + taskId);
    String beside = file(projectFolder, "beside.docx");
    Map<String, String[]> outsiders = Map.of("*:/spaces/sales",
                                             new String[] { PermissionType.READ },
                                             "requester",
                                             PermissionType.ALL);
    for (String id : List.of(file, requestFolder, beside)) {
      grant(id, outsiders);
      assertTrue(holds(SALES_MEMBER, id, PermissionType.READ));
    }

    service.projectMembersChanged(projectId);
    runSubmitted();

    for (String id : List.of(file, requestFolder, beside)) {
      assertFalse(pathOf(id), holds(SALES_MEMBER, id, PermissionType.READ));
      assertTrue(pathOf(id), holds(MEMBER, id, PermissionType.READ));
    }
    assertTrue("the request is still its requester's", holds(REQUESTER, file, PermissionType.REMOVE));
    assertEquals(List.of(), works());
  }

  /**
   * The folder of a request being created keeps the list its requester takes it
   * with, until its own work ends. Mutation: put it back as any other node and
   * this test fails.
   */
  @Test
  public void aFolderBeingCreatedIsLeftToItsWork() throws Exception {
    createRequest();
    String projectFolder = idOf(driveRoot + "/processes-requests/" + projectId);
    taskId = IDS.incrementAndGet();
    task(taskId, projectId);
    record(draftId);
    String folder = storage.getOrCreateRequestFolder(projectFolder, taskId, "requester", null);

    service.writeLists(projectId);

    assertTrue(holds(REQUESTER, folder, PermissionType.ADD_NODE));
    assertFalse("until its work", holds(MEMBER, folder, PermissionType.READ));
    expireLeases();
    sweep();
    assertTrue(holds(REQUESTER, folder, PermissionType.REMOVE));
    assertTrue(holds(MEMBER, folder, PermissionType.READ));
  }

  /**
   * The folder of a request whose requester was deleted loses its list, and no
   * other folder waits for it. Mutation: read the requester's name and this
   * test fails.
   */
  @Test
  public void aShareIsRemovedOnceTheRequesterIsDeleted() throws Exception {
    publicFolderOf("requester");
    createRequest();
    String folder = idOf(driveRoot + "/processes-requests/" + projectId + "/" + taskId);
    grant(folder, Map.of("*:/spaces/sales", new String[] { PermissionType.READ }));
    removeRequester();

    service.projectMembersChanged(projectId);
    runSubmitted();

    assertFalse(holds(SALES_MEMBER, folder, PermissionType.READ));
    assertTrue(holds(MEMBER, folder, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * A list a user writes on a request's folder or file, through any session, is
   * removed right after the save, with no change of the project. Mutation:
   * listen to the nodes added only and this test fails.
   */
  @Test
  public void aListWrittenOnARequestIsRemoved() throws Exception {
    String file = createRequest();
    String folder = idOf(driveRoot + "/processes-requests/" + projectId + "/" + taskId);
    listen();
    for (String id : List.of(file, folder)) {
      // The first list adds the property, the next one changes it
      for (int i = 0; i < 2; i++) {
        grantAs(REQUESTER, id);
        assertTrue(holds(SALES_MEMBER, id, PermissionType.READ));
        assertEquals(ProjectSyncKind.REPAIR, works().get(0).getKind());
        assertEquals(Long.valueOf(taskId), works().get(0).getTaskId());

        runSubmitted();
        assertFalse(holds(SALES_MEMBER, id, PermissionType.READ));
        assertTrue(holds(MEMBER, id, PermissionType.READ));
        assertEquals("the repair starts no other", List.of(), works());
        assertEquals(List.of(), submitted);
      }
    }
    assertTrue("the request is still its requester's", holds(REQUESTER, file, PermissionType.REMOVE));
  }

  /**
   * A list written below folders a member renamed is taken back too. Mutation:
   * look for the name of those folders and this test fails.
   */
  @Test
  public void aListWrittenBelowARenamedFolderIsTakenBack() throws Exception {
    assertListIsTakenBackBelow("/processes-requests");
  }

  /** Mutation: look for the name of the folder of the project and this test fails. */
  @Test
  public void aListWrittenBelowARenamedProjectFolderIsTakenBack() throws Exception {
    assertListIsTakenBackBelow("/processes-requests/" + projectId);
  }

  private void assertListIsTakenBackBelow(String renamed) throws Exception {
    String file = createRequest();
    listen();
    String path = pathOf(file);
    moveNode(driveRoot + renamed, driveRoot + "/renamed");

    grantAs(REQUESTER, file);
    assertTrue(holds(SALES_MEMBER, file, PermissionType.READ));
    assertEquals(ProjectSyncKind.REPAIR, works().get(0).getKind());
    runSubmitted();

    assertFalse(holds(SALES_MEMBER, file, PermissionType.READ));
    assertTrue(holds(MEMBER, file, PermissionType.READ));
    assertEquals("the repair leaves the folder to a work of its own",
                 List.of(ProjectSyncKind.PROJECT),
                 works().stream().map(ProjectSyncEntity::getKind).toList());

    runSubmitted();
    assertEquals(path, pathOf(file));
    assertFalse(holds(SALES_MEMBER, file, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * The folder a member renames is put back at once, with its list, whatever was
   * written on it meanwhile. Mutation: don't listen to what a move removes, or
   * put the folder back only, and this test fails.
   */
  @Test
  public void aRenamedFolderIsPutBackAtOnce() throws Exception {
    String file = createRequest();
    String path = driveRoot + "/processes-requests/" + projectId;
    String folder = idOf(path);
    listen();

    for (String renamed : List.of("/processes-requests/" + projectId, "/processes-requests")) {
      Session session = UserSessions.of(repository, WORKSPACE, MEMBER);
      try {
        session.getWorkspace().move(driveRoot + renamed, driveRoot + "/renamed" + renamed.length());
      } finally {
        session.logout();
      }
      grantAs(MEMBER, folder);
      assertTrue(renamed, holds(SALES_MEMBER, file, PermissionType.READ));
      runSubmitted();

      assertEquals(renamed, path, pathOf(folder));
      assertFalse(renamed, holds(SALES_MEMBER, file, PermissionType.READ));
      assertTrue(renamed, holds(MEMBER, file, PermissionType.READ));
      assertEquals(renamed, List.of(), works());
    }
  }

  /**
   * A list written on a request's folder that a member renamed, or below it, is
   * taken back too. Mutation: look for the request by the folder's name and
   * this test fails.
   */
  @Test
  public void aListWrittenBelowARenamedRequestFolderIsTakenBack() throws Exception {
    String file = createRequest();
    String path = driveRoot + "/processes-requests/" + projectId;
    String folder = idOf(path + "/" + taskId);
    listen();
    Session session = UserSessions.of(repository, WORKSPACE, MEMBER);
    try {
      session.getWorkspace().move(path + "/" + taskId, path + "/renamed");
    } finally {
      session.logout();
    }
    runSubmitted();

    for (String written : List.of(file, folder)) {
      grantAs(REQUESTER, written);
      assertTrue(holds(SALES_MEMBER, written, PermissionType.READ));
      assertEquals(ProjectSyncKind.REPAIR, works().get(0).getKind());
      runSubmitted();

      assertFalse(holds(SALES_MEMBER, written, PermissionType.READ));
      assertTrue(holds(REQUESTER, written, PermissionType.REMOVE));
      assertEquals(List.of(), works());
    }
  }

  /**
   * The requests submitted while the folder of their project is moved share the
   * work that puts it back. Mutation: record a work for each and this test fails.
   */
  @Test
  public void aMovedFolderIsPutBackByOneWork() throws Exception {
    String file = createRequest();
    String path = pathOf(file);
    moveNode(driveRoot + "/processes-requests", driveRoot + "/renamed");

    for (int i = 0; i < 2; i++) {
      taskId = IDS.incrementAndGet();
      task(taskId, projectId);
      addNodes(driveRoot + "/workdraft", String.valueOf(draftId));
      String newFile = draftFile("form.docx");
      record(draftId);
      service.createRequestFolder(taskId, projectId, draftId, REQUESTER_ID, List.of(attachment(newFile, false)));
    }

    assertEquals(List.of(ProjectSyncKind.PROJECT), works().stream().map(ProjectSyncEntity::getKind).toList());
    runSubmitted();
    assertEquals(path, pathOf(file));
    assertEquals(List.of(), works());
  }

  /**
   * Writes on one node share the work that waits, which is submitted again; one a
   * thread has begun doesn't count, nor that of another node. Mutation: record a
   * work for each write, or share any work, and this test fails.
   */
  @Test
  public void writesShareTheWorkThatWaits() throws Exception {
    String request = pathOf(createRequest());
    String projectFolder = driveRoot + "/processes-requests/" + projectId;
    addNodes(projectFolder, "member", "below");
    addNodes(projectFolder, "other");

    Set<Long> ids = new LinkedHashSet<>();
    for (String path : List.of(request, projectFolder + "/member/below", projectFolder + "/other", projectFolder)) {
      Long first = service.createWriteWork(path);
      assertNotNull(path, first);
      assertEquals(path, first, service.createWriteWork(path));
      assertTrue(path, ids.add(first));
      service.claim(first, "a thread");
      Long second = service.createWriteWork(path);
      assertTrue(path, ids.add(second));
    }
  }

  /**
   * A file moved, copied or added by a user in a request's folder with a list of
   * its own loses it, and its owner. Mutation: listen to the lists only and this
   * test fails.
   */
  @Test
  public void aFileBroughtWithItsListLosesIt() throws Exception {
    createRequest();
    String folder = driveRoot + "/processes-requests/" + projectId + "/" + taskId;
    String moved = file(driveRoot, "moved.docx");
    grant(moved, Map.of("*:/spaces/sales", new String[] { PermissionType.READ }, "requester", PermissionType.ALL));
    listen();

    // Each on its own: the work one calls for would put back the others
    for (String name : List.of("copied.docx", "moved.docx", "added")) {
      String path = folder + "/" + name;
      Session session = UserSessions.of(repository, WORKSPACE, REQUESTER);
      try {
        switch (name) {
        case "copied.docx" -> session.getWorkspace().copy(driveRoot + "/moved.docx", path);
        case "moved.docx" -> session.getWorkspace().move(driveRoot + "/moved.docx", path);
        default -> {
          ((Node) session.getItem(folder)).addNode(name, "nt:folder").addMixin("exo:owneable");
          session.save();
        }
        }
      } finally {
        session.logout();
      }
      assertEquals(name, !name.equals("added"), holdsAt(SALES_MEMBER, path, PermissionType.READ));
      runSubmitted();

      assertFalse(name, holdsAt(SALES_MEMBER, path, PermissionType.READ));
      assertTrue(name, holdsAt(MEMBER, path, PermissionType.READ));
      assertEquals(name, List.of(), works());
    }
    assertFalse("its maker's rights come from the request", hasOwner(folder + "/added"));
  }

  /**
   * A node right under a project's folder that is no request's, even named as
   * one, loses its list and its owner, and so does what lies below it; a
   * put-back that stops is finished. Mutation: take it for the request its name
   * tells, or leave it to the project's list, and this test fails.
   */
  @Test
  public void aNodeBesideTheRequestsIsPutBack() throws Exception {
    createRequest();
    String projectFolder = driveRoot + "/processes-requests/" + projectId;
    grant(idOf(projectFolder), Map.of("mary", PermissionType.ALL, "*:/spaces/hr", new String[] { PermissionType.READ }));
    listen();
    for (String name : List.of("beside", String.valueOf(IDS.incrementAndGet()))) {
      String path = projectFolder + "/" + name;
      Session session = UserSessions.of(repository, WORKSPACE, new Identity("mary"));
      try {
        Node node = ((Node) session.getItem(projectFolder)).addNode(name, "nt:folder");
        node.addMixin("exo:owneable");
        node.addNode("below", "nt:folder").addMixin("exo:owneable");
        session.save();
      } finally {
        session.logout();
      }
      grantAs(new Identity("mary"), idOf(path));
      grantAs(new Identity("mary"), idOf(path + "/below"));
      assertTrue(works().stream()
                        .allMatch(work -> work.getKind() == ProjectSyncKind.PROJECT && work.getNodeId() != null
                            && work.getProjectId() == projectId));
      doThrow(new RepositoryException("down")).doCallRealMethod()
                                              .when(storage)
                                              .putBranchBackOnInheritance(anyString(), anyString());

      submitted.subList(1, submitted.size()).clear();
      runSubmitted();
      assertTrue(holdsAt(SALES_MEMBER, path, PermissionType.READ));
      sweep();
      for (String node : List.of(path, path + "/below")) {
        assertFalse(node, holdsAt(SALES_MEMBER, node, PermissionType.READ));
        assertFalse(node, hasOwner(node));
        assertTrue(node, holdsAt(MEMBER, node, PermissionType.READ));
      }
      assertEquals(List.of(), works());
    }
  }

  /**
   * A list written on the folder of a project is its members' again, and that of
   * the requests with no project the fixed one. Mutation: leave the folder of no
   * project and this test fails.
   */
  @Test
  public void aListWrittenOnAProjectsFolderIsRewritten() throws Exception {
    createRequest();
    String projectFolder = idOf(driveRoot + "/processes-requests/" + projectId);
    String home = publicFolderOf("requester");
    taskId = IDS.incrementAndGet();
    task(taskId, 0);
    draftId = IDS.incrementAndGet();
    addDraftFolder(driveRoot);
    String file = draftFile("personal.docx");
    service.recordRequest(new RequestEntity(taskId, 1L, REQUESTER_ID, false, false), 0, draftId);
    service.createRequestFolder(taskId, 0, draftId, REQUESTER_ID, List.of(attachment(file, false)));
    runSubmitted();
    String none = idOf(home + "/processes-requests/none");
    listen();
    Identity administrator = new Identity("root", List.of(new MembershipEntry("/platform/administrators", "*")));

    for (String folder : List.of(projectFolder, none)) {
      grantAs(administrator, folder);
      assertTrue(holds(SALES_MEMBER, folder, PermissionType.READ));
      assertEquals(ProjectSyncKind.PROJECT, works().get(0).getKind());
      assertNull(works().get(0).getNodeId());

      runSubmitted();
      assertFalse(holds(SALES_MEMBER, folder, PermissionType.READ));
      assertTrue(holds(administrator, folder, PermissionType.REMOVE));
      assertEquals(folder.equals(projectFolder), holds(MEMBER, folder, PermissionType.READ));
      assertEquals(List.of(), works());
    }
    assertTrue("the request is still its requester's", holds(REQUESTER, file, PermissionType.REMOVE));
  }

  /**
   * The platform's writes, and those made elsewhere, record nothing: the
   * creation of a request, a folder named as a project's, a file of the drive.
   * Mutation: listen to the system's sessions, or trust the folder's name, and
   * this test fails.
   */
  @Test
  public void onlyAUsersWriteInAProjectsFolderIsFollowed() throws Exception {
    listen();
    String file = createRequest();
    assertEquals(List.of(), works());
    grant(file, Map.of("*:/spaces/sales", new String[] { PermissionType.READ }));
    assertEquals(List.of(), works());

    addNodes(driveRoot + "/workdraft", "processes-requests", String.valueOf(projectId), String.valueOf(taskId));
    String named = idOf(driveRoot + "/workdraft/processes-requests/" + projectId + "/" + taskId);
    String elsewhere = file(driveRoot, "elsewhere.docx");
    for (String id : List.of(named, elsewhere)) {
      grant(id, Map.of("mary", PermissionType.ALL));
      grantAs(new Identity("mary"), id);
      assertEquals(pathOf(id), List.of(), works());
    }
  }

  /**
   * A folder being created is its request's, by its place and its owner: its
   * work makes it whole, in the project its task has just left too. Mutation:
   * know the recorded folders only, or take a folder of another owner, and this
   * test fails.
   */
  @Test
  public void aFolderBeingCreatedIsToldFromAMembers() throws Exception {
    createRequest();
    String projectFolder = driveRoot + "/processes-requests/" + projectId;
    String recorded = projectFolder + "/" + taskId;
    assertWork(ProjectSyncKind.REPAIR, recorded);
    moveNode(recorded, driveRoot + "/recorded");
    addNodes(projectFolder, String.valueOf(taskId));
    assertWork(ProjectSyncKind.PROJECT, recorded);

    taskId = IDS.incrementAndGet();
    task(taskId, projectId);
    record(draftId);
    String path = projectFolder + "/" + taskId;
    storage.getOrCreateRequestFolder(idOf(projectFolder), taskId, "requester", null);
    clearWorks();

    assertWork(ProjectSyncKind.REPAIR, path);
    storage.finishRequestFolder(idOf(path), "requester");
    assertWork(ProjectSyncKind.REPAIR, path);
    task(taskId, projectId + SALES);
    assertWork(ProjectSyncKind.PROJECT, path);
    service.taskMoved(taskId, projectId);
    assertWork(ProjectSyncKind.REPAIR, path);
    clearWorks();

    task(taskId, projectId);
    remove(path);
    addNodes(projectFolder, String.valueOf(taskId));
    own(path, "mary");
    assertWork(ProjectSyncKind.PROJECT, path);
    assertNull("a node that is gone", service.createWriteWork(projectFolder + "/gone"));
  }

  /**
   * The folder of a request whose task is deleted is put back too, and not made
   * again. Mutation: end the work of a request with no task and this test fails.
   */
  @Test
  public void aListWrittenOnceTheTaskIsDeletedIsRemoved() throws Exception {
    String file = createRequest();
    String folder = idOf(driveRoot + "/processes-requests/" + projectId + "/" + taskId);
    when(taskService.getTask(taskId)).thenThrow(new EntityNotFoundException(taskId, TaskDto.class));
    listen();
    grantAs(REQUESTER, file);
    grantAs(REQUESTER, folder);

    runSubmitted();

    assertFalse(holds(SALES_MEMBER, file, PermissionType.READ));
    assertFalse(holds(SALES_MEMBER, folder, PermissionType.READ));
    assertTrue(holds(MEMBER, file, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  /**
   * A work that can't be recorded or submitted refuses nothing: the user's save
   * is committed. Mutation: let the failure out and this test fails.
   */
  @Test
  public void aWriteIsNeverRefused() throws Exception {
    String file = createRequest();
    listen();
    renameTable("PROCESSES_PROJECT_SYNC", "PROCESSES_PROJECT_SYNC_OFF");
    try {
      grantAs(REQUESTER, file);
    } finally {
      renameTable("PROCESSES_PROJECT_SYNC_OFF", "PROCESSES_PROJECT_SYNC");
    }
    service.setInsertExecutor(insert -> {
      throw new java.util.concurrent.RejectedExecutionException("full");
    });
    grantAs(REQUESTER, file);
    service.setInsertExecutor(null);
    grantAs(REQUESTER, file);

    assertTrue(holds(SALES_MEMBER, file, PermissionType.READ));
    assertEquals(List.of(), works());
  }

  private void assertWork(ProjectSyncKind kind, String path) throws Exception {
    entityManager.clear();
    ProjectSyncEntity work = projectSyncDAO.find(service.createWriteWork(path));
    assertEquals(kind, work.getKind());
    assertEquals(kind == ProjectSyncKind.PROJECT ? idOf(path) : null, work.getNodeId());
    clearWorks();
  }

  private void listen() throws Exception {
    writeListener = new RequestFolderWriteListener(service, repositoryService);
    writeListener.start();
  }

  /** Gives the read of a node to the members of the other space, as Documents or WebDAV does. */
  private void grantAs(Identity user, String id) throws Exception {
    Session session = UserSessions.of(repository, WORKSPACE, user);
    try {
      ExtendedNode node = (ExtendedNode) ((ExtendedSession) session).getNodeByIdentifier(id);
      if (node.canAddMixin("exo:privilegeable")) {
        node.addMixin("exo:privilegeable");
      }
      node.setPermission("*:/spaces/sales", new String[] { PermissionType.READ });
      session.save();
    } finally {
      session.logout();
    }
  }

  private boolean hasOwner(String path) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      return ((Node) session.getItem(path)).hasProperty("exo:owner");
    } finally {
      session.logout();
    }
  }

  /**
   * What lies in a project's folder is a request's, whatever its depth; a
   * folder a member named the same way is not. Mutation: answer on the path
   * alone, or on the first folder of that name only, and this test fails.
   */
  @Test
  public void aRequestsFileIsToldByItsProjectsFolder() throws Exception {
    createRequest();
    String folder = "/processes-requests/" + projectId;
    addNodes(driveRoot + "/workdraft", "processes-requests", String.valueOf(projectId));

    assertTrue(service.isInProjectFolder(WORKSPACE, driveRoot + folder + "/" + taskId + "/form.docx"));
    assertTrue(service.isInProjectFolder(WORKSPACE, driveRoot + folder));
    assertFalse(service.isInProjectFolder("another", driveRoot + folder + "/" + taskId + "/form.docx"));
    assertFalse(service.isInProjectFolder(WORKSPACE, driveRoot + "/processes-requests"));
    assertFalse("a member's folder", service.isInProjectFolder(WORKSPACE, driveRoot + "/workdraft" + folder + "/a.docx"));
    assertTrue("a file no longer there",
               service.isInProjectFolder(WORKSPACE, driveRoot + folder + "/" + taskId + "/processes-requests/1/a.docx"));
    assertTrue("a project's folder no longer there",
               service.isInProjectFolder(WORKSPACE, driveRoot + "/processes-requests/0/1/a.docx"));

    String memberFolder = driveRoot + "/workdraft" + folder;
    addNodes(memberFolder, "processes-requests");
    moveNode(driveRoot + folder, memberFolder + folder);
    assertTrue("a project's folder moved below a member's",
               service.isInProjectFolder(WORKSPACE, memberFolder + folder + "/" + taskId + "/form.docx"));
  }

  /**
   * A member who renames the folder that holds the projects' ones takes no
   * request's file out of the rule. Mutation: look for the name of that folder,
   * or leave it where it is at the next request, and this test fails.
   */
  @Test
  public void theFilesBelowARenamedFolderAreStillTheRequests() throws Exception {
    assertRenamedFolderIsPutBack("/processes-requests");
  }

  /**
   * So does the folder of the project. What a member made in its place is
   * renamed. Mutation: take what lies at its path and this test fails.
   */
  @Test
  public void theFilesBelowARenamedProjectFolderAreStillTheRequests() throws Exception {
    assertRenamedFolderIsPutBack("/processes-requests/" + projectId);
  }

  /**
   * When the work that puts the folder back can't be recorded, the request's own
   * work stays and records it again. Mutation: only log the failure and this
   * test fails.
   */
  @Test
  public void aFolderWhoseWorkIsNotRecordedIsPutBackLater() throws Exception {
    String path = pathOf(createRequest());
    String file = idOf(path);
    moveNode(driveRoot + "/processes-requests", driveRoot + "/renamed");
    taskId = IDS.incrementAndGet();
    task(taskId, projectId);
    addNodes(driveRoot + "/workdraft", String.valueOf(draftId));
    String newFile = draftFile("form.docx");
    record(draftId);
    doThrow(new IllegalStateException("down")).doCallRealMethod()
                                              .when(projectSyncDAO)
                                              .create(argThat((ProjectSyncEntity work) -> work.getKind() == ProjectSyncKind.PROJECT));

    service.createRequestFolder(taskId, projectId, draftId, REQUESTER_ID, List.of(attachment(newFile, false)));
    assertEquals(List.of(ProjectSyncKind.REPAIR), works().stream().map(ProjectSyncEntity::getKind).toList());

    sweep();
    runSubmitted();
    assertEquals(path, pathOf(file));
    assertEquals(driveRoot + "/processes-requests/" + projectId + "/" + taskId + "/form.docx", pathOf(newFile));
    assertEquals(List.of(), works());
  }

  private void assertRenamedFolderIsPutBack(String renamed) throws Exception {
    createRequest();
    String path = driveRoot + "/processes-requests/" + projectId;
    String folder = idOf(path);
    String request = "/" + taskId + "/form.docx";
    String file = idOf(path + request);
    Session session = UserSessions.of(repository, WORKSPACE, MEMBER);
    try {
      session.getWorkspace().move(driveRoot + renamed, driveRoot + "/renamed");
    } finally {
      session.logout();
    }
    assertTrue(service.isInProjectFolder(WORKSPACE, pathOf(file)));
    grant(folder, Map.of("*:/spaces/sales", new String[] { PermissionType.READ }));
    if (!exists(driveRoot + "/processes-requests")) {
      addNodes(driveRoot, "processes-requests");
    }
    addNodes(driveRoot + "/processes-requests", String.valueOf(projectId));

    taskId = IDS.incrementAndGet();
    task(taskId, projectId);
    addNodes(driveRoot + "/workdraft", String.valueOf(draftId));
    String newFile = draftFile("form.docx");
    record(draftId);
    service.createRequestFolder(taskId, projectId, draftId, REQUESTER_ID, List.of(attachment(newFile, false)));
    assertTrue("the submission doesn't wait for it", pathOf(folder).startsWith(driveRoot + "/renamed"));
    assertTrue(pathOf(newFile).startsWith(pathOf(folder) + "/"));
    runSubmitted();

    assertEquals(folder, idOf(path));
    assertEquals(path + request, pathOf(file));
    assertTrue(exists(path + "/" + taskId + "/form.docx"));
    assertTrue(service.isInProjectFolder(WORKSPACE, path + request));
    assertTrue(holds(MEMBER, file, PermissionType.READ));
    assertFalse(holds(SALES_MEMBER, file, PermissionType.READ));
  }

  /**
   * The folder of the requests whose task has no project is one too. Mutation:
   * tell the folders by the ids of the projects and this test fails.
   */
  @Test
  public void theFileOfARequestWithNoProjectIsToldToo() throws Exception {
    task(taskId, 0);
    String home = publicFolderOf("requester");
    String file = draftFile("form.docx");
    service.recordRequest(new RequestEntity(taskId, 1L, REQUESTER_ID, false, false), 0, draftId);
    service.createRequestFolder(taskId, 0, draftId, REQUESTER_ID, List.of(attachment(file, false)));
    runSubmitted();

    String path = home + "/processes-requests/none/" + taskId;
    assertTrue(exists(path));
    assertTrue(service.isInProjectFolder(WORKSPACE, path + "/form.docx"));
  }

  /**
   * The folder of a project in a user's Public folder is put back by the work on
   * its members too, and stays where it is once that user is deleted, whose home
   * isn't asked for. Mutation: look for the drives of the spaces only, or for
   * that of a deleted user, and this test fails.
   */
  @Test
  public void aFolderMovedInAPersonalDriveIsPutBack() throws Exception {
    task(taskId, 0);
    String home = publicFolderOf("requester");
    String file = draftFile("form.docx");
    service.recordRequest(new RequestEntity(taskId, 1L, REQUESTER_ID, false, false), 0, draftId);
    service.createRequestFolder(taskId, 0, draftId, REQUESTER_ID, List.of(attachment(file, false)));
    runSubmitted();
    String path = home + "/processes-requests/none";
    String folder = idOf(path);
    moveNode(home + "/processes-requests", home + "/renamed");

    service.projectMembersChanged(0);
    runSubmitted();
    assertEquals(path, pathOf(folder));

    moveNode(home + "/processes-requests", home + "/again");
    requester.setDeleted(true);
    clearInvocations(manageDriveService);
    service.projectMembersChanged(0);
    runSubmitted();
    assertEquals(home + "/again/none", pathOf(folder));
    verify(manageDriveService, never()).getUserDrive(anyString());
    assertEquals(List.of(), works());
  }

  /**
   * A list of files in a folder named by a year reads once that it is no
   * project's. Mutation: read it for each file and this test fails.
   */
  @Test
  public void anOrdinaryFolderIsReadOncePerList() throws Exception {
    addNodes(driveRoot, "2026");
    long now = System.nanoTime();
    service.setNanoClock(() -> now);
    for (int i = 0; i < 5; i++) {
      assertFalse(service.isInProjectFolder(WORKSPACE, driveRoot + "/2026/" + i + ".docx"));
    }
    verify(projectFolderDAO, times(1)).findByFolderIds(any());

  }

  /** Mutation: keep the answer longer, or not as long, and this test fails. */
  @Test
  public void anotherServersFolderIsToldTwoSecondsLater() throws Exception {
    addNodes(driveRoot, "2026");
    long[] now = { System.nanoTime() };
    service.setNanoClock(() -> now[0]);
    assertFalse(service.isInProjectFolder(WORKSPACE, driveRoot + "/2026/1.docx"));

    projectFolderDAO.record(new ProjectFolderEntity(projectId, "another", idOf(driveRoot + "/2026"), WORKSPACE), null);
    now[0] += 2_000_000_000L;
    assertFalse(service.isInProjectFolder(WORKSPACE, driveRoot + "/2026/1.docx"));
    now[0]++;
    assertTrue(service.isInProjectFolder(WORKSPACE, driveRoot + "/2026/1.docx"));
  }

  /**
   * A folder made the project's while a reader is told it isn't is not kept as
   * read. Mutation: don't look for what was recorded meanwhile and this test
   * fails.
   */
  @Test
  public void aFolderRecordedDuringAReadIsToldNext() throws Exception {
    addNodes(driveRoot, "processes-requests", String.valueOf(projectId));
    String path = driveRoot + "/processes-requests/" + projectId;
    long now = System.nanoTime();
    service.setNanoClock(() -> now);
    doAnswer(call -> {
      Object read = call.callRealMethod();
      createRequest();
      return read;
    }).doCallRealMethod().when(projectFolderDAO).findByFolderIds(any());

    assertFalse(service.isInProjectFolder(WORKSPACE, path));
    assertTrue(service.isInProjectFolder(WORKSPACE, path));
  }

  /**
   * A folder named by a request's id after a 0 is not that request's, which is
   * being created: it reads the project's list again. Mutation: read its name as
   * a number and this test fails.
   */
  @Test
  public void aFolderNamedByAnIdAfterAZeroIsNoRequests() throws Exception {
    createRequest();
    taskId = IDS.incrementAndGet();
    task(taskId, projectId);
    addNodes(driveRoot + "/workdraft", String.valueOf(draftId));
    record(draftId);
    String path = driveRoot + "/processes-requests/" + projectId + "/0" + taskId;
    addNodes(driveRoot + "/processes-requests/" + projectId, "0" + taskId);
    String folder = idOf(path);
    grant(folder, Map.of("*:/spaces/sales", new String[] { PermissionType.READ }));

    service.writeLists(projectId);

    assertFalse(holds(SALES_MEMBER, folder, PermissionType.READ));
    assertEquals(ProjectSyncKind.PROJECT, projectSyncDAO.find(service.createWriteWork(path)).getKind());
  }

  /**
   * A folder that becomes the project's is told at once, even just after it was
   * read as no project's. Mutation: keep that answer and this test fails.
   */
  @Test
  public void aFolderMadeAProjectsIsToldAtOnce() throws Exception {
    addNodes(driveRoot, "processes-requests", String.valueOf(projectId));
    String path = driveRoot + "/processes-requests/" + projectId;
    String folder = idOf(path);
    long now = System.nanoTime();
    service.setNanoClock(() -> now);
    assertFalse(service.isInProjectFolder(WORKSPACE, path));

    createRequest();

    assertEquals("the folder found there is used", folder, idOf(path));
    assertTrue(service.isInProjectFolder(WORKSPACE, path));
  }

  /**
   * A large save takes one place in the queue, and only its nodes that lie in the
   * folder of a project are looked for again, one per request. Mutation: record
   * each path, or let one that fails hold back the next, and this test fails.
   */
  @Test
  public void aLargeCopyElsewhereTakesOnePlaceInTheQueue() throws Exception {
    createRequest();
    moveNode(driveRoot + "/processes-requests", driveRoot + "/renamed");
    String renamed = driveRoot + "/renamed/" + projectId + "/" + taskId;
    addNodes(driveRoot, "2026");
    addNodes(driveRoot + "/renamed/" + projectId, "other");
    Set<String> paths = new LinkedHashSet<>();
    for (int i = 0; i < 1000; i++) {
      paths.add(driveRoot + "/2026/" + i + ".docx");
    }
    paths.add(driveRoot + "/deleted/2025/a.docx");
    paths.add(renamed + "/form.docx");
    paths.add(renamed + "/form.docx/jcr:content");
    paths.add(driveRoot + "/renamed/" + projectId + "/other/a");

    assertEquals(Set.of(renamed, driveRoot + "/renamed/" + projectId + "/other"), service.findWrittenNodes(paths));

    List<Runnable> queue = new ArrayList<>();
    service.setInsertExecutor(queue::add);
    service.nodesWritten(paths);
    assertEquals(1, queue.size());
    assertTrue("a save that can't be read names the request", getLogged(() -> {
      doThrow(new IllegalStateException("down")).doCallRealMethod().when(projectFolderDAO).findByFolderIds(any());
      queue.get(0).run();
    }).contains(renamed));
    service.setInsertExecutor(insert -> {
      throw new java.util.concurrent.RejectedExecutionException("full");
    });
    assertTrue("a save left out names the request", getLogged(() -> service.nodesWritten(paths)).contains(renamed));

    doThrow(new IllegalStateException("down")).doCallRealMethod().when(projectSyncDAO).create(any());
    queue.get(0).run();
    assertEquals("the one that fails holds back no other", 1, works().size());
  }

  private static String getLogged(Runnable action) {
    Logger logger = (Logger) LoggerFactory.getLogger(RequestFolderService.class);
    ListAppender<ILoggingEvent> logged = new ListAppender<>();
    logged.start();
    logger.addAppender(logged);
    try {
      action.run();
    } finally {
      logger.detachAppender(logged);
    }
    return logged.list.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.joining());
  }

  private void addNodes(String parentPath, String... names) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      Node node = (Node) session.getItem(parentPath);
      for (String name : names) {
        node = node.addNode(name, "nt:folder");
      }
      session.save();
    } finally {
      session.logout();
    }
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

  /** Has every space keep its documents inside, the requester being a member of none */
  private void keepInside() throws Exception {
    SpaceSecuritySettings settings = mock(SpaceSecuritySettings.class);
    when(spaceSecurityService.getSettings(anyLong())).thenReturn(settings);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(true);
  }

  /** Reads a file's space with ecms' guard, the drives being under this test's own root */
  private RequestFileReader reader() {
    NodeHierarchyCreator hierarchy = mock(NodeHierarchyCreator.class);
    when(hierarchy.getJcrPath("groupsPath")).thenReturn("/drive" + projectId);
    return new RequestFileReader(repositoryService, trash) {
      @Override
      public Space getSpace(Node file) throws RepositoryException {
        return new DocumentSpaceGuard(spaceService,
                                      spaceSecurityService,
                                      hierarchy,
                                      mock(LinkManager.class),
                                      trash,
                                      repositoryService).getDocumentSpace(file);
      }
    };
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
      statement.executeUpdate("INSERT INTO PROCESSES_WORK (WORK_ID, DESCRIPTION, WORKFLOW_ID, IS_DRAFT) VALUES (" + draftId + ", 'd', 1, TRUE)");
      connection.commit();
    }
    entityManagerFactory = database.createEntityManagerFactory("request-folders-test",
                                                               ProjectSyncEntity.class,
                                                               WorkDraftCopyOriginEntity.class,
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
      boolean replaced = draftLinks.remove(call.<String> getArgument(2)) && draftLinks.add(call.getArgument(3));
      if (replaced) {
        draftLinks.removeAll(call.<List<String>> getArgument(4));
      }
      return replaced;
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
    when(manageDriveService.getDriveByName(".spaces.hr")).thenReturn(drive);
    DriveData sales = new DriveData();
    sales.setName(".spaces.sales");
    sales.setHomePath("/drive" + projectId + "/spaces/sales");
    when(manageDriveService.getGroupDrive("/spaces/sales")).thenReturn(sales);
    when(manageDriveService.getDriveByName(".spaces.sales")).thenReturn(sales);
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

  private static RequestFiles selected(RequestFile... files) {
    return new RequestFiles(List.of(files), Set.of());
  }

  private static RequestFile picked(String id) {
    return new RequestFile(id, "title of " + id, false, false);
  }

  private static RequestFile uploaded(String id) {
    return new RequestFile(id, "title of " + id, false, true);
  }

  private static List<String> ids(List<Attachment> attachments) {
    return attachments.stream().map(Attachment::getId).toList();
  }

  private String shortcut(String name, String targetId) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ExtendedNode shortcut = (ExtendedNode) ((Node) session.getItem(driveRoot)).addNode(name, "exo:symlink");
      shortcut.setProperty("exo:uuid", targetId);
      session.save();
      return shortcut.getIdentifier();
    } finally {
      session.logout();
    }
  }

  private boolean isShortcut(String path) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      return ((Node) session.getItem(path)).isNodeType("exo:symlink");
    } finally {
      session.logout();
    }
  }

  private void close(String id) throws Exception {
    grant(id, Map.of("john", PermissionType.ALL));
  }

  private void grant(String id, Map<String, String[]> permissions) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ExtendedNode node = (ExtendedNode) ((ExtendedSession) session).getNodeByIdentifier(id);
      node.addMixin("exo:privilegeable");
      node.setPermissions(permissions);
      session.save();
    } finally {
      session.logout();
    }
  }

  private String quarantine(String name) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      if (!session.getRootNode().hasNode("Quarantine")) {
        session.getRootNode().addNode("Quarantine", "nt:unstructured");
        session.save();
      }
    } finally {
      session.logout();
    }
    String path = "/Quarantine/" + projectId + name;
    moveNode(driveRoot + "/" + name, path);
    return path;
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
