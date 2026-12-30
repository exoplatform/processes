package org.exoplatform.processes.service;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.security.AccessControlException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.UnsupportedRepositoryOperationException;
import javax.jcr.Workspace;
import javax.jcr.nodetype.NodeType;

import org.junit.AfterClass;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.model.ProcessPermission;
import org.exoplatform.processes.model.RequestFile;
import org.exoplatform.processes.model.RequestFiles;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.storage.DraftCopyOriginStorage;
import org.exoplatform.processes.storage.LinkedFile;
import org.exoplatform.processes.storage.RequestFileReader;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;

import io.meeds.social.space.security.exception.SpaceSecurityRefusedException;
import io.meeds.social.space.security.model.SpaceSecuritySettings;
import io.meeds.social.space.security.service.SpaceSecurityService;

@RunWith(MockitoJUnitRunner.Silent.class)
public class ProcessesAttachmentServiceImplTest {

  private static final MockedStatic<CommonsUtils>      COMMONS_UTILS      =
                                                                     mockStatic(CommonsUtils.class);

  private static final MockedStatic<Utils>             UTILS              =
                                                             mockStatic(Utils.class);

  private static final MockedStatic<ConversationState> CONVERSATION_STATE =
                                                                          mockStatic(ConversationState.class);

  private static final MockedStatic<ProcessesUtils>    PROCESSES_UTILS    = mockStatic(ProcessesUtils.class);

  @Mock
  private AttachmentService          attachmentService;

  @Mock
  private RepositoryService          repositoryService;

  @Mock
  private SessionProviderService     sessionProviderService;

  @Mock
  private ManageDriveService         manageDriveService;

  @Mock
  private NodeHierarchyCreator       nodeHierarchyCreator;

  @Mock
  private NodeFinder                 nodeFinder;

  @Mock
  private ProjectService             projectService;

  @Mock
  private IdentityManager            identityManager;

  @Mock
  private UserACL                    userACL;

  @Mock
  private SpaceService               spaceService;

  @Mock
  private org.exoplatform.services.cms.documents.DocumentService documentService;

  @Mock
  private org.exoplatform.services.cms.link.LinkManager linkManager;

  @Mock
  private Authenticator              authenticator;

  @Mock
  private RequestFileReader          requestFileReader;

  private final SpaceSecurityService spaceSecurityService = mock(SpaceSecurityService.class);

  private final KeptInsideRule       keptInsideRule       = spy(KeptInsideRuleTest.rule(spaceSecurityService));

  private final DraftCopyOriginStorage origins            = mock(DraftCopyOriginStorage.class);

  private final Map<String, Long>    recordedOrigins      = new HashMap<>();

  private static final long          REQUEST_SPACE_ID     = 3;

  private static final long          OTHER_SPACE_ID       = 4;

  private ProcessesAttachmentService processesAttachmentService;

  private static final long          REQUESTER_ID       = 5L;

  private static final long          DRAFT_ID           = 50L;

  private static final long          WORKFLOW_ID        = 7L;

  private static final long          PROJECT_ID         = 10L;

  private static final long          TASK_ID            = 9L;

  private static final String        SPACE_GROUP        = "/spaces/hr";

  private static final String        DRIVE_HOME         = "/Groups/spaces/hr/Documents";

  private static final String        DRAFT_FOLDER       = DRIVE_HOME + "/workdraft/" + DRAFT_ID;

  private static final String        WORKSPACE          = "collaboration";

  private ExtendedSession            systemSession;

  private ExtendedSession            requesterSession;

  @AfterClass
  public static void afterRunBare() throws Exception { // NOSONAR
    COMMONS_UTILS.close();
    UTILS.close();
    CONVERSATION_STATE.close();
    PROCESSES_UTILS.close();
  }

  @Before
  public void setUp() throws Exception {
    ProcessesAttachmentServiceImpl service = spy(new ProcessesAttachmentServiceImpl(attachmentService,
                                                                                    repositoryService,
                                                                                    sessionProviderService,
                                                                                    manageDriveService,
                                                                                    nodeHierarchyCreator,
                                                                                    nodeFinder,
                                                                                    projectService,
                                                                                    identityManager,
                                                                                    userACL,
                                                                                    spaceService,
                                                                                    documentService,
                                                                                    linkManager,
                                                                                    authenticator,
                                                                                    requestFileReader,
                                                                                    keptInsideRule,
                                                                                    origins));
    // The access a copy takes is pinned on a real repository by ProcessesAttachmentCopyRepositoryTest: here the copy
    // holds no list of its own
    ExtendedNode copy = mock(ExtendedNode.class);
    NodeIterator noChildren = mock(NodeIterator.class);
    when(copy.getNodes()).thenReturn(noChildren);
    Session copySession = mock(Session.class);
    when(copySession.getItem(any())).thenReturn(copy);
    SessionProvider copySessionProvider = mock(SessionProvider.class);
    when(copySessionProvider.getSession(any(), any())).thenReturn(copySession);
    doReturn(copySessionProvider).when(service).createSystemProvider();
    this.processesAttachmentService = service;
    ConversationState conversationState = mock(ConversationState.class);
    CONVERSATION_STATE.when(() -> ConversationState.getCurrent()).thenReturn(conversationState);
    Identity identity = mock(Identity.class);
    org.exoplatform.social.core.identity.model.Identity userIdentity = mock(org.exoplatform.social.core.identity.model.Identity.class);
    when(conversationState.getIdentity()).thenReturn(identity);
    when(identityManager.getIdentity(any())).thenReturn(userIdentity);
    when(identity.getUserId()).thenReturn("test");
    when(userIdentity.getRemoteId()).thenReturn("test");
  }

