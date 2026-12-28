package org.exoplatform.processes.service;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.security.AccessControlException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.PathNotFoundException;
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
import org.exoplatform.processes.model.SkippedAttachment;
import org.exoplatform.processes.model.ProcessPermission;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.cms.documents.security.ArrivalFailureRecord;
import org.exoplatform.services.cms.documents.security.ArrivalFailureRecorder;
import org.exoplatform.services.cms.documents.security.ArrivalOrigin;
import org.exoplatform.services.cms.documents.security.ArrivalOutcome;
import org.exoplatform.services.cms.documents.security.DocumentArrival;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlList;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.service.ProjectService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import io.meeds.social.space.constant.SpaceMembershipStatus;
import io.meeds.social.space.security.exception.ActivityAttachmentRefusedException;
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
  private DocumentArrival            documentArrival;

  @Mock
  private DocumentSpaceGuard         documentSpaceGuard;

  @Mock
  private SpaceSecurityService       spaceSecurityService;

  @Mock
  private ArrivalFailureRecorder     arrivalFailureRecorder;

  @Mock
  private SessionProvider            arrivalSessionProvider;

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

  private static final String        SPACE_DRIVE        = "/Groups/spaces/hr";

  private static final String        TASK_FOLDER        = DRIVE_HOME + "/task/" + TASK_ID;

  private static final String        PERSONAL_DOCUMENTS = "/Users/r___/requester/Private/Documents";

  private static final String        COPY_ID            = "copy";

  private static final String        TASK_FOLDER_ID     = "taskFolder";

  private ExtendedSession            systemSession;

  private ExtendedSession            requesterSession;

  private SessionProvider            requesterSessionProvider;

  /** The requester's identity, the thread's while a request is made */
  private Identity                   requesterAclIdentity;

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
                                                                                    spaceService));
    // The guard's own mock reads every path as outside the space drives: no arrival unless a test says otherwise
    doReturn(documentArrival).when(service).getDocumentArrival();
    doReturn(documentSpaceGuard).when(service).getDocumentSpaceGuard();
    doReturn(spaceSecurityService).when(service).getSpaceSecurityService();
    doReturn(arrivalFailureRecorder).when(service).getArrivalFailureRecorder();
    doReturn(arrivalSessionProvider).when(service).createSystemProvider();
    this.processesAttachmentService = service;
    ConversationState conversationState = mock(ConversationState.class);
    CONVERSATION_STATE.when(() -> ConversationState.getCurrent()).thenReturn(conversationState);
    Identity identity = mock(Identity.class);
    org.exoplatform.social.core.identity.model.Identity userIdentity = mock(org.exoplatform.social.core.identity.model.Identity.class);
    when(conversationState.getIdentity()).thenReturn(identity);
    when(identityManager.getIdentity(any())).thenReturn(userIdentity);
    when(identity.getUserId()).thenReturn("test");
    when(userIdentity.getRemoteId()).thenReturn("test");
    // The requester entries are read as the process grants them, not as the static mock's default answer
    PROCESSES_UTILS.when(() -> ProcessesUtils.isGrantedToMembersOnly(any(), any(), any())).thenCallRealMethod();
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

  @Test
  public void moveAttachmentsToEntity() throws Exception {
    List<Attachment> attachmentList = new ArrayList<>();
    Attachment attachment = new Attachment();
    attachment.setId("1");
    Workspace workspace = mock(Workspace.class);
    ExtendedSession session = mock(ExtendedSession.class);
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
    when(session.getNodeByIdentifier("1")).thenReturn(node);
    when(node.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(true);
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
    ExtendedSession session = mock(ExtendedSession.class);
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
    when(session.getNodeByIdentifier("1")).thenReturn(attachmentNode);
    when(attachmentNode.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(true);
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
      when(session.getNodeByIdentifier("2")).thenReturn(pickedNode);
      when(pickedNode.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(true);
      ExtendedNode copiedNode = mock(ExtendedNode.class);
      when(copiedNode.getName()).thenReturn("picked.pdf");
      when(copiedNode.getIdentifier()).thenReturn("3");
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
    ExtendedSession session = mock(ExtendedSession.class);
    UTILS.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(session);
    ExtendedNode node = mock(ExtendedNode.class);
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
    when(session.getNodeByIdentifier("1")).thenReturn(node);
    when(node.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(true);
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
    when(node.getIdentifier()).thenReturn("2");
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
    when(session.getNodeByIdentifier("2")).thenReturn(node);
    when(node.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(true);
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
   * A form document created for a process, then moved into the process's
   * folder, may be created in a folder of a space keeping its documents
   * inside only when the process is in that space and its requesters are all
   * members of it: a process of another space, or of none, or a requester
   * beyond the space's members refuses it before it exists, naming the
   * folder. A folder of a space that doesn't keep them inside, or of no
   * space, takes it anyway. Mutation: drop the check, compare another space,
   * accept a process with no space, skip the requester rule, or leave a blank
   * path or drive name undecided, and this test fails.
   */
  @Test
  public void createNewFormDocumentIsRefusedInAKeptInsideFolderBeyondTheProcessSpaceOrItsMembers() throws Exception {
    Space hr = space("3", SPACE_GROUP);
    WorkFlow workFlow = new WorkFlow();
    workFlow.setProjectId(PROJECT_ID);
    workFlow.setAcl(new ProcessPermission(true, true, false, false));
    workFlow.setManager(Collections.singleton(SPACE_GROUP));
    ProcessesService processesService = mock(ProcessesService.class);
    COMMONS_UTILS.when(() -> CommonsUtils.getService(ProcessesService.class)).thenReturn(processesService);
    when(processesService.getWorkFlow(WORKFLOW_ID, REQUESTER_ID)).thenReturn(workFlow);
    when(attachmentService.createNewDocument(any(), any(), any(), any(), any())).thenReturn(attachment("created"));
    when(attachmentService.linkAttachmentToEntity(anyLong(), anyLong(), anyString(), anyString()))
        .thenThrow(new IllegalAccessException("not linked here"));
    Session userSession = mock(Session.class);
    UTILS.when(() -> Utils.getSession(sessionProviderService, repositoryService)).thenReturn(userSession);
    ExtendedNode hrFolder = mock(ExtendedNode.class);
    UTILS.when(() -> Utils.getParentFolderNode(userSession, manageDriveService, nodeHierarchyCreator, nodeFinder, "hrDrive", "forms"))
         .thenReturn(hrFolder);
    when(documentSpaceGuard.getDocumentSpace(hrFolder)).thenReturn(hr);
    when(documentSpaceGuard.isDocumentsKeptInside(hr)).thenReturn(true);
    when(documentSpaceGuard.getDocumentIdentifier(hrFolder)).thenReturn("formsFolder");
    ExtendedNode personalFolder = mock(ExtendedNode.class);
    UTILS.when(() -> Utils.getParentFolderNode(userSession, manageDriveService, nodeHierarchyCreator, nodeFinder, "personal", "forms"))
         .thenReturn(personalFolder);

    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(projectService, spaceService, PROJECT_ID)).thenReturn(hr);
    processesAttachmentService.createNewFormDocument(REQUESTER_ID, "form", "forms", "hrDrive", "template", "workflow", WORKFLOW_ID);
    verify(attachmentService, times(1)).createNewDocument(any(), any(), any(), any(), any());

    workFlow.setManager(Set.of(SPACE_GROUP, "/platform/users"));
    assertFormRefused(hr);
    workFlow.setManager(Collections.singleton(SPACE_GROUP));
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(projectService, spaceService, PROJECT_ID))
                   .thenReturn(space("4", "/spaces/sales"));
    assertFormRefused(hr);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(projectService, spaceService, PROJECT_ID)).thenReturn(null);
    assertFormRefused(hr);
    verify(attachmentService, times(1)).createNewDocument(any(), any(), any(), any(), any());

    // The path the client sends while a process is edited, ' ', is the drive's root: it is decided, as a blank drive name is
    UTILS.when(() -> Utils.getParentFolderNode(userSession, manageDriveService, nodeHierarchyCreator, nodeFinder, "hrDrive", " "))
         .thenReturn(hrFolder);
    UTILS.when(() -> Utils.getParentFolderNode(userSession, manageDriveService, nodeHierarchyCreator, nodeFinder, " ", "forms"))
         .thenReturn(hrFolder);
    for (String[] blank : new String[][] { { " ", "hrDrive" }, { "forms", " " } }) {
      assertThrows(DocumentKeptInsideRefusedException.class,
                   () -> processesAttachmentService.createNewFormDocument(REQUESTER_ID,
                                                                          "form",
                                                                          blank[0],
                                                                          blank[1],
                                                                          "template",
                                                                          "workflow",
                                                                          WORKFLOW_ID));
    }
    verify(attachmentService, times(1)).createNewDocument(any(), any(), any(), any(), any());

    processesAttachmentService.createNewFormDocument(REQUESTER_ID, "form", "forms", "personal", "template", "workflow", WORKFLOW_ID);
    when(documentSpaceGuard.isDocumentsKeptInside(hr)).thenReturn(false);
    processesAttachmentService.createNewFormDocument(REQUESTER_ID, "form", "forms", "hrDrive", "template", "workflow", WORKFLOW_ID);
    verify(attachmentService, times(3)).createNewDocument(any(), any(), any(), any(), any());
  }

  private void assertFormRefused(Space space) {
    DocumentKeptInsideRefusedException refusal =
                                               assertThrows(DocumentKeptInsideRefusedException.class,
                                                            () -> processesAttachmentService.createNewFormDocument(REQUESTER_ID,
                                                                                                                   "form",
                                                                                                                   "forms",
                                                                                                                   "hrDrive",
                                                                                                                   "template",
                                                                                                                   "workflow",
                                                                                                                   WORKFLOW_ID));
    assertEquals(space.getSpaceId(), refusal.getSpaceId());
    assertEquals("formsFolder", refusal.getDocumentId());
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
   * A request takes its draft's stored attachments, and the list the client
   * sends only tells which of them were picked from a drive. Mutation: select
   * among the client's list and the foreign attachment is kept, or ignore the
   * client's drive pick and the picked document is moved: this test fails.
   */
  @Test
  public void selectRequestAttachmentsTakesTheDraftsStoredAttachmentsOnly() throws Exception {
    mockRequesterSessions();
    readableNode("picked", "/Users/r___/requester/Private/Documents", true);
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("picked"));
    readableNode("foreign", "/Groups/spaces/secret/Documents", true);
    Attachment pickedFromDrive = attachment("picked");
    pickedFromDrive.setEXoDrive(true);

    List<Attachment> selected = processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                                    DRAFT_ID,
                                                                                    WORKFLOW_ID,
                                                                                    PROJECT_ID,
                                                                                    Arrays.asList(attachment("foreign"),
                                                                                                  pickedFromDrive));

    assertEquals(Collections.singletonList("picked"), ids(selected));
    assertTrue("a document picked from a drive is copied", selected.get(0).isEXoDrive());
  }

  /**
   * A draft attachment the requester can't read through their own session
   * refuses the request, even when the platform's session reads it.
   * Mutation: skip it silently, or read it with the platform's session, and
   * this test fails.
   */
  @Test
  public void selectRequestAttachmentsRefusesAnAttachmentTheRequesterCantRead() throws Exception {
    mockRequesterSessions();
    unreadableNode("secret", "/Groups/spaces/secret/Documents");
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("secret"));

    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                          DRAFT_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          Collections.emptyList()));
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
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("picked"));

    ConversationState otherUserState = mock(ConversationState.class);
    when(otherUserState.getIdentity()).thenReturn(new Identity("test"));
    CONVERSATION_STATE.when(ConversationState::getCurrent).thenReturn(otherUserState);
    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                          DRAFT_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          Collections.emptyList()));
    CONVERSATION_STATE.when(ConversationState::getCurrent).thenReturn(null);
    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                          DRAFT_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          Collections.emptyList()));
    verify(requesterSession, never()).getNodeByIdentifier(any());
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
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("picked"));

    when(userACL.getUserIdentity("requester")).thenReturn(null);
    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                          DRAFT_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          Collections.emptyList()));
    when(identityManager.getIdentity(String.valueOf(REQUESTER_ID))).thenReturn(null);
    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                          DRAFT_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          Collections.emptyList()));
    verify(requesterSession, never()).getNodeByIdentifier(any());
  }

  /**
   * A readable attachment is moved only when the user may remove it and
   * didn't pick it from a drive; otherwise it is copied and stays where it
   * is. Mutation: ignore the remove permission, or the drive pick, and this
   * test fails.
   */
  @Test
  public void selectRequestAttachmentsCopiesWhatTheUserMayNotMove() throws Exception {
    mockRequesterSessions();
    readableNode("uploaded", "/Users/r___/requester/Private/Documents", true);
    readableNode("picked", "/Users/r___/requester/Private/Documents", true);
    readableNode("readOnly", "/Groups/spaces/sales/Documents", false);
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID,
                                                  DRAFT_ID,
                                                  "workdraft")).thenReturn(attachments("uploaded", "picked", "readOnly"));
    Attachment pickedFromDrive = attachment("picked");
    pickedFromDrive.setEXoDrive(true);

    List<Attachment> selected = processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                                    DRAFT_ID,
                                                                                    WORKFLOW_ID,
                                                                                    PROJECT_ID,
                                                                                    Collections.singletonList(pickedFromDrive));

    assertEquals(Arrays.asList("uploaded", "picked", "readOnly"), ids(selected));
    assertFalse("an upload the user may remove is moved", selected.get(0).isEXoDrive());
    assertTrue("a document picked from a drive is copied", selected.get(1).isEXoDrive());
    assertTrue("a document the user may not remove is copied", selected.get(2).isEXoDrive());
  }

  /**
   * An attachment the processes placed in the draft's own folder, the copy of
   * a process form, is kept and moved even when the user can't read it; one
   * in another draft's folder is not trusted. Mutation: drop the folder
   * exemption, or compare the folder loosely, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsKeepsWhatTheProcessesPlacedInTheDraftFolder() throws Exception {
    mockRequesterSessions();
    unreadableNode("form", DRAFT_FOLDER);
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("form"));

    List<Attachment> selected = processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                                    DRAFT_ID,
                                                                                    WORKFLOW_ID,
                                                                                    PROJECT_ID,
                                                                                    Collections.emptyList());

    assertEquals(Collections.singletonList("form"), ids(selected));
    assertFalse(selected.get(0).isEXoDrive());

    unreadableNode("otherForm", DRIVE_HOME + "/workdraft/51");
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("otherForm"));
    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                          DRAFT_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          Collections.emptyList()));
  }

  /**
   * A draft attachment the draft's process holds, such as a shortcut whose
   * draft copy failed, is kept without the requester's read check and marked
   * to be copied; one the process doesn't hold still refuses the request when
   * the requester can't read it. Mutation: drop the exemption, apply it to
   * every draft attachment, mark it to be moved, or read another process's
   * attachment list, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsCopiesWhatTheProcessHoldsWithoutTheRequesterCheck() throws Exception {
    mockRequesterSessions();
    unreadableNode("shortcut", "/Users/e___/editor/Private/Documents/Shared");
    unreadableNode("foreign", "/Groups/spaces/secret/Documents");
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow")).thenReturn(attachments("shortcut"));
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("shortcut"));

    List<Attachment> selected = processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                                    DRAFT_ID,
                                                                                    WORKFLOW_ID,
                                                                                    PROJECT_ID,
                                                                                    Collections.emptyList());

    assertEquals(Collections.singletonList("shortcut"), ids(selected));
    assertTrue(selected.get(0).isEXoDrive());
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("shortcut",
                                                                                                              "foreign"));
    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                          DRAFT_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          Collections.emptyList()));
  }

  /**
   * A draft attachment the draft's process holds is copied even when the
   * requester may read and remove it, or when it sits in the draft's folder,
   * so it never leaves where it is. Mutation: read-check it first and exempt
   * only an unreadable one, look for the draft's folder first, or mark it to
   * be moved, and this test fails.
   */
  @Test
  public void selectRequestAttachmentsCopiesWhatTheProcessHoldsEvenWhenTheRequesterMayMoveIt() throws Exception {
    mockRequesterSessions();
    readableNode("shared", "/Users/r___/requester/Private/Documents", true);
    unreadableNode("inDraftFolder", DRAFT_FOLDER);
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow")).thenReturn(attachments("shared",
                                                                                                                 "inDraftFolder"));
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("shared",
                                                                                                              "inDraftFolder"));

    List<Attachment> selected = processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                                    DRAFT_ID,
                                                                                    WORKFLOW_ID,
                                                                                    PROJECT_ID,
                                                                                    Collections.emptyList());

    assertEquals(Arrays.asList("shared", "inDraftFolder"), ids(selected));
    assertTrue("a process attachment the requester may remove is copied", selected.get(0).isEXoDrive());
    assertTrue("a process attachment in the draft's folder is copied", selected.get(1).isEXoDrive());
  }

  /**
   * A request from a draft that holds a shortcut of its process copies that
   * shortcut as its link node into the request's folder, as any process
   * attachment: the platform's session reads it by its identifier, since a
   * shortcut isn't referenceable and has no UUID, and the request is linked to
   * the copy, read back by its identifier too. The requester can't read the
   * editor's shortcut: the copy arrives for them, from the shortcut's path,
   * and ecms' arrival decides there. The selection goes through
   * the copy to the request as the request storage passes it. Mutation: read the
   * attachment or the copy by UUID and the shortcut is left, the request
   * linked to it; drop the process attachment's exemption and this test fails
   * on the requester's read check.
   */
  @Test
  public void requestFromADraftCopiesAShortcutOfItsProcessAsItsLinkNode() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("shortcut", "/Users/e___/editor/Private/Documents/Shared/report.docx");
    linkNode(copy.source);
    when(systemSession.getNodeByUUID("shortcut")).thenThrow(new UnsupportedRepositoryOperationException("not referenceable"));
    when(copy.sessionCopy.getUUID()).thenThrow(new UnsupportedRepositoryOperationException("not referenceable"));
    when(requesterSession.getNodeByIdentifier("shortcut")).thenThrow(new AccessDeniedException("no read"));
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, origin(copy))).thenReturn(new ArrivalOutcome());
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow")).thenReturn(attachments("shortcut"));
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("shortcut"));

    List<Attachment> selected = processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                                    DRAFT_ID,
                                                                                    WORKFLOW_ID,
                                                                                    PROJECT_ID,
                                                                                    Collections.emptyList());
    processesAttachmentService.moveAttachmentsToEntity(selected,
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       TASK_ID,
                                                       "task",
                                                       PROJECT_ID);

    verify(copy.workspace).copy(copy.sourcePath, copy.copyPath);
    verify(copy.workspace, never()).move(nullable(String.class), nullable(String.class));
    verify(attachmentService).linkAttachmentToEntity(REQUESTER_ID, TASK_ID, "task", COPY_ID);
    verify(attachmentService, never()).linkAttachmentToEntity(REQUESTER_ID, TASK_ID, "task", "shortcut");
    verify(documentArrival).arrive(WORKSPACE, COPY_ID, copy.space, origin(copy));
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
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("oldForm"));

    List<Attachment> selected = processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                                    DRAFT_ID,
                                                                                    WORKFLOW_ID,
                                                                                    PROJECT_ID,
                                                                                    Collections.emptyList());

    assertEquals(Collections.singletonList("oldForm"), ids(selected));
    assertFalse(selected.get(0).isEXoDrive());
    List<String> otherFolders = Arrays.asList("/Groups/spaces/old/Documents/workdraft/51",
                                              "/Groups/spaces/old/Documents/task/" + DRAFT_ID,
                                              "/Groups/spaces/hr/Documents/sub/Documents/workdraft/" + DRAFT_ID,
                                              "/Groups/platform/users/Documents/workdraft/" + DRAFT_ID);
    for (int i = 0; i < otherFolders.size(); i++) {
      String id = "other" + i;
      unreadableNode(id, otherFolders.get(i));
      when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments(id));
      assertThrows(otherFolders.get(i),
                   IllegalAccessException.class,
                   () -> processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                            DRAFT_ID,
                                                                            WORKFLOW_ID,
                                                                            PROJECT_ID,
                                                                            Collections.emptyList()));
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
   * a readable shortcut is selected on a request and on a process update.
   * Mutation: look either session's node up by UUID and this test fails.
   */
  @Test
  public void selectAttachmentsTakesAReadableShortcut() throws Exception {
    mockRequesterSessions();
    linkNode(readableNode("shortcut", "/Users/r___/requester/Private/Documents/Shared", false));
    UnsupportedRepositoryOperationException notReferenceable = new UnsupportedRepositoryOperationException("not referenceable");
    when(systemSession.getNodeByUUID("shortcut")).thenThrow(notReferenceable);
    when(requesterSession.getNodeByUUID("shortcut")).thenThrow(notReferenceable);
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("shortcut"));

    List<Attachment> selected = processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                                    DRAFT_ID,
                                                                                    WORKFLOW_ID,
                                                                                    PROJECT_ID,
                                                                                    Collections.emptyList());
    Attachment[] updated = processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                               WORKFLOW_ID,
                                                                               PROJECT_ID,
                                                                               new Attachment[] { attachment("shortcut") });

    assertEquals(Collections.singletonList("shortcut"), ids(selected));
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
   * A document the editor's session reads only through the platform
   * administrators' entry refuses the process's save, on a creation and on an
   * update, as one the editor can't read (D-45), while one the editor reads as
   * a member is selected. The node read without that entry is the one the
   * editor's session returned, for the editor's own identity. Mutation: drop
   * the read without the entry, or pass it no identity or another node, and
   * this test fails.
   */
  @Test
  public void selectProcessAttachmentsRefusesADocumentReadOnlyThroughTheAdministratorsEntry() throws Exception {
    mockRequesterSessions();
    administratorsReadNode("adminRead", "/Groups/spaces/secret/Documents", true);
    ExtendedNode memberRead = readableNode("memberRead", DRIVE_HOME, true);

    for (long workflowId : new long[] { 0, WORKFLOW_ID }) {
      assertThrows(IllegalAccessException.class,
                   () -> processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                            workflowId,
                                                                            workflowId == 0 ? 0 : PROJECT_ID,
                                                                            new Attachment[] { attachment("memberRead"),
                                                                                attachment("adminRead") }));
    }
    Attachment[] selected = processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                                WORKFLOW_ID,
                                                                                PROJECT_ID,
                                                                                new Attachment[] { attachment("memberRead") });

    assertEquals(Collections.singletonList("memberRead"), ids(Arrays.asList(selected)));
    verify(documentArrival, times(3)).readsWithoutAdministrators(memberRead, requesterAclIdentity);
  }

  /**
   * A shortcut is decided on its own link node, the node the process holds and
   * moves or copies: a shortcut the editor reads only through the platform
   * administrators' entry refuses the save, whatever its target's list.
   * Mutation: read another node than the one the editor's session returned
   * and this test fails.
   */
  @Test
  public void selectProcessAttachmentsDecidesAShortcutOnItsLinkNode() throws Exception {
    mockRequesterSessions();
    ExtendedNode shortcut = administratorsReadNode("shortcut", "/Users/r___/requester/Private/Documents", true);
    linkNode(shortcut);

    assertThrows(IllegalAccessException.class,
                 () -> processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          new Attachment[] { attachment("shortcut") }));

    when(documentArrival.readsWithoutAdministrators(shortcut, requesterAclIdentity)).thenReturn(true);
    Attachment[] selected = processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                                WORKFLOW_ID,
                                                                                PROJECT_ID,
                                                                                new Attachment[] { attachment("shortcut") });
    assertEquals(Collections.singletonList("shortcut"), ids(Arrays.asList(selected)));
  }

  /**
   * A request's attachments keep the reader rule of the user's own session:
   * the administrators' entry counts there, and the read without it is asked
   * for a process only. Mutation: read without the entry for every entity
   * type and this test fails.
   */
  @Test
  public void selectRequestAttachmentsCountsTheAdministratorsEntry() throws Exception {
    mockRequesterSessions();
    administratorsReadNode("adminRead", "/Groups/spaces/secret/Documents", true);
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("adminRead"));

    List<Attachment> selected = processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                                    DRAFT_ID,
                                                                                    WORKFLOW_ID,
                                                                                    PROJECT_ID,
                                                                                    Collections.emptyList());

    assertEquals(Collections.singletonList("adminRead"), ids(selected));
    verify(documentArrival, never()).readsWithoutAdministrators(any(), nullable(Identity.class));
  }

  /**
   * Only an attachment whose link the attachment service stored is moved or
   * copied: one whose link it refuses, or whose link fails (an access list it
   * can't read), stays where it is, a drive pick included, while the others
   * are linked and moved or copied. Mutation: move or copy every attachment
   * sent, or one whose link failed, and this test fails.
   */
  @Test
  public void linkAttachmentsToEntityMovesOrCopiesOnlyTheStoredLinks() throws Exception {
    mockRequesterSessions();
    Workspace workspace = mockEntityFolder("workflow", WORKFLOW_ID);
    String editorDocuments = "/Users/r___/requester/Private/Documents";
    String processFolder = DRIVE_HOME + "/workflow/" + WORKFLOW_ID;
    for (String id : Arrays.asList("refused", "refusedPick", "failed", "uploaded")) {
      sourceNode(systemSession, id, folder(editorDocuments));
    }
    when(attachmentService.linkAttachmentToEntity(REQUESTER_ID,
                                                  WORKFLOW_ID,
                                                  "workflow",
                                                  "refused")).thenThrow(new ObjectNotFoundException("not readable"));
    when(attachmentService.linkAttachmentToEntity(REQUESTER_ID,
                                                  WORKFLOW_ID,
                                                  "workflow",
                                                  "refusedPick")).thenThrow(new IllegalAccessException("not editable"));
    when(attachmentService.linkAttachmentToEntity(REQUESTER_ID,
                                                  WORKFLOW_ID,
                                                  "workflow",
                                                  "failed")).thenThrow(new IllegalStateException("unreadable access list"));
    Attachment refusedPick = attachment("refusedPick");
    refusedPick.setEXoDrive(true);

    processesAttachmentService.linkAttachmentsToEntity(new Attachment[] { attachment("refused"), refusedPick,
        attachment("failed"), attachment("uploaded") }, REQUESTER_ID, WORKFLOW_ID, "workflow", PROJECT_ID);

    verify(workspace).move("/source/uploaded", processFolder + "/uploaded");
    for (String refusedId : Arrays.asList("refused", "refusedPick", "failed")) {
      verify(workspace, never()).move(eq("/source/" + refusedId), anyString());
      verify(workspace, never()).copy(eq("/source/" + refusedId), anyString());
    }
  }

  /**
   * A document the attachment service refuses to a process because its space
   * keeps its documents inside stays where it is, unlinked, while the others
   * are linked and moved, and the refusal is logged as a refusal, never at
   * ERROR (EXO-93226). Mutant: the refusal left to the catch-all, which logs it
   * at ERROR.
   */
  @Test
  public void aDocumentKeptInsideIsLeftOutOfAProcessWithoutAnError() throws Exception {
    mockRequesterSessions();
    Workspace workspace = mockEntityFolder("workflow", WORKFLOW_ID);
    String processFolder = DRIVE_HOME + "/workflow/" + WORKFLOW_ID;
    for (String id : Arrays.asList("keptInside", "uploaded")) {
      sourceNode(systemSession, id, folder(PERSONAL_DOCUMENTS));
    }
    when(attachmentService.linkAttachmentToEntity(REQUESTER_ID,
                                                  WORKFLOW_ID,
                                                  "workflow",
                                                  "keptInside")).thenThrow(keptInsideRefusal("keptInside"));

    List<ILoggingEvent> events = captureLogs(() -> processesAttachmentService.linkAttachmentsToEntity(new Attachment[] {
        attachment("keptInside"), attachment("uploaded") }, REQUESTER_ID, WORKFLOW_ID, "workflow", PROJECT_ID));

    verify(workspace).move("/source/uploaded", processFolder + "/uploaded");
    verify(workspace, never()).move(eq("/source/keptInside"), anyString());
    verify(workspace, never()).copy(eq("/source/keptInside"), anyString());
    assertRefusalLoggedAsRefusal(events, "keptInside");
  }

  /**
   * A document that the attachment service refuses to link to a request, or
   * to a request draft, because its space keeps its documents inside is left
   * unlinked while the others are linked, and the refusal is logged as a
   * refusal, never at ERROR (EXO-93226). Mutant: the refusal left to the
   * catch-all, which logs it at ERROR.
   */
  @Test
  public void aDocumentKeptInsideIsLeftOutOfARequestWithoutAnError() throws Exception {
    mockRequesterSessions();
    mockEntityFolder("task", TASK_ID);
    for (String id : Arrays.asList("keptInside", "other")) {
      sourceNode(systemSession, id, folder(DRAFT_FOLDER));
    }
    when(attachmentService.linkAttachmentToEntity(REQUESTER_ID,
                                                  TASK_ID,
                                                  "task",
                                                  "keptInside")).thenThrow(keptInsideRefusal("keptInside"));

    List<ILoggingEvent> events = captureLogs(() -> processesAttachmentService.moveAttachmentsToEntity(Arrays.asList(attachment("keptInside"),
                                                                                                                  attachment("other")),
                                                                                                    REQUESTER_ID,
                                                                                                    DRAFT_ID,
                                                                                                    "workdraft",
                                                                                                    TASK_ID,
                                                                                                    "task",
                                                                                                    PROJECT_ID));

    verify(attachmentService).linkAttachmentToEntity(REQUESTER_ID, TASK_ID, "task", "other");
    assertRefusalLoggedAsRefusal(events, "keptInside");
  }

  /**
   * The folders processes creates for a process, a draft and a request, with a
   * document or without, name a user of the process's project only while the
   * project keeps their rights: a manager or a participant named by id who
   * left the space its managers name gets no entry, one who is still a
   * committed member, disabled or not, keeps theirs, and the project's groups
   * too. The rows are read without the enabled filter of
   * SpaceSecurityService#getCommittedMembers, which the mock answers empty. A project
   * whose managers name no space keeps every named user (EXO-93226, row #13).
   * Mutation: name every user, name none, count an invited user, read the managers or the
   * participants alone, or withdraw a user of a project whose managers name
   * no space, and this test fails.
   */
  @Test
  public void theFoldersOfAProcessDontNameAUserWhoLeftItsSpace() throws Exception {
    mockRequesterSessions();
    spaceService.getSpaceByGroupId(SPACE_GROUP).setId("3");
    // Every status row of the user, disabled or not; jack, who left, is invited again
    when(spaceSecurityService.getMemberStatuses(3L, "mary")).thenReturn(Set.of(SpaceMembershipStatus.MEMBER));
    when(spaceSecurityService.getMemberStatuses(3L, "paul")).thenReturn(Set.of(SpaceMembershipStatus.MANAGER));
    when(spaceSecurityService.getMemberStatuses(3L, "jack")).thenReturn(Set.of(SpaceMembershipStatus.INVITED));
    Set<String> spaceManagers = Set.of("manager:" + SPACE_GROUP, "john", "mary");
    Set<String> participators = new LinkedHashSet<>(Arrays.asList("jack", "member:" + SPACE_GROUP, "paul"));

    for (String entityType : Arrays.asList("workflow", "workdraft", "task")) {
      Map<String, String[]> permissions = folderPermissions(entityType, spaceManagers, participators, "document");
      assertFalse(entityType, permissions.containsKey("john"));
      assertFalse(entityType, permissions.containsKey("jack"));
      assertArrayEquals(entityType, PermissionType.ALL, permissions.get("mary"));
      assertArrayEquals(entityType, new String[] { PermissionType.READ }, permissions.get("paul"));
      assertArrayEquals(entityType, PermissionType.ALL, permissions.get("manager:" + SPACE_GROUP));
      assertArrayEquals(entityType, new String[] { PermissionType.READ }, permissions.get("member:" + SPACE_GROUP));
      assertArrayEquals(entityType, PermissionType.ALL, permissions.get("*:" + SPACE_GROUP));
    }
    Map<String, String[]> permissions = folderPermissions("task", spaceManagers, participators);
    assertFalse(permissions.containsKey("john"));
    assertFalse(permissions.containsKey("jack"));
    assertArrayEquals(PermissionType.ALL, permissions.get("mary"));
    assertArrayEquals(PermissionType.ALL, permissions.get("*:" + SPACE_GROUP));

    permissions = folderPermissions("task", Set.of("john"), participators);
    assertArrayEquals(PermissionType.ALL, permissions.get("john"));
    assertArrayEquals(new String[] { PermissionType.READ }, permissions.get("jack"));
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
   * A move removes the source folder only when it is the folder the processes
   * keep for the source entity in the process drive, never the folder a
   * user's document came from, nor a folder of the same names in another
   * drive or of another draft. Mutation: remove any source folder, or none, or
   * compare the folder's names only, and this test fails.
   */
  @Test
  public void moveRemovesOnlyTheSourceEntityFolder() throws Exception {
    ExtendedSession session = mock(ExtendedSession.class);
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

  /**
   * A shortcut the requester attaches from their own drive, not picked from a
   * drive, is moved as its link node: the platform's session reads it by its
   * identifier. Mutation: read it by UUID and it is left where it is.
   */
  @Test
  public void aShortcutIsMovedAsItsLinkNode() throws Exception {
    mockRequesterSessions();
    Workspace workspace = mockEntityFolder("task", TASK_ID);
    linkNode(sourceNode(systemSession, "shortcut", folder(PERSONAL_DOCUMENTS)));
    when(systemSession.getNodeByUUID("shortcut")).thenThrow(new UnsupportedRepositoryOperationException("not referenceable"));

    processesAttachmentService.moveAttachmentsToEntity(attachments("shortcut"),
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       TASK_ID,
                                                       "task",
                                                       PROJECT_ID);

    verify(workspace).move("/source/shortcut", TASK_FOLDER + "/shortcut");
  }

  /**
   * A copy that arrives in the process space's drive from outside it takes the
   * space's access through ecms' arrival helper once it has committed, for the
   * requester, from the source's path, and before the platform's session reads
   * it, so that the session's own writes on the copy start from the list the
   * arrival left; the copy then becomes the attachment. Mutation: drop the
   * arrival, run it once the session has read the copy, or build its origin
   * without the requester or with the copy's path, and this test fails.
   */
  @Test
  public void aCopyArrivingInASpaceDriveTakesItsAccessBeforeTheSessionReadsIt() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("pick", PERSONAL_DOCUMENTS + "/report.docx");
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, origin(copy))).thenReturn(new ArrivalOutcome());

    List<Attachment> attachments = copyToTheRequest("pick");

    InOrder order = inOrder(copy.workspace, documentArrival, systemSession);
    order.verify(copy.workspace).copy(copy.sourcePath, copy.copyPath);
    order.verify(documentArrival).arrive(WORKSPACE, COPY_ID, copy.space, origin(copy));
    order.verify(systemSession).getItem(copy.copyPath);
    assertEquals(Collections.singletonList(COPY_ID), ids(attachments));
    verify(attachmentService).linkAttachmentToEntity(REQUESTER_ID, TASK_ID, "task", COPY_ID);
    verify(copy.arrivalCopy, never()).remove();
    verify(arrivalSessionProvider).close();
  }

  /**
   * A copy whose folder lies in no space by the helper's reading takes no
   * arrival and is kept. Mutation: run the arrival on a null space and the
   * copy is lost to the attachment.
   */
  @Test
  public void aCopyArrivingInNoSpaceIsKeptWithoutAnArrival() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("pick", PERSONAL_DOCUMENTS + "/report.docx");
    when(documentArrival.getArrivalSpace(copy.sourcePath, copy.arrivalFolder)).thenReturn(null);

    List<Attachment> attachments = copyToTheRequest("pick");

    verify(documentArrival, never()).arrive(nullable(String.class), nullable(String.class), nullable(Space.class), nullable(ArrivalOrigin.class));
    assertEquals(Collections.singletonList(COPY_ID), ids(attachments));
    verify(copy.arrivalCopy, never()).remove();
  }

  /**
   * A copy into the request of a document the requester cannot read, an
   * editor's personal document the draft holds for instance, arrives like any
   * other, for the requester, from the source's path: ecms' arrival reads whether they could
   * read it there, and gives a copy of a source they could not read none of
   * the request folder's entries, its creator's removed. Nothing is read with
   * the requester's session here, and the copy is kept as the attachment.
   * Mutation: skip the arrival when the requester cannot read the source, or
   * pass no requester, and this test fails.
   */
  @Test
  public void aCopyOfADocumentTheRequesterCantReadArrivesForTheRequester() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("pick", "/Users/e___/editor/Private/Documents/report.docx");
    when(requesterSession.getNodeByIdentifier("pick")).thenThrow(new AccessDeniedException("no read"));
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, origin(copy))).thenReturn(new ArrivalOutcome());

    List<Attachment> attachments = copyToTheRequest("pick");

    verify(documentArrival).arrive(WORKSPACE, COPY_ID, copy.space, origin(copy));
    verify(requesterSession, never()).getNodeByIdentifier(nullable(String.class));
    assertEquals(Collections.singletonList(COPY_ID), ids(attachments));
    verify(copy.arrivalCopy, never()).remove();
  }

  /**
   * A document an editor picks from a drive outside the process space, linked
   * to the process, is copied into the process's folder for that editor (the
   * thread's user), from the source's path, their read of it deciding the
   * merge as for any copy: the read the link checked counts only for the copy
   * of a process's document into a request (D-42). Mutation: the linked
   * origin for every copy from a process, and this test fails.
   */
  @Test
  public void aDocumentLinkedToTheProcessIsCopiedForItsEditorsRead() throws Exception {
    CopyFixture copy = copyIntoTheEntityFolder("workflow", WORKFLOW_ID, "pick", PERSONAL_DOCUMENTS + "/report.docx");
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, origin(copy))).thenReturn(new ArrivalOutcome());
    Attachment pick = attachment("pick");
    pick.setEXoDrive(true);

    processesAttachmentService.linkAttachmentsToEntity(new Attachment[] { pick }, REQUESTER_ID, WORKFLOW_ID, "workflow", PROJECT_ID);

    verify(documentArrival).arrive(WORKSPACE, COPY_ID, copy.space, origin(copy));
    verify(copy.arrivalCopy, never()).remove();
  }

  /**
   * A process's own document copied into a new request's draft merges the
   * request folder's entries whoever creates the request: an editor linked it
   * to the process, and the link checked their read (D-42). Its arrival names
   * the requester and the source's path, the read marked as checked; nothing
   * is read with the requester's session. Mutation: the copy arriving for the
   * requester's read alone, and this test fails.
   */
  @Test
  public void aProcessDocumentCopiedIntoARequestArrivesAsLinkedByItsEditor() throws Exception {
    CopyFixture copy = copyIntoTheEntityFolder("workdraft", DRAFT_ID, "pick", "/Users/e___/editor/Private/Documents/report.docx");
    ArrivalOrigin linked = ArrivalOrigin.linked(requesterAclIdentity, WORKSPACE, copy.sourcePath);
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, linked)).thenReturn(new ArrivalOutcome());
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow")).thenReturn(attachments("pick"));

    processesAttachmentService.copyAttachmentsToEntity(REQUESTER_ID, WORKFLOW_ID, "workflow", DRAFT_ID, "workdraft", PROJECT_ID);

    verify(documentArrival).arrive(WORKSPACE, COPY_ID, copy.space, linked);
    verify(requesterSession, never()).getNodeByIdentifier(nullable(String.class));
    verify(copy.arrivalCopy, never()).remove();
  }

  /**
   * A new draft copies the list of the process's documents it is given, the
   * one the check decided, and reads no attachment of the process again, so
   * a document linked to the process between the check and the copy is not
   * copied unchecked; each copy arrives as linked by the process's editor
   * (D-42) and is linked to the draft. Mutation: copy the process's
   * attachments as read again, or copy as the requester's read alone, and
   * this test fails.
   */
  @Test
  public void copyAttachmentsToEntityCopiesTheListItIsGivenAndReadsNoProcessAttachment() throws Exception {
    CopyFixture copy = copyIntoTheEntityFolder("workdraft", DRAFT_ID, "pick", "/Users/e___/editor/Private/Documents/report.docx");
    ArrivalOrigin linked = ArrivalOrigin.linked(requesterAclIdentity, WORKSPACE, copy.sourcePath);
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, linked)).thenReturn(new ArrivalOutcome());
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow"))
        .thenReturn(attachments("pick", "linkedSinceTheCheck"));
    List<Attachment> decided = attachments("pick");

    Map<String, Long> copyOrigins = processesAttachmentService.copyAttachmentsToEntity(decided,
                                                                                       REQUESTER_ID,
                                                                                       WORKFLOW_ID,
                                                                                       "workflow",
                                                                                       DRAFT_ID,
                                                                                       "workdraft",
                                                                                       PROJECT_ID);

    assertEquals(Map.of(COPY_ID, 0L), copyOrigins);
    verify(copy.workspace).copy(copy.sourcePath, copy.copyPath);
    verify(systemSession, never()).getNodeByIdentifier("linkedSinceTheCheck");
    verify(attachmentService, never()).getAttachmentsByEntity(anyLong(), anyLong(), nullable(String.class));
    verify(documentArrival).arrive(WORKSPACE, COPY_ID, copy.space, linked);
    verify(attachmentService).linkAttachmentToEntity(REQUESTER_ID, DRAFT_ID, "workdraft", COPY_ID);
  }

  /**
   * A draft's copy records the space its source lies in, read before the copy
   * is made, a shortcut's target's: a source whose space can't be read is not
   * copied, stays its source document in the draft, and records nothing.
   * Mutation: record no origin, record the copy's own drive, or copy a source
   * whose space can't be read, and this test fails.
   */
  @Test
  public void copyAttachmentsToEntityRecordsTheSpaceEachCopysSourceLiesIn() throws Exception {
    CopyFixture copy = copyIntoTheEntityFolder("workdraft", DRAFT_ID, "pick", "/Groups/spaces/open/Documents/form.docx");
    ArrivalOrigin linked = ArrivalOrigin.linked(requesterAclIdentity, WORKSPACE, copy.sourcePath);
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, linked)).thenReturn(new ArrivalOutcome());
    when(documentSpaceGuard.getDocumentSpace(copy.source)).thenReturn(space("5", "/spaces/open"));
    List<Attachment> decided = attachments("pick");

    assertEquals(Map.of(COPY_ID, 5L),
                 processesAttachmentService.copyAttachmentsToEntity(decided,
                                                                    REQUESTER_ID,
                                                                    WORKFLOW_ID,
                                                                    "workflow",
                                                                    DRAFT_ID,
                                                                    "workdraft",
                                                                    PROJECT_ID));
    assertEquals(Collections.singletonList(COPY_ID), ids(decided));

    when(documentSpaceGuard.getDocumentSpace(copy.source)).thenThrow(new RepositoryException("unread"));
    List<Attachment> unread = attachments("pick");
    assertTrue(processesAttachmentService.copyAttachmentsToEntity(unread,
                                                                  REQUESTER_ID,
                                                                  WORKFLOW_ID,
                                                                  "workflow",
                                                                  DRAFT_ID,
                                                                  "workdraft",
                                                                  PROJECT_ID)
                                         .isEmpty());
    assertEquals(Collections.singletonList("pick"), ids(unread));
    verify(copy.workspace, times(1)).copy(copy.sourcePath, copy.copyPath);
  }

  /**
   * A copy outside every space drive, made for a process with no space, takes
   * no arrival and no folder's access: no session is opened for it. Mutation:
   * drop the test of the drive and this test fails.
   */
  @Test
  public void aCopyOutsideEverySpaceDriveKeepsItsAccess() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("pick", PERSONAL_DOCUMENTS + "/form.docx");
    when(documentSpaceGuard.getDriveRootOf(copy.copyPath)).thenReturn(null);

    assertEquals(Collections.singletonList(COPY_ID), ids(copyToTheRequest("pick")));
    verify(arrivalSessionProvider, never()).getSession(nullable(String.class), any());
    verify(documentArrival, never()).arrive(nullable(String.class), nullable(String.class), nullable(Space.class), nullable(ArrivalOrigin.class));
  }

  /**
   * A process's document that names a manager who left the space, copied into
   * a request's draft inside the space's drive, takes the draft folder's
   * access whoever the requester is, one from outside the space included: the
   * folder's entries are saved on the copy, then its own list is removed and
   * saved, before the platform's session reads the copy and before its link,
   * and the process's own document is not written. Mutation: return before
   * that for a source in the drive, drop the entries' write or either save,
   * or swap the two steps, and this test fails.
   */
  @Test
  public void aProcessDocumentCopiedInItsDriveTakesTheRequestFoldersAccess() throws Exception {
    CopyFixture copy = copyInTheDrive("workdraft", DRAFT_ID);
    List<Attachment> decided = attachments("form");

    copyToTheDraft(decided);

    ArgumentCaptor<Map<String, String[]>> written = ArgumentCaptor.captor();
    InOrder order = inOrder(copy.workspace, copy.arrivalCopy, copy.arrivalSession, systemSession, attachmentService);
    order.verify(copy.workspace).copy(copy.sourcePath, copy.copyPath);
    order.verify(copy.arrivalCopy).setPermissions(written.capture());
    order.verify(copy.arrivalSession).save();
    order.verify(copy.arrivalCopy).removeMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
    order.verify(copy.arrivalSession).save();
    order.verify(systemSession).getItem(copy.copyPath);
    order.verify(attachmentService).linkAttachmentToEntity(REQUESTER_ID, DRAFT_ID, "workdraft", COPY_ID);
    assertEquals(Set.of("requester", "*:" + SPACE_GROUP), written.getValue().keySet());
    assertArrayEquals(PermissionType.ALL, written.getValue().get("requester"));
    assertArrayEquals(new String[] { PermissionType.READ }, written.getValue().get("*:" + SPACE_GROUP));
    assertEquals(Collections.singletonList(COPY_ID), ids(decided));
    verify(copy.source, never()).setPermissions(any());
    verify(copy.source, never()).removeMixin(any());
    verify(documentArrival, never()).arrive(nullable(String.class), nullable(String.class), nullable(Space.class), nullable(ArrivalOrigin.class));
    verify(arrivalSessionProvider).close();
  }

  /**
   * A copy in the drive that holds no list of its own already reads its
   * folder's and is not written. Mutation: write it anyway and this test
   * fails.
   */
  @Test
  public void aCopyInItsDriveWithNoListOfItsOwnIsNotWritten() throws Exception {
    CopyFixture copy = copyInTheDrive("workdraft", DRAFT_ID);
    when(copy.arrivalCopy.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)).thenReturn(false);
    List<Attachment> decided = attachments("form");

    copyToTheDraft(decided);

    assertEquals(Collections.singletonList(COPY_ID), ids(decided));
    verify(copy.arrivalCopy, never()).setPermissions(any());
    verify(copy.arrivalSession, never()).save();
  }

  /**
   * Every copy made in the drive takes its folder's access, whoever it is made
   * for: a process's document the draft still holds, which its requester can't
   * read, gives them the request's copy. Mutation: ask that the requester
   * reads the source, and this test fails.
   */
  @Test
  public void aCopyInItsDriveIsGivenToARequesterWhoCantReadItsSource() throws Exception {
    CopyFixture copy = copyInTheDrive("task", TASK_ID);
    when(requesterSession.getNodeByIdentifier("form")).thenThrow(new AccessDeniedException("no read"));

    assertEquals(Collections.singletonList(COPY_ID), ids(copyToTheRequest("form")));
    verify(copy.arrivalCopy).removeMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
    verify(attachmentService).linkAttachmentToEntity(REQUESTER_ID, TASK_ID, "task", COPY_ID);
  }

  /**
   * A node below the copy that holds a list of its own takes its parent's
   * access too, after the copy, and also when the copy holds no list itself.
   * Mutation: handle the copy alone, or return for a copy with no list, and
   * this test fails.
   */
  @Test
  public void aNodeBelowACopyInItsDriveKeepsNoListOfItsOwn() throws Exception {
    CopyFixture copy = copyInTheDrive("workdraft", DRAFT_ID);
    ExtendedNode content = contentWithItsOwnList(copy);

    copyToTheDraft(attachments("form"));

    InOrder order = inOrder(copy.arrivalCopy, content);
    order.verify(copy.arrivalCopy).removeMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
    order.verify(content).setPermissions(any());
    order.verify(content).removeMixin(NodetypeConstant.EXO_PRIVILEGEABLE);

    copy = copyInTheDrive("workdraft", DRAFT_ID);
    when(copy.arrivalCopy.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)).thenReturn(false);
    content = contentWithItsOwnList(copy);

    copyToTheDraft(attachments("form"));

    verify(copy.arrivalCopy, never()).removeMixin(any());
    verify(content).removeMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
  }

  /**
   * A copy kept checked in is checked out before it is written. Mutation:
   * drop the checkout and this test fails.
   */
  @Test
  public void aCheckedInCopyIsCheckedOutBeforeItTakesTheFoldersAccess() throws Exception {
    CopyFixture copy = copyInTheDrive("workdraft", DRAFT_ID);
    when(copy.arrivalCopy.isCheckedOut()).thenReturn(false);

    copyToTheDraft(attachments("form"));

    InOrder order = inOrder(copy.arrivalCopy);
    order.verify(copy.arrivalCopy).checkout();
    order.verify(copy.arrivalCopy).setPermissions(any());
  }

  /**
   * A copy that can't take its folder's access, at either step, is deleted
   * and never linked, the attachment staying its source document; one whose
   * deletion fails too is left, not recorded, since the retry of an arrival
   * keeps its source's list; one that can't be read is left, its id unknown.
   * Mutation: keep the copy when a step fails and this test fails.
   */
  @Test
  public void aCopyThatCantTakeItsFoldersAccessIsDeletedAndNotLinked() throws Exception {
    CopyFixture copy = copyInTheDrive("workdraft", DRAFT_ID);
    doThrow(new RepositoryException("mixin")).when(copy.arrivalCopy).removeMixin(any());
    List<Attachment> decided = attachments("form");
    copyToTheDraft(decided);
    assertEquals(Collections.singletonList("form"), ids(decided));
    verify(copy.arrivalCopy).remove();
    verify(arrivalFailureRecorder, never()).record(any());

    copy = copyInTheDrive("workdraft", DRAFT_ID);
    doThrow(new RepositoryException("locked")).when(copy.arrivalSession).save();
    copyToTheDraft(attachments("form"));
    verify(copy.arrivalCopy).remove();
    verify(arrivalFailureRecorder, never()).record(any());

    copy = copyInTheDrive("workdraft", DRAFT_ID);
    when(copy.arrivalSession.getItem(copy.copyPath)).thenThrow(new RepositoryException("read"));
    copyToTheDraft(attachments("form"));
    verify(copy.arrivalCopy, never()).remove();
    verify(attachmentService, never()).linkAttachmentToEntity(anyLong(), anyLong(), nullable(String.class), eq(COPY_ID));
  }

  /**
   * A requester is outside when the process's space keeps its documents inside
   * and they are not its member: neither alone is enough, nor a process of no
   * space. Mutation: drop either condition and this test fails.
   */
  @Test
  public void aRequesterIsOutsideAProtectedSpaceTheyAreNoMemberOf() throws Exception {
    Space space = new Space();
    space.setId("3");
    space.setGroupId(SPACE_GROUP);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(any(), any(), eq(PROJECT_ID))).thenReturn(space);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(PROJECT_ID)).thenReturn(space);
    org.exoplatform.social.core.identity.model.Identity requester =
                                                                  mock(org.exoplatform.social.core.identity.model.Identity.class);
    when(requester.getRemoteId()).thenReturn("test");
    when(identityManager.getIdentity("5")).thenReturn(requester);
    Identity aclIdentity = mock(Identity.class);
    when(aclIdentity.getUserId()).thenReturn("test");
    when(userACL.getUserIdentity("test")).thenReturn(aclIdentity);

    when(documentSpaceGuard.isDocumentsKeptInside(space)).thenReturn(true);
    assertTrue(processesAttachmentService.isOutsideRequester(REQUESTER_ID, PROJECT_ID));
    when(spaceService.isMember(space, "test")).thenReturn(true);
    assertFalse(processesAttachmentService.isOutsideRequester(REQUESTER_ID, PROJECT_ID));
    when(spaceService.isMember(space, "test")).thenReturn(false);
    when(documentSpaceGuard.isDocumentsKeptInside(space)).thenReturn(false);
    assertFalse(processesAttachmentService.isOutsideRequester(REQUESTER_ID, PROJECT_ID));
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(any(), any(), eq(PROJECT_ID))).thenReturn(null);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(PROJECT_ID)).thenReturn(null);
    assertFalse(processesAttachmentService.isOutsideRequester(REQUESTER_ID, PROJECT_ID));
  }

  /**
   * A copy made from a drive whose name extends the destination drive's, from
   * space hr2 into space hr, comes from another drive and takes the arrival:
   * the drive is compared by path segment. Mutation: compare the source path
   * with the drive root as a plain prefix and the copy takes no arrival, so
   * this test fails.
   */
  @Test
  public void aCopyFromADriveWhoseNameExtendsTheDestinationDriveArrives() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("pick", SPACE_DRIVE + "2/Documents/report.docx");
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, origin(copy))).thenReturn(new ArrivalOutcome());

    List<Attachment> attachments = copyToTheRequest("pick");

    verify(documentArrival).arrive(WORKSPACE, COPY_ID, copy.space, origin(copy));
    assertEquals(Collections.singletonList(COPY_ID), ids(attachments));
    verify(copy.arrivalCopy, never()).remove();
  }

  /**
   * A copy whose arrival fails on any node is deleted by its id through a
   * session of its own, and the attachment stays its source document, linked
   * to the request as for a copy that fails: the platform's session never
   * reads the deleted copy, and the next attachment of the list is still
   * handled. Mutation: keep the copy, or let it become the attachment, and
   * this test fails.
   */
  @Test
  public void aCopyWhoseArrivalFailsIsDeletedAndTheAttachmentStaysItsSource() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("pick", PERSONAL_DOCUMENTS + "/report.docx");
    failArrival(copy);
    sourceNode(systemSession, "upload", folder(PERSONAL_DOCUMENTS));
    Attachment pick = attachment("pick");
    pick.setEXoDrive(true);
    List<Attachment> attachments = new ArrayList<>(Arrays.asList(pick, attachment("upload")));

    processesAttachmentService.moveAttachmentsToEntity(attachments,
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       TASK_ID,
                                                       "task",
                                                       PROJECT_ID);

    InOrder order = inOrder(copy.arrivalCopy, copy.arrivalSession);
    order.verify(copy.arrivalCopy).remove();
    order.verify(copy.arrivalSession).save();
    verify(systemSession, never()).getItem(copy.copyPath);
    verify(attachmentService, never()).getAttachmentById(COPY_ID);
    verify(arrivalFailureRecorder, never()).record(any());
    assertEquals(Arrays.asList("pick", "upload"), ids(attachments));
    verify(attachmentService).linkAttachmentToEntity(REQUESTER_ID, TASK_ID, "task", "pick");
    verify(attachmentService, never()).linkAttachmentToEntity(REQUESTER_ID, TASK_ID, "task", COPY_ID);
    verify(copy.workspace).move("/source/upload", TASK_FOLDER + "/upload");
  }

  /**
   * A copy whose arrival failed and whose deletion fails too keeps what the
   * arrival left and is recorded for the retry, with its drive, its folder,
   * no list, and the requester and the source's path, from which the retry
   * decides again; the attachment stays its source document. Mutation: drop
   * the record, or record it without its origin, and this test fails.
   */
  @Test
  public void aCopyWhoseDeletionFailsIsRecordedForTheRetry() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("pick", PERSONAL_DOCUMENTS + "/report.docx");
    failArrival(copy);
    doThrow(new RepositoryException("locked")).when(copy.arrivalSession).save();

    List<Attachment> attachments = copyToTheRequest("pick");

    verify(arrivalFailureRecorder).record(ArrivalFailureRecord.arrival(COPY_ID, WORKSPACE, SPACE_DRIVE, TASK_FOLDER_ID, null, origin(copy)));
    assertEquals(Collections.singletonList("pick"), ids(attachments));
  }

  /**
   * A copy whose space cannot be read is deleted, and the attachment stays its
   * source document; a copy that cannot be read at all is left as it is, its
   * id unknown, nothing recorded. Mutation: keep the undecided copy, or delete
   * by an unknown id, and this test fails.
   */
  @Test
  public void anUndecidedCopyIsDeletedAndAnUnidentifiedOneLeft() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("pick", PERSONAL_DOCUMENTS + "/report.docx");
    when(documentArrival.getArrivalSpace(copy.sourcePath, copy.arrivalFolder)).thenThrow(new RepositoryException("space"));

    assertEquals(Collections.singletonList("pick"), ids(copyToTheRequest("pick")));
    verify(copy.arrivalCopy).remove();
    verify(copy.arrivalSession).save();

    copy = copyIntoTheRequestFolder("pick", PERSONAL_DOCUMENTS + "/report.docx");
    when(copy.arrivalSession.getItem(copy.copyPath)).thenThrow(new RepositoryException("read"));

    assertEquals(Collections.singletonList("pick"), ids(copyToTheRequest("pick")));
    verify(copy.arrivalSession, never()).getNodeByIdentifier(nullable(String.class));
    verify(copy.arrivalSession, never()).save();
    verify(arrivalFailureRecorder, never()).record(any());
    verify(documentArrival, never()).arrive(nullable(String.class), nullable(String.class), nullable(Space.class), nullable(ArrivalOrigin.class));
  }

  /**
   * A copy whose space cannot be read and whose deletion fails too is
   * recorded for the retry, with its drive, its folder, no list, and the
   * requester and the source's path, from which the retry decides again; the
   * attachment stays its source document. Mutation: record it without its
   * origin, or with another one, and this test fails.
   */
  @Test
  public void anUndecidedCopyWhoseDeletionFailsIsRecordedWithItsOrigin() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("pick", PERSONAL_DOCUMENTS + "/report.docx");
    when(documentArrival.getArrivalSpace(copy.sourcePath, copy.arrivalFolder)).thenThrow(new RepositoryException("space"));
    doThrow(new RepositoryException("locked")).when(copy.arrivalSession).save();

    List<Attachment> attachments = copyToTheRequest("pick");

    verify(arrivalFailureRecorder).record(ArrivalFailureRecord.arrival(COPY_ID, WORKSPACE, SPACE_DRIVE, TASK_FOLDER_ID, null, origin(copy)));
    assertEquals(Collections.singletonList("pick"), ids(attachments));
  }

  /**
   * A copied shortcut named as a PDF is renamed like a copied file: its link
   * node holds no content whose type the copy sets. A copied PDF file gets the
   * form's type. Mutation: read the content whatever the node, or never, and
   * this test fails.
   */
  @Test
  public void aCopiedPdfTakesTheFormTypeAndACopiedShortcutIsRenamedWithoutContent() throws Exception {
    CopyFixture copy = copyIntoTheRequestFolder("pick", PERSONAL_DOCUMENTS + "/Shared/form.pdf");
    linkNode(copy.source);
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, origin(copy))).thenReturn(new ArrivalOutcome());
    when(copy.sessionCopy.hasNode(NodetypeConstant.JCR_CONTENT)).thenReturn(false);
    when(copy.sessionCopy.getNode(NodetypeConstant.JCR_CONTENT)).thenThrow(new PathNotFoundException(NodetypeConstant.JCR_CONTENT));
    when(copy.sessionCopy.hasProperty(NodetypeConstant.EXO_TITLE)).thenReturn(true);

    assertEquals(Collections.singletonList(COPY_ID), ids(copyToTheRequest("pick")));
    verify(copy.sessionCopy).setProperty(NodetypeConstant.EXO_TITLE, "form.pdf");
    verify(copy.sessionCopy).save();

    copy = copyIntoTheRequestFolder("pick", PERSONAL_DOCUMENTS + "/form.pdf");
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, origin(copy))).thenReturn(new ArrivalOutcome());
    Node content = mock(Node.class);
    when(copy.sessionCopy.hasNode(NodetypeConstant.JCR_CONTENT)).thenReturn(true);
    when(copy.sessionCopy.getNode(NodetypeConstant.JCR_CONTENT)).thenReturn(content);

    assertEquals(Collections.singletonList(COPY_ID), ids(copyToTheRequest("pick")));
    verify(content).setProperty(NodetypeConstant.JCR_MIME_TYPE, "application/pdf");
    verify(copy.sessionCopy).save();
  }

  /**
   * A folder the user reads, sent as an attachment of a process, is refused
   * before anything is written: the platform's session would move or copy it
   * with every node below it, nodes the user can't read included, and the
   * arrival would give them the destination folder's entries. A request's
   * draft is refused the same way; that half pins a guard ecms' attachment
   * listing does not reach today, since it leaves out a node without content.
   * Mutation: drop the refusal and this test fails.
   */
  @Test
  public void aFolderSentAsAnAttachmentIsRefusedBeforeAnythingIsWritten() throws Exception {
    mockRequesterSessions();
    folderNode(readableNode("folder", PERSONAL_DOCUMENTS, true));
    Attachment folder = attachment("folder");
    folder.setEXoDrive(true);

    IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                                                    () -> processesAttachmentService.selectProcessAttachments(REQUESTER_ID,
                                                                                                              WORKFLOW_ID,
                                                                                                              PROJECT_ID,
                                                                                                              new Attachment[] {
                                                                                                                  folder }));
    assertEquals("attachment_is_not_a_document", refusal.getMessage());

    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, DRAFT_ID, "workdraft")).thenReturn(attachments("folder"));
    refusal = assertThrows(IllegalArgumentException.class,
                           () -> processesAttachmentService.selectRequestAttachments(REQUESTER_ID,
                                                                                     DRAFT_ID,
                                                                                     WORKFLOW_ID,
                                                                                     PROJECT_ID,
                                                                                     Collections.emptyList()));
    assertEquals("attachment_is_not_a_document", refusal.getMessage());
  }

  /**
   * A folder that reaches the move or the copy is neither moved nor copied, so
   * no arrival runs on what it holds; the next attachment of the list is still
   * handled. It reaches them when its process holds it and the requester
   * can't read it, since ecms lists it by its id alone and the request's
   * selection keeps a process attachment without the check, when it lies in
   * the process's folder, or at a draft's first save, which has no selection.
   * Mutation: drop the skip and this test fails.
   */
  @Test
  public void aFolderReachingTheMoveOrTheCopyIsLeftWhereItIs() throws Exception {
    mockRequesterSessions();
    Workspace workspace = mockEntityFolder("task", TASK_ID);
    folderNode(sourceNode(systemSession, "pickedFolder", folder(PERSONAL_DOCUMENTS)));
    folderNode(sourceNode(systemSession, "folder", folder(PERSONAL_DOCUMENTS)));
    sourceNode(systemSession, "upload", folder(PERSONAL_DOCUMENTS));
    Attachment pickedFolder = attachment("pickedFolder");
    pickedFolder.setEXoDrive(true);
    List<Attachment> attachments = new ArrayList<>(Arrays.asList(pickedFolder, attachment("folder"), attachment("upload")));

    processesAttachmentService.moveAttachmentsToEntity(attachments,
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       TASK_ID,
                                                       "task",
                                                       PROJECT_ID);

    verify(workspace, never()).copy(nullable(String.class), nullable(String.class));
    verify(workspace, never()).move(eq("/source/folder"), nullable(String.class));
    verify(workspace).move("/source/upload", TASK_FOLDER + "/upload");
    verify(documentArrival, never()).arrive(nullable(String.class), nullable(String.class), nullable(Space.class), nullable(ArrivalOrigin.class));
    assertEquals(Arrays.asList("pickedFolder", "folder", "upload"), ids(attachments));
  }

  /**
   * A process may hold a document of a space keeping its documents inside
   * only when the process is in that space: a process in another space, or
   * in none, is refused, naming the space, the document and the action, while
   * a document of a space that doesn't keep them inside, or of no space, is
   * held anywhere. Mutation: compare another space than the document's,
   * accept a process with no space, or ignore the setting, and this test
   * fails.
   */
  @Test
  public void checkProcessAttachmentsRefusesAKeptInsideDocumentOfAnotherSpace() throws Exception {
    ExtendedSession session = mockCheckSession();
    Space hr = space("3", SPACE_GROUP);
    Space sales = space("4", "/spaces/sales");
    when(spaceService.getSpaceById("4")).thenReturn(sales);
    spaceDocument(session, "kept", hr, true);
    spaceDocument(session, "open", sales, false);
    spaceDocument(session, "personal", null, false);

    DocumentKeptInsideRefusedException refusal =
                                               assertThrows(DocumentKeptInsideRefusedException.class,
                                                            () -> processesAttachmentService.checkProcessAttachments(REQUESTER_ID,
                                                                                                                     0,
                                                                                                                     0,
                                                                                                                     "4",
                                                                                                                     Collections.emptySet(),
                                                                                                                     attachments("open", "kept").toArray(new Attachment[0])));
    assertEquals(DocumentSpaceGuard.KEPT_INSIDE_COPY_MOVE_SHORTCUT, refusal.getMessage());
    assertEquals(3L, refusal.getSpaceId());
    assertEquals("kept", refusal.getDocumentId());
    assertEquals("attachToProcess", refusal.getAction());
    assertThrows(DocumentKeptInsideRefusedException.class,
                 () -> processesAttachmentService.checkProcessAttachments(REQUESTER_ID,
                                                                          0,
                                                                          0,
                                                                          null,
                                                                          Collections.emptySet(),
                                                                          attachments("kept").toArray(new Attachment[0])));
    processesAttachmentService.checkProcessAttachments(REQUESTER_ID,
                                                       0,
                                                       0,
                                                       null,
                                                       Collections.singleton("/platform/users"),
                                                       attachments("open", "personal").toArray(new Attachment[0]));
  }

  /**
   * In the document's own space, a process may hold it only while its
   * requesters are members of that space: the space's group under any
   * membership type, or the user name of a member, passes, and an empty
   * list too; another space, a group such as all the platform's users, a
   * membership of another group or a user who isn't a member refuses.
   * Mutation: compare the entry's text rather than its group, let a group
   * entry or a user name pass unchecked, or refuse an empty list, and this
   * test fails.
   */
  @Test
  public void checkProcessAttachmentsLetsAProcessOfTheDocumentsSpaceHoldItOnlyForItsMembers() throws Exception {
    ExtendedSession session = mockCheckSession();
    Space hr = space("3", SPACE_GROUP);
    when(spaceService.getSpaceById("3")).thenReturn(hr);
    when(spaceService.isMember(hr, "john")).thenReturn(true);
    spaceDocument(session, "kept", hr, true);
    Attachment[] kept = attachments("kept").toArray(new Attachment[0]);

    for (Set<String> passing : List.of(Collections.<String> emptySet(),
                                       Set.of(SPACE_GROUP),
                                       Set.of("manager:" + SPACE_GROUP),
                                       Set.of("*:" + SPACE_GROUP),
                                       Set.of("john", SPACE_GROUP, ""))) {
      processesAttachmentService.checkProcessAttachments(REQUESTER_ID, 0, 0, "3", passing, kept);
    }
    for (Set<String> refusing : List.of(Set.of("/spaces/sales"),
                                        Set.of(SPACE_GROUP, "/platform/users"),
                                        Set.of("member:/spaces/sales"),
                                        Set.of(SPACE_GROUP + "/sub"),
                                        Set.of("john", "mary"))) {
      assertThrows(String.valueOf(refusing),
                   DocumentKeptInsideRefusedException.class,
                   () -> processesAttachmentService.checkProcessAttachments(REQUESTER_ID, 0, 0, "3", refusing, kept));
    }
  }

  /**
   * A process that exists is decided on every document it holds, not only
   * those sent with the save: one linked while it is edited, already linked
   * when it is saved, refuses the save; a process to create holds none yet.
   * Mutation: decide the sent documents only and this test fails.
   */
  @Test
  public void checkProcessAttachmentsDecidesTheDocumentsTheProcessAlreadyHolds() throws Exception {
    ExtendedSession session = mockCheckSession();
    Space hr = space("3", SPACE_GROUP);
    when(spaceService.getSpaceById("4")).thenReturn(space("4", "/spaces/sales"));
    spaceDocument(session, "linked", hr, true);
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow")).thenReturn(attachments("linked"));

    processesAttachmentService.checkProcessAttachments(REQUESTER_ID, 0, 0, "4", Collections.emptySet(), new Attachment[0]);
    assertThrows(DocumentKeptInsideRefusedException.class,
                 () -> processesAttachmentService.checkProcessAttachments(REQUESTER_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          "4",
                                                                          Collections.emptySet(),
                                                                          new Attachment[0]));
  }

  /**
   * A process updated without a space sent stays in its project's space, the
   * one its documents are decided against. Mutation: decide against no space
   * when none is sent, or against the space sent when there is one, and this
   * test fails.
   */
  @Test
  public void checkProcessAttachmentsDecidesAgainstTheProjectsSpaceWhenNoneIsSent() throws Exception {
    ExtendedSession session = mockCheckSession();
    Space hr = space("3", SPACE_GROUP);
    spaceDocument(session, "kept", hr, true);
    when(spaceService.getSpaceById("4")).thenReturn(space("4", "/spaces/sales"));
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(projectService, spaceService, PROJECT_ID)).thenReturn(hr);
    Attachment[] kept = attachments("kept").toArray(new Attachment[0]);
    Set<String> members = Collections.singleton(SPACE_GROUP);

    processesAttachmentService.checkProcessAttachments(REQUESTER_ID, WORKFLOW_ID, PROJECT_ID, null, members, kept);
    assertThrows(DocumentKeptInsideRefusedException.class,
                 () -> processesAttachmentService.checkProcessAttachments(REQUESTER_ID,
                                                                          WORKFLOW_ID,
                                                                          PROJECT_ID,
                                                                          "4",
                                                                          members,
                                                                          kept));
  }

  /**
   * Whether a space keeps its documents inside is read once per check,
   * however many of its documents the process holds; a document removed
   * meanwhile holds nothing, and the check's session is closed. Mutation:
   * read the setting for each document, or leave the session open, and this
   * test fails.
   */
  @Test
  public void checkProcessAttachmentsReadsTheSettingOncePerSpace() throws Exception {
    ExtendedSession session = mockCheckSession();
    Space hr = space("3", SPACE_GROUP);
    when(spaceService.getSpaceById("3")).thenReturn(hr);
    spaceDocument(session, "first", hr, true);
    spaceDocument(session, "second", hr, true);
    when(session.getNodeByIdentifier("removed")).thenThrow(new ItemNotFoundException("removed"));

    processesAttachmentService.checkProcessAttachments(REQUESTER_ID,
                                                       0,
                                                       0,
                                                       "3",
                                                       Collections.singleton(SPACE_GROUP),
                                                       attachments("first", "removed", "second").toArray(new Attachment[0]));

    verify(documentSpaceGuard, times(1)).isDocumentsKeptInside(hr);
    verify(arrivalSessionProvider).close();
  }

  /**
   * A document whose space can't be read refuses the save, which writes
   * nothing, and the check's session is closed. Mutation: take an unread
   * space as no space and this test fails.
   */
  @Test
  public void checkProcessAttachmentsFailsClosedWhenADocumentsSpaceCantBeRead() throws Exception {
    ExtendedSession session = mockCheckSession();
    ExtendedNode node = mock(ExtendedNode.class);
    when(session.getNodeByIdentifier("unread")).thenReturn(node);
    when(documentSpaceGuard.getDocumentSpace(node)).thenThrow(new RepositoryException("unread"));

    assertThrows(IllegalStateException.class,
                 () -> processesAttachmentService.checkProcessAttachments(REQUESTER_ID,
                                                                          0,
                                                                          0,
                                                                          "3",
                                                                          Collections.emptySet(),
                                                                          attachments("unread").toArray(new Attachment[0])));
    verify(arrivalSessionProvider).close();
  }

  /**
   * A new draft of a process whose space keeps its documents inside copies
   * the process's documents only for a requester who is a member of that
   * space: any other requester's draft takes none of them, a document of a
   * space that doesn't keep its documents inside or of a personal drive
   * included, each reported once with the process's space and its document;
   * the membership is read once. A process whose space doesn't keep its
   * documents inside gives them to any requester (EXO-93226, D-44).
   * The list returned is the one the copy writes the copies' ids into.
   * Mutation: leave out only the documents the space protects, copy them for
   * anyone, leave them out whatever the space's setting, report them under
   * their own space, drop the report, read the membership for each document,
   * or return a list the copy can't write, and this test fails.
   */
  @Test
  public void selectDraftAttachmentsLeavesEveryProcessDocumentOutForARequesterWhoIsNoMember() throws Exception {
    mockRequesterSessions();
    ExtendedSession session = mockCheckSession();
    Space hr = space("3", SPACE_GROUP);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(projectService, spaceService, PROJECT_ID)).thenReturn(hr);
    spaceDocument(session, "open", space("4", "/spaces/sales"), false);
    spaceDocument(session, "personal", null, false);
    spaceDocument(session, "kept", hr, true);
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow"))
        .thenAnswer(invocation -> attachments("open", "personal", "kept"));

    when(spaceService.isMember(hr, "requester")).thenReturn(true);
    List<SkippedAttachment> skipped = new ArrayList<>();
    List<Attachment> copied = processesAttachmentService.selectDraftAttachments(REQUESTER_ID, WORKFLOW_ID, PROJECT_ID, skipped);
    assertEquals(Arrays.asList("open", "personal", "kept"), ids(copied));
    assertTrue(skipped.isEmpty());
    copied.set(0, attachment("copy"));

    when(spaceService.isMember(hr, "requester")).thenReturn(false);
    copied = processesAttachmentService.selectDraftAttachments(REQUESTER_ID, WORKFLOW_ID, PROJECT_ID, skipped);
    assertTrue(copied.isEmpty());
    assertEquals(Arrays.asList(new SkippedAttachment("open", 3L, "open"),
                               new SkippedAttachment("personal", 3L, "personal"),
                               new SkippedAttachment("kept", 3L, "kept")),
                 skipped);
    verify(spaceService, times(2)).isMember(hr, "requester");
    verify(attachmentService, times(2)).getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow");

    when(documentSpaceGuard.isDocumentsKeptInside(hr)).thenReturn(false);
    skipped.clear();
    copied = processesAttachmentService.selectDraftAttachments(REQUESTER_ID, WORKFLOW_ID, PROJECT_ID, skipped);
    assertEquals(Arrays.asList("open", "personal", "kept"), ids(copied));
    assertTrue(skipped.isEmpty());
  }

  /**
   * A draft copy into the drive of a process of another space, or of none,
   * would take a document out of a space keeping its documents inside: it
   * refuses the draft (D-23). A process holding no document opens no
   * session. Mutation: skip rather than refuse, or accept a process with no
   * space, and this test fails.
   */
  @Test
  public void selectDraftAttachmentsRefusesACopyLeavingItsSpace() throws Exception {
    mockRequesterSessions();
    ExtendedSession session = mockCheckSession();
    when(spaceService.isMember(any(Space.class), anyString())).thenReturn(true);
    spaceDocument(session, "kept", space("3", SPACE_GROUP), true);
    List<SkippedAttachment> skipped = new ArrayList<>();
    assertTrue(processesAttachmentService.selectDraftAttachments(REQUESTER_ID, WORKFLOW_ID, PROJECT_ID, skipped).isEmpty());
    verify(arrivalSessionProvider, never()).getSession(nullable(String.class), any());
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow"))
        .thenAnswer(invocation -> attachments("kept"));

    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(projectService, spaceService, PROJECT_ID))
                   .thenReturn(space("4", "/spaces/sales"));
    DocumentKeptInsideRefusedException refusal =
                                               assertThrows(DocumentKeptInsideRefusedException.class,
                                                            () -> processesAttachmentService.selectDraftAttachments(REQUESTER_ID,
                                                                                                                    WORKFLOW_ID,
                                                                                                                    PROJECT_ID,
                                                                                                                    skipped));
    assertEquals(3L, refusal.getSpaceId());
    assertEquals("kept", refusal.getDocumentId());
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(projectService, spaceService, PROJECT_ID)).thenReturn(null);
    assertThrows(DocumentKeptInsideRefusedException.class,
                 () -> processesAttachmentService.selectDraftAttachments(REQUESTER_ID, WORKFLOW_ID, PROJECT_ID, skipped));
    assertTrue(skipped.isEmpty());
  }

  /**
   * The membership is checked again when the request is created: a requester
   * who left the process's space after the draft was saved gets the request
   * without the draft's copy of a document that space keeps inside, deleted
   * rather than moved into the request, and reported; a document of that
   * space lying outside the draft's folder, such as the process's own, is
   * left where it is and out of the request; the others are taken. A member
   * takes them all and nothing is deleted. The draft's folder goes with its
   * last copy. Mutation: take them for anyone, move the draft's copy, delete a
   * node outside the draft's folder, keep the emptied folder, or drop the
   * report, and this test fails.
   */
  @Test
  public void checkRequestAttachmentsDeletesTheDraftCopyOfARequesterWhoLeftTheSpace() throws Exception {
    mockRequesterSessions();
    ExtendedSession session = mockCheckSession();
    Space hr = space("3", SPACE_GROUP);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(projectService, spaceService, PROJECT_ID)).thenReturn(hr);
    when(spaceService.getSpaceById("3")).thenReturn(hr);
    ExtendedNode draftCopy = documentIn(session, "draftCopy", hr, true, DRAFT_FOLDER);
    ExtendedNode processDocument = documentIn(session, "processDocument", hr, true, DRIVE_HOME + "/workflow/" + WORKFLOW_ID);
    documentIn(session, "pick", null, false, PERSONAL_DOCUMENTS);
    List<Attachment> selected = attachments("draftCopy", "pick", "processDocument");
    Map<String, Long> copyOrigins = Map.of("draftCopy", 3L);

    when(spaceService.isMember(hr, "requester")).thenReturn(true);
    List<SkippedAttachment> skipped = new ArrayList<>();
    assertEquals(Arrays.asList("draftCopy", "pick", "processDocument"),
                 ids(processesAttachmentService.checkRequestAttachments(REQUESTER_ID,
                                                                        DRAFT_ID,
                                                                        WORKFLOW_ID,
                                                                        PROJECT_ID,
                                                                        selected,
                                                                        copyOrigins,
                                                                        skipped)));
    assertTrue(skipped.isEmpty());
    verify(draftCopy, never()).remove();

    when(spaceService.isMember(hr, "requester")).thenReturn(false);
    List<Attachment> taken = processesAttachmentService.checkRequestAttachments(REQUESTER_ID,
                                                                                DRAFT_ID,
                                                                                WORKFLOW_ID,
                                                                                PROJECT_ID,
                                                                                selected,
                                                                                copyOrigins,
                                                                                skipped);

    assertEquals(Collections.singletonList("pick"), ids(taken));
    assertEquals(Arrays.asList(new SkippedAttachment("draftCopy", 3L, "draftCopy"),
                               new SkippedAttachment("processDocument", 3L, "processDocument")),
                 skipped);
    InOrder order = inOrder(draftCopy, session);
    order.verify(draftCopy).remove();
    order.verify(session).save();
    verify(processDocument, never()).remove();
    verify(draftCopy.getParent()).remove();
    verify(processDocument.getParent(), never()).remove();
    verify(arrivalSessionProvider, times(2)).close();
  }

  /**
   * In a space keeping its documents inside, a requester who is not a member
   * takes none of the process's documents at the submit (D-44): the copies
   * the draft recorded, whatever they were copied from, are left out and
   * deleted, and a document still linked to the process, its copy having
   * failed, is left out and left where it is. A document the requester added
   * from their own drive is taken. A node of the draft's folder with no origin
   * recorded is decided by the drive it lies in, and left where it is.
   * A copy still refuses the request as the document it was copied from: a
   * copy of another space's document, that space keeping its documents inside
   * now, and a document or a copy lying in the drive of another space keeping
   * them inside, whatever its origin. A recorded copy left in the draft's
   * folder of a space the process left is left out and deleted, one moved out
   * of every draft's folder left out and left where it is. Mutation: take a
   * recorded copy of an unprotected document, take a document linked to the
   * process, leave out the requester's own, delete a node that is no recorded
   * copy or lies outside the draft's folders, or decide a copy by its origin
   * alone or its drive alone, and this test fails.
   */
  @Test
  public void checkRequestAttachmentsLeavesEveryProcessDocumentOutForARequesterWhoIsNoMember() throws Exception {
    mockRequesterSessions();
    ExtendedSession session = mockCheckSession();
    Space hr = space("3", SPACE_GROUP);
    Space open = space("5", "/spaces/open");
    Space sales = space("4", "/spaces/sales");
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(projectService, spaceService, PROJECT_ID)).thenReturn(hr);
    when(spaceService.getSpaceById("3")).thenReturn(hr);
    when(spaceService.getSpaceById("5")).thenReturn(open);
    when(spaceService.getSpaceById("4")).thenReturn(sales);
    when(documentSpaceGuard.isDocumentsKeptInside(sales)).thenReturn(true);
    // Every node of the draft's folder lies in the process space's drive, which keeps its documents inside
    ExtendedNode personalCopy = documentIn(session, "personalCopy", hr, true, DRAFT_FOLDER);
    ExtendedNode openCopy = documentIn(session, "openCopy", hr, true, DRAFT_FOLDER);
    ExtendedNode unrecorded = documentIn(session, "unrecorded", hr, true, DRAFT_FOLDER);
    ExtendedNode hrCopy = documentIn(session, "hrCopy", hr, true, DRAFT_FOLDER);
    documentIn(session, "salesCopy", hr, true, DRAFT_FOLDER);
    documentIn(session, "own", null, false, PERSONAL_DOCUMENTS);
    Node filledFolder = openCopy.getParent();
    when(filledFolder.hasNodes()).thenReturn(true);
    ExtendedNode linked = documentIn(session, "linked", open, false, "/Groups/spaces/open/Documents");
    when(attachmentService.getAttachmentsByEntity(REQUESTER_ID, WORKFLOW_ID, "workflow")).thenReturn(attachments("linked"));
    Map<String, Long> copyOrigins = Map.of("personalCopy", 0L, "openCopy", 5L, "hrCopy", 3L, "salesCopy", 4L);
    List<SkippedAttachment> skipped = new ArrayList<>();

    List<Attachment> taken = processesAttachmentService.checkRequestAttachments(REQUESTER_ID,
                                                                                DRAFT_ID,
                                                                                WORKFLOW_ID,
                                                                                PROJECT_ID,
                                                                                attachments("personalCopy",
                                                                                            "openCopy",
                                                                                            "own",
                                                                                            "linked",
                                                                                            "unrecorded",
                                                                                            "hrCopy"),
                                                                                copyOrigins,
                                                                                skipped);

    assertEquals(Collections.singletonList("own"), ids(taken));
    assertEquals(Arrays.asList(new SkippedAttachment("personalCopy", 3L, "personalCopy"),
                               new SkippedAttachment("openCopy", 3L, "openCopy"),
                               new SkippedAttachment("linked", 3L, "linked"),
                               new SkippedAttachment("unrecorded", 3L, "unrecorded"),
                               new SkippedAttachment("hrCopy", 3L, "hrCopy")),
                 skipped);
    verify(hrCopy).remove();
    verify(unrecorded, never()).remove();
    verify(personalCopy).remove();
    verify(openCopy).remove();
    verify(linked, never()).remove();
    verify(openCopy.getParent(), never()).remove();
    // A document of another protected space placed by hand in the draft's folder of that space's drive
    String salesDraftFolder = "/Groups/spaces/sales/Documents/workdraft/" + DRAFT_ID;
    when(spaceService.getSpaceByGroupId("/spaces/sales")).thenReturn(sales);
    documentIn(session, "placed", sales, true, salesDraftFolder);
    // A copy of a personal document the draft's first save made in the draft's folder of a space the process left
    documentIn(session, "leftCopy", sales, true, salesDraftFolder);
    // Copies left in the draft's folder of a space that doesn't keep its documents inside
    String openDraftFolder = "/Groups/spaces/open/Documents/workdraft/" + DRAFT_ID;
    when(spaceService.getSpaceByGroupId("/spaces/open")).thenReturn(open);
    documentIn(session, "salesCopyLeftOpen", open, false, openDraftFolder);
    ExtendedNode hrCopyLeftOpen = documentIn(session, "hrCopyLeftOpen", open, false, openDraftFolder);
    // A copy of the process space's document left in the draft's folder of the protected space the process left
    documentIn(session, "hrCopyLeftSales", sales, true, salesDraftFolder);
    // A copy of the process space's document moved by hand out of every draft's folder
    ExtendedNode hrCopyMovedOut = documentIn(session, "hrCopyMovedOut", hr, true, DRIVE_HOME + "/forms");
    // A copy of a protected space's document moved by hand into the process space's drive, out of the draft's folders
    documentIn(session, "salesCopyMovedOut", hr, true, DRIVE_HOME + "/forms");
    Map<String, Long> movedOrigins = Map.of("personalCopy",
                                            0L,
                                            "leftCopy",
                                            0L,
                                            "salesCopyLeftOpen",
                                            4L,
                                            "hrCopyLeftOpen",
                                            3L,
                                            "hrCopyLeftSales",
                                            3L,
                                            "hrCopyMovedOut",
                                            3L,
                                            "salesCopyMovedOut",
                                            4L);
    List<SkippedAttachment> leftOut = new ArrayList<>();
    assertEquals(Collections.singletonList("own"),
                 ids(processesAttachmentService.checkRequestAttachments(REQUESTER_ID,
                                                                        DRAFT_ID,
                                                                        WORKFLOW_ID,
                                                                        PROJECT_ID,
                                                                        attachments("own", "hrCopyLeftOpen", "hrCopyMovedOut"),
                                                                        movedOrigins,
                                                                        leftOut)));
    assertEquals(Arrays.asList(new SkippedAttachment("hrCopyLeftOpen", 3L, "hrCopyLeftOpen"),
                               new SkippedAttachment("hrCopyMovedOut", 3L, "hrCopyMovedOut")),
                 leftOut);
    verify(hrCopyLeftOpen).remove();
    verify(hrCopyMovedOut, never()).remove();
    for (String leaving : new String[] { "placed", "leftCopy", "salesCopyLeftOpen", "hrCopyLeftSales", "salesCopyMovedOut" }) {
      assertThrows(leaving,
                   DocumentKeptInsideRefusedException.class,
                   () -> processesAttachmentService.checkRequestAttachments(REQUESTER_ID,
                                                                            DRAFT_ID,
                                                                            WORKFLOW_ID,
                                                                            PROJECT_ID,
                                                                            attachments("personalCopy", leaving),
                                                                            movedOrigins,
                                                                            new ArrayList<>()));
    }
    DocumentKeptInsideRefusedException refusal =
                                               assertThrows(DocumentKeptInsideRefusedException.class,
                                                            () -> processesAttachmentService.checkRequestAttachments(REQUESTER_ID,
                                                                                                                     DRAFT_ID,
                                                                                                                     WORKFLOW_ID,
                                                                                                                     PROJECT_ID,
                                                                                                                     attachments("personalCopy",
                                                                                                                                 "salesCopy"),
                                                                                                                     copyOrigins,
                                                                                                                     new ArrayList<>()));
    assertEquals(4L, refusal.getSpaceId());
  }

  /**
   * A request that would take a document out of its space is refused before
   * anything is written: a draft copy its requester may no longer take is not
   * deleted either. Mutation: delete the skipped copies before every
   * attachment is decided and this test fails.
   */
  @Test
  public void checkRequestAttachmentsRefusesBeforeDeletingAnything() throws Exception {
    mockRequesterSessions();
    ExtendedSession session = mockCheckSession();
    Space hr = space("3", SPACE_GROUP);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(projectService, spaceService, PROJECT_ID)).thenReturn(hr);
    when(spaceService.getSpaceById("3")).thenReturn(hr);
    ExtendedNode draftCopy = documentIn(session, "draftCopy", hr, true, DRAFT_FOLDER);
    documentIn(session, "salesDocument", space("4", "/spaces/sales"), true, "/Groups/spaces/sales/Documents");

    DocumentKeptInsideRefusedException refusal =
                                               assertThrows(DocumentKeptInsideRefusedException.class,
                                                            () -> processesAttachmentService.checkRequestAttachments(REQUESTER_ID,
                                                                                                                     DRAFT_ID,
                                                                                                                     WORKFLOW_ID,
                                                                                                                     PROJECT_ID,
                                                                                                                     attachments("draftCopy",
                                                                                                                                 "salesDocument"),
                                                                                                                     Map.of("draftCopy",
                                                                                                                            3L),
                                                                                                                     new ArrayList<>()));
    assertEquals(4L, refusal.getSpaceId());
    verify(draftCopy, never()).remove();
    verify(session, never()).save();
  }

  /**
   * A document the guard reads in the space, lying in a folder at the given
   * path.
   */
  private ExtendedNode documentIn(ExtendedSession session,
                                  String id,
                                  Space space,
                                  boolean keptInside,
                                  String folderPath) throws Exception {
    ExtendedNode node = spaceDocument(session, id, space, keptInside);
    Node folder = pathNode(folderPath);
    when(node.getParent()).thenReturn(folder);
    return node;
  }

  /**
   * Lets the check of the documents a process will hold read them through its
   * own system session.
   *
   * @return the check's session
   */
  private ExtendedSession mockCheckSession() throws Exception {
    ManageableRepository repository = mock(ManageableRepository.class);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    UTILS.when(() -> Utils.getCurrentWorkspace(repositoryService)).thenReturn(WORKSPACE);
    ExtendedSession session = mock(ExtendedSession.class);
    when(arrivalSessionProvider.getSession(WORKSPACE, repository)).thenReturn(session);
    return session;
  }

  private Space space(String id, String groupId) {
    Space space = new Space();
    space.setId(id);
    space.setGroupId(groupId);
    return space;
  }

  /**
   * A document the guard reads in the space, which keeps its documents inside
   * or not; null for a document of no space.
   */
  private ExtendedNode spaceDocument(ExtendedSession session, String id, Space space, boolean keptInside) throws Exception {
    ExtendedNode node = mock(ExtendedNode.class);
    when(session.getNodeByIdentifier(id)).thenReturn(node);
    when(documentSpaceGuard.getDocumentSpace(node)).thenReturn(space);
    when(documentSpaceGuard.getDocumentIdentifier(node)).thenReturn(id);
    if (space != null) {
      when(documentSpaceGuard.isDocumentsKeptInside(space)).thenReturn(keptInside);
    }
    return node;
  }

  /**
   * Sets the repository side of a copy into the request's folder in the
   * process space's drive, after which {@link #copyToTheRequest} copies the
   * attachment: the source node the platform's session and the requester's
   * read by its id, the copy that session reads at its path, the copy and its
   * folder the arrival's own session reads, and a space the helper resolves.
   */
  private CopyFixture copyIntoTheRequestFolder(String id, String sourcePath) throws Exception {
    return copyIntoTheEntityFolder("task", TASK_ID, id, sourcePath);
  }

  /**
   * Sets the repository side of a copy into an entity's folder in the process
   * space's drive, as {@link #copyIntoTheRequestFolder} does for the request.
   */
  private CopyFixture copyIntoTheEntityFolder(String entityType, long entityId, String id, String sourcePath) throws Exception {
    mockRequesterSessions();
    CopyFixture copy = new CopyFixture();
    copy.workspace = mockEntityFolder(entityType, entityId);
    when(copy.workspace.getName()).thenReturn(WORKSPACE);
    String name = sourcePath.substring(sourcePath.lastIndexOf('/') + 1);
    copy.sourcePath = sourcePath;
    copy.copyPath = DRIVE_HOME + "/" + entityType + "/" + entityId + "/" + name;
    ExtendedNode source = mock(ExtendedNode.class);
    copy.source = source;
    when(source.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(true);
    when(source.getName()).thenReturn(name);
    when(source.getPath()).thenReturn(sourcePath);
    Node sourceFolder = pathNode(sourcePath.substring(0, sourcePath.lastIndexOf('/')));
    when(source.getParent()).thenReturn(sourceFolder);
    when(systemSession.getNodeByIdentifier(id)).thenReturn(source);
    when(requesterSession.getNodeByIdentifier(id)).thenReturn(source);
    copy.sessionCopy = mock(ExtendedNode.class);
    when(copy.sessionCopy.getName()).thenReturn(name);
    when(copy.sessionCopy.getIdentifier()).thenReturn(COPY_ID);
    when(systemSession.getItem(copy.copyPath)).thenReturn(copy.sessionCopy);
    when(attachmentService.getAttachmentById(COPY_ID)).thenReturn(attachment(COPY_ID));
    when(documentSpaceGuard.getDriveRootOf(copy.copyPath)).thenReturn(SPACE_DRIVE);
    copy.arrivalSession = mock(ExtendedSession.class);
    when(arrivalSessionProvider.getSession(eq(WORKSPACE), any())).thenReturn(copy.arrivalSession);
    copy.arrivalCopy = mock(ExtendedNode.class);
    when(copy.arrivalCopy.isCheckedOut()).thenReturn(true);
    copy.arrivalFolder = mock(ExtendedNode.class);
    when(copy.arrivalCopy.getIdentifier()).thenReturn(COPY_ID);
    when(copy.arrivalCopy.getParent()).thenReturn(copy.arrivalFolder);
    when(copy.arrivalFolder.getIdentifier()).thenReturn(TASK_FOLDER_ID);
    when(copy.arrivalSession.getItem(copy.copyPath)).thenReturn(copy.arrivalCopy);
    when(copy.arrivalSession.getNodeByIdentifier(COPY_ID)).thenReturn(copy.arrivalCopy);
    copy.space = new Space();
    copy.space.setId("3");
    copy.space.setGroupId(SPACE_GROUP);
    when(documentArrival.getArrivalSpace(sourcePath, copy.arrivalFolder)).thenReturn(copy.space);
    return copy;
  }

  /**
   * Sets a copy, into an entity's folder, of a document of the process's
   * folder in the same drive, the copy holding a list of its own.
   */
  private CopyFixture copyInTheDrive(String entityType, long entityId) throws Exception {
    CopyFixture copy = copyIntoTheEntityFolder(entityType,
                                               entityId,
                                               "form",
                                               DRIVE_HOME + "/workflow/" + WORKFLOW_ID + "/form.docx");
    when(copy.arrivalCopy.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)).thenReturn(true);
    AccessControlList folderList = new AccessControlList("__system", new ArrayList<>());
    folderList.addPermissions("requester", PermissionType.ALL);
    folderList.addPermissions("*:" + SPACE_GROUP, new String[] { PermissionType.READ });
    when(copy.arrivalFolder.getACL()).thenReturn(folderList);
    children(copy.arrivalCopy);
    return copy;
  }

  private ExtendedNode contentWithItsOwnList(CopyFixture copy) throws Exception {
    ExtendedNode content = mock(ExtendedNode.class);
    when(content.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)).thenReturn(true);
    when(content.getParent()).thenReturn(copy.arrivalCopy);
    AccessControlList folderList = copy.arrivalFolder.getACL();
    when(copy.arrivalCopy.getACL()).thenReturn(folderList);
    children(content);
    children(copy.arrivalCopy, content);
    return content;
  }

  private void children(ExtendedNode node, ExtendedNode... children) throws Exception {
    Iterator<ExtendedNode> iterator = Arrays.asList(children).iterator();
    NodeIterator nodes = mock(NodeIterator.class);
    when(nodes.hasNext()).thenAnswer(invocation -> iterator.hasNext());
    if (children.length > 0) {
      when(nodes.nextNode()).thenAnswer(invocation -> iterator.next());
    }
    when(node.getNodes()).thenReturn(nodes);
  }

  private void copyToTheDraft(List<Attachment> attachments) {
    processesAttachmentService.copyAttachmentsToEntity(attachments,
                                                       REQUESTER_ID,
                                                       WORKFLOW_ID,
                                                       "workflow",
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       PROJECT_ID);
  }

  /**
   * Copies an attachment picked from a drive into the request's folder.
   *
   * @return the attachment list once copied
   */
  private List<Attachment> copyToTheRequest(String id) {
    Attachment pick = attachment(id);
    pick.setEXoDrive(true);
    List<Attachment> attachments = new ArrayList<>(Collections.singletonList(pick));
    processesAttachmentService.moveAttachmentsToEntity(attachments,
                                                       REQUESTER_ID,
                                                       DRAFT_ID,
                                                       "workdraft",
                                                       TASK_ID,
                                                       "task",
                                                       PROJECT_ID);
    return attachments;
  }

  /**
   * @return who a copy into the request's folder arrives for: the requester,
   *         from the source's path
   */
  private ArrivalOrigin origin(CopyFixture copy) {
    return ArrivalOrigin.of(requesterAclIdentity, WORKSPACE, copy.sourcePath);
  }

  private void failArrival(CopyFixture copy) {
    ArrivalOutcome failed = mock(ArrivalOutcome.class);
    when(failed.isComplete()).thenReturn(false);
    when(failed.getFailedNodeIds()).thenReturn(Collections.singletonList(COPY_ID));
    when(documentArrival.arrive(WORKSPACE, COPY_ID, copy.space, origin(copy))).thenReturn(failed);
  }

  /** The nodes and the space of a copy into the request's folder. */
  private static final class CopyFixture {
    private Workspace       workspace;

    private String          sourcePath;

    private String          copyPath;

    private ExtendedNode    source;

    private ExtendedNode    sessionCopy;

    private ExtendedSession arrivalSession;

    private ExtendedNode    arrivalCopy;

    private ExtendedNode    arrivalFolder;

    private Space           space;
  }

  private void mockRequesterSessions() throws Exception {
    org.exoplatform.social.core.identity.model.Identity requester =
                                                                  mock(org.exoplatform.social.core.identity.model.Identity.class);
    when(requester.getRemoteId()).thenReturn("requester");
    when(identityManager.getIdentity(String.valueOf(REQUESTER_ID))).thenReturn(requester);
    requesterAclIdentity = new Identity("requester");
    when(userACL.getUserIdentity("requester")).thenReturn(requesterAclIdentity);
    ConversationState requesterState = mock(ConversationState.class);
    when(requesterState.getIdentity()).thenReturn(requesterAclIdentity);
    CONVERSATION_STATE.when(ConversationState::getCurrent).thenReturn(requesterState);
    requesterSession = mock(ExtendedSession.class);
    requesterSessionProvider = mock(SessionProvider.class);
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

  /**
   * A node the requester's session reads, and the requester reads without the
   * platform administrators' entry, as a member or through a share.
   */
  private ExtendedNode readableNode(String id, String parentPath, boolean removable) throws Exception {
    ExtendedNode node = administratorsReadNode(id, parentPath, removable);
    when(documentArrival.readsWithoutAdministrators(node, requesterAclIdentity)).thenReturn(true);
    return node;
  }

  /**
   * A node the requester's session reads only through the platform
   * administrators' entry: the arrival's mock reads it without that entry for
   * no one.
   */
  private ExtendedNode administratorsReadNode(String id, String parentPath, boolean removable) throws Exception {
    systemNode(id, parentPath);
    ExtendedNode node = mock(ExtendedNode.class);
    when(node.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(true);
    if (!removable) {
      doThrow(new AccessControlException("no remove")).when(node).checkPermission(PermissionType.REMOVE);
    }
    when(requesterSession.getNodeByIdentifier(id)).thenReturn(node);
    return node;
  }

  /**
   * Makes a node a shortcut's link node rather than a file.
   */
  private void linkNode(Node node) throws Exception {
    when(node.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(false);
    when(node.isNodeType(NodetypeConstant.EXO_SYMLINK)).thenReturn(true);
  }

  /**
   * Makes a node a folder, neither a file nor a shortcut.
   */
  private void folderNode(Node node) throws Exception {
    when(node.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(false);
    when(node.isNodeType(NodetypeConstant.EXO_SYMLINK)).thenReturn(false);
    when(node.isNodeType(NodetypeConstant.NT_FOLDER)).thenReturn(true);
  }

  private void unreadableNode(String id, String parentPath) throws Exception {
    systemNode(id, parentPath);
    when(requesterSession.getNodeByIdentifier(id)).thenThrow(new AccessDeniedException("no read"));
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

  private Node sourceNode(ExtendedSession session, String id, Node parent) throws Exception {
    Node node = mock(Node.class);
    when(node.getName()).thenReturn(id);
    when(node.getPath()).thenReturn("/source/" + id);
    when(node.getParent()).thenReturn(parent);
    when(node.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(true);
    when(session.getNodeByIdentifier(id)).thenReturn(node);
    return node;
  }

  private List<Attachment> attachments(String... ids) {
    return Arrays.stream(ids).map(this::attachment).collect(Collectors.toCollection(ArrayList::new));
  }

  private static ActivityAttachmentRefusedException keptInsideRefusal(String documentId) {
    return new ActivityAttachmentRefusedException(ActivityAttachmentRefusedException.KEPT_INSIDE_ATTACH,
                                                  3L,
                                                  documentId,
                                                  ActivityAttachmentRefusedException.ATTACH_ACTION);
  }

  /**
   * @return the events the service's logger receives while the action runs
   */
  private static List<ILoggingEvent> captureLogs(ThrowingRunnable action) throws Exception {
    Logger logger = (Logger) LoggerFactory.getLogger(ProcessesAttachmentServiceImpl.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      action.run();
    } finally {
      logger.detachAppender(appender);
    }
    return appender.list;
  }

  /**
   * Asserts that the refusal of the attachment's link is logged at WARN,
   * naming the attachment, and that no ERROR carries a refusal
   */
  private static void assertRefusalLoggedAsRefusal(List<ILoggingEvent> events, String attachmentId) {
    assertTrue(events.stream()
                     .noneMatch(event -> event.getLevel() == Level.ERROR && event.getThrowableProxy() != null
                         && ActivityAttachmentRefusedException.class.getName()
                                                                    .equals(event.getThrowableProxy().getClassName())));
    assertTrue(events.stream()
                     .anyMatch(event -> event.getLevel() == Level.WARN && event.getFormattedMessage().contains(attachmentId)
                         && event.getFormattedMessage().contains(ActivityAttachmentRefusedException.KEPT_INSIDE_ATTACH)));
  }

  @FunctionalInterface
  private interface ThrowingRunnable {
    void run() throws Exception;
  }

  private Attachment attachment(String id) {
    Attachment attachment = new Attachment();
    attachment.setId(id);
    return attachment;
  }

  private List<String> ids(List<Attachment> attachments) {
    return attachments.stream().map(Attachment::getId).collect(Collectors.toList());
  }
}
