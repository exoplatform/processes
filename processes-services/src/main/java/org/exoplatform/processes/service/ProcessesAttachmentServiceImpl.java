package org.exoplatform.processes.service;

import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.ecm.utils.permission.PermissionUtil;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.model.SkippedAttachment;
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
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;

import io.meeds.social.space.constant.SpaceMembershipStatus;
import io.meeds.social.space.security.exception.ActivityAttachmentRefusedException;
import io.meeds.social.space.security.service.SpaceSecurityService;

import javax.jcr.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

public class ProcessesAttachmentServiceImpl implements ProcessesAttachmentService {
  private static final Log             LOG                  = ExoLogger.getLogger(ProcessesAttachmentServiceImpl.class);

  private final AttachmentService      attachmentService;

  private final RepositoryService      repositoryService;

  private final SessionProviderService sessionProviderService;

  private final ManageDriveService     manageDriveService;

  private final NodeHierarchyCreator   nodeHierarchyCreator;
  
  private final IdentityManager        identityManager;

  private final NodeFinder             nodeFinder;

  private final ProjectService         projectService;

  private final UserACL                userACL;

  private final SpaceService           spaceService;

  private static final String          PRIVATE_FOLDER       = "/Private";

  private static final String          PUBLIC_FOLDER        = "/Public";

  private static final String          GROUP_ADMINISTRATORS = "*:/platform/administrators";

  private static final String          GROUP_PROCESSES      = "*:/platform/processes";

  private static final String          DOC_OFORM_MIMETYPE   = "application/pdf";

  private static final String          DOCXF_EXTENSION      = ".pdf";

  private static final String          OFORM_EXTENSION      = ".pdf";
  
  private static final String          WORKFLOW_ENTITY_TYPE = "workflow";

  private static final String          WORK_DRAFT_ENTITY_TYPE = "workdraft";

  private static final String          TASK_ENTITY_TYPE     = "task";

  private static final String          GROUP_ID_PARAMETER   = "${groupId}";

  private static final String          NOT_A_DOCUMENT       = "attachment_is_not_a_document";

  /** The action a refusal to attach a document to a process is logged with */
  private static final String          ATTACH_TO_PROCESS_ACTION = "attachToProcess";

  private static DateTimeFormatter     formatter            = DateTimeFormatter.ofPattern("yyyyMMdd");

  public ProcessesAttachmentServiceImpl(AttachmentService attachmentService,
                                        RepositoryService repositoryService,
                                        SessionProviderService sessionProviderService,
                                        ManageDriveService manageDriveService,
                                        NodeHierarchyCreator nodeHierarchyCreator,
                                        NodeFinder nodeFinder,
                                        ProjectService projectService,
                                        IdentityManager identityManager,
                                        UserACL userACL,
                                        SpaceService spaceService) {
    this.attachmentService = attachmentService;
    this.repositoryService = repositoryService;
    this.sessionProviderService = sessionProviderService;
    this.manageDriveService = manageDriveService;
    this.nodeHierarchyCreator = nodeHierarchyCreator;
    this.nodeFinder = nodeFinder;
    this.projectService = projectService;
    this.identityManager = identityManager;
    this.userACL = userACL;
    this.spaceService = spaceService;
  }

  /**
   * {@inheritDoc} Only an attachment whose link the attachment service
   * stored is moved or copied: one whose link is refused, or fails, stays
   * where it is. A link stored before the service fails to read it back stays
   * linked to an attachment left where it is, as a document picked from a
   * drive stays linked to its original.
   */
  @Override
  public void linkAttachmentsToEntity(Attachment[] attachments, Long userId, Long entityId, String entityType, Long projectId) {
    if (attachments != null && attachments.length > 0) {
      List<Attachment> linkedAttachments = new ArrayList<>();
      for (Attachment attachment : attachments) {
        String attachmentId = attachment.getId();
        try {
          attachmentService.linkAttachmentToEntity(userId, entityId, entityType, attachmentId);
          linkedAttachments.add(attachment);
        } catch (IllegalAccessException | ObjectNotFoundException | ActivityAttachmentRefusedException e) {
          LOG.warn("Attachment {} isn't linked to {} {}: {}", attachmentId, entityType, entityId, e.getMessage());
        } catch (Exception e) {
          LOG.error("Error while attaching files to entity", e);
        }
      }
      if (!linkedAttachments.isEmpty()) {
        moveOrCopyAttachmentsJcrNodes(linkedAttachments, entityId, entityType, entityId, entityType, false, projectId, null);
      }
    }
  }

  private void linkFromEntityToEntity(Long userId,
                                      List<Attachment> attachments,
                                      Long sourceEntityId,
                                      String sourceEntityType,
                                      Long destEntityId,
                                      String destEntityType,
                                      boolean deleteSource) {
    attachments.stream().map(Attachment::getId).forEach(attachmentId -> {
      try {
        attachmentService.linkAttachmentToEntity(userId, destEntityId, destEntityType, attachmentId);
      } catch (ActivityAttachmentRefusedException e) {
        LOG.warn("Attachment {} isn't linked to {} {}: {}", attachmentId, destEntityType, destEntityId, e.getMessage());
      } catch (Exception e) {
        LOG.error("Error while attaching files to entity", e);
      }
    });
    if (attachments.size() != 0 && deleteSource) {
      try {
        attachmentService.deleteAllEntityAttachments(userId, sourceEntityId, sourceEntityType);
      } catch (Exception e) {
        LOG.error("Error while removing attachments to entity source", e);
      }
    }

  }

  private void moveOrCopyAttachmentsJcrNodes(List<Attachment> attachments,
                                             Long sourceEntityId,
                                             String sourceEntityType,
                                             Long destEntityId,
                                             String destEntityType,
                                             boolean copy,
                                             Long projectId,
                                             Map<String, Long> copyOrigins) {
    moveOrCopyAttachmentsJcrNodes(attachments,
                                  sourceEntityId,
                                  sourceEntityType,
                                  destEntityId,
                                  destEntityType,
                                  copy,
                                  projectId,
                                  copyOrigins,
                                  false);
  }