  @Test
  public void linkAttachmentsToEntity() throws Exception {
    List<Attachment> attachmentList = new ArrayList<>();
    Attachment attachment = new Attachment();
    attachment.setId("1");
    ProjectDto projectDto = new ProjectDto();
    projectDto.setId(1L);
    Set<String> managers = new HashSet<>();
    Set<String> participators = new HashSet<>();
    managers.add("manager:/spaces/processes_space");
    participators.add("members:/spaces/processes_space");
    projectDto.setManager(managers);
    projectDto.setParticipator(participators);
    Space space = new Space();
    space.setGroupId("/spaces/processes_space");
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(1L)).thenReturn(space);
    processesAttachmentService.linkAttachmentsToEntity(attachmentList.toArray(new Attachment[0]), 1L, 1L, "workflow", 1L);
    verify(attachmentService, times(0)).linkAttachmentToEntity(1L, 1L, "workflow", "1");
    attachmentList.add(attachment);
    when(projectService.getProject(1L)).thenReturn(projectDto);
    processesAttachmentService.linkAttachmentsToEntity(attachmentList.toArray(new Attachment[0]), 1L, 1L, "workflow", 1L);
    verify(attachmentService, times(1)).linkAttachmentToEntity(1L, 1L, "workflow", "1");
  }

  /**
   * An attachment that cannot be linked, or whose file cannot be moved, is told
   * by the answer, and the others are still linked. Mutation: swallow either
   * failure, or stop at the first, and this test fails.
   *
   * @throws Exception never, but the stubbed failures
   */
  @Test
  public void anAttachmentThatCannotBeLinkedIsTold() throws Exception {
    Attachment first = new Attachment();
    first.setId("1");
    Attachment second = new Attachment();
    second.setId("2");
    assertTrue(processesAttachmentService.linkAttachmentsToEntity(new Attachment[0], 1L, 1L, "workflow", 1L));
    assertTrue(processesAttachmentService.linkAttachmentsToEntity(null, 1L, 1L, "workflow", 1L));

    doThrow(new IllegalAccessException("refused")).when(attachmentService).linkAttachmentToEntity(1L, 1L, "workflow", "1");
    when(projectService.getProject(1L)).thenThrow(new EntityNotFoundException(1L, ProjectDto.class));
    assertFalse(processesAttachmentService.linkAttachmentsToEntity(new Attachment[] { first, second }, 1L, 1L, "workflow", 1L));
    verify(attachmentService).linkAttachmentToEntity(1L, 1L, "workflow", "2");
    assertFalse(processesAttachmentService.linkAttachmentsToEntity(new Attachment[] { second }, 1L, 1L, "workflow", 1L));
  }

  @Test
  public void moveAttachmentsToEntity() throws Exception {
    List<Attachment> attachmentList = new ArrayList<>();
    Attachment attachment = new Attachment();
    attachment.setId("1");
    Workspace workspace = mock(Workspace.class);
    Session session = mock(Session.class);
    Node node = mock(Node.class);
    when(session.getWorkspace()).thenReturn(workspace);
    ExtendedNode extendedNode = mock(ExtendedNode.class);
    ProjectDto projectDto = new ProjectDto();
    projectDto.setId(1L);
    Set<String> managers = new HashSet<>();
    Set<String> participators = new HashSet<>();
    managers.add("manager:/spaces/processes_space");
    participators.add("members:/spaces/processes_space");
    projectDto.setManager(managers);
    projectDto.setParticipator(participators);
    Space space = new Space();
    space.setGroupId("/spaces/processes_space");
    when(projectService.getProject(1L)).thenReturn(projectDto);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(1L)).thenReturn(space);
    ProcessesAttachmentService processesAttachmentService1 = mock(ProcessesAttachmentService.class);
    when(attachmentService.getAttachmentsByEntity(1L, 1L, "workflow")).thenReturn(attachmentList);
    processesAttachmentService.moveAttachmentsToEntity(1L, 1L, "workflow", 1L, "workdraft", 1L);
    verify(processesAttachmentService1, times(0)).linkAttachmentsToEntity(attachmentList.toArray(new Attachment[0]),
                                                                         1L,
                                                                         1L,
                                                                         "workdraft", 1L);
    attachmentList.add(attachment);
    UTILS.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(session);
    DriveData driveData = new DriveData();
    driveData.setHomePath("path");
    driveData.setName("processes.drive");
    when(manageDriveService.getGroupDrive("/spaces/processes_space")).thenReturn(driveData);
    when(session.getItem(driveData.getHomePath())).thenReturn(node);
    when(node.hasNode("workdraft")).thenReturn(false);
    when(node.hasNode("1")).thenReturn(false);
    when(node.addNode("workdraft", NodetypeConstant.NT_FOLDER)).thenReturn(node);
    when(node.addNode("1", NodetypeConstant.NT_FOLDER)).thenReturn(node);
    when(session.getNodeByUUID("1")).thenReturn(node);
    UTILS.when(() -> Utils.getParentFolderNode(session,
                                   this.manageDriveService,
                                   this.nodeHierarchyCreator,
                                   this.nodeFinder,
                                   driveData.getName(),
                                   "workdraft/1")).thenReturn(extendedNode);
    when(extendedNode.canAddMixin(NodetypeConstant.EXO_PRIVILEGEABLE)).thenReturn(true);
    when(extendedNode.getName()).thenReturn("test");
    when(node.getName()).thenReturn("test");
    when(node.getPath()).thenReturn("srcPath");
    when(extendedNode.getPath()).thenReturn("destPath");
    when(node.getParent()).thenReturn(node);
    processesAttachmentService.moveAttachmentsToEntity(1L, 1L, "workflow", 1L, "workdraft", 1L);
    verify(workspace, times(1)).move("srcPath", "destPath/test");

    // The file is moved: only a failed link makes the answer false
    when(session.getItem("destPath/test")).thenReturn(node);
    when(node.getPrimaryNodeType()).thenReturn(mock(javax.jcr.nodetype.NodeType.class));
    assertTrue(processesAttachmentService.linkAttachmentsToEntity(new Attachment[] { attachment }, 1L, 1L, "workdraft", 1L));
    doThrow(new IllegalAccessException("refused")).when(attachmentService).linkAttachmentToEntity(1L, 1L, "workdraft", "1");
    assertFalse(processesAttachmentService.linkAttachmentsToEntity(new Attachment[] { attachment }, 1L, 1L, "workdraft", 1L));
  }

  @Test
  public void moveAttachmentsToEntitySavesTheRemovalOfTheEmptiedSourceFolder() throws Exception {
    Node[] folders = moveAttachmentsOutOfSourceFolder(false, false);
    InOrder order = inOrder(folders[0], folders[1]);
    order.verify(folders[0]).remove();
    // The removal is only committed by a save on an ancestor of the removed folder
    order.verify(folders[1]).save();
  }

  @Test
  public void moveAttachmentsToEntityKeepsASourceFolderThatStillHoldsNodes() throws Exception {
    Node[] folders = moveAttachmentsOutOfSourceFolder(true, false);
    verify(folders[0], never()).remove();
    verify(folders[1], never()).save();
  }

  @Test
  public void moveAttachmentsToEntityRemovesTheEmptiedSourceFolderWhenTheLastAttachmentIsCopied() throws Exception {
    // A draft's list ends with a drive pick, which is copied: the folder its moved file left is still removed
    Node[] folders = moveAttachmentsOutOfSourceFolder(false, true);
    InOrder order = inOrder(folders[0], folders[1]);
    order.verify(folders[0]).remove();
    order.verify(folders[1]).save();
  }

  @Test
  public void moveAttachmentsToEntityRemovesTheEmptiedDraftFolderLeftInAnotherSpaceDrive() throws Exception {
    // A draft saved before its process moved to another space: its folder is in the old space's drive
    when(spaceService.getSpaceByGroupId("/spaces/old")).thenReturn(new Space());
    DriveData groupDriveTemplate = new DriveData();
    groupDriveTemplate.setHomePath("/Groups${groupId}/Documents");
    when(manageDriveService.getGroupDriveTemplate()).thenReturn(groupDriveTemplate);
    Node[] folders = moveAttachmentsOutOfSourceFolder(false, false, "workdraft", "/Groups/spaces/old/Documents");
    InOrder order = inOrder(folders[0], folders[1]);
    order.verify(folders[0]).remove();
    order.verify(folders[1]).save();
  }

  /**
   * Runs a move of an attachment out of an entity folder, followed, when
   * lastAttachmentCopied, by the copy of a drive pick, returns {sourceFolder,
   * sourceFolderParent}.
   */
  private Node[] moveAttachmentsOutOfSourceFolder(boolean sourceFolderHoldsNodes,
                                                  boolean lastAttachmentCopied) throws Exception {
    return moveAttachmentsOutOfSourceFolder(sourceFolderHoldsNodes, lastAttachmentCopied, "workflow", "path");
  }

  /**
   * Same as {@link #moveAttachmentsOutOfSourceFolder(boolean, boolean)}, from
   * the folder sourceEntityType/1 of the drive whose root path is
   * sourceDrivePath.
   */
  private Node[] moveAttachmentsOutOfSourceFolder(boolean sourceFolderHoldsNodes,
                                                  boolean lastAttachmentCopied,
                                                  String sourceEntityType,
                                                  String sourceDrivePath) throws Exception {
    Attachment attachment = new Attachment();
    attachment.setId("1");
    List<Attachment> attachments = new ArrayList<>(Arrays.asList(attachment));
    Workspace workspace = mock(Workspace.class);
    Session session = mock(Session.class);
    when(session.getWorkspace()).thenReturn(workspace);
    Node driveRoot = mock(Node.class);
    when(driveRoot.getPath()).thenReturn("path");
    when(driveRoot.hasNode(anyString())).thenReturn(true);
    Node entityTypeFolder = mock(Node.class);
    when(driveRoot.getNode(anyString())).thenReturn(entityTypeFolder);
    when(entityTypeFolder.hasNode(anyString())).thenReturn(true);
    // The source entity folder is an nt:folder at <drive>/<type>/1, parent of the moved node
    NodeType folderType = mock(NodeType.class);
    when(folderType.isNodeType(NodetypeConstant.NT_FOLDER)).thenReturn(true);
    Node sourceDrive = mock(Node.class);
    when(sourceDrive.getPath()).thenReturn(sourceDrivePath);
    Node sourceFolderParent = mock(Node.class);
    when(sourceFolderParent.getName()).thenReturn(sourceEntityType);
    when(sourceFolderParent.getParent()).thenReturn(sourceDrive);
    Node sourceFolder = mock(Node.class);
    when(sourceFolder.getName()).thenReturn("1");
    when(sourceFolder.getPath()).thenReturn(sourceDrivePath + "/" + sourceEntityType + "/1");
    when(sourceFolder.getPrimaryNodeType()).thenReturn(folderType);
    when(sourceFolder.getParent()).thenReturn(sourceFolderParent);
    when(sourceFolder.hasNodes()).thenReturn(sourceFolderHoldsNodes);
    Node attachmentNode = mock(Node.class);
    when(attachmentNode.getName()).thenReturn("test");
    when(attachmentNode.getPath()).thenReturn("srcPath");
    when(attachmentNode.getParent()).thenReturn(sourceFolder);
    Node movedNode = mock(Node.class);
    when(session.getItem("destPath/test")).thenReturn(movedNode);
    ProjectDto projectDto = new ProjectDto();
    projectDto.setId(1L);
    projectDto.setManager(new HashSet<>(Arrays.asList("manager:/spaces/processes_space")));
    projectDto.setParticipator(new HashSet<>(Arrays.asList("members:/spaces/processes_space")));
    Space space = new Space();
    space.setGroupId("/spaces/processes_space");
    when(projectService.getProject(1L)).thenReturn(projectDto);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(1L)).thenReturn(space);
    UTILS.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(session);
    DriveData driveData = new DriveData();
    driveData.setHomePath("path");
    driveData.setName("processes.drive");
    when(manageDriveService.getGroupDrive("/spaces/processes_space")).thenReturn(driveData);
    when(session.getItem("path")).thenReturn(driveRoot);
    when(session.getNodeByUUID("1")).thenReturn(attachmentNode);
    ExtendedNode destNode = mock(ExtendedNode.class);
    when(destNode.canAddMixin(NodetypeConstant.EXO_PRIVILEGEABLE)).thenReturn(true);
    when(destNode.getPath()).thenReturn("destPath");
    UTILS.when(() -> Utils.getParentFolderNode(session,
                                               this.manageDriveService,
                                               this.nodeHierarchyCreator,
                                               this.nodeFinder,
                                               driveData.getName(),
                                               "workdraft/2")).thenReturn(destNode);
    if (lastAttachmentCopied) {
      Attachment drivePick = new Attachment();
      drivePick.setId("2");
      drivePick.setEXoDrive(true);
      attachments.add(drivePick);
      Node pickedNode = mock(Node.class);
      when(pickedNode.getName()).thenReturn("picked.pdf");
      when(pickedNode.getPath()).thenReturn("drivePath/picked.pdf");
      when(session.getNodeByUUID("2")).thenReturn(pickedNode);
      Node copiedNode = mock(Node.class);
      when(copiedNode.getName()).thenReturn("picked.pdf");
      when(copiedNode.getUUID()).thenReturn("3");
      when(session.getItem("destPath/picked.pdf")).thenReturn(copiedNode);
      Attachment copiedAttachment = new Attachment();
      copiedAttachment.setId("3");
      when(attachmentService.getAttachmentById("3")).thenReturn(copiedAttachment);
    }

    processesAttachmentService.moveAttachmentsToEntity(attachments, 1L, 1L, sourceEntityType, 2L, "workdraft", 1L);

    verify(workspace).move("srcPath", "destPath/test");
    if (lastAttachmentCopied) {
      verify(workspace).copy("drivePath/picked.pdf", "destPath/picked.pdf");
    }
    return new Node[] { sourceFolder, sourceFolderParent };
  }

  @Test
  public void copyAttachmentsToEntity() throws Exception {
    List<Attachment> attachmentList = new ArrayList<>();
    Attachment attachment = new Attachment();
    attachment.setId("1");
    Session session = mock(Session.class);
    UTILS.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(session);
    Node node = mock(Node.class);
    ExtendedNode extendedNode = mock(ExtendedNode.class);
    Workspace workspace = mock(Workspace.class);
    ProjectDto projectDto = new ProjectDto();
    projectDto.setId(1L);
    Set<String> managers = new HashSet<>();
    Set<String> participators = new HashSet<>();
    managers.add("manager:/spaces/processes_space");
    participators.add("members:/spaces/processes_space");
    projectDto.setManager(managers);
    projectDto.setParticipator(participators);
    Space space = new Space();
    space.setGroupId("/spaces/processes_space");
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(1L)).thenReturn(space);
    when(projectService.getProject(1L)).thenReturn(projectDto);
    ProcessesAttachmentService processesAttachmentService1 = mock(ProcessesAttachmentService.class);
    when(attachmentService.getAttachmentsByEntity(1L, 1L, "workdraft")).thenReturn(attachmentList);
    processesAttachmentService.copyAttachmentsToEntity(1L, 1L, "workdraft", 1L, "work", 1L);
    verify(processesAttachmentService1,
           times(0)).linkAttachmentsToEntity(attachmentList.toArray(new Attachment[0]), 1L, 1L, "work", 1L);
    attachmentList.add(attachment);

    DriveData driveData = new DriveData();
    driveData.setHomePath("path");
    driveData.setName("processes.drive");
    when(manageDriveService.getGroupDrive("/spaces/processes_space")).thenReturn(driveData);
    when(session.getItem(driveData.getHomePath())).thenReturn(node);
    when(node.hasNode("work")).thenReturn(false);
    when(node.hasNode("1")).thenReturn(false);
    when(node.addNode("work", NodetypeConstant.NT_FOLDER)).thenReturn(node);
    when(node.addNode("1", NodetypeConstant.NT_FOLDER)).thenReturn(node);
    when(session.getNodeByUUID("1")).thenReturn(node);
    UTILS.when(() -> Utils.getParentFolderNode(session,
            this.manageDriveService,
            this.nodeHierarchyCreator,
            this.nodeFinder,
            driveData.getName(),
            "work/1")).thenReturn(extendedNode);
    when(extendedNode.canAddMixin(NodetypeConstant.EXO_PRIVILEGEABLE)).thenReturn(true);
    when(extendedNode.getName()).thenReturn("test");
    when(node.getName()).thenReturn("test");
    when(node.getPath()).thenReturn("srcPath");
    when(extendedNode.getPath()).thenReturn("destPath");
    when(node.getParent()).thenReturn(node);
    when(session.getWorkspace()).thenReturn(workspace);
    when(session.getItem("destPath/test")).thenReturn(node);
    when(node.getUUID()).thenReturn("2");
    Attachment attachment1 = new Attachment();
    attachment1.setId("2");
    when(attachmentService.getAttachmentById("2")).thenReturn(attachment1);
    processesAttachmentService.copyAttachmentsToEntity(1L, 1L, "workdraft", 1L, "work", 1L);
    verify(workspace, times(1)).copy("srcPath", "destPath/test");

    DriveData userDriveData = new DriveData();
    userDriveData.setName("user");
    userDriveData.setHomePath("path/user/Private/Documents");
    when(session.getItem("path/user/Public/Documents")).thenReturn(node);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(1L)).thenReturn(null);
    when(manageDriveService.getUserDrive(managers.iterator().next())).thenReturn(userDriveData);
    UTILS.when(() -> Utils.getParentFolderNode(session,
            this.manageDriveService,
            this.nodeHierarchyCreator,
            this.nodeFinder,
            userDriveData.getName(),
            "work/1")).thenReturn(extendedNode);
    when(session.getNodeByUUID("2")).thenReturn(node);
    when(node.getName()).thenReturn("test.docxf");
    when(session.getItem("destPath/test.docxf")).thenReturn(node);
    Node content = mock(Node.class);
    when(node.getNode(NodetypeConstant.JCR_CONTENT)).thenReturn(content);
    when(node.hasProperty(NodetypeConstant.EXO_TITLE)).thenReturn(true);
    when(node.hasProperty(NodetypeConstant.EXO_NAME)).thenReturn(true);
    processesAttachmentService.copyAttachmentsToEntity(1L, 1L, "workdraft", 1L, "work", 1L);
    verify(workspace, times(1)).copy("srcPath", "destPath/test.docxf");
  }
  
  @Test
  public void createNewFormDocument() throws Exception {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setProjectId(1L);
    workFlow.setAcl(new ProcessPermission(true, true, false, false));
    ProcessesService processesService = mock(ProcessesService.class);
    COMMONS_UTILS.when(() -> CommonsUtils.getService(ProcessesService.class)).thenReturn(processesService);
    when(processesService.getWorkFlow(1L, 1L)).thenReturn(workFlow);
    Attachment attachment = mock(Attachment.class);
    when(attachmentService.createNewDocument(any(), any(), any(), any(), any())).thenReturn(attachment);
    copyAttachmentsToEntity();
    processesAttachmentService.createNewFormDocument(1L, "doc", "path", "spaces.processes_space", "template", "workflow", 1L);
    verify(attachmentService).createNewDocument(any(), any(), any(), any(), any());
  }

  /**
   * A document is created in a process only by a user who can edit it, and the
   * refusal comes before the document exists. Mutation: drop the canEdit guard,
   * or resolve the workflow with a null user, and this test fails.
   */
  @Test
  public void createNewFormDocumentIsRefusedWhenUserCantEditTheWorkflow() throws Exception {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setProjectId(1L);
    workFlow.setAcl(new ProcessPermission(false, false, false, true));
    ProcessesService processesService = mock(ProcessesService.class);
    COMMONS_UTILS.when(() -> CommonsUtils.getService(ProcessesService.class)).thenReturn(processesService);
    when(processesService.getWorkFlow(1L, 2L)).thenReturn(workFlow);

    // The pin is that no document is created; the exception types are asserted
    // after it, so that a guard removed fails here and not on what follows it
    Exception refusal = assertThrows(Exception.class,
                                     () -> processesAttachmentService.createNewFormDocument(2L,
                                                                                           "doc",
                                                                                           "path",
                                                                                           "drive",
                                                                                           "template",
                                                                                           "workflow",
                                                                                           1L));
    Exception notFound = assertThrows(Exception.class,
                                      () -> processesAttachmentService.createNewFormDocument(2L,
                                                                                            "doc",
                                                                                            "path",
                                                                                            "drive",
                                                                                            "template",
                                                                                            "workflow",
                                                                                            3L));
    verify(attachmentService, never()).createNewDocument(any(), any(), any(), any(), any());
    assertEquals(IllegalAccessException.class, refusal.getClass());
    assertEquals(ObjectNotFoundException.class, notFound.getClass());
  }

  /**
   * A request takes its draft's stored attachments, the first attached first,
   * and the ids the client sends only tell which of them were uploaded: a picked
   * file no id names, as when the draft was closed since, is copied. Mutation:
   * select the ids the client sends, keep the links' order, or move whatever the
   * user may remove, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsTakesTheDraftsStoredAttachmentsOnly() throws Exception {
    mockRequesterSessions();
    readableNode("picked", "/Users/r___/requester/Private/Documents", true);
    readableNode("later", "/Users/r___/requester/Private/Documents", true);
    readableNode("foreign", "/Groups/spaces/secret/Documents", true);
    draftLinks("picked", "later");

    RequestFiles selected = select(List.of("foreign"));

    assertEquals(List.of("picked", "later"), fileIds(selected));
    assertEquals("title of picked", selected.getFiles().get(0).getTitle());
    assertFalse("a document picked from a drive is copied", selected.getFiles().get(0).isMovable());
    assertEquals(0, selected.getUnavailableCount());
  }

  /**
   * A file the requester can't read, one that no longer exists, is in the
   * recycle bin or is quarantined, and a shortcut to one of these are left out
   * and counted, even when the process holds the file but for the reading, and
   * the request keeps the others. Each stays among the draft's links to remove
   * once the request exists. Mutation: refuse the request, skip one silently, or
   * trust the process's files, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsLeavesOutWhatIsNoLongerAvailable() throws Exception {
    mockRequesterSessions();
    unreadableNode("secret", "/Groups/spaces/secret/Documents");
    file("missing", new LinkedFile(null, null, true, false, false, false, null));
    when(systemSession.getNodeByIdentifier("missing")).thenThrow(new ItemNotFoundException("missing"));
    systemNode("binned", "/Trash");
    file("binned", new LinkedFile("binned", null, true, false, true, true, null));
    systemNode("toSecret", "/Users/r___/requester/Private/Documents");
    file("toSecret", new LinkedFile(null, "elsewhere", true, true, false, true, null));
    systemNode("binnedForm", "/Trash");
    file("binnedForm", new LinkedFile("form", null, true, false, true, false, null));
    readableNode("kept", "/Users/r___/requester/Private/Documents", true);
    links(WORKFLOW_ID, "workflow", "binnedForm");
    draftLinks("secret", "missing", "binned", "toSecret", "binnedForm", "kept");

    RequestFiles selected = select(List.of());

    assertEquals(List.of("kept"), fileIds(selected));
    assertEquals(5, selected.getUnavailableCount());
    assertEquals(List.of(), selected.getFailedNames());
    assertEquals(Set.of("secret", "missing", "binned", "toSecret", "binnedForm", "kept"), selected.getLinkedIds());
  }

  /**
   * A document that another space keeps inside refuses the request with eXIP
   * 7.3.0.51's code, even after one of the request's own space that would be left
   * out, which isn't logged then: no request was sent without it. Mutation:
   * leave it out, or log the first as it is met, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsRefusesADocumentKeptInAnotherSpace() throws Exception {
    mockRequesterSessions();
    keptNode("own", REQUEST_SPACE_ID);
    keptNode("foreign", OTHER_SPACE_ID);
    draftLinks("own", "foreign");
    keepInside(REQUEST_SPACE_ID, OTHER_SPACE_ID);

    SpaceSecurityRefusedException refusal = assertThrows(SpaceSecurityRefusedException.class, () -> select(List.of()));

    assertEquals("documents.space.keptInside.copyMoveShortcut", refusal.getMessageCode());
    verify(keptInsideRule).report(any(), eq("foreign"), eq("requester"));
    verify(keptInsideRule, never()).report(any(), eq("own"), any());
  }

  /**
   * One its own space keeps inside is left out for a requester who is no member
   * of it, neither counted nor named, and so is a shortcut to it, logged as the
   * document it leads to; the space's settings are read once. One they can't
   * open is counted, and says nothing of its space. Mutation: count the first,
   * decide each document apart, or decide before the read, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsLeavesOutADocumentOfItsOwnSpace() throws Exception {
    mockRequesterSessions();
    keptNode("report", REQUEST_SPACE_ID);
    readableNode("shortcut", "/Users/r___/requester/Private/Documents", true);
    file("shortcut", new LinkedFile("report", "report", true, true, true, true, space(REQUEST_SPACE_ID)));
    unreadableNode("secret", "/Groups/spaces/hr/Documents");
    file("secret", new LinkedFile(null, null, true, true, false, false, space(REQUEST_SPACE_ID)));
    readableNode("free", "/Users/r___/requester/Private/Documents", true);
    draftLinks("report", "shortcut", "secret", "free");
    keepInside(REQUEST_SPACE_ID);

    RequestFiles selected = select(List.of());

    assertEquals(List.of("free"), fileIds(selected));
    assertTrue(selected.isDocumentKeptInside());
    assertEquals(1, selected.getUnavailableCount());
    assertEquals(List.of(), selected.getFailedNames());
    assertEquals(Set.of("report", "shortcut", "secret", "free"), selected.getLinkedIds());
    verify(keptInsideRule, times(2)).report(any(), eq("report"), eq("requester"));
    verify(spaceSecurityService, times(1)).getSettings(REQUEST_SPACE_ID);
  }

  /**
   * A file in the draft's own folder still refuses the request when its space
   * isn't the request's: the draft was saved before its process moved, or it
   * holds the process's shortcut to another space. Mutation: trust the draft's
   * folder and this test fails.
   */
  @Test
  public void selectRequestAttachmentsRefusesADraftsFileOfAnotherSpace() throws Exception {
    mockRequesterSessions();
    systemNode("former", DRIVE_HOME + "/workdraft/" + DRAFT_ID);
    file("former", new LinkedFile("former", null, true, true, true, true, space(OTHER_SPACE_ID)));
    draftLinks("former");
    keepInside(OTHER_SPACE_ID);

    assertThrows(SpaceSecurityRefusedException.class, () -> select(List.of()));

    verify(keptInsideRule).report(any(), eq("former"), eq("requester"));
  }

  /**
   * A document the process holds in its own space is counted when the requester
   * can't open it, as any other file they can't open. Mutation: give it the
   * space's text and this test fails.
   */
  @Test
  public void selectRequestAttachmentsCountsAKeptDocumentTheRequesterCantOpen() throws Exception {
    mockRequesterSessions();
    unreadableNode("form", "/Groups/spaces/hr/Documents");
    file("form", new LinkedFile(null, null, true, true, false, false, space(REQUEST_SPACE_ID)));
    links(WORKFLOW_ID, "workflow", "form");
    draftLinks("form");
    keepInside(REQUEST_SPACE_ID);

    RequestFiles selected = select(List.of());

    assertEquals(List.of(), fileIds(selected));
    assertEquals(1, selected.getUnavailableCount());
    assertFalse(selected.isDocumentKeptInside());
    verify(keptInsideRule, never()).report(any(), any(), any());
  }

  /**
   * A member of the space takes its document, and anyone takes a file that
   * already lies in the draft's folder: a second sending would otherwise leave
   * out the files the first one brought. Mutation: decide the file of the
   * draft's folder and this test fails.
   */
  @Test
  public void selectRequestAttachmentsTakesWhatStaysInItsSpace() throws Exception {
    mockRequesterSessions();
    keptNode("report", REQUEST_SPACE_ID);
    systemNode("brought", DRIVE_HOME + "/workdraft/" + DRAFT_ID);
    file("brought", new LinkedFile("brought", null, true, true, true, true, space(REQUEST_SPACE_ID)));
    keepInside(REQUEST_SPACE_ID);
    draftLinks("brought");
    assertEquals(List.of("brought"), fileIds(select(List.of())));
    verify(spaceSecurityService, never()).getSettings(anyLong());
    draftLinks("report", "brought");
    when(spaceSecurityService.getCommittedMembers(REQUEST_SPACE_ID, List.of("requester"))).thenReturn(Set.of("requester"));

    RequestFiles selected = select(List.of());

    assertEquals(List.of("report", "brought"), fileIds(selected));
    assertFalse(selected.isDocumentKeptInside());
    verify(keptInsideRule, never()).report(any(), any(), any());
  }

  /**
   * A draft's copy is decided as the document it was copied from: one that its
   * space keeps inside refuses the request of another space, although the copy
   * lies in the request's own. Mutation: decide the copy by its place and this
   * test fails.
   */
  @Test
  public void selectRequestAttachmentsRefusesACopyOfADocumentKeptInAnotherSpace() throws Exception {
    mockRequesterSessions();
    draftCopy("copy", OTHER_SPACE_ID);
    draftLinks("copy");
    keepInside(OTHER_SPACE_ID);

    assertThrows(SpaceSecurityRefusedException.class, () -> select(List.of()));

    verify(keptInsideRule).report(any(), eq("copy"), eq("requester"));
  }

  /**
   * A copy of a document that the request's own space keeps inside is left out
   * for a requester who is no member of it, who is told so unless they detached
   * it, and taken for a member. Mutation: take it, count it, tell of one that is
   * no longer linked, or leave it out for a member, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsLeavesOutACopyOfADocumentOfItsOwnSpace() throws Exception {
    mockRequesterSessions();
    draftCopy("copy", REQUEST_SPACE_ID);
    draftCopy("upload", 0);
    draftLinks("copy", "upload");
    keepInside(REQUEST_SPACE_ID);

    RequestFiles selected = select(List.of());

    assertEquals(List.of("upload"), fileIds(selected));
    assertTrue(selected.isDocumentKeptInside());
    assertEquals(0, selected.getUnavailableCount());
    verify(keptInsideRule).report(any(), eq("copy"), eq("requester"));

    draftLinks("upload");
    assertFalse("one its requester detached isn't told", select(List.of()).isDocumentKeptInside());
    draftLinks("copy", "upload");

    when(spaceSecurityService.getCommittedMembers(REQUEST_SPACE_ID, List.of("requester"))).thenReturn(Set.of("requester"));
    selected = select(List.of());
    assertEquals(List.of("copy", "upload"), fileIds(selected));
    assertFalse(selected.isDocumentKeptInside());
  }

  /**
   * A copy is taken when its document's space doesn't keep its documents inside,
   * or no longer exists. Mutation: refuse a space that isn't found, or skip the
   * setting, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsTakesACopyThatNoSpaceKeeps() throws Exception {
    mockRequesterSessions();
    draftCopy("free", OTHER_SPACE_ID);
    draftCopy("orphan", 99);
    when(spaceService.getSpaceById("99")).thenReturn(null);
    draftLinks("free", "orphan");
    keepInside(REQUEST_SPACE_ID);
    SpaceSecuritySettings open = mock(SpaceSecuritySettings.class);
    when(spaceSecurityService.getSettings(OTHER_SPACE_ID)).thenReturn(open);

    assertEquals(List.of("free", "orphan"), fileIds(select(List.of())));
  }

  /**
   * A copy that its requester moved out of the draft's folder is still decided as
   * its document: one of another space refuses the request, one of the request's
   * own is left out, and one of no space that keeps it is decided by where it
   * lies now. Mutation: read the record in the draft's folder only and this test
   * fails.
   */
  @Test
  public void selectRequestAttachmentsDecidesACopyMovedOutOfTheDraft() throws Exception {
    mockRequesterSessions();
    keepInside(REQUEST_SPACE_ID, OTHER_SPACE_ID);
    draftCopy("copy", REQUEST_SPACE_ID);
    moveOut("copy", null);
    draftLinks("copy");
    RequestFiles selected = select(List.of("copy"));
    assertEquals(List.of(), fileIds(selected));
    assertTrue(selected.isDocumentKeptInside());

    draftCopy("copy", OTHER_SPACE_ID);
    moveOut("copy", null);
    assertThrows(SpaceSecurityRefusedException.class, () -> select(List.of("copy")));

    draftCopy("copy", 0);
    moveOut("copy", null);
    assertEquals(List.of("copy"), fileIds(select(List.of("copy"))));
    moveOut("copy", space(REQUEST_SPACE_ID));
    assertTrue(select(List.of("copy")).isDocumentKeptInside());
  }

  /**
   * A shortcut to a draft's copy is decided as the copy's document, wherever the
   * copy lies: one of another space refuses the request, one of the request's own
   * is left out. Mutation: read the shortcut's own record only and this test
   * fails.
   */
  @Test
  public void selectRequestAttachmentsDecidesAShortcutToACopy() throws Exception {
    mockRequesterSessions();
    keepInside(OTHER_SPACE_ID);
    draftCopy("copy", OTHER_SPACE_ID);
    systemNode("shortcut", "/Users/requester/Private");
    file("shortcut", new LinkedFile("copy", "copy", true, true, true, true, space(REQUEST_SPACE_ID)));
    draftLinks("shortcut");
    assertThrows(SpaceSecurityRefusedException.class, () -> select(List.of()));

    keepInside(REQUEST_SPACE_ID);
    draftCopy("copy", REQUEST_SPACE_ID);
    file("shortcut", new LinkedFile("copy", "copy", true, true, true, true, null));
    RequestFiles selected = select(List.of());
    assertEquals(List.of(), fileIds(selected));
    assertTrue(selected.isDocumentKeptInside());
  }

  /**
   * A process's shortcut in the draft's folder whose target is gone still exists:
   * it is counted, and its requester isn't told of a document kept inside.
   * Mutation: take an unavailable file for a deleted one and this test fails.
   */
  @Test
  public void selectRequestAttachmentsCountsAShortcutWhoseTargetIsGone() throws Exception {
    mockRequesterSessions();
    keepInside(REQUEST_SPACE_ID);
    draftCopy("shortcut", REQUEST_SPACE_ID);
    file("shortcut", new LinkedFile(null, "target", true, false, false, true, null));
    draftLinks("shortcut");

    RequestFiles selected = select(List.of());

    assertFalse(selected.isDocumentKeptInside());
    assertEquals(1, selected.getUnavailableCount());
  }

  /**
   * A copy that a former sending deleted, its document being kept inside the
   * request's space, gives that space's text again and isn't counted, whether or
   * not the draft still links it. Another one that is gone is counted, and so is
   * the first for a member. Mutation: look at the linked ones only, count it, or
   * tell a member, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsTellsAgainOfACopyLeftOutBefore() throws Exception {
    mockRequesterSessions();
    for (String id : List.of("deleted", "gone")) {
      file(id, new LinkedFile(null, null, true, false, false, false, null));
      when(systemSession.getNodeByIdentifier(id)).thenThrow(new ItemNotFoundException(id));
    }
    when(origins.getOrigins(DRAFT_ID)).thenReturn(Map.of("deleted", REQUEST_SPACE_ID, "gone", OTHER_SPACE_ID));
    keepInside(REQUEST_SPACE_ID, OTHER_SPACE_ID);
    draftLinks();
    assertTrue(select(List.of()).isDocumentKeptInside());
    draftLinks("deleted", "gone");

    RequestFiles selected = select(List.of());

    assertTrue(selected.isDocumentKeptInside());
    assertEquals(1, selected.getUnavailableCount());

    when(spaceSecurityService.getCommittedMembers(REQUEST_SPACE_ID, List.of("requester"))).thenReturn(Set.of("requester"));
    selected = select(List.of());
    assertFalse(selected.isDocumentKeptInside());
    assertEquals(2, selected.getUnavailableCount());
  }

  /**
   * A folder refuses the request before anything is written, even in the draft's
   * folder: its copy would take what lies below it, whatever the user may read.
   * One the user can't read is left out as a file is. Mutation: drop the check
   * and this test fails.
   */
  @Test
  public void selectRequestAttachmentsRefusesAFolder() throws Exception {
    mockRequesterSessions();
    systemNode("folder", "/Groups/spaces/sales/Documents");
    file("folder", new LinkedFile("folder", null, false, true, true, false, null));
    systemNode("ownFolder", DRAFT_FOLDER);
    file("ownFolder", new LinkedFile("folder", null, false, true, true, true, null));
    systemNode("closedFolder", "/Groups/spaces/secret/Documents");
    file("closedFolder", new LinkedFile(null, null, false, true, false, false, null));

    for (String folder : List.of("folder", "ownFolder")) {
      draftLinks(folder);
      IllegalArgumentException refusal = assertThrows(folder, IllegalArgumentException.class, () -> select(List.of()));
      assertEquals("attachment_is_not_a_document", refusal.getMessage());
    }
    draftLinks("closedFolder");
    assertEquals(1, select(List.of()).getUnavailableCount());
  }

  /**
   * A repository that can't be read refuses the request, nothing written: a file
   * whose state isn't known is neither sent nor told to be gone. Mutation: skip
   * the file and this test fails.
   */
  @Test
  public void selectRequestAttachmentsRefusesWhenAFileCantBeRead() throws Exception {
    mockRequesterSessions();
    readableNode("kept", "/Users/r___/requester/Private/Documents", true);
    when(requestFileReader.read("unread", "requester")).thenThrow(new RepositoryException("down"));
    draftLinks("kept", "unread");

    assertThrows(IllegalStateException.class, () -> select(List.of()));
  }

  /**
   * A shortcut sent with the file it leads to is neither taken nor counted,
   * whichever was attached first, and whether or not the shortcut can be read.
   * Of two shortcuts to one file the first attached is taken. The file keeps
   * the shortcuts it stands for. Mutation: count them, look at the order, or
   * take both, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsTakesAFileOnceWithItsShortcuts() throws Exception {
    mockRequesterSessions();
    readableNode("original", "/Groups/spaces/sales/Documents", false);
    for (String shortcut : List.of("before", "after")) {
      systemNode(shortcut, "/Users/r___/requester/Private/Documents");
      file(shortcut, new LinkedFile("original", "original", true, true, true, true, null));
    }
    draftLinks("before", "original", "after");

    RequestFiles selected = select(List.of());

    assertEquals(List.of("original"), fileIds(selected));
    assertEquals(List.of("before", "after"), selected.getFiles().get(0).getShortcuts().stream().map(RequestFile::getId).toList());
    assertEquals(0, selected.getUnavailableCount());

    draftLinks("before", "after");
    selected = select(List.of());

    assertEquals(List.of("before"), fileIds(selected));
    assertEquals(List.of("after"), selected.getFiles().get(0).getShortcuts().stream().map(RequestFile::getId).toList());
    assertEquals(0, selected.getUnavailableCount());
  }

  /**
   * A shortcut the draft holds in its own folder is taken beside its original.
   * Mutation: leave it out for its original and this test fails.
   */
  @Test
  public void selectRequestAttachmentsTakesAShortcutOfTheDraftFolderBesideItsOriginal() throws Exception {
    mockRequesterSessions();
    readableNode("original", "/Groups/spaces/sales/Documents", false);
    systemNode("shortcut", DRAFT_FOLDER);
    file("shortcut", new LinkedFile(null, "original", true, true, false, false, null));
    draftLinks("original", "shortcut");

    assertEquals(List.of("original", "shortcut"), fileIds(select(List.of())));
  }

  /**
   * A shortcut whose original is attached too, but can't be sent, is counted as
   * its original is: neither is in the request. Mutation: leave it out without a
   * word and this test fails.
   */
  @Test
  public void selectRequestAttachmentsCountsAShortcutWhoseOriginalIsNotSent() throws Exception {
    mockRequesterSessions();
    unreadableNode("original", "/Groups/spaces/secret/Documents");
    systemNode("shortcut", "/Users/r___/requester/Private/Documents");
    file("shortcut", new LinkedFile(null, "original", true, true, false, true, null));
    draftLinks("original", "shortcut");

    RequestFiles selected = select(List.of());

    assertEquals(List.of(), fileIds(selected));
    assertEquals(2, selected.getUnavailableCount());
  }

  /**
   * The user's session reads as the current thread's user, whatever identity
   * it is built with: a user who isn't the current one is refused before any
   * attachment is read, and so is a thread with no user. Mutation: drop
   * either check and this test fails.
   */
  @Test
  public void selectRequestAttachmentsRefusesAUserWhoIsntTheCurrentOne() throws Exception {
    mockRequesterSessions();
    readableNode("picked", "/Users/r___/requester/Private/Documents", true);
    draftLinks("picked");

    ConversationState otherUserState = mock(ConversationState.class);
    when(otherUserState.getIdentity()).thenReturn(new Identity("test"));
    CONVERSATION_STATE.when(ConversationState::getCurrent).thenReturn(otherUserState);
    assertThrows(IllegalAccessException.class, () -> select(List.of()));
    CONVERSATION_STATE.when(ConversationState::getCurrent).thenReturn(null);
    assertThrows(IllegalAccessException.class, () -> select(List.of()));
    verify(requestFileReader, never()).read(any(), any());
  }

  /**
   * A user with no active identity is refused before any attachment is read.
   * Mutation: drop the guard and the selection fails with a
   * NullPointerException in the current-user check instead: this test fails.
   */
  @Test
  public void selectRequestAttachmentsRefusesAnInactiveUser() throws Exception {
    mockRequesterSessions();
    readableNode("picked", "/Users/r___/requester/Private/Documents", true);
    draftLinks("picked");

    when(userACL.getUserIdentity("requester")).thenReturn(null);
    assertThrows(IllegalAccessException.class, () -> select(List.of()));
    when(identityManager.getIdentity(String.valueOf(REQUESTER_ID))).thenReturn(null);
    assertThrows(IllegalAccessException.class, () -> select(List.of()));
    verify(requestFileReader, never()).read(any(), any());
  }

  /**
   * A readable attachment may be moved only when it is named among the uploaded
   * ones; a client that names none has every one copied. Mutation: ignore the
   * uploaded ids, or read a missing list as every file, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsMovesOnlyWhatIsNamedAsUploaded() throws Exception {
    mockRequesterSessions();
    readableNode("uploaded", "/Users/r___/requester/Private/Documents", true);
    readableNode("picked", "/Users/r___/requester/Private/Documents", true);
    draftLinks("uploaded", "picked");

    List<RequestFile> selected = select(List.of("uploaded")).getFiles();

    assertTrue("an upload is moved", selected.get(0).isMovable());
    assertFalse("a document picked from a drive is copied", selected.get(1).isMovable());
    assertFalse(select(null).getFiles().get(0).isMovable());
  }

  /**
   * An attachment the processes placed in the draft's own folder, the copy of
   * a process form, is kept even when the user can't read it; one in another
   * draft's folder is not trusted. Mutation: drop the folder exemption, or
   * compare the folder loosely, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsKeepsWhatTheProcessesPlacedInTheDraftFolder() throws Exception {
    mockRequesterSessions();
    unreadableNode("form", DRAFT_FOLDER);
    unreadableNode("otherForm", DRIVE_HOME + "/workdraft/51");
    draftLinks("form", "otherForm");

    RequestFiles selected = select(List.of());

    assertEquals(List.of("form"), fileIds(selected));
    assertEquals(1, selected.getUnavailableCount());
  }

  /**
   * The draft of a process with no space has its folder in the requester's
   * Public folder, where the files the processes placed are kept. Mutation:
   * look in the spaces' drives only and this test fails.
   */
  @Test
  public void selectRequestAttachmentsKeepsWhatIsInTheDraftFolderOfAPublicFolder() throws Exception {
    mockRequesterSessions();
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(PROJECT_ID)).thenReturn(null);
    DriveData personalDrive = new DriveData();
    personalDrive.setHomePath("/Users/r___/requester/Private");
    when(manageDriveService.getUserDrive("requester")).thenReturn(personalDrive);
    unreadableNode("form", "/Users/r___/requester/Public/workdraft/" + DRAFT_ID);
    draftLinks("form");

    assertEquals(List.of("form"), fileIds(select(List.of())));
  }

  /**
   * A draft attachment the draft's process holds is taken without the
   * requester's read, and copied whatever the client says and the requester may
   * do: it never leaves its place. Mutation: ask for the read, trust the
   * uploaded ids, or read another process's links, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsCopiesWhatTheProcessHoldsWithoutTheRequesterCheck() throws Exception {
    mockRequesterSessions();
    unreadableNode("form", "/Users/e___/editor/Private/Documents/Shared");
    readableNode("shared", "/Users/r___/requester/Private/Documents", true);
    links(WORKFLOW_ID, "workflow", "form", "shared");
    draftLinks("form", "shared");

    RequestFiles selected = select(List.of("form", "shared"));

    assertEquals(List.of("form", "shared"), fileIds(selected));
    for (RequestFile file : selected.getFiles()) {
      assertTrue(file.isProcessDocument());
      assertFalse(file.isMovable());
    }
    assertNull("the name of a file the requester may not read isn't told", selected.getFiles().get(0).getTitle());
  }

  /**
   * A shortcut picked from a drive is linked where it is, neither moved nor
   * copied: a shortcut isn't referenceable, so the platform's session can't
   * resolve it by UUID. Mutation: let the failed lookup drop it and this test
   * fails.
   */
  @Test
  public void moveLinksAShortcutInPlace() throws Exception {
    mockRequesterSessions();
    Workspace workspace = mockEntityFolder("task", TASK_ID);
    when(systemSession.getNodeByUUID("shortcut")).thenThrow(new UnsupportedRepositoryOperationException("not referenceable"));
    Attachment shortcut = attachment("shortcut");
    shortcut.setEXoDrive(true);

    processesAttachmentService.moveAttachmentsToEntity(new ArrayList<>(List.of(shortcut)),
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       TASK_ID,
                                                       "task",
                                                       PROJECT_ID);

    verify(attachmentService).linkAttachmentToEntity(REQUESTER_ID, TASK_ID, "task", "shortcut");
    verify(workspace, never()).move(anyString(), anyString());
    verify(workspace, never()).copy(anyString(), anyString());
  }

  /**
   * On a process update, an attachment already linked to the process that the
   * editor can't read, another editor's drive pick, is left as it is and not
   * moved; one that isn't linked refuses the update, as on a creation, where
   * nothing is linked yet. Mutation: drop the linked exemption, or apply it to
   * every attachment, and this test fails.
   */
  @Test
  public void selectProcessAttachmentsLeavesAnUnreadableLinkedAttachmentAsItIs() throws Exception {
    mockRequesterSessions();
    unreadableNode("othersPick", "/Users/o___/other/Private/Documents");
    readableNode("uploaded", "/Users/r___/requester/Private/Documents", true);
    unreadableNode("foreign", "/Groups/spaces/secret/Documents");
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow")).thenReturn(attachments("othersPick"));

    Attachment[] selected = processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                                WORKFLOW_ID,
                                                                                PROJECT_ID,
                                                                                new Attachment[] { attachment("othersPick"),
                                                                                    attachment("uploaded") });

    assertEquals(Collections.singletonList("uploaded"), ids(Arrays.asList(selected)));
    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          new Attachment[] { attachment("foreign") }));
    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                          0,
                                                                          0,
                                                                          new Attachment[] { attachment("othersPick") }));
  }

  /**
   * On a process update, what the client sends back that is already linked to
   * the process, a drive pick's original in the editor's drive that the editor
   * may remove, sent without the drive-pick flag, or a document in the process
   * folder, is neither linked again, nor moved, nor copied, while an attachment
   * that isn't linked yet is still linked and moved. The selection goes through
   * the link as the process storage passes it. Mutation: select the linked
   * attachments again and this test fails on their link; leave every sent
   * attachment out on an update and it fails on the new one's link.
   */
  @Test
  public void selectProcessAttachmentsLeavesAnAlreadyLinkedAttachmentAsItIs() throws Exception {
    mockRequesterSessions();
    Workspace workspace = mockEntityFolder("workflow", WORKFLOW_ID);
    String editorDocuments = "/Users/r___/requester/Private/Documents";
    String processFolder = DRIVE_HOME + "/workflow/" + WORKFLOW_ID;
    readableNode("original", editorDocuments, true);
    sourceNode(systemSession, "original", folder(editorDocuments));
    readableNode("processForm", processFolder, true);
    sourceNode(systemSession, "processForm", folder(processFolder));
    readableNode("uploaded", editorDocuments, true);
    sourceNode(systemSession, "uploaded", folder(editorDocuments));
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow")).thenReturn(attachments("original",
                                                                                                                 "processForm"));

    Attachment[] selected = processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                                WORKFLOW_ID,
                                                                                PROJECT_ID,
                                                                                new Attachment[] { attachment("original"),
                                                                                    attachment("processForm"),
                                                                                    attachment("uploaded") });
    processesAttachmentService.linkAttachmentsToEntity(selected, REQUESTER_ID, WORKFLOW_ID, "workflow", PROJECT_ID);

    for (String linkedId : Arrays.asList("original", "processForm")) {
      verify(attachmentService, never()).linkAttachmentToEntity(REQUESTER_ID, WORKFLOW_ID, "workflow", linkedId);
      verify(workspace, never()).move(eq("/source/" + linkedId), anyString());
      verify(workspace, never()).copy(eq("/source/" + linkedId), anyString());
    }
    verify(attachmentService).linkAttachmentToEntity(REQUESTER_ID, WORKFLOW_ID, "workflow", "uploaded");
    verify(workspace).move("/source/uploaded", processFolder + "/uploaded");
    assertEquals(Collections.singletonList("uploaded"), ids(Arrays.asList(selected)));
  }

  /**
   * A process to create has no attachment list yet, and the attachment service
   * refuses an entity id of 0: the selection doesn't ask for one, and a
   * readable attachment sent with a new process is selected. Mutation: read
   * the process's attachment list whatever its id and this test fails.
   */
  @Test
  public void selectProcessAttachmentsReadsNoAttachmentListOnACreation() throws Exception {
    mockRequesterSessions();
    readableNode("uploaded", "/Users/r___/requester/Private/Documents", true);
    when(attachmentService.getAttachmentsByEntity(anyLong(),
                                                  eq(0L),
                                                  anyString())).thenThrow(new IllegalArgumentException("Entity Id should be positive"));

    Attachment[] selected = processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                                0,
                                                                                0,
                                                                                new Attachment[] { attachment("uploaded") });

    assertEquals(Collections.singletonList("uploaded"), ids(Arrays.asList(selected)));
    assertFalse(selected[0].isEXoDrive());
  }

  /**
   * What the processes placed in the process folder of the process space's
   * drive is kept without a read check. Mutation: look for the entity's
   * folder in the process space's drive no more and this test fails.
   */
  @Test
  public void selectProcessAttachmentsKeepsWhatTheProcessesPlacedInTheProcessFolder() throws Exception {
    mockRequesterSessions();
    unreadableNode("processForm", DRIVE_HOME + "/workflow/" + WORKFLOW_ID);

    Attachment[] selected = processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                                WORKFLOW_ID,
                                                                                PROJECT_ID,
                                                                                new Attachment[] { attachment("processForm") });

    assertEquals(Collections.singletonList("processForm"), ids(Arrays.asList(selected)));
    assertFalse(selected[0].isEXoDrive());
  }

  /**
   * A draft's folder stays in the drive of the space its process was in when
   * the draft was saved: after a space move, what the processes placed there
   * is kept, while a folder of another draft or entity there, or one that only
   * looks like a draft's folder outside the root of a space's drive, isn't.
   * Only a draft's folder is looked for in another space's drive. Mutation:
   * look in the current drive only, accept any group, drop the draft or the
   * folder name check, or look for a process folder too, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsKeepsWhatTheProcessesPlacedInTheDraftFolderBeforeASpaceMove() throws Exception {
    mockRequesterSessions();
    when(spaceService.getSpaceByGroupId("/spaces/old")).thenReturn(new Space());
    unreadableNode("oldForm", "/Groups/spaces/old/Documents/workdraft/" + DRAFT_ID);
    draftLinks("oldForm");

    assertEquals(List.of("oldForm"), fileIds(select(List.of())));

    List<String> otherFolders = Arrays.asList("/Groups/spaces/old/Documents/workdraft/51",
                                              "/Groups/spaces/old/Documents/task/" + DRAFT_ID,
                                              "/Groups/spaces/hr/Documents/sub/Documents/workdraft/" + DRAFT_ID,
                                              "/Groups/platform/users/Documents/workdraft/" + DRAFT_ID);
    for (int i = 0; i < otherFolders.size(); i++) {
      String id = "other" + i;
      unreadableNode(id, otherFolders.get(i));
      draftLinks(id);
      assertEquals(otherFolders.get(i), List.of(), fileIds(select(List.of())));
    }
    unreadableNode("oldProcessForm", "/Groups/spaces/old/Documents/workflow/" + WORKFLOW_ID);
    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          new Attachment[] { attachment("oldProcessForm") }));
  }

  /**
   * A shortcut isn't referenceable, so only a lookup by identifier finds it:
   * a readable shortcut is selected on a process update. Mutation: look either
   * session's node up by UUID and this test fails.
   */
  @Test
  public void selectAttachmentsTakesAReadableShortcut() throws Exception {
    mockRequesterSessions();
    readableNode("shortcut", "/Users/r___/requester/Private/Documents/Shared", false);
    UnsupportedRepositoryOperationException notReferenceable = new UnsupportedRepositoryOperationException("not referenceable");
    when(systemSession.getNodeByUUID("shortcut")).thenThrow(notReferenceable);
    when(requesterSession.getNodeByUUID("shortcut")).thenThrow(notReferenceable);

    Attachment[] updated = processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                               WORKFLOW_ID,
                                                                               PROJECT_ID,
                                                                               new Attachment[] { attachment("shortcut") });

    assertEquals(Collections.singletonList("shortcut"), ids(Arrays.asList(updated)));
  }

  /**
   * Only a denied or missing node counts as unreadable: another repository
   * error fails the selection instead of passing for a refusal. Mutation:
   * count every repository error as unreadable and this test fails.
   */
  @Test
  public void selectProcessAttachmentsFailsOnARepositoryError() throws Exception {
    mockRequesterSessions();
    systemNode("broken", "/Groups/spaces/hr/Documents");
    when(requesterSession.getNodeByIdentifier("broken")).thenThrow(new RepositoryException("broken"));

    assertThrows(IllegalStateException.class,
                 () -> processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          new Attachment[] { attachment("broken") }));
  }

  /**
   * A move removes the source folder only when it is the folder the processes
   * keep for the source entity in the process drive, never the folder a
   * user's document came from, nor a folder of the same names in another
   * drive or of another draft. Mutation: remove any source folder, or none, or
   * compare the folder's names only, and this test fails.
   */
  @Test
  public void moveRemovesOnlyTheSourceEntityFolder() throws Exception {
    Session session = mock(Session.class);
    Workspace workspace = mock(Workspace.class);
    when(session.getWorkspace()).thenReturn(workspace);
    UTILS.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(session);
    ProjectDto projectDto = new ProjectDto();
    projectDto.setId(PROJECT_ID);
    projectDto.setManager(new HashSet<>(Collections.singletonList("manager:" + SPACE_GROUP)));
    projectDto.setParticipator(new HashSet<>(Collections.singletonList("member:" + SPACE_GROUP)));
    when(projectService.getProject(PROJECT_ID)).thenReturn(projectDto);
    Space space = new Space();
    space.setGroupId(SPACE_GROUP);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(PROJECT_ID)).thenReturn(space);
    DriveData driveData = new DriveData();
    driveData.setHomePath(DRIVE_HOME);
    driveData.setName("spaces.hr");
    when(manageDriveService.getGroupDrive(SPACE_GROUP)).thenReturn(driveData);
    Node rootNode = mock(Node.class);
    when(rootNode.getPath()).thenReturn(DRIVE_HOME);
    when(rootNode.hasNode("task")).thenReturn(true);
    when(rootNode.getNode("task")).thenReturn(rootNode);
    when(rootNode.hasNode("9")).thenReturn(true);
    ExtendedNode destNode = mock(ExtendedNode.class);
    when(destNode.getPath()).thenReturn(DRIVE_HOME + "/task/9");
    UTILS.when(() -> Utils.getParentFolderNode(session,
                                               manageDriveService,
                                               nodeHierarchyCreator,
                                               nodeFinder,
                                               "spaces.hr",
                                               "task/9")).thenReturn(destNode);
    when(session.getItem(any())).thenAnswer(invocation -> DRIVE_HOME.equals(invocation.getArgument(0)) ? rootNode
                                                                                                         : mock(Node.class));

    Node documentsFolder = folder("/Users/r___/requester/Private/Documents");
    sourceNode(session, "upload", documentsFolder);
    processesAttachmentService.moveAttachmentsToEntity(attachments("upload"),
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       9L,
                                                       "task",
                                                       PROJECT_ID);
    verify(workspace).move("/source/upload", DRIVE_HOME + "/task/9/upload");
    verify(documentsFolder, never()).remove();

    Node sameNameFolder = folder("/Groups/spaces/sales/Documents/workdraft/" + DRAFT_ID);
    sourceNode(session, "named", sameNameFolder);
    processesAttachmentService.moveAttachmentsToEntity(attachments("named"),
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       9L,
                                                       "task",
                                                       PROJECT_ID);
    verify(workspace).move("/source/named", DRIVE_HOME + "/task/9/named");
    verify(sameNameFolder, never()).remove();

    Node otherDraftFolder = folder(DRIVE_HOME + "/workdraft/51");
    sourceNode(session, "otherDraft", otherDraftFolder);
    processesAttachmentService.moveAttachmentsToEntity(attachments("otherDraft"),
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       9L,
                                                       "task",
                                                       PROJECT_ID);
    verify(workspace).move("/source/otherDraft", DRIVE_HOME + "/task/9/otherDraft");
    verify(otherDraftFolder, never()).remove();

    Node draftFolder = folder(DRAFT_FOLDER);
    sourceNode(session, "form", draftFolder);
    processesAttachmentService.moveAttachmentsToEntity(attachments("form"),
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       9L,
                                                       "task",
                                                       PROJECT_ID);
    verify(workspace).move("/source/form", DRIVE_HOME + "/task/9/form");
    verify(draftFolder).remove();
  }

  private void mockRequesterSessions() throws Exception {
    org.exoplatform.social.core.identity.model.Identity requester =
                                                                  mock(org.exoplatform.social.core.identity.model.Identity.class);
    when(requester.getRemoteId()).thenReturn("requester");
    when(identityManager.getIdentity(String.valueOf(REQUESTER_ID))).thenReturn(requester);
    Identity requesterAclIdentity = new Identity("requester");
    when(userACL.getUserIdentity("requester")).thenReturn(requesterAclIdentity);
    ConversationState requesterState = mock(ConversationState.class);
    when(requesterState.getIdentity()).thenReturn(requesterAclIdentity);
    CONVERSATION_STATE.when(ConversationState::getCurrent).thenReturn(requesterState);
    requesterSession = mock(ExtendedSession.class);
    SessionProvider requesterSessionProvider = mock(SessionProvider.class);
    ManageableRepository repository = mock(ManageableRepository.class);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    UTILS.when(() -> Utils.getCurrentWorkspace(repositoryService)).thenReturn(WORKSPACE);
    when(requesterSessionProvider.getSession(WORKSPACE, repository)).thenReturn(requesterSession);
    UTILS.when(() -> Utils.getUserSessionProvider(repositoryService, requesterAclIdentity)).thenReturn(requesterSessionProvider);
    systemSession = mock(ExtendedSession.class);
    UTILS.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(systemSession);
    Space space = new Space();
    space.setGroupId(SPACE_GROUP);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(PROJECT_ID)).thenReturn(space);
    when(spaceService.getSpaceByGroupId(SPACE_GROUP)).thenReturn(space);
    DriveData driveData = new DriveData();
    driveData.setHomePath(DRIVE_HOME);
    when(manageDriveService.getGroupDrive(SPACE_GROUP)).thenReturn(driveData);
    DriveData groupDriveTemplate = new DriveData();
    groupDriveTemplate.setHomePath("/Groups${groupId}/Documents");
    when(manageDriveService.getGroupDriveTemplate()).thenReturn(groupDriveTemplate);
  }

  /**
   * Lets the platform's session move or copy a node into an entity's folder
   * in the process space's drive, after {@link #mockRequesterSessions()}.
   *
   * @return the workspace that moves and copies
   */
  private Workspace mockEntityFolder(String entityType, long entityId) throws Exception {
    ProjectDto projectDto = new ProjectDto();
    projectDto.setId(PROJECT_ID);
    projectDto.setManager(new HashSet<>(Collections.singletonList("manager:" + SPACE_GROUP)));
    projectDto.setParticipator(new HashSet<>(Collections.singletonList("member:" + SPACE_GROUP)));
    when(projectService.getProject(PROJECT_ID)).thenReturn(projectDto);
    Node rootNode = mock(Node.class);
    when(rootNode.getPath()).thenReturn(DRIVE_HOME);
    when(rootNode.hasNode(entityType)).thenReturn(true);
    when(rootNode.getNode(entityType)).thenReturn(rootNode);
    when(rootNode.hasNode(String.valueOf(entityId))).thenReturn(true);
    when(systemSession.getItem(any())).thenAnswer(invocation -> DRIVE_HOME.equals(invocation.getArgument(0)) ? rootNode
                                                                                                               : mock(Node.class));
    ExtendedNode entityFolder = mock(ExtendedNode.class);
    when(entityFolder.getPath()).thenReturn(DRIVE_HOME + "/" + entityType + "/" + entityId);
    UTILS.when(() -> Utils.getParentFolderNode(systemSession,
                                               manageDriveService,
                                               nodeHierarchyCreator,
                                               nodeFinder,
                                               null,
                                               entityType + "/" + entityId))
         .thenReturn(entityFolder);
    Workspace workspace = mock(Workspace.class);
    when(systemSession.getWorkspace()).thenReturn(workspace);
    return workspace;
  }

  private void readableNode(String id, String parentPath, boolean removable) throws Exception {
    systemNode(id, parentPath);
    ExtendedNode node = mock(ExtendedNode.class);
    if (!removable) {
      doThrow(new AccessControlException("no remove")).when(node).checkPermission(PermissionType.REMOVE);
    }
    when(requesterSession.getNodeByIdentifier(id)).thenReturn(node);
    file(id, new LinkedFile("title of " + id, null, true, true, true, removable, null));
  }

  private void unreadableNode(String id, String parentPath) throws Exception {
    systemNode(id, parentPath);
    when(requesterSession.getNodeByIdentifier(id)).thenThrow(new AccessDeniedException("no read"));
    file(id, new LinkedFile(null, null, true, true, false, false, null));
  }

  private void file(String id, LinkedFile file) throws Exception {
    when(requestFileReader.read(id, "requester")).thenReturn(file);
  }

  /** Adds a file to the draft's folder, in the request's space, copied from a space, 0 for none */
  private void draftCopy(String id, long originSpaceId) throws Exception {
    systemNode(id, DRIVE_HOME + "/workdraft/" + DRAFT_ID);
    file(id, new LinkedFile(id, null, true, true, true, true, space(REQUEST_SPACE_ID)));
    when(requestFileReader.exists(id)).thenReturn(true);
    recordedOrigins.put(id, originSpaceId);
    when(origins.getOrigins(DRAFT_ID)).thenReturn(recordedOrigins);
    if (originSpaceId > 0) {
      when(spaceService.getSpaceById(String.valueOf(originSpaceId))).thenReturn(space(originSpaceId));
    }
  }

  private void moveOut(String id, Space space) throws Exception {
    systemNode(id, "/Users/requester/Private");
    file(id, new LinkedFile(id, null, true, true, true, true, space));
  }

  /** A document the requester reads, in a space's drive */
  private void keptNode(String id, long spaceId) throws Exception {
    readableNode(id, "/Groups/spaces/space" + spaceId + "/Documents", false);
    file(id, new LinkedFile("title of " + id, null, true, true, true, false, space(spaceId)));
  }

  /** Has these spaces, and no other, keep their documents inside; the requester is a member of none */
  private void keepInside(long... spaceIds) throws Exception {
    spaceService.getSpaceByGroupId(SPACE_GROUP).setId(String.valueOf(REQUEST_SPACE_ID));
    for (long spaceId : spaceIds) {
      SpaceSecuritySettings settings = mock(SpaceSecuritySettings.class);
      when(spaceSecurityService.getSettings(spaceId)).thenReturn(settings);
      when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(true);
    }
  }

  private static Space space(long id) {
    Space space = new Space();
    space.setId(String.valueOf(id));
    return space;
  }

  private void draftLinks(String... ids) {
    links(DRAFT_ID, "workdraft", ids);
  }

  /** Links files to an entity, listed as ecms lists them, the last attached first */
  private void links(long entityId, String entityType, String... ids) {
    List<AttachmentLink> links = new ArrayList<>(Arrays.stream(ids).map(id -> new AttachmentLink(1L, id, entityId, entityType)).toList());
    Collections.reverse(links);
    when(attachmentService.getEntityAttachmentLinks(entityId, entityType)).thenReturn(links);
  }

  private RequestFiles select(List<String> uploadedIds) throws Exception {
    return processesAttachmentService.selectRequestAttachments(REQUESTER_ID, DRAFT_ID, WORKFLOW_ID, PROJECT_ID, uploadedIds);
  }

  private List<String> fileIds(RequestFiles files) {
    return files.getFiles().stream().map(RequestFile::getId).toList();
  }

  private void systemNode(String id, String parentPath) throws Exception {
    Node parent = pathNode(parentPath);
    ExtendedNode node = mock(ExtendedNode.class);
    when(node.getParent()).thenReturn(parent);
    when(systemSession.getNodeByIdentifier(id)).thenReturn(node);
  }

  private Node pathNode(String path) throws Exception {
    Node node = mock(Node.class);
    when(node.getPath()).thenReturn(path);
    if ("/".equals(path)) {
      when(node.getName()).thenReturn("");
      when(node.getParent()).thenThrow(new ItemNotFoundException("root"));
    } else {
      String parentPath = path.substring(0, path.lastIndexOf('/'));
      Node parent = pathNode(parentPath.isEmpty() ? "/" : parentPath);
      when(node.getName()).thenReturn(path.substring(path.lastIndexOf('/') + 1));
      when(node.getParent()).thenReturn(parent);
    }
    return node;
  }

  private Node folder(String path) throws Exception {
    Node folder = mock(Node.class);
    when(folder.getPath()).thenReturn(path);
    when(folder.getName()).thenReturn(path.substring(path.lastIndexOf('/') + 1));
    NodeType folderType = mock(NodeType.class);
    when(folderType.isNodeType(NodetypeConstant.NT_FOLDER)).thenReturn(true);
    when(folder.getPrimaryNodeType()).thenReturn(folderType);
    return folder;
  }

  private void sourceNode(Session session, String id, Node parent) throws Exception {
    Node node = mock(Node.class);
    when(node.getName()).thenReturn(id);
    when(node.getPath()).thenReturn("/source/" + id);
    when(node.getParent()).thenReturn(parent);
    when(session.getNodeByUUID(id)).thenReturn(node);
  }

  private List<Attachment> attachments(String... ids) {
    return Arrays.stream(ids).map(this::attachment).collect(Collectors.toCollection(ArrayList::new));
  }

  private Attachment attachment(String id) {
    Attachment attachment = new Attachment();
    attachment.setId(id);
    return attachment;
  }

  private List<String> ids(List<Attachment> attachments) {
    return attachments.stream().map(Attachment::getId).collect(Collectors.toList());
  }

  /**
   * A request's folder gives the space's own group its ALL entry, whatever the
   * participants of its task project: a project several processes share may
   * have only users, or none, as participants. Mutation: take the group from
   * the project's first participant again and the user-only case grants the
   * user, the empty case throws.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  @SuppressWarnings("unchecked")
  public void aRequestFolderGrantsTheSpaceGroupWhateverTheProjectParticipants() throws Exception {
    org.exoplatform.social.core.identity.model.Identity requester = new org.exoplatform.social.core.identity.model.Identity("organization", "jean");
    when(identityManager.getIdentity(String.valueOf(REQUESTER_ID))).thenReturn(requester);
    Space space = new Space();
    space.setGroupId("/spaces/hr");
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(PROJECT_ID)).thenReturn(space);
    Session session = mock(Session.class);
    UTILS.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(session);
    DriveData driveData = new DriveData();
    driveData.setHomePath("/Groups/spaces/hr/Documents");
    when(manageDriveService.getGroupDrive("/spaces/hr")).thenReturn(driveData);
    Node rootNode = mock(Node.class);
    Node entityTypeNode = mock(Node.class);
    ExtendedNode requestFolder = mock(ExtendedNode.class);
    when(session.getItem("/Groups/spaces/hr/Documents")).thenReturn(rootNode);
    when(rootNode.addNode("task", NodetypeConstant.NT_FOLDER)).thenReturn(entityTypeNode);
    when(entityTypeNode.addNode(String.valueOf(TASK_ID), NodetypeConstant.NT_FOLDER)).thenReturn(requestFolder);

    for (Set<String> participators : List.of(Set.of("mary"), Set.<String> of())) {
      ProjectDto project = new ProjectDto();
      project.setId(PROJECT_ID);
      project.setManager(new HashSet<>(Set.of("manager:/spaces/hr")));
      project.setParticipator(new HashSet<>(participators));
      when(projectService.getProject(PROJECT_ID)).thenReturn(project);
      org.mockito.Mockito.clearInvocations(requestFolder);

      processesAttachmentService.moveAttachmentsToEntity(Collections.emptyList(), REQUESTER_ID, DRAFT_ID, "workdraft", TASK_ID, "task", PROJECT_ID);

      org.mockito.ArgumentCaptor<java.util.Map<String, String[]>> permissions = org.mockito.ArgumentCaptor.forClass(java.util.Map.class);
      verify(requestFolder).setPermissions(permissions.capture());
      assertTrue(participators + ": the space group manages the folder", permissions.getValue().containsKey("*:/spaces/hr"));
      assertFalse(participators + ": no user is taken for the group", permissions.getValue().containsKey("*:mary"));
    }
  }

  /**
   * The folder a draft's attachments move into, when its request is created,
   * gives the space's own group its ALL entry whatever the participants of the
   * task project, as the empty request folder does. Mutation: take the group
   * from the project's first participant again in the move and the user-only
   * case grants the user, the empty case throws.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  @SuppressWarnings("unchecked")
  public void movedDraftAttachmentsGrantTheSpaceGroupWhateverTheProjectParticipants() throws Exception {
    Space space = new Space();
    space.setGroupId("/spaces/hr");
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(PROJECT_ID)).thenReturn(space);
    Session session = mock(Session.class);
    UTILS.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(session);
    DriveData driveData = new DriveData();
    driveData.setName("hr");
    driveData.setHomePath("/Groups/spaces/hr/Documents");
    when(manageDriveService.getGroupDrive("/spaces/hr")).thenReturn(driveData);
    Node rootNode = mock(Node.class);
    Node entityTypeNode = mock(Node.class);
    when(session.getItem("/Groups/spaces/hr/Documents")).thenReturn(rootNode);
    when(rootNode.addNode("task", NodetypeConstant.NT_FOLDER)).thenReturn(entityTypeNode);
    when(session.getNodeByUUID("a1")).thenReturn(mock(Node.class));
    ExtendedNode destNode = mock(ExtendedNode.class);
    UTILS.when(() -> Utils.getParentFolderNode(session, manageDriveService, nodeHierarchyCreator, nodeFinder, "hr", "task/" + TASK_ID))
         .thenReturn(destNode);

    for (Set<String> participators : List.of(Set.of("mary"), Set.<String> of())) {
      ProjectDto project = new ProjectDto();
      project.setId(PROJECT_ID);
      project.setManager(new HashSet<>(Set.of("manager:/spaces/hr")));
      project.setParticipator(new HashSet<>(participators));
      when(projectService.getProject(PROJECT_ID)).thenReturn(project);
      org.mockito.Mockito.clearInvocations(destNode);
      Attachment attachment = new Attachment();
      attachment.setId("a1");

      processesAttachmentService.moveAttachmentsToEntity(new ArrayList<>(List.of(attachment)),
                                                         REQUESTER_ID,
                                                         DRAFT_ID,
                                                         "workdraft",
                                                         TASK_ID,
                                                         "task",
                                                         PROJECT_ID);

      org.mockito.ArgumentCaptor<java.util.Map<String, String[]>> permissions = org.mockito.ArgumentCaptor.forClass(java.util.Map.class);
      verify(destNode).setPermissions(permissions.capture());
      assertTrue(participators + ": the space group manages the folder", permissions.getValue().containsKey("*:/spaces/hr"));
      assertFalse(participators + ": no user is taken for the group", permissions.getValue().containsKey("*:mary"));
    }
  }

  /**
   * The folders processes creates for a process, a draft and a request, with a
   * document or without, name a user of the process's project only while the
   * project keeps their rights: a manager or a participant named by id who
   * left the space its managers name, or whose memberships can't be read, gets
   * no entry, one who is still a member keeps theirs, and the project's groups
   * too. The memberships are read from the directory, never from the
   * connected users' identities. A project whose managers name no space keeps
   * every named user. Mutation: name every user, name none, read the managers
   * or the participants alone, give the right that can't be checked, or
   * withdraw a user of a project whose managers name no space, and this test
   * fails.
   */
  @Test
  public void theFoldersOfAProcessDontNameAUserWhoLeftItsSpace() throws Exception {
    mockRequesterSessions();
    when(authenticator.createIdentity("mary")).thenReturn(member("mary", SPACE_GROUP, "member"));
    when(authenticator.createIdentity("paul")).thenReturn(member("paul", SPACE_GROUP, "manager"));
    when(authenticator.createIdentity("jack")).thenReturn(member("jack", "/spaces/sales", "member"));
    // A user whose memberships can't be read is given nothing
    when(authenticator.createIdentity("john")).thenThrow(new IllegalStateException("directory"));
    Set<String> spaceManagers = Set.of("manager:" + SPACE_GROUP, "john", "mary");
    Set<String> participators = new LinkedHashSet<>(Arrays.asList("member:" + SPACE_GROUP, "jack", "paul"));

    for (String entityType : Arrays.asList("workflow", "workdraft", "task")) {
      Map<String, String[]> permissions = folderPermissions(entityType, spaceManagers, participators, "document");
      assertFalse(entityType, permissions.containsKey("john"));
      assertFalse(entityType, permissions.containsKey("jack"));
      assertArrayEquals(entityType, PermissionType.ALL, permissions.get("mary"));
      assertArrayEquals(entityType, new String[] { PermissionType.READ }, permissions.get("paul"));
      assertArrayEquals(entityType, PermissionType.ALL, permissions.get("manager:" + SPACE_GROUP));
      assertArrayEquals(entityType, new String[] { PermissionType.READ }, permissions.get("member:" + SPACE_GROUP));
    }
    Map<String, String[]> permissions = folderPermissions("task", spaceManagers, participators);
    assertFalse(permissions.containsKey("john"));
    assertFalse(permissions.containsKey("jack"));
    assertArrayEquals(PermissionType.ALL, permissions.get("mary"));

    permissions = folderPermissions("task", Set.of("john"), participators);
    assertArrayEquals(PermissionType.ALL, permissions.get("john"));
    assertArrayEquals(new String[] { PermissionType.READ }, permissions.get("jack"));
  }

  private Identity member(String user, String group, String type) {
    return new Identity(user, List.of(new MembershipEntry(group, type)));
  }

  /**
   * Moves the attachments of a draft into an entity's folder, which is created
   * even for none.
   *
   * @return the permissions the folder is given
   */
  @SuppressWarnings("unchecked")
  private Map<String, String[]> folderPermissions(String entityType,
                                                  Set<String> managers,
                                                  Set<String> participators,
                                                  String... attachmentIds) throws Exception {
    mockEntityFolder(entityType, TASK_ID);
    ProjectDto project = projectService.getProject(PROJECT_ID);
    project.setManager(managers);
    project.setParticipator(participators);
    for (String id : attachmentIds) {
      sourceNode(systemSession, id, folder(DRAFT_FOLDER));
    }
    // The folder a request without documents gets is the drive's own node
    ExtendedNode createdFolder = mock(ExtendedNode.class);
    Node driveRoot = (Node) systemSession.getItem(DRIVE_HOME);
    when(driveRoot.getNode(String.valueOf(TASK_ID))).thenReturn(createdFolder);
    processesAttachmentService.moveAttachmentsToEntity(attachments(attachmentIds),
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       TASK_ID,
                                                       entityType,
                                                       PROJECT_ID);
    ExtendedNode entityFolder = attachmentIds.length == 0 ? createdFolder
                                                          : (ExtendedNode) Utils.getParentFolderNode(systemSession,
                                                                                                    manageDriveService,
                                                                                                    nodeHierarchyCreator,
                                                                                                    nodeFinder,
                                                                                                    null,
                                                                                                    entityType + "/" + TASK_ID);
    ArgumentCaptor<Map<String, String[]>> permissions = ArgumentCaptor.forClass(Map.class);
    verify(entityFolder).setPermissions(permissions.capture());
    return permissions.getValue();
  }

  /**
   * A process document the user may read is answered as the attachment
   * service lists it for them; one they may not read, which that list holds by
   * its id alone, is read as the platform, with its title, type, size and
   * update date and the user's denied access, and nothing else it holds (no
   * link, author, creation date, version or preview); one that is gone is left
   * out (EXO-94918). Mutation: answer the user's list unchanged, keep the
   * platform's access instead of the user's, keep any other field, or let a
   * gone document fail the list, and this test fails.
   *
   * @throws Exception never, the mocks throw what the test asks
   */
  @Test
  public void theProcessDocumentsAUserCannotReadAreReadAsThePlatform() throws Exception {
    org.exoplatform.services.attachments.model.Permission readable = permission(true);
    org.exoplatform.services.attachments.model.Permission denied = permission(false);
    Attachment open = new Attachment();
    open.setId("open");
    open.setTitle("Guide.docx");
    open.setAcl(readable);
    Attachment hidden = new Attachment();
    hidden.setId("hidden");
    hidden.setAcl(denied);
    Attachment gone = new Attachment();
    gone.setId("gone");
    gone.setAcl(denied);
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, 9L, "workflow")).thenReturn(List.of(open, hidden, gone));
    Session systemSession = mock(Session.class);
    UTILS.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(systemSession);
    UTILS.when(() -> Utils.getCurrentWorkspace(repositoryService)).thenReturn("collaboration");
    Attachment platformRead = new Attachment();
    platformRead.setId("hidden");
    platformRead.setTitle("Form.pdf");
    platformRead.setPath("/Groups/spaces/hr/Documents/Processes/9/form.pdf");
    platformRead.setMimetype("application/pdf");
    platformRead.setSize(878L);
    platformRead.setUpdated("2026-11-22T18:06:00");
    platformRead.setDownloadUrl("/rest/jcr/form.pdf");
    platformRead.setOpenUrl("/portal/dw/documents?documentPreviewId=hidden");
    platformRead.setUpdater("manager");
    platformRead.setVersion("3");
    platformRead.setCreated("2026-11-20T09:00:00");
    platformRead.setPreviewBreadcrumb(new java.util.LinkedHashMap<>(java.util.Map.of("hr", "/Groups/spaces/hr")));
    platformRead.setAcl(permission(true));
    try (org.mockito.MockedStatic<org.exoplatform.services.attachments.utils.EntityBuilder> entityBuilder =
        mockStatic(org.exoplatform.services.attachments.utils.EntityBuilder.class)) {
      entityBuilder.when(() -> org.exoplatform.services.attachments.utils.EntityBuilder.fromAttachmentNode(repositoryService,
                                                                                                           documentService,
                                                                                                           linkManager,
                                                                                                           "collaboration",
                                                                                                           systemSession,
                                                                                                           "hidden"))
                   .thenReturn(platformRead);
      entityBuilder.when(() -> org.exoplatform.services.attachments.utils.EntityBuilder.fromAttachmentNode(repositoryService,
                                                                                                           documentService,
                                                                                                           linkManager,
                                                                                                           "collaboration",
                                                                                                           systemSession,
                                                                                                           "gone"))
                   .thenThrow(new ItemNotFoundException("gone"));

      List<Attachment> documents = processesAttachmentService.getProcessDocuments(REQUESTER_ID, 9L);

      assertEquals(2, documents.size());
      assertEquals(open, documents.get(0));
      Attachment document = documents.get(1);
      assertEquals("Form.pdf", document.getTitle());
      assertEquals("/Groups/spaces/hr/Documents/Processes/9/form.pdf", document.getPath());
      assertEquals("2026-11-22T18:06:00", document.getUpdated());
      assertFalse(document.getAcl().isCanAccess());
      assertEquals(null, document.getDownloadUrl());
      assertEquals(null, document.getOpenUrl());
      assertEquals(null, document.getUpdater());
      assertEquals(null, document.getVersion());
      assertEquals(null, document.getCreated());
      assertEquals(null, document.getPreviewBreadcrumb());
      assertEquals("application/pdf", document.getMimetype());
      assertEquals(878L, document.getSize());
      entityBuilder.verify(() -> org.exoplatform.services.attachments.utils.EntityBuilder.fromAttachmentNode(any(),
                                                                                                             any(),
                                                                                                             any(),
                                                                                                             any(),
                                                                                                             any(),
                                                                                                             eq("open")),
                           never());
    }
  }

  /**
   * Builds a permission that grants or denies every right.
   *
   * @param granted whether the rights are granted
   * @return the permission
   */
  private static org.exoplatform.services.attachments.model.Permission permission(boolean granted) {
    org.exoplatform.services.attachments.model.Permission permission = new org.exoplatform.services.attachments.model.Permission();
    permission.setCanAccess(granted);
    permission.setCanView(granted);
    permission.setCanEdit(granted);
    permission.setCanDetach(granted);
    return permission;
  }

  @Test
  public void moveIntoAnExistingVisibleEntityTypeFolderHidesIt() throws Exception {
    Node workflowFolder = mockFolder(false, true);
    Workspace workspace = mockMoveFixture("workflow", workflowFolder);

    processesAttachmentService.moveAttachmentsToEntity(List.of(newAttachment()), REQUESTER_ID, 1L, "workflow", 12L, "workflow", PROJECT_ID);

    verify(workflowFolder, times(1)).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    verify(workspace, times(1)).move("/src/zz-8416-form.pdf", "/drive/workflow/12/zz-8416-form.pdf");
  }

  @Test
  public void moveIntoAnAlreadyHiddenEntityTypeFolderLeavesItAsItIs() throws Exception {
    Node workflowFolder = mockFolder(true, true);
    Workspace workspace = mockMoveFixture("workflow", workflowFolder);

    processesAttachmentService.moveAttachmentsToEntity(List.of(newAttachment()), REQUESTER_ID, 1L, "workflow", 12L, "workflow", PROJECT_ID);

    verify(workflowFolder, never()).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    verify(workspace, times(1)).move("/src/zz-8416-form.pdf", "/drive/workflow/12/zz-8416-form.pdf");
  }

  @Test
  public void moveIntoAnEntityTypeFolderThatCantBeHiddenStillMovesTheAttachment() throws Exception {
    Node workflowFolder = mockFolder(false, false);
    Workspace workspace = mockMoveFixture("workflow", workflowFolder);

    processesAttachmentService.moveAttachmentsToEntity(List.of(newAttachment()), REQUESTER_ID, 1L, "workflow", 12L, "workflow", PROJECT_ID);

    verify(workflowFolder, never()).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    verify(workspace, times(1)).move("/src/zz-8416-form.pdf", "/drive/workflow/12/zz-8416-form.pdf");
  }

  @Test
  public void folderCreationHidesExistingVisibleEntityFolders() throws Exception {
    Node rootNode = mockSpaceDriveRoot(mock(Session.class));
    Node workflowFolder = mockFolder(false, true);
    ExtendedNode entityFolder = mock(ExtendedNode.class);
    when(entityFolder.canAddMixin(NodetypeConstant.EXO_HIDDENABLE)).thenReturn(true);
    when(rootNode.hasNode("workflow")).thenReturn(true);
    when(rootNode.getNode("workflow")).thenReturn(workflowFolder);
    when(workflowFolder.hasNode("12")).thenReturn(true);
    when(workflowFolder.getNode("12")).thenReturn(entityFolder);

    processesAttachmentService.moveAttachmentsToEntity(Collections.emptyList(), REQUESTER_ID, 1L, "workflow", 12L, "workflow", PROJECT_ID);

    verify(workflowFolder, times(1)).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    verify(entityFolder, times(1)).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    verify(entityFolder, times(1)).setPermissions(any());
    verify(rootNode, never()).addNode(anyString(), anyString());
  }

  @Test
  public void folderCreationCreatesMissingEntityFoldersHidden() throws Exception {
    Node rootNode = mockSpaceDriveRoot(mock(Session.class));
    Node workflowFolder = mock(Node.class);
    ExtendedNode entityFolder = mock(ExtendedNode.class);
    when(rootNode.hasNode("workflow")).thenReturn(false);
    when(rootNode.addNode("workflow", NodetypeConstant.NT_FOLDER)).thenReturn(workflowFolder);
    when(workflowFolder.hasNode("12")).thenReturn(false);
    when(workflowFolder.addNode("12", NodetypeConstant.NT_FOLDER)).thenReturn(entityFolder);

    processesAttachmentService.moveAttachmentsToEntity(Collections.emptyList(), REQUESTER_ID, 1L, "workflow", 12L, "workflow", PROJECT_ID);

    verify(workflowFolder, times(1)).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    verify(entityFolder, times(1)).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    verify(entityFolder, times(1)).setPermissions(any());
  }

  @Test
  public void moveIntoAnExistingVisibleTaskFolderLeavesItVisible() throws Exception {
    Node taskFolder = mockFolder(false, true);
    Workspace workspace = mockMoveFixture("task", taskFolder);

    processesAttachmentService.moveAttachmentsToEntity(List.of(newAttachment()), REQUESTER_ID, 1L, "workdraft", 12L, "task", PROJECT_ID);

    verify(taskFolder, never()).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    verify(workspace, times(1)).move("/src/zz-8416-form.pdf", "/drive/task/12/zz-8416-form.pdf");
  }

  @Test
  public void folderCreationLeavesExistingVisibleTaskFoldersVisible() throws Exception {
    Node rootNode = mockSpaceDriveRoot(mock(Session.class));
    Node taskFolder = mockFolder(false, true);
    ExtendedNode entityFolder = mock(ExtendedNode.class);
    when(entityFolder.canAddMixin(NodetypeConstant.EXO_HIDDENABLE)).thenReturn(true);
    when(rootNode.hasNode("task")).thenReturn(true);
    when(rootNode.getNode("task")).thenReturn(taskFolder);
    when(taskFolder.hasNode("12")).thenReturn(true);
    when(taskFolder.getNode("12")).thenReturn(entityFolder);

    processesAttachmentService.moveAttachmentsToEntity(Collections.emptyList(), REQUESTER_ID, 1L, "workdraft", 12L, "task", PROJECT_ID);

    verify(taskFolder, never()).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    verify(entityFolder, never()).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    verify(entityFolder, times(1)).setPermissions(any());
  }

  /**
   * Mocks a folder that already exists, with or without the hidden mixin, and
   * that may or may not take it.
   */
  private Node mockFolder(boolean hidden, boolean canBeHidden) throws Exception {
    Node folder = mock(Node.class);
    when(folder.isNodeType(NodetypeConstant.EXO_HIDDENABLE)).thenReturn(hidden);
    when(folder.canAddMixin(NodetypeConstant.EXO_HIDDENABLE)).thenReturn(canBeHidden);
    return folder;
  }

  /**
   * Mocks the project, its space and the space's drive, read through the
   * given system session, and returns the drive's root folder.
   */
  private Node mockSpaceDriveRoot(Session session) throws Exception {
    ProjectDto projectDto = new ProjectDto();
    projectDto.setId(PROJECT_ID);
    projectDto.setManager(new HashSet<>(List.of("manager:" + SPACE_GROUP)));
    projectDto.setParticipator(new HashSet<>(List.of("member:" + SPACE_GROUP)));
    when(projectService.getProject(PROJECT_ID)).thenReturn(projectDto);
    Space space = new Space();
    space.setGroupId(SPACE_GROUP);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(PROJECT_ID)).thenReturn(space);
    UTILS.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(session);
    DriveData driveData = new DriveData();
    driveData.setHomePath("/drive");
    driveData.setName("spaces.hr");
    when(manageDriveService.getGroupDrive(SPACE_GROUP)).thenReturn(driveData);
    Node rootNode = mock(Node.class);
    when(rootNode.getPath()).thenReturn("/drive");
    when(session.getItem("/drive")).thenReturn(rootNode);
    return rootNode;
  }

  /**
   * Mocks a move of one uploaded attachment into {@code <type>/12} of the
   * space's drive, whose existing type folder is the given one, and returns
   * the session's workspace.
   */
  private Workspace mockMoveFixture(String type, Node typeFolder) throws Exception {
    Session session = mock(Session.class);
    Node rootNode = mockSpaceDriveRoot(session);
    when(rootNode.hasNode(type)).thenReturn(true);
    when(rootNode.getNode(type)).thenReturn(typeFolder);
    when(typeFolder.hasNode("12")).thenReturn(true);
    Node attachmentNode = mock(Node.class);
    Node sourceFolder = mock(Node.class);
    when(attachmentNode.getName()).thenReturn("zz-8416-form.pdf");
    when(attachmentNode.getPath()).thenReturn("/src/zz-8416-form.pdf");
    when(attachmentNode.getParent()).thenReturn(sourceFolder);
    when(sourceFolder.getPath()).thenReturn("/src");
    when(session.getNodeByUUID("a1")).thenReturn(attachmentNode);
    ExtendedNode destNode = mock(ExtendedNode.class);
    when(destNode.getPath()).thenReturn("/drive/" + type + "/12");
    UTILS.when(() -> Utils.getParentFolderNode(session,
                                               manageDriveService,
                                               nodeHierarchyCreator,
                                               nodeFinder,
                                               "spaces.hr",
                                               type + "/12"))
         .thenReturn(destNode);
    Workspace workspace = mock(Workspace.class);
    when(session.getWorkspace()).thenReturn(workspace);
    when(session.getItem("/drive/" + type + "/12/zz-8416-form.pdf")).thenReturn(mock(Node.class));
    return workspace;
  }

  /**
   * @return an attachment uploaded to the request, not picked from a drive
   */
  private Attachment newAttachment() {
    Attachment attachment = new Attachment();
    attachment.setId("a1");
    return attachment;
  }
}
