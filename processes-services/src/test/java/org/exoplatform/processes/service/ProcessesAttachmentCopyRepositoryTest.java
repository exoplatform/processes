/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <gnu.org/licenses>.
 */
package org.exoplatform.processes.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.AccessControlException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.observation.Event;
import javax.jcr.observation.EventListener;
import javax.jcr.observation.ObservationManager;

import io.meeds.social.space.security.exception.ActivityAttachmentRefusedException;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.model.SkippedAttachment;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.cms.documents.security.ArrivalFailureRecorder;
import org.exoplatform.services.cms.documents.security.DocumentArrival;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.core.nodetype.ExtendedNodeTypeManager;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.jcr.impl.core.UserSessions;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.service.ProjectService;

/**
 * Who reads a process's document once copied into a request draft of the same
 * space's drive, and an outside requester's own file once in their request, on a real repository with its access control: every right is
 * read through a session of the user's own. "Keep documents inside" plays no
 * part: a copy made inside the drive never asks for it. The project, the
 * space, its drive's resolution and the attachment links are mocked.
 */
public class ProcessesAttachmentCopyRepositoryTest {

  private static final String         WORKSPACE     = "collaboration";

  private static final String         SPACE_GROUP   = "/spaces/hr";

  private static final String         SPACE_DRIVE   = "/Groups/spaces/hr";

  private static final String         DRIVE_HOME    = SPACE_DRIVE + "/Documents";

  private static final String         NAME          = "form.docx";

  private static final long           PROJECT_ID    = 10L;

  private static final long           WORKFLOW_ID   = 7L;

  private static final long           REQUESTER_ID  = 5L;

  /** Named by the document's own list, no longer a member of the space nor named by the project */
  private static final Identity       LEAVER        = new Identity("leaver");

  /** Makes the request, from outside the space: the document's own list doesn't name them */
  private static final Identity       REQUESTER     = new Identity("requester");

  private static final Identity       MANAGER       =
                                              new Identity("manager", List.of(new MembershipEntry(SPACE_GROUP, "manager")));

  private static final AtomicLong     DRAFT_IDS     = new AtomicLong(50);

  private static final String         HIDDENABLE    = """
      <nodeTypes xmlns:nt="http://www.jcp.org/jcr/nt/1.0" xmlns:mix="http://www.jcp.org/jcr/mix/1.0"
                 xmlns:jcr="http://www.jcp.org/jcr/1.0">
        <nodeType name="exo:hiddenable" isMixin="true" hasOrderableChildNodes="false" primaryItemName=""/>
      </nodeTypes>
      """;

  private static RepositoryService    repositoryService;

  private static ManageableRepository repository;

  private final AttachmentService     attachmentService = mock(AttachmentService.class);

  private final DocumentArrival       documentArrival   = mock(DocumentArrival.class);

  private final DocumentSpaceGuard    guardOfTheDrives  = mock(DocumentSpaceGuard.class);

  private MockedStatic<ProcessesUtils> processesUtils;

  private ProcessesAttachmentServiceImpl processesAttachmentService;

  private long                        draftId;