  /**
   * @param copyOrigins when not null, the map each copy's attachment id is put
   *          in with the id of the space its source lies in, 0 for none; a
   *          source whose space can't be read is not copied
   * @param outsideRequester whether the attachments are the own files of a
   *          requester outside a space that keeps its documents inside: the
   *          destination folder doesn't name them, each file does, with READ
   * @return the attachments moved or copied, as they are once placed
   */
  private List<Attachment> moveOrCopyAttachmentsJcrNodes(List<Attachment> attachments,
                                                         Long sourceEntityId,
                                                         String sourceEntityType,
                                                         Long destEntityId,
                                                         String destEntityType,
                                                         boolean copy,
                                                         Long projectId,
                                                         Map<String, Long> copyOrigins,
                                                         boolean outsideRequester) {
    Map<String, String[]> permissions = new HashMap<>();
    Map<Integer, Attachment> updatedAttachments = new HashMap<>();
    Set<Integer> placed = new TreeSet<>();
    Identity actingIdentity = ConversationState.getCurrent().getIdentity();
    String currentUser = actingIdentity.getUserId();
    permissions.put(GROUP_ADMINISTRATORS, PermissionType.ALL);
    permissions.put(GROUP_PROCESSES, PermissionType.ALL);
    if (!outsideRequester) {
      permissions.put(currentUser, PermissionType.ALL);
    }
    ProjectDto projectDto;
    Space space = ProcessesUtils.getProjectParentSpace(projectId);
    try {
      projectDto = projectService.getProject(projectId);
      putProjectPermissions(projectDto, permissions);
      if (space != null) {
        String groupId = space.getGroupId();
        boolean spaceHasARedactor = space != null && space.getRedactors() != null && space.getRedactors().length > 0;
        if (spaceHasARedactor){
          permissions.put("redactor:" + groupId, PermissionType.ALL);
        } else {
          permissions.put("*:" + groupId, PermissionType.ALL);
        }
      }
    } catch (EntityNotFoundException e) {
      LOG.error("Task project not found", e);
      return Collections.emptyList();
    }
    Session jcrSession;
    try {
      jcrSession = Utils.getSystemSession(this.sessionProviderService, this.repositoryService);
    } catch (RepositoryException e) {
      LOG.error("Error while getting jcr session", e);
      return Collections.emptyList();
    }
    final Session session = jcrSession;
    final ProjectDto project = projectDto;
    // A process's own document, copied into a request, was linked to the process by an editor: the link checked their
    // right to edit the process (WorkflowAttachmentACLPlugin) and their read of the document (D-42); links stored before
    // these checks are trusted alike (ArrivalOrigin#linked)
    final boolean linkedByEditor = copy && WORKFLOW_ENTITY_TYPE.equals(sourceEntityType);
    // The source entity folder a moved attachment left, removed once every attachment is processed
    AtomicReference<Node> sourceEntityFolder = new AtomicReference<>();
    IntStream.range(0, attachments.size()).forEach(index -> {
      Attachment attachment = attachments.get(index);
      String attachmentId = attachment.getId();
      try {
        DriveData driveData;
        Node rootNode;
        if (space != null) {
          driveData = manageDriveService.getGroupDrive(space.getGroupId());
          rootNode = (Node) session.getItem(driveData.getHomePath());
        } else {
          String user = project.getManager().iterator().next();
          driveData = manageDriveService.getUserDrive(user);
          String publicFolderPath = driveData.getHomePath().replace(PRIVATE_FOLDER, PUBLIC_FOLDER);
          rootNode = (Node) session.getItem(publicFolderPath);
        }

        Node destEntityNode;
        if (!rootNode.hasNode(destEntityType)) {
          destEntityNode = rootNode.addNode(destEntityType, NodetypeConstant.NT_FOLDER);
          destEntityNode.addMixin(NodetypeConstant.EXO_HIDDENABLE);
        } else {
          destEntityNode = rootNode.getNode(destEntityType);
        }
        if (!destEntityNode.hasNode(String.valueOf(destEntityId))) {
          destEntityNode.addNode(String.valueOf(destEntityId), NodetypeConstant.NT_FOLDER);
        }
        String newPath = destEntityType.concat("/").concat(String.valueOf(destEntityId));
        // An attachment's id is a node identifier: a shortcut isn't referenceable and has no UUID
        Node attachmentNode = ((ExtendedSession) session).getNodeByIdentifier(attachmentId);
        if (!isDocument(attachmentNode)) {
          // A folder would be moved or copied with everything below it, nodes its sender can't read included
          LOG.warn("Attachment {} is neither a file nor a shortcut: it is neither moved nor copied", attachmentId);
          return;
        }
        Node destNode = Utils.getParentFolderNode(session,
                                                  this.manageDriveService,
                                                  this.nodeHierarchyCreator,
                                                  this.nodeFinder,
                                                  driveData.getName(),
                                                  newPath);
        if (destNode.canAddMixin(NodetypeConstant.EXO_PRIVILEGEABLE)) {
          destNode.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
        }
        destNode.addMixin(NodetypeConstant.EXO_HIDDENABLE);
        Map<String, String[]> unmodifiablePermissions = Collections.unmodifiableMap(permissions);
        ((ExtendedNode) destNode).setPermissions(unmodifiablePermissions);
        String destPath = destNode.getPath().concat("/").concat(attachmentNode.getName());
        if (!copy && !attachment.isEXoDrive()) {
          Node sourceEntityIdNode = attachmentNode.getParent();
          session.save();
          if (outsideRequester) {
            moveWithoutOwnAccess(session, (ExtendedNode) attachmentNode, destPath);
          } else {
            session.getWorkspace().move(attachmentNode.getPath(), destPath);
          }
          Node copyNode = (Node) session.getItem(destPath);
          copyNode.addMixin(NodetypeConstant.EXO_HIDDENABLE);
          copyNode.save();
          if (outsideRequester) {
            giveRead(session, (ExtendedNode) copyNode, currentUser);
          }
          placed.add(index);
          if (sourceEntityFolder.get() == null
              && isSourceEntityFolder(sourceEntityIdNode, rootNode, sourceEntityType, sourceEntityId)) {
            sourceEntityFolder.set(sourceEntityIdNode);
          }
        } else {
          // Read before the copy: a copy whose origin can't be recorded isn't made
          long originSpaceId = copyOrigins == null ? 0 : getSourceSpaceId(attachmentNode);
          session.save();
          Workspace workspace = session.getWorkspace();
          String sourcePath = attachmentNode.getPath();
          workspace.copy(sourcePath, destPath);
          // Before this session reads the copy, so that its own writes start from the list the arrival left
          if (!arriveOrDeleteCopy(workspace.getName(), sourcePath, destPath, actingIdentity, linkedByEditor)) {
            // The attachment stays its source document, as for a copy that fails
            return;
          }
          Node copyNode = (Node) session.getItem(destPath);
          copyNode.addMixin(NodetypeConstant.EXO_HIDDENABLE);
          processDocument(copyNode, currentUser);
          String copyId = ((ExtendedNode) copyNode).getIdentifier();
          // Before the copy is read for the requester, whom its folder doesn't name
          if (outsideRequester && !giveReadOnlyOrDeleteCopy(session, (ExtendedNode) copyNode, currentUser)) {
            return;
          }
          Attachment copyAttachment = attachmentService.getAttachmentById(copyId);
          updatedAttachments.put(index, copyAttachment);
          placed.add(index);
          if (copyOrigins != null) {
            copyOrigins.put(copyId, originSpaceId);
          }
        }
      } catch (Exception e) {
        LOG.error("Error while moving or copying attachments", e);
        if (outsideRequester) {
          discardChanges(session);
        }
      }
    });
    removeEmptySourceEntityFolder(sourceEntityFolder.get());
    if (session != null) {
      session.logout();
    }
    updatedAttachments.forEach(attachments::set);
    return placed.stream().map(attachments::get).toList();
  }

  @Override
  public void moveAttachmentsToEntity(Long userId,
                                      Long sourceEntityId,
                                      String sourceEntityType,
                                      Long destEntityId,
                                      String destEntityType,
                                      Long projectId) {
    List<Attachment> attachments = new ArrayList<>();
    try {
      attachments = attachmentService.getAttachmentsByEntity(userId, sourceEntityId, sourceEntityType);
    } catch (Exception e) {
      LOG.error("Error while getting entity attachments", e);
    }
    if (!attachments.isEmpty()) {
      moveOrCopyAttachmentsJcrNodes(attachments,
                                    sourceEntityId,
                                    sourceEntityType,
                                    destEntityId,
                                    destEntityType,
                                    false,
                                    projectId,
                                    null);
      linkFromEntityToEntity(userId, attachments, sourceEntityId, sourceEntityType, destEntityId, destEntityType, true);
    } else {
      createWorkflowTaskFolder(userId, projectId, destEntityType, destEntityId);
    }
  }
  @Override
  public void moveAttachmentsToEntity(List<Attachment> attachments,
                                      Long userId,
                                      Long sourceEntityId,
                                      String sourceEntityType,
                                      Long destEntityId,
                                      String destEntityType,
                                      Long projectId) {
    if (attachments!= null && !attachments.isEmpty()) {
      moveOrCopyAttachmentsJcrNodes(attachments,
                                    sourceEntityId,
                                    sourceEntityType,
                                    destEntityId,
                                    destEntityType,
                                    false,
                                    projectId,
                                    null);
      linkFromEntityToEntity(userId, attachments, sourceEntityId, sourceEntityType, destEntityId, destEntityType, true);
    } else {
      createWorkflowTaskFolder(userId, projectId, destEntityType, destEntityId);
    }
  }

  @Override
  public boolean isOutsideRequester(long userId, long projectId) throws IllegalAccessException {
    Space space = getProcessSpace(projectId, null);
    return space != null && getDocumentSpaceGuard().isDocumentsKeptInside(space)
        && !spaceService.isMember(space, getActingAclIdentity(userId).getUserId());
  }

