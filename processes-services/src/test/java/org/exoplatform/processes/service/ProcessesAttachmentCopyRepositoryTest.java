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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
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
import java.util.concurrent.atomic.AtomicLong;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.storage.DraftCopyOriginStorage;
import org.exoplatform.processes.storage.RequestFileReader;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.LinkManager;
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
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.service.ProjectService;

/**
 * Who reads a process's document once copied into a request draft, on a real
 * repository with its access control: every right is read through a session of
 * the user's own. The project, the space, its drive's resolution and the
 * attachment links are mocked.
 */
public class ProcessesAttachmentCopyRepositoryTest {

  private static final String         WORKSPACE     = "collaboration";

  private static final String         SPACE_GROUP   = "/spaces/hr";

  private static final String         SPACE_DRIVE   = "/Groups/spaces/hr";

  private static final String         DRIVE_HOME    = SPACE_DRIVE + "/Documents";

  private static final String         EDITOR_DRIVE  = "/Users";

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

  private final RequestFileReader     requestFileReader = mock(RequestFileReader.class);

  private final DraftCopyOriginStorage origins          = mock(DraftCopyOriginStorage.class);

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
      session.getRootNode().addNode("Users", "nt:folder");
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

    processesAttachmentService = spy(new ProcessesAttachmentServiceImpl(attachmentService,
                                                                                    repositoryService,
                                                                                    sessionProviderService,
                                                                                    manageDriveService,
                                                                                    mock(NodeHierarchyCreator.class),
                                                                                    nodeFinder,
                                                                                    projectService,
                                                                                    mock(IdentityManager.class),
                                                                                    mock(UserACL.class),
                                                                                    mock(SpaceService.class),
                                                                                    mock(DocumentService.class),
                                                                                    mock(LinkManager.class),
                                                                                    mock(Authenticator.class),
                                                                                    requestFileReader,
                                                                                    mock(KeptInsideRule.class),
                                                                                    origins));
    processesUtils = mockStatic(ProcessesUtils.class);
    processesUtils.when(() -> ProcessesUtils.getProjectParentSpace(PROJECT_ID)).thenReturn(space);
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
   * A document an editor linked to the process from their own drive, which the
   * requester can't read there, is read in the draft by whom its folder names.
   * Mutation: give the folder's access only to a copy made inside the space's
   * drive, and this test fails.
   */
  @Test
  public void aCopyFromAnotherDriveIsReadByWhomItsFolderNames() throws Exception {
    String sourceId = documentIn(EDITOR_DRIVE, false);

    String copyPath = copyToTheDraft(sourceId);

    assertFalse(holds(LEAVER, copyPath, PermissionType.READ));
    assertTrue(holds(REQUESTER, copyPath, PermissionType.READ));
    assertTrue(holds(LEAVER, pathOf(sourceId), PermissionType.READ));
    assertFalse(holds(REQUESTER, pathOf(sourceId), PermissionType.READ));
  }

  /**
   * The owner of a document, who holds every right on it, isn't the owner of
   * its copy. The workspace cache still answers the former owner until EXO-97882
   * is delivered, so the mixin is read. Mutation: keep the copy's owner and this
   * test fails.
   */
  @Test
  public void aCopyDoesNotKeepItsSourcesOwner() throws Exception {
    String sourceId = documentOfTheProcess(false);
    takeOwnership(pathOf(sourceId));

    String copyPath = copyToTheDraft(sourceId);

    Session session = repository.getSystemSession(WORKSPACE);
    try {
      assertFalse(((Node) session.getItem(copyPath)).isNodeType("exo:owneable"));
    } finally {
      session.logout();
    }
    assertTrue(holds(REQUESTER, copyPath, PermissionType.READ));
    assertTrue(holds(LEAVER, pathOf(sourceId), PermissionType.REMOVE));
  }

  /**
   * A copy that can't take its folder's access is deleted, and the attachment
   * stays its source document. Mutation: keep the copy, or make it the
   * attachment, and this test fails.
   */
  @Test
  public void aCopyThatCantTakeItsFoldersAccessIsDeleted() throws Exception {
    String sourceId = documentOfTheProcess(false);
    SessionProvider failing = mock(SessionProvider.class);
    when(failing.getSession(any(), any())).thenThrow(new RepositoryException("access"));
    doReturn(failing).doCallRealMethod().when(processesAttachmentService).createSystemProvider();

    assertNull(copyToTheDraft(sourceId));

    Session session = repository.getSystemSession(WORKSPACE);
    try {
      assertFalse(((Node) session.getItem(DRIVE_HOME + "/workdraft/" + draftId)).hasNodes());
    } finally {
      session.logout();
    }
    assertEquals(DRIVE_HOME + "/workflow/" + draftId + "/" + NAME, pathOf(sourceId));
  }

  /**
   * The space of the process's document is recorded for its copy, once made and
   * before the draft links it; a copy made for anything else has no record.
   * Mutation: record the copy's own space, or link it first, and this test
   * fails.
   */
  @Test
  public void theOriginOfADraftsCopyIsRecorded() throws Exception {
    Space origin = new Space();
    String sourceId = documentIn(EDITOR_DRIVE, false);
    when(requestFileReader.getSpace(argThat(node -> isAt(node, EDITOR_DRIVE)))).thenReturn(origin);

    String copyPath = copyToTheDraft(sourceId);

    String copyId = idOf(copyPath);
    InOrder order = inOrder(origins, attachmentService);
    order.verify(origins).save(draftId, copyId, origin);
    order.verify(attachmentService).linkAttachmentToEntity(anyLong(), eq(draftId), eq("workdraft"), eq(copyId));
  }