  @BeforeClass
  public static void setUpRepository() throws Exception {
    repositoryService = JcrAclContainer.start().getComponentInstanceOfType(RepositoryService.class);
    repository = repositoryService.getDefaultRepository();
    repositoryService.setCurrentRepositoryName(repository.getConfiguration().getName());
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ExtendedNodeTypeManager nodeTypes = (ExtendedNodeTypeManager) session.getWorkspace().getNodeTypeManager();
      nodeTypes.registerNodeTypes(new ByteArrayInputStream(HIDDENABLE.getBytes(StandardCharsets.UTF_8)),
                                  ExtendedNodeTypeManager.IGNORE_IF_EXISTS,
                                  "text/xml");
      Node drive = session.getRootNode()
                          .addNode("Groups", "nt:folder")
                          .addNode("spaces", "nt:folder")
                          .addNode("hr", "nt:folder")
                          .addNode("Documents", "nt:folder");
      setPermissions(drive, Map.of("*:" + SPACE_GROUP, PermissionType.ALL));
      drive.addNode("workflow", "nt:folder");
      session.save();
    } finally {
      session.logout();
    }
  }

  @Before
  public void setUp() throws Exception {
    draftId = DRAFT_IDS.incrementAndGet();
    Space space = new Space();
    space.setId("3");
    space.setGroupId(SPACE_GROUP);
    ProjectDto project = new ProjectDto();
    project.setId(PROJECT_ID);
    project.setManager(Set.of("manager:" + SPACE_GROUP));
    project.setParticipator(Set.of("member:" + SPACE_GROUP));
    ProjectService projectService = mock(ProjectService.class);
    when(projectService.getProject(PROJECT_ID)).thenReturn(project);
    DriveData drive = new DriveData();
    drive.setName("hr");
    drive.setHomePath(DRIVE_HOME);
    ManageDriveService manageDriveService = mock(ManageDriveService.class);
    when(manageDriveService.getGroupDrive(SPACE_GROUP)).thenReturn(drive);
    when(manageDriveService.getDriveByName("hr")).thenReturn(drive);
    NodeFinder nodeFinder = mock(NodeFinder.class);
    when(nodeFinder.getItem(any(Session.class),
                            anyString(),
                            anyBoolean())).thenAnswer(call -> call.<Session> getArgument(0).getItem(call.getArgument(1)));
    SessionProviderService sessionProviderService = mock(SessionProviderService.class);
    when(sessionProviderService.getSystemSessionProvider(any())).thenAnswer(call -> SessionProvider.createSystemProvider());
    when(attachmentService.getAttachmentById(anyString())).thenAnswer(call -> attachment(call.getArgument(0)));
    when(guardOfTheDrives.getDriveRootOf(anyString())).thenReturn(SPACE_DRIVE);
    when(guardOfTheDrives.getDocumentSpace(any())).thenReturn(space);

    ProcessesAttachmentServiceImpl service = spy(new ProcessesAttachmentServiceImpl(attachmentService,
                                                                                    repositoryService,
                                                                                    sessionProviderService,
                                                                                    manageDriveService,
                                                                                    mock(NodeHierarchyCreator.class),
                                                                                    nodeFinder,
                                                                                    projectService,
                                                                                    mock(IdentityManager.class),
                                                                                    mock(UserACL.class),
                                                                                    mock(SpaceService.class)));
    doReturn(guardOfTheDrives).when(service).getDocumentSpaceGuard();
    doReturn(documentArrival).when(service).getDocumentArrival();
    doReturn(mock(ArrivalFailureRecorder.class)).when(service).getArrivalFailureRecorder();
    processesAttachmentService = service;
    processesUtils = mockStatic(ProcessesUtils.class);
    processesUtils.when(() -> ProcessesUtils.getProjectParentSpace(PROJECT_ID)).thenReturn(space);
    processesUtils.when(() -> ProcessesUtils.getProjectParentSpace(any(), any(), eq(PROJECT_ID))).thenReturn(space);
    ConversationState.setCurrent(new ConversationState(REQUESTER));
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    processesUtils.close();
  }

  /**
   * The document's own list names a manager who has left the space, and not
   * the requester. The copy in a new draft gives the first no right and the
   * second every one, as its folder does, while the process's own document
   * keeps its list. Mutation: leave the copy its source's list, or remove its
   * list without its folder's entries saved on it first, and this test fails.
   */
  @Test
  public void aCopyInTheDriveIsReadByWhomItsFolderNames() throws Exception {
    String sourceId = documentOfTheProcess(false);

    String copyPath = copyToTheDraft(sourceId);

    assertFalse(holds(LEAVER, copyPath, PermissionType.READ));
    assertFalse(holds(LEAVER, copyPath, PermissionType.SET_PROPERTY));
    assertTrue(holds(REQUESTER, copyPath, PermissionType.READ));
    assertTrue(holds(MANAGER, copyPath, PermissionType.REMOVE));
    String sourcePath = pathOf(sourceId);
    assertTrue(holds(LEAVER, sourcePath, PermissionType.SET_PROPERTY));
    assertFalse(holds(REQUESTER, sourcePath, PermissionType.READ));
    verify(documentArrival, never()).arrive(any(), any(), any(), any());
  }

  /**
   * The document's content holds a list of its own too: its copy follows the
   * draft's folder as the document's does. Mutation: remove the copy's own
   * list alone and this test fails.
   */
  @Test
  public void theContentOfACopyInTheDriveIsReadByWhomItsFolderNames() throws Exception {
    String contentPath = copyToTheDraft(documentOfTheProcess(true)) + "/jcr:content";

    assertFalse(holds(LEAVER, contentPath, PermissionType.READ));
    assertTrue(holds(REQUESTER, contentPath, PermissionType.READ));
  }

  /**
   * An uploaded file of a requester outside a protected space is moved into
   * their request: they read it and nothing more, the team reads it, a user
   * their own drive let in no longer does, the request's folder doesn't name
   * them, and it is linked as the creator's. Mutation: keep the file's own
   * list, give the requester every right, name them on the folder or use the
   * plain link, and this test fails.
   */
  @Test
  public void anOutsideRequesterReadsTheirOwnFileAlone() throws Exception {
    Attachment own = attachment(fileOfTheRequester(true));

    assertEquals(List.of(), moveToTheRequest(own));

    String path = pathOf(own.getId());
    assertEquals(DRIVE_HOME + "/task/" + draftId + "/" + NAME, path);
    assertTrue(holds(REQUESTER, path + "/jcr:content", PermissionType.READ));
    assertFalse(holds(REQUESTER, path, PermissionType.SET_PROPERTY));
    assertFalse(holds(REQUESTER, path, PermissionType.REMOVE));
    assertTrue(holds(MANAGER, path, PermissionType.READ));
    assertFalse(holds(LEAVER, path, PermissionType.READ));
    assertFalse(holds(REQUESTER, DRIVE_HOME + "/task/" + draftId, PermissionType.READ));
    verify(attachmentService).linkCreatorAttachmentToEntity(REQUESTER_ID, draftId, "task", own.getId());
    verify(attachmentService, never()).linkAttachmentToEntity(anyLong(), anyLong(), any(), any());
  }

  /**
   * A file the requester picked from a drive, whose access is its folder's
   * there, is copied: the copy follows the same rule, and their original stays as it was. Mutation: read the copy
   * for the requester before their read is given, or link the original, and
   * this test fails.
   */
  @Test
  public void anOutsideRequesterReadsTheCopyOfAFileTheyPicked() throws Exception {
    String originalId = fileOfTheRequester(false);
    String originalPath = pathOf(originalId);
    when(guardOfTheDrives.getDriveRootOf(anyString())).thenReturn(null);
    Attachment pick = attachment(originalId);
    pick.setEXoDrive(true);

    // The copy is read for the requester, as the attachment service does
    when(attachmentService.getAttachmentById(anyString())).thenAnswer(call -> {
      assertTrue(holds(REQUESTER, pathOf(call.getArgument(0)), PermissionType.READ));
      return attachment(call.getArgument(0));
    });

    assertEquals(List.of(), moveToTheRequest(pick));

    String path = DRIVE_HOME + "/task/" + draftId + "/" + NAME;
    assertTrue(holds(REQUESTER, path, PermissionType.READ));
    assertFalse(holds(REQUESTER, path, PermissionType.SET_PROPERTY));
    assertFalse(holds(LEAVER, path, PermissionType.READ));
    assertTrue(holds(LEAVER, originalPath, PermissionType.READ));
    ArgumentCaptor<String> linkedId = ArgumentCaptor.forClass(String.class);
    verify(attachmentService).linkCreatorAttachmentToEntity(eq(REQUESTER_ID), eq(draftId), eq("task"), linkedId.capture());
    assertEquals(path, pathOf(linkedId.getValue()));
  }

  /**
   * The draft's links are removed while the requester may still detach their
   * files, which takes the right to remove them. Mutation: remove the links
   * once the files are moved, and this test fails.
   */
  @Test
  public void theDraftsLinksAreRemovedWhileTheRequesterMayDetachThem() throws Exception {
    Attachment own = attachment(fileOfTheRequester(true));
    AtomicBoolean detachable = new AtomicBoolean();
    doAnswer(call -> {
      detachable.set(holds(REQUESTER, pathOf(own.getId()), PermissionType.REMOVE));
      return null;
    }).when(attachmentService).deleteAllEntityAttachments(REQUESTER_ID, draftId, "workdraft");

    assertEquals(List.of(), moveToTheRequest(own));

    assertTrue(detachable.get());
  }

  /**
   * An error on the way leaves nobody from outside the space reading the file
   * in it: a file whose list can't be dropped isn't moved, a moved one keeps
   * its folder's access alone, and a copy is deleted. The next file of the
   * request is still linked. Mutation: drop the list after the move, keep the
   * copy, or keep the failed step's unsaved changes, and this test fails.
   */
  @Test
  public void anErrorOnTheWayOpensTheFileToNobodyOutsideTheSpace() throws Exception {
    Attachment own = attachment(fileOfTheRequester(true));
    String originalPath = pathOf(own.getId());
    doThrow(new RepositoryException("list")).when(processesAttachmentService).removeOwnAccess(any(), any(), any());
    assertEquals(List.of(new SkippedAttachment(own.getId(), 3L, own.getId(), true)), moveToTheRequest(own));
    assertEquals(originalPath, pathOf(own.getId()));

    doCallRealMethod().when(processesAttachmentService).removeOwnAccess(any(), any(), any());
    doAnswer(call -> {
      ExtendedNode file = call.getArgument(1);
      file.addMixin("exo:privilegeable");
      file.setPermission("leaver", new String[] { PermissionType.READ });
      throw new RepositoryException("read");
    }).doCallRealMethod().when(processesAttachmentService).giveRead(any(), any(), any());
    draftId = DRAFT_IDS.incrementAndGet();
    Attachment next = attachment(fileOfTheRequester(true, "next.docx"));
    assertEquals(List.of(new SkippedAttachment(own.getId(), 3L, own.getId(), true)), moveToTheRequest(own, next));
    String path = pathOf(own.getId());
    assertTrue(path.startsWith(DRIVE_HOME + "/task/" + draftId + "/"));
    assertFalse(holds(LEAVER, path, PermissionType.READ));
    assertFalse(holds(REQUESTER, path, PermissionType.READ));
    assertTrue(holds(MANAGER, path, PermissionType.READ));
    verify(attachmentService).linkCreatorAttachmentToEntity(REQUESTER_ID, draftId, "task", next.getId());

    doThrow(new RepositoryException("read")).when(processesAttachmentService).giveRead(any(), any(), any());
    draftId = DRAFT_IDS.incrementAndGet();
    Attachment pick = attachment(fileOfTheRequester(true));
    pick.setEXoDrive(true);
    assertEquals(List.of(new SkippedAttachment(pick.getId(), 3L, pick.getId(), true)), moveToTheRequest(pick));
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      assertFalse(((Node) session.getItem(DRIVE_HOME + "/task/" + draftId)).hasNodes());
    } finally {
      session.logout();
    }
    assertTrue(holds(REQUESTER, pathOf(pick.getId()), PermissionType.REMOVE));
  }

  /**
   * A file whose move is refused, the request holding one of the same name,
   * stays in its folder with the access list it had, its content's too, and is
   * answered as failed. Mutation: leave it without the one or the other, and
   * this test fails.
   */
  @Test
  public void aFileThatCantMoveKeepsItsOwnAccess() throws Exception {
    Attachment first = attachment(fileOfTheRequester(true));
    draftId = DRAFT_IDS.incrementAndGet();
    Attachment second = attachment(fileOfTheRequester(true));
    String path = pathOf(second.getId());
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      setPermissions((Node) session.getItem(path + "/jcr:content"), Map.of("requester", PermissionType.ALL));
      session.save();
    } finally {
      session.logout();
    }

    assertEquals(List.of(new SkippedAttachment(second.getId(), 3L, second.getId(), true)), moveToTheRequest(first, second));

    assertEquals(path, pathOf(second.getId()));
    assertTrue(holds(LEAVER, path, PermissionType.READ));
    assertFalse(holds(LEAVER, path + "/jcr:content", PermissionType.READ));
    assertTrue(holds(REQUESTER, path, PermissionType.REMOVE));
  }

  /**
   * A file whose lists are only partly dropped when an error comes isn't moved
   * and gets them back. Mutation: drop the lists outside of what is undone, and
   * this test fails.
   */
  @Test
  public void aFileWhoseListsArePartlyDroppedGetsThemBack() throws Exception {
    Attachment own = attachment(fileOfTheRequester(true));
    String path = pathOf(own.getId());
    doAnswer(call -> {
      if (call.<Node> getArgument(1).getPath().endsWith("/jcr:content")) {
        throw new RepositoryException("content");
      }
      return call.callRealMethod();
    }).when(processesAttachmentService).removeOwnAccess(any(), any(), any());

    assertEquals(List.of(new SkippedAttachment(own.getId(), 3L, own.getId(), true)), moveToTheRequest(own));

    assertEquals(path, pathOf(own.getId()));
    assertTrue(holds(LEAVER, path, PermissionType.READ));
  }

  /**
   * An error of a listener comes once the file is moved: the file doesn't get
   * its list back in the space. Mutation: give it back wherever the file is,
   * and this test fails.
   */
  @Test
  public void anErrorOnceTheFileIsMovedDoesntGiveItsListBack() throws Exception {
    Attachment own = attachment(fileOfTheRequester(true));
    Session session = repository.getSystemSession(WORKSPACE);
    EventListener failing = events -> {
      throw new IllegalStateException("listener");
    };
    ObservationManager observation = session.getWorkspace().getObservationManager();
    observation.addEventListener(failing, Event.NODE_ADDED, DRIVE_HOME + "/task/" + draftId, true, null, null, false);
    try {
      assertEquals(List.of(new SkippedAttachment(own.getId(), 3L, own.getId(), true)), moveToTheRequest(own));
    } finally {
      observation.removeEventListener(failing);
      session.logout();
    }

    String path = pathOf(own.getId());
    assertTrue(path.startsWith(DRIVE_HOME + "/task/" + draftId + "/"));
    assertFalse(holds(LEAVER, path, PermissionType.READ));
  }

  /**
   * A file the space's setting refuses, one whose link fails and one that no
   * longer exists are answered, the last two as failed, so that the requester
   * is told; the request's folder is made even with no file, without naming
   * them. Mutation: swallow the failure, answer it as a refusal, or name the
   * requester on the folder, and this test fails.
   */
  @Test
  public void anOutsideRequestersFileNotLinkedIsAnswered() throws Exception {
    Attachment own = attachment(fileOfTheRequester(true));
    ActivityAttachmentRefusedException refusal =
                                               new ActivityAttachmentRefusedException(ActivityAttachmentRefusedException.KEPT_INSIDE_ATTACH,
                                                                                      3L,
                                                                                      own.getId(),
                                                                                      ActivityAttachmentRefusedException.ATTACH_ACTION);
    when(attachmentService.linkCreatorAttachmentToEntity(anyLong(), anyLong(), any(), any())).thenThrow(refusal);

    assertEquals(List.of(new SkippedAttachment(own.getId(), 3L, own.getId()),
                         new SkippedAttachment("gone", 3L, "gone", true)),
                 moveToTheRequest(own, attachment("gone")));
    verify(attachmentService, never()).linkCreatorAttachmentToEntity(anyLong(), anyLong(), any(), eq("gone"));

    draftId = DRAFT_IDS.incrementAndGet();
    Attachment other = attachment(fileOfTheRequester(true));
    doThrow(new IllegalStateException("link")).when(attachmentService)
                                              .linkCreatorAttachmentToEntity(anyLong(), anyLong(), any(), any());
    assertEquals(List.of(new SkippedAttachment(other.getId(), 3L, other.getId(), true)), moveToTheRequest(other));

    draftId = DRAFT_IDS.incrementAndGet();
    assertEquals(List.of(), moveToTheRequest());
    assertFalse(holds(REQUESTER, DRIVE_HOME + "/task/" + draftId, PermissionType.READ));
    assertTrue(holds(MANAGER, DRIVE_HOME + "/task/" + draftId, PermissionType.READ));
  }

  private String fileOfTheRequester(boolean withItsOwnList) throws Exception {
    return fileOfTheRequester(withItsOwnList, NAME);
  }

  /**
   * Adds a file to the requester's own drive, which they shared with a user
   * from outside the space; they own it, as whoever uploads a file does
   *
   * @param withItsOwnList whether the file holds the access list, or its folder
   */
  private String fileOfTheRequester(boolean withItsOwnList, String name) throws Exception {
    Session systemSession = repository.getSystemSession(WORKSPACE);
    String folderPath;
    try {
      Node folder = systemSession.getRootNode().addNode("drive" + draftId + name, "nt:folder");
      setPermissions(folder,
                     withItsOwnList ? Map.of("requester", PermissionType.ALL)
                                    : Map.of("requester", PermissionType.ALL, "leaver", new String[] { PermissionType.READ }));
      systemSession.save();
      folderPath = folder.getPath();
    } finally {
      systemSession.logout();
    }
    Session session = UserSessions.of(repository, WORKSPACE, REQUESTER);
    try {
      Node file = addFile((Node) session.getItem(folderPath), name);
      file.addMixin("exo:owneable");
      if (withItsOwnList) {
        setPermissions(file, Map.of("requester", PermissionType.ALL, "leaver", new String[] { PermissionType.READ }));
      }
      assertEquals("requester", ((ExtendedNode) file).getACL().getOwner());
      session.save();
      return ((ExtendedNode) file).getIdentifier();
    } finally {
      session.logout();
    }
  }

  private List<SkippedAttachment> moveToTheRequest(Attachment... attachments) {
    return processesAttachmentService.moveOutsideRequesterAttachments(new ArrayList<>(List.of(attachments)),
                                                                      REQUESTER_ID,
                                                                      draftId,
                                                                      draftId,
                                                                      PROJECT_ID);
  }

  private static Node addFile(Node folder, String name) throws Exception {
    Node file = folder.addNode(name, "nt:file");
    Node content = file.addNode("jcr:content", "nt:resource");
    content.setProperty("jcr:data", new ByteArrayInputStream("text".getBytes(StandardCharsets.UTF_8)));
    content.setProperty("jcr:mimeType", "text/plain");
    content.setProperty("jcr:lastModified", Calendar.getInstance());
    file.addMixin("mix:referenceable");
    return file;
  }

  /**
   * Adds a document to the process's folder, its own list naming the manager
   * who left.
   *
   * @return its identifier
   */
  private String documentOfTheProcess(boolean contentWithItsOwnList) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      Node folder = ((Node) session.getItem(DRIVE_HOME + "/workflow")).addNode(String.valueOf(draftId), "nt:folder");
      Node document = addFile(folder, NAME);
      Map<String, String[]> permissions = Map.of("leaver", PermissionType.ALL, "*:/platform/administrators", PermissionType.ALL);
      setPermissions(document, permissions);
      if (contentWithItsOwnList) {
        setPermissions(document.getNode("jcr:content"), permissions);
      }
      session.save();
      return ((ExtendedNode) document).getIdentifier();
    } finally {
      session.logout();
    }
  }

  /**
   * @return the path of the copy, which has become the draft's attachment
   */
  private String copyToTheDraft(String sourceId) throws Exception {
    List<Attachment> attachments = new ArrayList<>(List.of(attachment(sourceId)));
    processesAttachmentService.copyAttachmentsToEntity(attachments,
                                                       REQUESTER_ID,
                                                       WORKFLOW_ID,
                                                       "workflow",
                                                       draftId,
                                                       "workdraft",
                                                       PROJECT_ID);
    String copyPath = pathOf(attachments.get(0).getId());
    assertEquals(DRIVE_HOME + "/workdraft/" + draftId + "/" + NAME, copyPath);
    return copyPath;
  }

  private String pathOf(String id) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      return ((ExtendedSession) session).getNodeByIdentifier(id).getPath();
    } finally {
      session.logout();
    }
  }

  private static boolean holds(Identity user, String path, String permission) throws Exception {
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

  private static Attachment attachment(String id) {
    Attachment attachment = new Attachment();
    attachment.setId(id);
    return attachment;
  }

  private static void setPermissions(Node node, Map<String, String[]> permissions) throws Exception {
    node.addMixin("exo:privilegeable");
    ((ExtendedNode) node).setPermissions(permissions);
  }
}