  @Override
  public List<SkippedAttachment> moveOutsideRequesterAttachments(List<Attachment> attachments,
                                                                 long userId,
                                                                 long draftId,
                                                                 long taskId,
                                                                 long projectId) {
    if (attachments == null || attachments.isEmpty()) {
      createWorkflowTaskFolder(userId, projectId, TASK_ENTITY_TYPE, taskId, true);
      return Collections.emptyList();
    }
    // Before the files move: the requester, who then only reads them, could no longer detach them from the draft
    try {
      attachmentService.deleteAllEntityAttachments(userId, draftId, WORK_DRAFT_ENTITY_TYPE);
    } catch (Exception e) {
      LOG.error("Error while removing the attachments of the request draft {}", draftId, e);
    }
    List<Attachment> requestAttachments = new ArrayList<>(attachments);
    List<Attachment> placed = moveOrCopyAttachmentsJcrNodes(requestAttachments,
                                                            draftId,
                                                            WORK_DRAFT_ENTITY_TYPE,
                                                            taskId,
                                                            TASK_ENTITY_TYPE,
                                                            false,
                                                            projectId,
                                                            null,
                                                            true);
    Space space = getProcessSpace(projectId, null);
    List<SkippedAttachment> notLinked = new ArrayList<>();
    for (Attachment attachment : requestAttachments) {
      String attachmentId = attachment.getId();
      long spaceId = space == null ? 0 : space.getSpaceId();
      if (!placed.contains(attachment)) {
        notLinked.add(new SkippedAttachment(attachmentId, spaceId, attachmentId, true));
        continue;
      }
      try {
        attachmentService.linkCreatorAttachmentToEntity(userId, taskId, TASK_ENTITY_TYPE, attachmentId);
      } catch (ActivityAttachmentRefusedException e) {
        LOG.warn("The requester's own file {} is refused on their request {}", attachmentId, taskId, e);
        notLinked.add(new SkippedAttachment(attachmentId, spaceId, attachmentId));
      } catch (Exception e) {
        LOG.error("The requester's own file {} isn't linked to their request {}", attachmentId, taskId, e);
        notLinked.add(new SkippedAttachment(attachmentId, spaceId, attachmentId, true));
      }
    }
    return notLinked;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @Deprecated(forRemoval = true)
  public void copyAttachmentsToEntity(Long userId,
                                      Long sourceEntityId,
                                      String sourceEntityType,
                                      Long destEntityId,
                                      String destEntityType,
                                      Long projectId) {
    List<Attachment> attachments = new ArrayList<>();
    try {
      attachments = attachmentService.getAttachmentsByEntity(userId, sourceEntityId, sourceEntityType);
    } catch (Exception e) {
      LOG.error("Error while getting entity attachments", e);
    }
    if (!attachments.isEmpty()) {
      moveOrCopyAttachmentsJcrNodes(attachments, sourceEntityId, sourceEntityType, destEntityId, destEntityType, true, projectId, null);
      linkFromEntityToEntity(userId, attachments, sourceEntityId, sourceEntityType, destEntityId, destEntityType, false);
    }
  }

  @Override
  public Map<String, Long> copyAttachmentsToEntity(List<Attachment> attachments,
                                                   Long userId,
                                                   Long sourceEntityId,
                                                   String sourceEntityType,
                                                   Long destEntityId,
                                                   String destEntityType,
                                                   Long projectId) {
    Map<String, Long> copyOrigins = new HashMap<>();
    if (attachments != null && !attachments.isEmpty()) {
      moveOrCopyAttachmentsJcrNodes(attachments,
                                    sourceEntityId,
                                    sourceEntityType,
                                    destEntityId,
                                    destEntityType,
                                    true,
                                    projectId,
                                    copyOrigins);
      linkFromEntityToEntity(userId, attachments, sourceEntityId, sourceEntityType, destEntityId, destEntityType, false);
    }
    return copyOrigins;
  }

  @Override
  public List<Attachment> selectDraftAttachments(long userId,
                                                 long workflowId,
                                                 long projectId,
                                                 List<SkippedAttachment> skippedAttachments) throws IllegalAccessException {
    List<Attachment> attachments = attachmentService.getAttachmentsByEntity(userId, workflowId, WORKFLOW_ENTITY_TYPE);
    if (attachments.isEmpty()) {
      return attachments;
    }
    SessionProvider systemProvider = createSystemProvider();
    try {
      Session systemSession = systemProvider.getSession(Utils.getCurrentWorkspace(repositoryService),
                                                        repositoryService.getCurrentRepository());
      return decideRequesterAttachments(userId,
                                        null,
                                        projectId,
                                        attachments,
                                        systemSession,
                                        Collections.emptySet(),
                                        Collections.emptyMap(),
                                        skippedAttachments);
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't check the documents of the process " + workflowId + " a draft copies", e);
    } finally {
      systemProvider.close();
    }
  }

  @Override
  public List<Attachment> checkRequestAttachments(long userId,
                                                  long draftId,
                                                  long workflowId,
                                                  long projectId,
                                                  List<Attachment> selectedAttachments,
                                                  Map<String, Long> copyOrigins,
                                                  List<SkippedAttachment> skippedAttachments) throws IllegalAccessException {
    if (selectedAttachments == null || selectedAttachments.isEmpty()) {
      return selectedAttachments;
    }
    List<Node> skippedDraftCopies = new ArrayList<>();
    List<Attachment> requestAttachments;
    SessionProvider systemProvider = createSystemProvider();
    try {
      Session systemSession = systemProvider.getSession(Utils.getCurrentWorkspace(repositoryService),
                                                        repositoryService.getCurrentRepository());
      // The draft's copies: those its first save made and recorded, still in its folder of the process space's drive
      String draftFolderPath = getEntityFolderPath(projectId, WORK_DRAFT_ENTITY_TYPE, draftId);
      Map<String, Long> recordedOrigins = copyOrigins == null ? Collections.emptyMap() : copyOrigins;
      Set<String> draftCopyIds = new HashSet<>();
      for (Attachment attachment : selectedAttachments) {
        if (attachment != null && recordedOrigins.containsKey(attachment.getId())
            && isInFolder(systemSession, attachment.getId(), draftFolderPath)) {
          draftCopyIds.add(attachment.getId());
        }
      }
      List<SkippedAttachment> skipped = new ArrayList<>();
      requestAttachments = decideRequesterAttachments(userId,
                                                      workflowId,
                                                      projectId,
                                                      selectedAttachments,
                                                      systemSession,
                                                      draftCopyIds,
                                                      recordedOrigins,
                                                      skipped);
      for (SkippedAttachment skippedAttachment : skipped) {
        String attachmentId = skippedAttachment.getAttachmentId();
        // Only the draft's own copies are deleted, in its folder wherever its process lies now
        if (recordedOrigins.containsKey(attachmentId)
            && isInEntityFolder(systemSession, attachmentId, draftFolderPath, WORK_DRAFT_ENTITY_TYPE, draftId)) {
          skippedDraftCopies.add(((ExtendedSession) systemSession).getNodeByIdentifier(attachmentId));
        }
      }
      deleteSkippedDraftCopies(systemSession, skippedDraftCopies, draftId);
      skippedAttachments.addAll(skipped);
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't check the documents of the request draft " + draftId, e);
    } finally {
      systemProvider.close();
    }
    return requestAttachments;
  }

  @Override
  public List<Attachment> selectRequestAttachments(long userId,
                                                   long draftId,
                                                   long workflowId,
                                                   long projectId,
                                                   List<Attachment> sentAttachments) throws IllegalAccessException {
    List<Attachment> draftAttachments = attachmentService.getAttachmentsByEntity(userId, draftId, WORK_DRAFT_ENTITY_TYPE);
    Set<String> drivePickIds = sentAttachments == null ? Collections.emptySet() : getDrivePickIds(sentAttachments.stream());
    Set<String> processIds = draftAttachments.isEmpty() ? Collections.emptySet() : getLinkedIds(userId, workflowId);
    return selectAttachments(userId,
                             draftAttachments,
                             drivePickIds,
                             processIds,
                             WORK_DRAFT_ENTITY_TYPE,
                             draftId,
                             projectId);
  }

  @Override
  public Attachment[] selectProcessAttachments(long userId,
                                               long workflowId,
                                               long projectId,
                                               Attachment[] sentAttachments) throws IllegalAccessException {
    if (sentAttachments == null || sentAttachments.length == 0) {
      return sentAttachments;
    }
    Set<String> linkedIds = workflowId > 0 ? getLinkedIds(userId, workflowId) : Collections.emptySet();
    // An attachment the process's attachment list already holds has nothing to
    // link, move or copy, whatever the user's rights on it
    List<Attachment> attachmentsToLink = Arrays.stream(sentAttachments)
                                               .filter(attachment -> attachment != null && !linkedIds.contains(attachment.getId()))
                                               .collect(Collectors.toList());
    return selectAttachments(userId,
                             attachmentsToLink,
                             getDrivePickIds(Arrays.stream(sentAttachments)),
                             Collections.emptySet(),
                             WORKFLOW_ENTITY_TYPE,
                             workflowId,
                             projectId).toArray(new Attachment[0]);
  }

  /**
   * {@inheritDoc} The documents are read through a system session, as the
   * selection already checked the user's read of the ones sent, and the
   * process holds the linked ones whoever reads them.
   */
  @Override
  public void checkProcessAttachments(long userId,
                                      long workflowId,
                                      long projectId,
                                      String spaceId,
                                      Set<String> requesterEntries,
                                      Attachment[] selectedAttachments) throws IllegalAccessException {
    Set<String> attachmentIds = new LinkedHashSet<>();
    if (selectedAttachments != null) {
      Arrays.stream(selectedAttachments)
            .filter(attachment -> attachment != null && StringUtils.isNotBlank(attachment.getId()))
            .forEach(attachment -> attachmentIds.add(attachment.getId()));
    }
    if (workflowId > 0) {
      attachmentIds.addAll(getLinkedIds(userId, workflowId));
    }
    if (attachmentIds.isEmpty()) {
      return;
    }
    Space processSpace = getProcessSpace(projectId, spaceId);
    DocumentSpaceGuard guard = getDocumentSpaceGuard();
    Map<String, Boolean> keptInsideBySpace = new HashMap<>();
    SessionProvider systemProvider = createSystemProvider();
    try {
      Session systemSession = systemProvider.getSession(Utils.getCurrentWorkspace(repositoryService),
                                                        repositoryService.getCurrentRepository());
      for (String attachmentId : attachmentIds) {
        Node node = getNodeOrNull(systemSession, attachmentId);
        Space space = node == null ? null : getKeptInsideSpace(guard, node, keptInsideBySpace);
        if (space != null && (processSpace == null || !space.getId().equals(processSpace.getId())
            || !ProcessesUtils.isGrantedToMembersOnly(spaceService, space, requesterEntries))) {
          throw new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_COPY_MOVE_SHORTCUT,
                                                       space.getSpaceId(),
                                                       guard.getDocumentIdentifier(node),
                                                       ATTACH_TO_PROCESS_ACTION);
        }
      }
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't check the documents the process " + workflowId + " will hold", e);
    } finally {
      systemProvider.close();
    }
  }