  /**
   * A copy whose origin can't be read isn't made, and one whose origin can't be
   * recorded is deleted: the attachment stays its source document, decided as
   * such when the request is sent. Mutation: keep the copy and this test fails.
   */
  @Test
  public void aCopyWhoseOriginIsUnknownIsNotKept() throws Exception {
    String sourceId = documentOfTheProcess(false);
    when(requestFileReader.getSpace(any())).thenThrow(new RepositoryException("down")).thenReturn(null);
    assertNull(copyToTheDraft(sourceId));
    verify(origins, never()).save(anyLong(), any(), any());
    doThrow(new IllegalStateException("down")).when(origins).save(anyLong(), any(), any());

    assertNull(copyToTheDraft(sourceId));

    verify(origins).save(eq(draftId), any(), any());
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      assertFalse(((Node) session.getItem(DRIVE_HOME + "/workdraft/" + draftId)).hasNodes());
    } finally {
      session.logout();
    }
  }

  private static boolean isAt(Node node, String parentPath) {
    try {
      return node != null && node.getPath().startsWith(parentPath + "/");
    } catch (RepositoryException e) {
      throw new IllegalStateException(e);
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

  /**
   * Adds a document to the process's folder, its own list naming the manager
   * who left.
   *
   * @return its identifier
   */
  private String documentOfTheProcess(boolean contentWithItsOwnList) throws Exception {
    return documentIn(DRIVE_HOME + "/workflow", contentWithItsOwnList);
  }

  private String documentIn(String parentPath, boolean contentWithItsOwnList) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      Node folder = ((Node) session.getItem(parentPath)).addNode(String.valueOf(draftId), "nt:folder");
      Node document = folder.addNode(NAME, "nt:file");
      Node content = document.addNode("jcr:content", "nt:resource");
      content.setProperty("jcr:data", new ByteArrayInputStream("text".getBytes(StandardCharsets.UTF_8)));
      content.setProperty("jcr:mimeType", "text/plain");
      content.setProperty("jcr:lastModified", Calendar.getInstance());
      document.addMixin("mix:referenceable");
      Map<String, String[]> permissions = Map.of("leaver", PermissionType.ALL, "*:/platform/administrators", PermissionType.ALL);
      setPermissions(document, permissions);
      if (contentWithItsOwnList) {
        setPermissions(content, permissions);
      }
      session.save();
      return ((ExtendedNode) document).getIdentifier();
    } finally {
      session.logout();
    }
  }

  /**
   * Whoever made the draft's folder, or the one that holds it, before the
   * processes doesn't own them any more. Mutation: leave either owner and this
   * test fails.
   */
  @Test
  public void aMemberDoesNotOwnTheFoldersOfTheDrafts() throws Exception {
    String drafts = DRIVE_HOME + "/workdraft";
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      Node home = (Node) session.getItem(DRIVE_HOME);
      Node folder = home.hasNode("workdraft") ? home.getNode("workdraft") : home.addNode("workdraft", "nt:folder");
      setPermissions(folder, Map.of("leaver", PermissionType.ALL));
      setPermissions(folder.addNode(String.valueOf(draftId), "nt:folder"), Map.of("leaver", PermissionType.ALL));
      session.save();
    } finally {
      session.logout();
    }
    takeOwnership(drafts);
    takeOwnership(drafts + "/" + draftId);

    copyToTheDraft(documentOfTheProcess(false));

    session = repository.getSystemSession(WORKSPACE);
    try {
      assertFalse(((Node) session.getItem(drafts)).isNodeType("exo:owneable"));
      assertFalse(((Node) session.getItem(drafts + "/" + draftId)).isNodeType("exo:owneable"));
    } finally {
      // The workspace's cache keeps the former owner of this folder, which the other tests would share
      session.getItem(drafts).remove();
      session.save();
      session.logout();
    }
  }

  private void takeOwnership(String path) throws Exception {
    ConversationState callerState = ConversationState.getCurrent();
    ConversationState.setCurrent(new ConversationState(LEAVER));
    Session session = repository.login(WORKSPACE);
    try {
      ((Node) session.getItem(path)).addMixin("exo:owneable");
      session.save();
    } finally {
      session.logout();
      ConversationState.setCurrent(callerState);
    }
  }

  /**
   * @return the path of the copy, which has become the draft's attachment, null
   *         when the attachment stays its source document
   */
  private String copyToTheDraft(String sourceId) throws Exception {
    List<Attachment> attachments = new ArrayList<>(List.of(attachment(sourceId)));
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow")).thenReturn(attachments);
    processesAttachmentService.copyAttachmentsToEntity(REQUESTER_ID,
                                                       WORKFLOW_ID,
                                                       "workflow",
                                                       draftId,
                                                       "workdraft",
                                                       PROJECT_ID);
    String attachmentId = attachments.get(0).getId();
    if (attachmentId.equals(sourceId)) {
      return null;
    }
    String copyPath = pathOf(attachmentId);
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