  @Override
  public Attachment createNewFormDocument(Long userIdentityId,
                                          String title,
                                          String path,
                                          String pathDrive,
                                          String templateName,
                                          String entityType,
                                          Long entityId) throws Exception {
    WorkFlow workFlow = null;
    if (entityId != null && entityType != null && Objects.equals(entityType, WORKFLOW_ENTITY_TYPE)) {
      // Checked before the document exists, so that a refusal leaves nothing behind
      ProcessesService processesService = CommonsUtils.getService(ProcessesService.class);
      workFlow = processesService.getWorkFlow(entityId, userIdentityId);
      if (workFlow == null) {
        throw new ObjectNotFoundException("Workflow " + entityId + " not found");
      }
      if (workFlow.getAcl() == null || !workFlow.getAcl().isCanEdit()) {
        throw new IllegalAccessException("User " + userIdentityId + " isn't allowed to edit the process " + entityId);
      }
      checkFormDocumentFolder(workFlow, path, pathDrive);
    }
    Identity identity = ConversationState.getCurrent().getIdentity();
    Attachment attachment = attachmentService.createNewDocument(identity, title, path, pathDrive, templateName);
    if (workFlow != null) {
      linkAttachmentsToEntity(new Attachment[] { attachment },
                              userIdentityId,
                              entityId,
                              entityType,
                              workFlow.getProjectId());
    }
    return attachmentService.getAttachmentById(attachment.getId());
  }

  /**
   * Decides, under "Keep documents inside the space", a form document to
   * create for a process before it exists: created in the folder the user
   * chose, found as the attachment service finds it, then moved into the
   * process's folder, it may be created in a folder of a space keeping its
   * documents inside only when the process is in that space and its stored
   * requester entries grant the right to submit a request to members of that
   * space only. A refusal names the folder, the document not existing yet.
   * Nothing is written.
   *
   * @throws DocumentKeptInsideRefusedException when the document would leave
   *           its space or reach requesters who aren't members of it
   */
  private void checkFormDocumentFolder(WorkFlow workFlow, String path, String pathDrive) throws Exception {
    if (StringUtils.isEmpty(path) || StringUtils.isEmpty(pathDrive)) {
      // The attachment service refuses the document; a blank path is the drive's root, decided as such
      return;
    }
    Session userSession = Utils.getSession(sessionProviderService, repositoryService);
    Node folder = Utils.getParentFolderNode(userSession, manageDriveService, nodeHierarchyCreator, nodeFinder, pathDrive, path);
    DocumentSpaceGuard guard = getDocumentSpaceGuard();
    Space space = guard.getDocumentSpace(folder);
    if (space == null || !guard.isDocumentsKeptInside(space)) {
      return;
    }
    Space processSpace = ProcessesUtils.getProjectParentSpace(projectService, spaceService, workFlow.getProjectId());
    if (processSpace == null || !space.getId().equals(processSpace.getId())
        || !ProcessesUtils.isGrantedToMembersOnly(spaceService, space, workFlow.getManager())) {
      throw new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_COPY_MOVE_SHORTCUT,
                                                   space.getSpaceId(),
                                                   guard.getDocumentIdentifier(folder),
                                                   ATTACH_TO_PROCESS_ACTION);
    }
  }

  /**
   * Keeps an attachment whose id is in {@code copiedIds}, marked to be copied,
   * then one in the entity's folder in the process space's drive, or for a
   * draft in its folder at the root of the drive of any existing space, marked
   * to be moved, and any other one only when the user's own session reads it
   * and it is a document, a file or a shortcut: one the user may remove is
   * marked to be moved, unless picked from a drive, and every other one to be
   * copied. The platform's session moves or copies them afterwards, so the
   * user's rights are checked here, before anything is written. For a
   * process, the node the session reads, a shortcut's link node, is also read
   * by the user without the platform administrators' entry, as the attachment
   * service checks a link to a process (D-45): one the user reads only
   * through that entry is refused as one they can't read.
   *
   * @param copiedIds ids kept without the user's read check, and marked to be
   *          copied
   * @throws IllegalAccessException when the user can't read an attachment, or
   *           reads one to link to a process only through the platform
   *           administrators' entry
   * @throws IllegalArgumentException when the user reads an attachment that
   *           is not a document, a folder for instance, which the platform's
   *           session would move or copy with every node below it
   */
  private List<Attachment> selectAttachments(long userId,
                                             List<Attachment> attachments,
                                             Set<String> drivePickIds,
                                             Set<String> copiedIds,
                                             String entityType,
                                             long entityId,
                                             long projectId) throws IllegalAccessException {
    List<Attachment> selected = new ArrayList<>();
    if (attachments == null || attachments.isEmpty()) {
      return selected;
    }
    String entityFolderPath = entityId > 0 ? getEntityFolderPath(projectId, entityType, entityId) : null;
    Identity aclIdentity = getActingAclIdentity(userId);
    boolean withoutAdministrators = WORKFLOW_ENTITY_TYPE.equals(entityType);
    SessionProvider userSessionProvider = Utils.getUserSessionProvider(repositoryService, aclIdentity);
    try {
      Session systemSession = Utils.getSystemSession(sessionProviderService, repositoryService);
      Session userSession = userSessionProvider.getSession(Utils.getCurrentWorkspace(repositoryService),
                                                           repositoryService.getCurrentRepository());
      for (Attachment attachment : attachments) {
        if (attachment == null || StringUtils.isBlank(attachment.getId())) {
          continue;
        }
        String attachmentId = attachment.getId();
        if (copiedIds.contains(attachmentId)) {
          attachment.setEXoDrive(true);
          selected.add(attachment);
        } else if (isInEntityFolder(systemSession, attachmentId, entityFolderPath, entityType, entityId)) {
          attachment.setEXoDrive(false);
          selected.add(attachment);
        } else {
          Node node = getReadableNode(userSession, attachmentId);
          if (node == null) {
            throw new IllegalAccessException("User " + userId + " can't read the attachment " + attachmentId);
          }
          if (withoutAdministrators && !getDocumentArrival().readsWithoutAdministrators(node, aclIdentity)) {
            throw new IllegalAccessException("User " + userId + " reads the attachment " + attachmentId
                + " only through the platform administrators' entry");
          }
          if (!isDocument(node)) {
            throw new IllegalArgumentException(NOT_A_DOCUMENT);
          }
          attachment.setEXoDrive(drivePickIds.contains(attachmentId) || !PermissionUtil.canRemoveNode(node));
          selected.add(attachment);
        }
      }
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't check the attachments of " + entityType + " " + entityId, e);
    } finally {
      userSessionProvider.close();
    }
    return selected;
  }

  /**
   * Decides the attachments a requester's draft or request takes under "Keep
   * documents inside the space". A document of a space keeping its documents
   * inside may go only to the drive of the process's own space: any other one
   * refuses the draft or the request, before anything else is decided. When
   * the process's space keeps its documents inside, a requester who is not a
   * member of it now takes none of the process's documents, whatever space
   * they come from, as a copy of them would lie in that space's drive (D-44),
   * nor any other document that space keeps inside: each is left out and added
   * to {@code skippedAttachments}, under the process's space. The process's
   * documents are the ones linked to it and the draft's recorded copies; any
   * other attachment, one the requester adds, is decided by the drive it lies
   * in.
   * A draft's copy, made and recorded by the draft's first save, refuses as
   * the document it was copied from, by the space recorded for it, and, unless
   * it still lies in the draft's folder in the process space's drive, also by
   * the drive it lies in, a copy left in another space's drive after its
   * process moved; any other node, one with no origin recorded included (a
   * copy made before origins were recorded, a node placed there by hand), is
   * decided by the drive it lies in.
   *
   * @param workflowId id of the process, whose linked documents are read only
   *          for a requester they are left out for, null when the attachments
   *          are those documents
   * @param draftCopyIds ids of the draft's copies lying in its folder of the
   *          process space's drive, decided by their origin alone
   * @param copyOrigins the space each draft copy was copied from, 0 for none,
   *          by attachment id
   * @return the attachments taken, in their order, an attachment whose node
   *         no longer exists included, which the move or the copy logs
   * @throws DocumentKeptInsideRefusedException when a document would leave its
   *           space
   * @throws IllegalAccessException when the requester isn't the current user
   * @throws RepositoryException when a document's space can't be read
   */
  private List<Attachment> decideRequesterAttachments(long userId,
                                                      Long workflowId,
                                                      long projectId,
                                                      List<Attachment> attachments,
                                                      Session systemSession,
                                                      Set<String> draftCopyIds,
                                                      Map<String, Long> copyOrigins,
                                                      List<SkippedAttachment> skippedAttachments) throws IllegalAccessException,
                                                                                                  RepositoryException {
    DocumentSpaceGuard guard = getDocumentSpaceGuard();
    Map<String, Boolean> keptInsideBySpace = new HashMap<>();
    Space processSpace = getProcessSpace(projectId, null);
    Map<String, Node> nodes = new HashMap<>();
    Set<String> keptInsideIds = new HashSet<>();
    for (Attachment attachment : attachments) {
      String attachmentId = attachment == null ? null : attachment.getId();
      Node node = StringUtils.isBlank(attachmentId) ? null : getNodeOrNull(systemSession, attachmentId);
      if (node == null) {
        continue;
      }
      nodes.put(attachmentId, node);
      for (Space space : getKeptInsideSpaces(guard, node, attachmentId, draftCopyIds, copyOrigins, keptInsideBySpace)) {
        if (processSpace == null || !space.getId().equals(processSpace.getId())) {
          throw new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_COPY_MOVE_SHORTCUT,
                                                       space.getSpaceId(),
                                                       guard.getDocumentIdentifier(node),
                                                       ATTACH_TO_PROCESS_ACTION);
        }
        keptInsideIds.add(attachmentId);
      }
    }
    if (nodes.isEmpty() || processSpace == null
        || !keptInsideBySpace.computeIfAbsent(processSpace.getId(), id -> guard.isDocumentsKeptInside(processSpace))
        || spaceService.isMember(processSpace, getActingAclIdentity(userId).getUserId())) {
      return new ArrayList<>(attachments);
    }
    List<Attachment> taken = new ArrayList<>();
    Set<String> processDocumentIds = new HashSet<>(copyOrigins.keySet());
    processDocumentIds.addAll(workflowId == null ? nodes.keySet() : getLinkedIds(userId, workflowId));
    for (Attachment attachment : attachments) {
      Node node = attachment == null ? null : nodes.get(attachment.getId());
      if (node != null && (keptInsideIds.contains(attachment.getId()) || processDocumentIds.contains(attachment.getId()))) {
        skippedAttachments.add(new SkippedAttachment(attachment.getId(),
                                                     processSpace.getSpaceId(),
                                                     guard.getDocumentIdentifier(node)));
      } else {
        taken.add(attachment);
      }
    }
    return taken;
  }

  /**
   * Deletes the draft's copies of process documents its requester may no
   * longer take, rather than moving them into the request, then the draft's
   * folder they leave empty; one whose deletion fails stays in the draft's
   * folder it lies in, logged.
   */
  private void deleteSkippedDraftCopies(Session systemSession, List<Node> draftCopies, long draftId) {
    for (Node draftCopy : draftCopies) {
      try {
        Node draftFolder = draftCopy.getParent();
        draftCopy.remove();
        systemSession.save();
        removeEmptySourceEntityFolder(draftFolder);
      } catch (RepositoryException e) {
        LOG.error("A copy the requester may no longer take stays in the folder of the request draft {}", draftId, e);
        discardChanges(systemSession);
      }
    }
  }

  private void discardChanges(Session session) {
    try {
      session.refresh(false);
    } catch (RepositoryException e) {
      LOG.warn("The session's pending changes could not be discarded", e);
    }
  }

  /**
   * @return the space keeping its documents inside that the node belongs to,
   *         a shortcut deciding as its target, null when its space doesn't
   *         keep them inside or it lies in no space; whether a space keeps its
   *         documents inside is read once per map
   * @throws RepositoryException when the node's space can't be read
   */
  private Space getKeptInsideSpace(DocumentSpaceGuard guard,
                                   Node node,
                                   Map<String, Boolean> keptInsideBySpace) throws RepositoryException {
    Space space = guard.getDocumentSpace(node);
    if (space == null) {
      return null;
    }
    return keptInsideBySpace.computeIfAbsent(space.getId(), id -> guard.isDocumentsKeptInside(space)) ? space : null;
  }

  /**
   * @return the spaces keeping their documents inside that decide the node:
   *         for a draft's copy, its recorded origin's, and the drive's it
   *         lies in unless it lies in the draft's folder of the process
   *         space's drive; for any other node, its drive's
   */
  private List<Space> getKeptInsideSpaces(DocumentSpaceGuard guard,
                                          Node node,
                                          String attachmentId,
                                          Set<String> draftCopyIds,
                                          Map<String, Long> copyOrigins,
                                          Map<String, Boolean> keptInsideBySpace) throws RepositoryException {
    List<Space> spaces = new ArrayList<>(2);
    Long originSpaceId = copyOrigins.get(attachmentId);
    if (originSpaceId != null) {
      Space originSpace = getRecordedKeptInsideSpace(guard, originSpaceId, keptInsideBySpace);
      if (originSpace != null) {
        spaces.add(originSpace);
      }
    }
    if (!draftCopyIds.contains(attachmentId)) {
      Space driveSpace = getKeptInsideSpace(guard, node, keptInsideBySpace);
      if (driveSpace != null) {
        spaces.add(driveSpace);
      }
    }
    return spaces;
  }

  /**
   * @param spaceId the id of the space a draft's copy was copied from, 0 for
   *          none
   * @return that space when it keeps its documents inside now, null otherwise
   *         or when it no longer exists
   */
  private Space getRecordedKeptInsideSpace(DocumentSpaceGuard guard, long spaceId, Map<String, Boolean> keptInsideBySpace) {
    Space space = spaceId <= 0 ? null : spaceService.getSpaceById(String.valueOf(spaceId));
    if (space == null) {
      return null;
    }
    return keptInsideBySpace.computeIfAbsent(space.getId(), id -> guard.isDocumentsKeptInside(space)) ? space : null;
  }

  /**
   * @return the id of the space the node lies in, a shortcut's target's, 0
   *         for none
   * @throws RepositoryException when its space can't be read
   */
  private long getSourceSpaceId(Node node) throws RepositoryException {
    Space space = getDocumentSpaceGuard().getDocumentSpace(node);
    return space == null ? 0 : space.getSpaceId();
  }

  /**
   * @return the space a process will be in once saved: the space sent, or
   *         when none is sent the space of its project, null for none
   */
  private Space getProcessSpace(long projectId, String spaceId) {
    if (spaceId != null) {
      return spaceService.getSpaceById(spaceId);
    }
    return projectId > 0 ? ProcessesUtils.getProjectParentSpace(projectService, spaceService, projectId) : null;
  }

  /**
   * @return true when the attachment's node lies directly in the folder at the
   *         path, false for no path or a node that no longer exists
   */
  private boolean isInFolder(Session session, String attachmentId, String folderPath) throws RepositoryException {
    if (folderPath == null) {
      return false;
    }
    Node node = getNodeOrNull(session, attachmentId);
    return node != null && folderPath.equals(node.getParent().getPath());
  }

  private Node getNodeOrNull(Session session, String attachmentId) throws RepositoryException {
    try {
      return ((ExtendedSession) session).getNodeByIdentifier(attachmentId);
    } catch (ItemNotFoundException e) {
      LOG.debug("Attachment {} no longer exists", attachmentId, e);
      return null;
    }
  }

  private Set<String> getLinkedIds(long userId, long workflowId) throws IllegalAccessException {
    return attachmentService.getAttachmentsByEntity(userId, workflowId, WORKFLOW_ENTITY_TYPE)
                            .stream()
                            .map(Attachment::getId)
                            .collect(Collectors.toSet());
  }

  private Set<String> getDrivePickIds(Stream<Attachment> attachments) {
    return attachments.filter(attachment -> attachment != null && attachment.isEXoDrive())
                      .map(Attachment::getId)
                      .collect(Collectors.toSet());
  }

  /**
   * @return the security identity of the user, who must be the current
   *         thread's: a user session is opened as the thread's user, whatever
   *         identity it is built with
   */
  private Identity getActingAclIdentity(long userId) throws IllegalAccessException {
    org.exoplatform.social.core.identity.model.Identity userIdentity = identityManager.getIdentity(String.valueOf(userId));
    Identity aclIdentity = userIdentity == null ? null : userACL.getUserIdentity(userIdentity.getRemoteId());
    if (aclIdentity == null) {
      throw new IllegalAccessException("User " + userId + " isn't an active user");
    }
    ConversationState conversationState = ConversationState.getCurrent();
    if (conversationState == null || !aclIdentity.getUserId().equals(conversationState.getIdentity().getUserId())) {
      throw new IllegalAccessException("User " + userId + " isn't the current user");
    }
    return aclIdentity;
  }

  /**
   * @return true for a file or a shortcut, the nodes an attachment names
   */
  private boolean isDocument(Node node) throws RepositoryException {
    return node.isNodeType(NodetypeConstant.NT_FILE) || node.isNodeType(NodetypeConstant.EXO_SYMLINK);
  }

  /**
   * Looks the node up by identifier rather than by UUID: a shortcut isn't
   * referenceable, and its identifier is what the attachment holds.
   */
  private Node getReadableNode(Session userSession, String attachmentId) throws RepositoryException {
    try {
      return ((ExtendedSession) userSession).getNodeByIdentifier(attachmentId);
    } catch (AccessDeniedException | ItemNotFoundException e) {
      LOG.debug("Attachment {} isn't readable by the user", attachmentId, e);
      return null;
    }
  }

  private boolean isInEntityFolder(Session systemSession,
                                   String attachmentId,
                                   String entityFolderPath,
                                   String entityType,
                                   long entityId) throws RepositoryException {
    if (entityId <= 0) {
      return false;
    }
    Node folder;
    try {
      folder = ((ExtendedSession) systemSession).getNodeByIdentifier(attachmentId).getParent();
    } catch (ItemNotFoundException e) {
      return false;
    }
    return folder.getPath().equals(entityFolderPath)
        || (WORK_DRAFT_ENTITY_TYPE.equals(entityType) && isEntityFolderInASpaceDrive(folder, entityType, entityId));
  }

  /**
   * A draft's folder is made in the drive of the space its process is in when
   * the draft is saved, and stays there when the process moves to another
   * space.
   *
   * @return true when the folder is the entity's folder at the root of the
   *         drive of an existing space
   */
  private boolean isEntityFolderInASpaceDrive(Node folder, String entityType, long entityId) throws RepositoryException {
    if (!String.valueOf(entityId).equals(folder.getName())) {
      return false;
    }
    Node entityTypeFolder = folder.getParent();
    if (!entityType.equals(entityTypeFolder.getName())) {
      return false;
    }
    String groupId = getDriveGroupId(entityTypeFolder.getParent().getPath());
    return groupId != null && spaceService.getSpaceByGroupId(groupId) != null;
  }

  /**
   * @return the group of the drive whose home path the group drive template
   *         gives this path, null when the template gives it no group
   */
  private String getDriveGroupId(String path) {
    DriveData template = manageDriveService.getGroupDriveTemplate();
    String templatePath = template == null ? null : template.getHomePath();
    int index = templatePath == null ? -1 : templatePath.indexOf(GROUP_ID_PARAMETER);
    if (index < 0) {
      return null;
    }
    String prefix = templatePath.substring(0, index);
    String suffix = templatePath.substring(index + GROUP_ID_PARAMETER.length());
    if (path.length() <= prefix.length() + suffix.length() || !path.startsWith(prefix) || !path.endsWith(suffix)) {
      return null;
    }
    return path.substring(prefix.length(), path.length() - suffix.length());
  }

  /**
   * @return the path of the folder the processes keep for the entity's
   *         attachments in the process space's drive, null when the process
   *         has no space
   */
  private String getEntityFolderPath(long projectId, String entityType, long entityId) {
    Space space = ProcessesUtils.getProjectParentSpace(projectId);
    if (space == null) {
      return null;
    }
    try {
      DriveData driveData = manageDriveService.getGroupDrive(space.getGroupId());
      return driveData == null ? null : (driveData.getHomePath() + "/" + entityType + "/" + entityId).replace("//", "/");
    } catch (Exception e) {
      LOG.warn("Can't get the drive of the space {}", space.getGroupId(), e);
      return null;
    }
  }

  /**
   * Removes the source entity folder once every attachment is processed,
   * whether the list's last one was moved or copied, and only when the folder
   * holds no node any more, so the committed removal never deletes content.
   */
  private void removeEmptySourceEntityFolder(Node sourceEntityFolder) {
    if (sourceEntityFolder == null) {
      return;
    }
    try {
      if (!sourceEntityFolder.hasNodes()) {
        Node parent = sourceEntityFolder.getParent();
        sourceEntityFolder.remove();
        // A node save commits only its own subtree: the removal is saved through the removed folder's parent
        parent.save();
      }
    } catch (Exception e) {
      LOG.error("Error while removing the emptied source folder of the moved attachments", e);
    }
  }

  /**
   * @return true when the node is the source entity's folder in the drive of
   *         the process's space, or, for a draft, at the root of the drive of
   *         another existing space, where it stays when the process moves
   */
  private boolean isSourceEntityFolder(Node node,
                                       Node driveRootNode,
                                       String entityType,
                                       Long entityId) throws RepositoryException {
    return isEntityFolder(node, driveRootNode, entityType, entityId)
        || (node != null && entityId != null && WORK_DRAFT_ENTITY_TYPE.equals(entityType)
            && node.getPrimaryNodeType().isNodeType(NodetypeConstant.NT_FOLDER)
            && isEntityFolderInASpaceDrive(node, entityType, entityId));
  }

  /**
   * @return true when the node is the folder the processes keep for the
   *         entity's attachments in the process drive
   */
  private boolean isEntityFolder(Node node, Node driveRootNode, String entityType, Long entityId) throws RepositoryException {
    return node != null && entityType != null && entityId != null
        && node.getPath().equals(driveRootNode.getPath() + "/" + entityType + "/" + entityId)
        && node.getPrimaryNodeType().isNodeType(NodetypeConstant.NT_FOLDER);
  }

  /**
   * Gives a copy that arrives in a space's drive from outside that drive the
   * space's access, through ecms' arrival helper: the creator's entries are
   * removed but for what the folder the copy lies in names them for, and that
   * folder's entries are merged, only when the acting user could read the
   * copy's source where it lies: a copy of a source they could not read keeps
   * the access lists it was copied with, its creator's entries removed, and
   * takes none of the folder's, which would give that user and the space a
   * document they cannot read at its source. A process's own document copied
   * into a request merges whoever creates the request: the link to the process
   * checked that its user may edit the process and could read the document
   * (D-42), links stored before these checks being trusted alike
   * ({@link ArrivalOrigin#linked}). A copy made inside the drive takes its
   * folder's access instead ({@link #takeFolderAccess}). Any other copy keeps
   * the access lists it was copied with: its source's own list when the
   * source holds one, its folder's when it holds none. It runs once the copy
   * has committed, through system sessions of its own. When the arrival fails on any node, or whether
   * the copy arrives in a space cannot be read, the copy is deleted by its id;
   * a copy whose deletion fails is recorded for the retry, with the acting
   * user and the source's path, keeping what the arrival left, or the lists
   * it was copied with when its space could not be read; a copy whose id
   * cannot be read is left as it is, with the lists it was copied with,
   * logged.
   *
   * @param workspace the copy's workspace
   * @param sourcePath the path the copy was made from
   * @param copyPath the copy's path
   * @param actingIdentity the user the copy is made for
   * @param linkedByEditor true for a process's own document copied into a
   *          request, whose link checked an editor's right and read, links
   *          stored before these checks being trusted alike
   * @return true when the copy is kept as the attachment, false when it was
   *         not given the space's access
   */
  private boolean arriveOrDeleteCopy(String workspace,
                                     String sourcePath,
                                     String copyPath,
                                     Identity actingIdentity,
                                     boolean linkedByEditor) {
    DocumentSpaceGuard guard = getDocumentSpaceGuard();
    String drive = guard.getDriveRootOf(copyPath);
    if (drive == null) {
      return true;
    }
    if (sourcePath.equals(drive) || sourcePath.startsWith(drive + "/")) {
      return takeFolderAccess(workspace, copyPath, drive);
    }
    DocumentArrival arrival = getDocumentArrival();
    ArrivalOrigin origin = linkedByEditor ? ArrivalOrigin.linked(actingIdentity, workspace, sourcePath)
                                          : ArrivalOrigin.of(actingIdentity, workspace, sourcePath);
    String copyId = null;
    String folderId = null;
    Space space;
    SessionProvider systemProvider = createSystemProvider();
    try {
      Session systemSession = systemProvider.getSession(workspace, repositoryService.getCurrentRepository());
      Node copy = (Node) systemSession.getItem(copyPath);
      copyId = ((ExtendedNode) copy).getIdentifier();
      Node folder = copy.getParent();
      folderId = ((ExtendedNode) folder).getIdentifier();
      space = arrival.getArrivalSpace(sourcePath, folder);
    } catch (Exception e) {
      if (copyId == null) {
        LOG.error("Copy at {} not identified: whether it arrives in a space could not be read, it keeps the access lists it was copied with",
                  copyPath,
                  e);
      } else {
        LOG.error("Copy {} at {}: whether it arrives in a space could not be read", copyId, copyPath, e);
        deleteCopy(workspace,
                   copyId,
                   drive,
                   folderId,
                   origin,
                   "whether it arrives in a space could not be read",
                   "the access lists it was copied with");
      }
      return false;
    } finally {
      systemProvider.close();
    }
    if (space == null) {
      return true;
    }
    ArrivalOutcome outcome = arrival.arrive(workspace, copyId, space, origin);
    if (outcome.isComplete()) {
      return true;
    }
    deleteCopy(workspace,
               copyId,
               drive,
               folderId,
               origin,
               "its arrival in space " + space.getId() + " failed on nodes " + outcome.getFailedNodeIds() + ", undoing "
                   + outcome.getRemovals() + " creator entry removals",
               "what its arrival left");
    return false;
  }

  /**
   * Gives a copy made inside a space's drive the access of the folder it lies
   * in, in place of the lists its source and the nodes below it hold: neither
   * the copy nor a node below it keeps a list of its own. Whoever the copy is
   * made for, no read is checked here: a process's own document was checked
   * when it was linked to the process, links stored before that check being
   * trusted alike, and any other one when it was selected
   * ({@link #selectAttachments}). The source is never written. When a step
   * fails, the copy is deleted; one whose deletion fails too is not recorded,
   * since the retry of an arrival would keep its source's list, and is left
   * unlinked, logged; one whose id cannot be read is left as it is, logged.
   *
   * @param drive the root of the drive both the source and the copy lie in
   * @return true when the copy is kept as the attachment
   */
  private boolean takeFolderAccess(String workspace, String copyPath, String drive) {
    String copyId = null;
    SessionProvider systemProvider = createSystemProvider();
    try {
      Session systemSession = systemProvider.getSession(workspace, repositoryService.getCurrentRepository());
      ExtendedNode copy = (ExtendedNode) systemSession.getItem(copyPath);
      copyId = copy.getIdentifier();
      removeOwnAccess(systemSession, copy, copy);
      return true;
    } catch (Exception e) {
      if (copyId == null) {
        LOG.error("Copy at {} not identified: it keeps the access lists it was copied with", copyPath, e);
      } else {
        LOG.error("Copy {} at {} could not take its folder's access", copyId, copyPath, e);
        deleteCopy(workspace,
                   copyId,
                   drive,
                   null,
                   null,
                   "it could not take its folder's access",
                   "the access lists it was copied with, or its folder's entries, and is to be deleted by hand");
      }
      return false;
    } finally {
      systemProvider.close();
    }
  }

  /**
   * Makes a node, then each node below it, read its parent's access list: the
   * parent's entries are written on the node and saved before its own list is
   * removed, since removing the mixin alone leaves the list in effect.
   *
   * @param copy the copied document, checked out before the first write when
   *          it is kept checked in
   */
  void removeOwnAccess(Session session, ExtendedNode node, ExtendedNode copy) throws RepositoryException {
    if (node.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
      if (!copy.isCheckedOut()) {
        copy.checkout();
      }
      node.setPermissions(getPermissions((ExtendedNode) node.getParent()));
      session.save();
      node.removeMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
      session.save();
    }
    NodeIterator children = node.getNodes();
    while (children.hasNext()) {
      removeOwnAccess(session, (ExtendedNode) children.nextNode(), copy);
    }
  }

  /**
   * Moves a file that drops its own access list, and the ones below it, before
   * the move: whatever fails once it is moved, nobody they name reads it at its
   * destination. When a step fails and the file is still in its folder, it gets
   * them back.
   */
  private void moveWithoutOwnAccess(Session session, ExtendedNode file, String destPath) throws RepositoryException {
    Map<String, Map<String, String[]>> ownLists = new LinkedHashMap<>();
    readOwnAccess(file, ownLists);
    String path = file.getPath();
    try {
      removeOwnAccess(session, file, file);
      session.getWorkspace().move(path, destPath);
    } catch (Exception e) {
      discardChanges(session);
      restoreOwnAccess(session, file.getIdentifier(), path, ownLists);
      throw e;
    }
  }

  /** Reads the access list of a node and of each one below it that has its own, by node id, a parent first */
  private void readOwnAccess(ExtendedNode node, Map<String, Map<String, String[]>> ownLists) throws RepositoryException {
    if (node.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
      ownLists.put(node.getIdentifier(), getPermissions(node));
    }
    NodeIterator children = node.getNodes();
    while (children.hasNext()) {
      readOwnAccess((ExtendedNode) children.nextNode(), ownLists);
    }
  }

  private void restoreOwnAccess(Session session,
                                String fileId,
                                String path,
                                Map<String, Map<String, String[]>> ownLists) {
    try {
      if (!path.equals(((ExtendedSession) session).getNodeByIdentifier(fileId).getPath())) {
        // The error came once the move was done, from a listener of it
        return;
      }
      for (Map.Entry<String, Map<String, String[]>> ownList : ownLists.entrySet()) {
        ExtendedNode node = (ExtendedNode) ((ExtendedSession) session).getNodeByIdentifier(ownList.getKey());
        if (!node.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
          node.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
        }
        node.setPermissions(ownList.getValue());
      }
      session.save();
    } catch (Exception e) {
      LOG.error("File {}, which could not be moved, could not get its own access lists back: they are to be checked by hand",
                fileId,
                e);
      discardChanges(session);
    }
  }

  private static Map<String, String[]> getPermissions(ExtendedNode node) throws RepositoryException {
    Map<String, String[]> permissions = new HashMap<>();
    for (AccessControlEntry entry : node.getACL().getPermissionEntries()) {
      permissions.merge(entry.getIdentity(), new String[] { entry.getPermission() }, ArrayUtils::addAll);
    }
    return permissions;
  }

  /**
   * Gives a copy its folder's access and one user the read of it: no entry the
   * copy or a node below it held is kept, so that nobody else its former drive
   * let in reads it in the space. When a step fails, the copy is deleted.
   *
   * @return false when the copy was not given that access
   */
  private boolean giveReadOnlyOrDeleteCopy(Session session, ExtendedNode copy, String username) throws RepositoryException {
    String copyId = copy.getIdentifier();
    String copyPath = copy.getPath();
    try {
      removeOwnAccess(session, copy, copy);
      giveRead(session, copy, username);
      return true;
    } catch (Exception e) {
      LOG.error("Copy {} at {} could not take its folder's access and its requester's read", copyId, copyPath, e);
      discardChanges(session);
      deleteCopy(session.getWorkspace().getName(),
                 copyId,
                 getDocumentSpaceGuard().getDriveRootOf(copyPath),
                 null,
                 null,
                 "it could not take its folder's access and its requester's read",
                 "the access lists it was copied with, or its folder's entries, and is to be deleted by hand");
      return false;
    }
  }

  /** Adds one user's read to a file that has its folder's access */
  void giveRead(Session session, ExtendedNode file, String username) throws RepositoryException {
    if (!file.isCheckedOut()) {
      file.checkout();
    }
    // The mixin gives the file its folder's entries as a list of its own
    file.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
    file.setPermission(username, new String[] { PermissionType.READ });
    session.save();
  }

  /**
   * Deletes a copy by its id through a system session of its own; a copy
   * whose deletion fails is recorded for the retry, with its origin, when it
   * has one.
   *
   * @param origin the acting user and the source's path, which the retry
   *          decides from again; null when no retry of an arrival applies
   * @param reason why the copy is deleted, for the log
   * @param kept the access lists the copy keeps when its deletion fails, for
   *          the log
   */
  private void deleteCopy(String workspace,
                          String copyId,
                          String drive,
                          String folderId,
                          ArrivalOrigin origin,
                          String reason,
                          String kept) {
    SessionProvider systemProvider = createSystemProvider();
    try {
      Session systemSession = systemProvider.getSession(workspace, repositoryService.getCurrentRepository());
      ((ExtendedSession) systemSession).getNodeByIdentifier(copyId).remove();
      systemSession.save();
      LOG.error("Copy {} deleted, the attachment staying its source document: {}", copyId, reason);
    } catch (Exception e) {
      LOG.error("Copy {} could not be deleted ({}): it keeps {}", copyId, reason, kept, e);
      if (origin != null) {
        getArrivalFailureRecorder().record(ArrivalFailureRecord.arrival(copyId, workspace, drive, folderId, null, origin));
      }
    } finally {
      systemProvider.close();
    }
  }

  protected DocumentArrival getDocumentArrival() {
    return DocumentArrival.getInstance();
  }

  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
  }

  protected SpaceSecurityService getSpaceSecurityService() {
    return CommonsUtils.getService(SpaceSecurityService.class);
  }

  protected ArrivalFailureRecorder getArrivalFailureRecorder() {
    return ArrivalFailureRecorder.getInstance();
  }

  protected SessionProvider createSystemProvider() {
    return SessionProvider.createSystemProvider();
  }

  private void processDocument(Node node, String currentUser) {
    try {
      org.exoplatform.social.core.identity.model.Identity identity =
                                                                   identityManager.getOrCreateIdentity(OrganizationIdentityProvider.NAME,
                                                                                                       currentUser);
      String newNameSuffix = "";
      String name = node.getName();
      int pointIndex = name.lastIndexOf(".");
      String extension = pointIndex != -1 ? name.substring(pointIndex) : "";
      if (identity != null) {
        Profile profile = identity.getProfile();
        newNameSuffix = " - ".concat(profile.getFullName() + " - ").concat(LocalDate.now().format(formatter));
      }
      String newName = pointIndex != -1 ? name.substring(0, pointIndex).concat(newNameSuffix) : name.concat(newNameSuffix);
      if (name.endsWith(DOCXF_EXTENSION)) {
        newName = newName.concat(OFORM_EXTENSION);
        // A shortcut's link node holds no content of its own
        if (node.hasNode(NodetypeConstant.JCR_CONTENT)) {
          Node content = node.getNode(NodetypeConstant.JCR_CONTENT);
          content.setProperty(NodetypeConstant.JCR_MIME_TYPE, DOC_OFORM_MIMETYPE);
        }
      } else {
        newName = newName.concat(extension);
      }
      if (node.hasProperty(NodetypeConstant.EXO_TITLE)) {
        node.setProperty(NodetypeConstant.EXO_TITLE, newName);
      }
      if (node.hasProperty(NodetypeConstant.EXO_NAME)) {
        node.setProperty(NodetypeConstant.EXO_NAME, newName);
      }
      node.save();
    } catch (RepositoryException e) {
      LOG.error("Error while processing docxf file", e);
    }

  }

  /**
   * Gives the participants of a process's project the read of a folder, and
   * its managers every right on it. A user named by id whose rights the
   * project withdraws, having left its space, gets no entry.
   */
  private void putProjectPermissions(ProjectDto project, Map<String, String[]> permissions) {
    Set<String> withdrawnUsers = getWithdrawnUsers(project);
    project.getParticipator()
           .stream()
           .filter(participator -> !withdrawnUsers.contains(participator))
           .forEach(participator -> permissions.put(participator, new String[] { PermissionType.READ }));
    project.getManager()
           .stream()
           .filter(manager -> !withdrawnUsers.contains(manager))
           .forEach(manager -> permissions.put(manager, PermissionType.ALL));
  }

  /**
   * @return the users the project names by id whose rights it withdraws, by
   *         its own rule ({@link ProjectDto#isMemberOfProjectSpaces}) read on
   *         the committed rows of the spaces its managers name: a disabled
   *         user who is still a member keeps them. None when its managers name
   *         no space
   */
  private Set<String> getWithdrawnUsers(ProjectDto project) {
    Set<String> users = Stream.concat(project.getParticipator().stream(), project.getManager().stream())
                              .filter(entry -> StringUtils.isNotBlank(entry) && !entry.contains(":") && !entry.startsWith("/"))
                              .collect(Collectors.toSet());
    if (users.isEmpty()) {
      return users;
    }
    Set<Space> spaces = project.getManager()
                               .stream()
                               .map(MembershipEntry::parse)
                               .filter(Objects::nonNull)
                               .map(MembershipEntry::getGroup)
                               .distinct()
                               .map(spaceService::getSpaceByGroupId)
                               .filter(Objects::nonNull)
                               .collect(Collectors.toSet());
    return users.stream().filter(user -> {
      Set<MembershipEntry> memberships = spaces.stream()
                                               .filter(space -> holdsMemberRow(space, user))
                                               .map(space -> new MembershipEntry(space.getGroupId()))
                                               .collect(Collectors.toSet());
      return !project.isMemberOfProjectSpaces(new Identity(user, memberships));
    }).collect(Collectors.toSet());
  }

  /**
   * @return true when the user, disabled or not, holds a member or a manager
   *         row of the space: SpaceSecurityService#getCommittedMembers leaves
   *         the disabled ones out
   */
  private boolean holdsMemberRow(Space space, String username) {
    Set<SpaceMembershipStatus> statuses = getSpaceSecurityService().getMemberStatuses(space.getSpaceId(), username);
    return statuses.contains(SpaceMembershipStatus.MEMBER) || statuses.contains(SpaceMembershipStatus.MANAGER);
  }

  private void createWorkflowTaskFolder(long userId, long projectId, String entityType, long entityId) {
    createWorkflowTaskFolder(userId, projectId, entityType, entityId, false);
  }

  /**
   * @param outsideRequester whether the user requests from outside a space
   *          that keeps its documents inside: the folder doesn't name them
   */
  private void createWorkflowTaskFolder(long userId,
                                        long projectId,
                                        String entityType,
                                        long entityId,
                                        boolean outsideRequester) {
    org.exoplatform.social.core.identity.model.Identity userIdentity = identityManager.getIdentity(String.valueOf(userId));
    Map<String, String[]> permissions = new HashMap<>();
    permissions.put(GROUP_ADMINISTRATORS, PermissionType.ALL);
    permissions.put(GROUP_PROCESSES, PermissionType.ALL);
    if (!outsideRequester) {
      permissions.put(userIdentity.getRemoteId(), PermissionType.ALL);
    }
    ProjectDto projectDto;
    Space space = ProcessesUtils.getProjectParentSpace(projectId);
    try {
      projectDto = projectService.getProject(projectId);
      putProjectPermissions(projectDto, permissions);
      if (space != null) {
        String groupId = space.getGroupId();
        boolean spaceHasARedactor = space != null && space.getRedactors() != null && space.getRedactors().length > 0;
        if (spaceHasARedactor) {
          permissions.put("redactor:" + groupId, PermissionType.ALL);
        } else {
          permissions.put("*:" + groupId, PermissionType.ALL);
        }
      }
    } catch (EntityNotFoundException e) {
      LOG.error("Task project not found", e);
      return;
    }
    Session jcrSession;
    try {
      jcrSession = Utils.getSystemSession(this.sessionProviderService, this.repositoryService);
    } catch (RepositoryException e) {
      LOG.error("Error while getting jcr session", e);
      return;
    }
    final Session session = jcrSession;
    final ProjectDto project = projectDto;
    try {
      DriveData driveData;
      Node rootNode;
      if (space != null) {
        driveData = manageDriveService.getGroupDrive(space.getGroupId());
        rootNode = (Node) session.getItem(driveData.getHomePath());
      } else {
        String user = project.getManager().iterator().next();
        driveData = manageDriveService.getUserDrive(user);
        String publicFolderPath = driveData.getHomePath().replace(PRIVATE_FOLDER, PUBLIC_FOLDER);
        rootNode = (Node) session.getItem(publicFolderPath);
      }
      Node destEntityNode;
      if (!rootNode.hasNode(entityType)) {
        destEntityNode = rootNode.addNode(entityType, NodetypeConstant.NT_FOLDER);
        destEntityNode.addMixin(NodetypeConstant.EXO_HIDDENABLE);
      } else {
        destEntityNode = rootNode.getNode(entityType);
      }
      if (!destEntityNode.hasNode(String.valueOf(entityId))) {
        destEntityNode = destEntityNode.addNode(String.valueOf(entityId), NodetypeConstant.NT_FOLDER);
        destEntityNode.addMixin(NodetypeConstant.EXO_HIDDENABLE);
      } else {
        destEntityNode = destEntityNode.getNode(String.valueOf(entityId));
      }
      if (destEntityNode.canAddMixin(NodetypeConstant.EXO_PRIVILEGEABLE)) {
        destEntityNode.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
      }
      Map<String, String[]> unmodifiablePermissions = Collections.unmodifiableMap(permissions);
      ((ExtendedNode) destEntityNode).setPermissions(unmodifiablePermissions);
      session.save();
    } catch (Exception e) {
      LOG.error("Error while Creating entity folder", e);
    }
  }
}
