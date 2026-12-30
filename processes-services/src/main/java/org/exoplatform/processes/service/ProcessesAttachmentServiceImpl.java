package org.exoplatform.processes.service;

import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.ecm.utils.permission.PermissionUtil;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.constant.KeptInsideDecision;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.model.RequestFile;
import org.exoplatform.processes.model.RequestFiles;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.storage.DraftCopyOriginStorage;
import org.exoplatform.processes.storage.LinkedFile;
import org.exoplatform.processes.storage.RequestFileReader;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.attachments.utils.EntityBuilder;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.LinkManager;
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
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;

import javax.jcr.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import io.meeds.social.space.security.exception.SpaceSecurityRefusedException;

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

  private final DocumentService        documentService;

  private final LinkManager            linkManager;

  private final ProjectAccess          projectAccess;

  private final DriveRoots             driveRoots;

  private final RequestFileReader      requestFileReader;

  private final KeptInsideRule         keptInsideRule;

  private final DraftCopyOriginStorage draftCopyOriginStorage;

  private static final String          NOT_A_DOCUMENT       = "attachment_is_not_a_document";

  private static final String          PRIVATE_FOLDER       = "/Private";

  private static final String          PUBLIC_FOLDER        = "/Public";

  private static final String          DOC_OFORM_MIMETYPE   = "application/pdf";

  private static final String          DOCXF_EXTENSION      = ".pdf";

  private static final String          OFORM_EXTENSION      = ".pdf";
  
  private static final String          WORKFLOW_ENTITY_TYPE = "workflow";

  private static final String          WORK_DRAFT_ENTITY_TYPE = "workdraft";

  /**
   * The entity types whose folders only the processes write. A {@code task}
   * folder is shared with the Tasks add-on, whose attachments drawer creates
   * visible {@code task/<task id>} folders in the same drive.
   */
  private static final Set<String>     PROCESSES_ONLY_ENTITY_TYPES = Set.of(WORKFLOW_ENTITY_TYPE, WORK_DRAFT_ENTITY_TYPE);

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
                                        SpaceService spaceService,
                                        DocumentService documentService,
                                        LinkManager linkManager,
                                        Authenticator authenticator,
                                        RequestFileReader requestFileReader,
                                        KeptInsideRule keptInsideRule,
                                        DraftCopyOriginStorage draftCopyOriginStorage) {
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
    this.documentService = documentService;
    this.linkManager = linkManager;
    this.requestFileReader = requestFileReader;
    this.keptInsideRule = keptInsideRule;
    this.draftCopyOriginStorage = draftCopyOriginStorage;
    this.projectAccess = new ProjectAccess(authenticator, false);
    this.driveRoots = new DriveRoots(manageDriveService, spaceService);
  }

  @Override
  public boolean linkAttachmentsToEntity(Attachment[] attachments, Long userId, Long entityId, String entityType, Long projectId) {
    if (attachments == null || attachments.length == 0) {
      return true;
    }
    boolean linked = true;
    for (Attachment attachment : attachments) {
      try {
        attachmentService.linkAttachmentToEntity(userId, entityId, entityType, attachment.getId());
      } catch (Exception e) {
        LOG.error("Error while attaching files to entity", e);
        linked = false;
      }
    }
    return moveOrCopyAttachmentsJcrNodes(Arrays.asList(attachments), entityId, entityType, entityId, entityType, false, projectId)
        && linked;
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

  /**
   * Moves or copies the attachments, through the platform's session, into the
   * hidden {@code <entity type>/<entity id>} folder of the drive the call
   * resolves, gives that folder the processes' explicit permissions and hides
   * each moved or copied node. A copy takes the folder's access in place of
   * its source's. The copies replace their originals in
   * {@code attachments}. Nothing is checked as the user here: a link takes
   * what {@code selectProcessAttachments} selected, or the document
   * {@code createNewFormDocument} has just created, the caller of a move has
   * checked the user's right on each attachment, and a draft's first save
   * copies every attachment its process holds.
   *
   * @param attachments the attachments to move or copy
   * @param sourceEntityId the id of the entity they come from
   * @param sourceEntityType the type of the entity they come from
   * @param destEntityId the id of the entity they go to
   * @param destEntityType the type of the entity they go to
   * @param copy true to copy every attachment, false to move each one that
   *          wasn't picked from a drive
   * @param projectId the id of the Task project of the process
   * @return true when every attachment was moved or copied
   */
  private boolean moveOrCopyAttachmentsJcrNodes(List<Attachment> attachments,
                                             Long sourceEntityId,
                                             String sourceEntityType,
                                             Long destEntityId,
                                             String destEntityType,
                                             boolean copy,
                                             Long projectId) {
    Map<String, String[]> permissions = new HashMap<>();
    Map<Integer, Attachment> updatedAttachments = new HashMap<>();
    String currentUser = ConversationState.getCurrent().getIdentity().getUserId();
    ProjectDto projectDto;
    Space space = ProcessesUtils.getProjectParentSpace(projectId);
    try {
      projectDto = projectService.getProject(projectId);
      permissions.putAll(projectAccess.getPermissions(projectDto, space));
      permissions.put(currentUser, PermissionType.ALL);
    } catch (EntityNotFoundException e) {
      LOG.error("Task project not found", e);
      return false;
    }
    Session jcrSession;
    try {
      jcrSession = Utils.getSystemSession(this.sessionProviderService, this.repositoryService);
    } catch (RepositoryException e) {
      LOG.error("Error while getting jcr session", e);
      return false;
    }
    final Session session = jcrSession;
    final ProjectDto project = projectDto;
    boolean toDraft = WORK_DRAFT_ENTITY_TYPE.equals(destEntityType);
    // The source entity folder a moved attachment left, removed once every attachment is processed
    AtomicReference<Node> sourceEntityFolder = new AtomicReference<>();
    AtomicBoolean done = new AtomicBoolean(true);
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

        Node destEntityNode = getHiddenFolder(rootNode, destEntityType, PROCESSES_ONLY_ENTITY_TYPES.contains(destEntityType));
        if (!destEntityNode.hasNode(String.valueOf(destEntityId))) {
          destEntityNode.addNode(String.valueOf(destEntityId), NodetypeConstant.NT_FOLDER);
        }
        String newPath = destEntityType.concat("/").concat(String.valueOf(destEntityId));
        Node attachmentNode = session.getNodeByUUID(attachmentId);
        Node destNode = Utils.getParentFolderNode(session,
                                                  this.manageDriveService,
                                                  this.nodeHierarchyCreator,
                                                  this.nodeFinder,
                                                  driveData.getName(),
                                                  newPath);
        if (PROCESSES_ONLY_ENTITY_TYPES.contains(destEntityType)) {
          removeMembersOwnership(session, destEntityNode);
          removeMembersOwnership(session, destNode);
        }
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
          Workspace workspace = session.getWorkspace();
          workspace.move(attachmentNode.getPath(), destPath);
          Node copyNode = (Node) session.getItem(destPath);
          copyNode.addMixin(NodetypeConstant.EXO_HIDDENABLE);
          copyNode.save();
          if (sourceEntityFolder.get() == null
              && isSourceEntityFolder(sourceEntityIdNode, rootNode, sourceEntityType, sourceEntityId)) {
            sourceEntityFolder.set(sourceEntityIdNode);
          }
        } else {
          // Read before the copy: one whose origin can't be read isn't made
          Space originSpace = toDraft ? requestFileReader.getSpace(attachmentNode) : null;
          session.save();
          Workspace workspace = session.getWorkspace();
          workspace.copy(attachmentNode.getPath(), destPath);
          Node copyNode = (Node) session.getItem(destPath);
          copyNode.addMixin(NodetypeConstant.EXO_HIDDENABLE);
          processDocument(copyNode, currentUser);
          if (!takeFolderAccess(workspace.getName(), destPath)) {
            // The attachment stays its source document, as for a copy that fails
            done.set(false);
            return;
          }
          String copyId = copyNode.getUUID();
          if (toDraft && !recordOrigin(destEntityId, copyId, originSpace)) {
            deleteCopy(workspace.getName(), destPath);
            done.set(false);
            return;
          }
          Attachment copyAttachment = attachmentService.getAttachmentById(copyId);
          updatedAttachments.put(index, copyAttachment);
        }
      } catch (Exception e) {
        LOG.error("Error while moving or copying attachments", e);
        done.set(false);
      }
    });
    removeEmptySourceEntityFolder(sourceEntityFolder.get());
    if (session != null) {
      session.logout();
    }
    updatedAttachments.forEach(attachments::set);
    return done.get();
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
                                    projectId);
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
                                    projectId);
      linkFromEntityToEntity(userId, attachments, sourceEntityId, sourceEntityType, destEntityId, destEntityType, true);
    } else {
      createWorkflowTaskFolder(userId, projectId, destEntityType, destEntityId);
    }
  }

  @Override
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
      moveOrCopyAttachmentsJcrNodes(attachments, sourceEntityId, sourceEntityType, destEntityId, destEntityType, true, projectId);
      linkFromEntityToEntity(userId, attachments, sourceEntityId, sourceEntityType, destEntityId, destEntityType, false);
    }
  }

  @Override
  public RequestFiles selectRequestAttachments(long userId,
                                               long draftId,
                                               long workflowId,
                                               long projectId,
                                               List<String> uploadedAttachmentIds) throws IllegalAccessException {
    List<String> linkedIds = getLinkIds(draftId, WORK_DRAFT_ENTITY_TYPE);
    Map<String, RequestFile> files = new LinkedHashMap<>();
    RequestFiles requestFiles = new RequestFiles(new ArrayList<>(), new LinkedHashSet<>(linkedIds));
    Map<String, Long> origins = draftCopyOriginStorage.getOrigins(draftId);
    if (linkedIds.isEmpty() && origins.isEmpty()) {
      return requestFiles;
    }
    String userName = getCurrentUser(userId).getUserId();
    Set<String> processIds = new HashSet<>(getLinkIds(workflowId, WORKFLOW_ENTITY_TYPE));
    String draftFolderPath = getEntityFolderPath(projectId, WORK_DRAFT_ENTITY_TYPE, draftId);
    // The files the shortcuts that lie outside the draft's folder lead to
    Map<String, String> targetIds = new HashMap<>();
    // The documents their space keeps inside, by link
    Map<String, LinkedFile> keptInside = new LinkedHashMap<>();
    Set<String> deletedCopyIds;
    Map<Long, KeptInsideDecision> decisions = new HashMap<>();
    Space requestSpace = ProcessesUtils.getProjectParentSpace(projectId);
    try {
      Session systemSession = Utils.getSystemSession(sessionProviderService, repositoryService);
      for (String fileId : linkedIds) {
        boolean ofProcess = processIds.contains(fileId);
        boolean movable = !ofProcess && uploadedAttachmentIds != null && uploadedAttachmentIds.contains(fileId);
        LinkedFile file = requestFileReader.read(fileId, userName);
        boolean inDraftFolder = isInEntityFolder(systemSession, fileId, draftFolderPath, WORK_DRAFT_ENTITY_TYPE, draftId);
        if (!inDraftFolder && file.targetId() != null) {
          targetIds.put(fileId, file.targetId());
        }
        if (inDraftFolder || (file.available() && (ofProcess || file.readable()))) {
          if (!file.document()) {
            throw new IllegalArgumentException(NOT_A_DOCUMENT);
          }
          List<Space> spaces = getDecidingSpaces(file,
                                                 DraftCopyOriginStorage.getSpaceId(origins, fileId, file.targetId()),
                                                 inDraftFolder,
                                                 requestSpace);
          if (isLeftInItsSpace(file, fileId, spaces, requestSpace, userName, decisions)) {
            if (file.readable()) {
              keptInside.put(fileId, file);
            }
            // One of the process's own that the user can't open is counted, as any other file they can't open
            continue;
          }
          files.put(fileId, new RequestFile(fileId, file.title(), ofProcess, movable));
        }
      }
      deletedCopyIds = getDeletedCopyIds(origins, requestSpace, userName, decisions);
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't check the attachments of the request draft " + draftId, e);
    }
    // Told once no document refuses the request
    keptInside.forEach((fileId, file) -> reportKeptInside(requestSpace, file, fileId, userName));
    requestFiles.setDocumentKeptInside(!keptInside.isEmpty() || !deletedCopyIds.isEmpty());
    List<String> toldIds = linkedIds.stream()
                                    .filter(fileId -> !keptInside.containsKey(fileId) && !deletedCopyIds.contains(fileId))
                                    .toList();
    keepOneFilePerTarget(draftId, toldIds, targetIds, files, requestFiles);
    requestFiles.getFiles().addAll(files.values());
    return requestFiles;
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
    Set<String> drivePickIds = getDrivePickIds(Arrays.stream(sentAttachments));
    return selectAttachments(userId,
                             attachmentsToLink,
                             attachmentId -> !drivePickIds.contains(attachmentId),
                             WORKFLOW_ENTITY_TYPE,
                             workflowId,
                             projectId).toArray(new Attachment[0]);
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
   * Records the space of a copy's source, before the draft links the copy.
   *
   * @return false when it can't be recorded: the copy would be taken for a file
   *         of the draft's own
   */
  private boolean recordOrigin(long draftId, String copyId, Space originSpace) {
    try {
      draftCopyOriginStorage.save(draftId, copyId, originSpace);
      return true;
    } catch (RuntimeException e) {
      LOG.error("The origin of the copy {} could not be recorded: the draft {} doesn't take it", copyId, draftId, e);
      return false;
    }
  }

  /**
   * Finds the spaces that decide a file: the one of the document it was copied
   * from, when recorded, wherever the copy lies now and even through a shortcut
   * to it, and the one it lies in or leads to. The request's own space doesn't count for a file that lies in the
   * draft's folder, since its drive holds every draft's file; that folder may
   * lie in the space its process has left, or hold a shortcut to another space.
   *
   * @param originSpaceId the id of the space recorded for the file, 0 for none
   */
  private List<Space> getDecidingSpaces(LinkedFile file, long originSpaceId, boolean inDraftFolder, Space requestSpace) {
    List<Space> spaces = new ArrayList<>();
    // A space that no longer exists keeps nothing
    Space originSpace = originSpaceId == 0 ? null : spaceService.getSpaceById(String.valueOf(originSpaceId));
    if (originSpace != null) {
      spaces.add(originSpace);
    }
    if (file.space() != null && !(inDraftFolder && KeptInsideRule.isSame(file.space(), requestSpace))) {
      spaces.add(file.space());
    }
    return spaces;
  }

  /**
   * Finds the draft's copies that a former sending deleted since the request's
   * space keeps their documents from this requester, who is told so again.
   *
   * @return the identifiers of the copies that no longer exist, empty when the
   *         requester may take the documents of the space
   */
  private Set<String> getDeletedCopyIds(Map<String, Long> origins,
                                        Space requestSpace,
                                        String userName,
                                        Map<Long, KeptInsideDecision> decisions) throws RepositoryException {
    Set<String> copyIds = new HashSet<>();
    if (requestSpace == null) {
      return copyIds;
    }
    for (Map.Entry<String, Long> origin : origins.entrySet()) {
      if (origin.getValue() == requestSpace.getSpaceId()
          && decide(requestSpace, requestSpace, userName, decisions) == KeptInsideDecision.LEFT_OUT
          && !requestFileReader.exists(origin.getKey())) {
        copyIds.add(origin.getKey());
      }
    }
    return copyIds;
  }

  private KeptInsideDecision decide(Space space,
                                    Space requestSpace,
                                    String userName,
                                    Map<Long, KeptInsideDecision> decisions) {
    return decisions.computeIfAbsent(space.getSpaceId(), id -> keptInsideRule.decide(space, requestSpace, userName));
  }

  /**
   * @param spaces the spaces that decide the document
   * @param decisions the decisions already made for this request, by space
   * @return true when the request is sent without the document
   * @throws SpaceSecurityRefusedException when the document refuses the request
   */
  private boolean isLeftInItsSpace(LinkedFile file,
                                   String fileId,
                                   List<Space> spaces,
                                   Space requestSpace,
                                   String userName,
                                   Map<Long, KeptInsideDecision> decisions) throws SpaceSecurityRefusedException {
    boolean leftOut = false;
    for (Space space : spaces) {
      KeptInsideDecision decision = decide(space, requestSpace, userName, decisions);
      if (decision == KeptInsideDecision.REFUSED) {
        reportKeptInside(space, file, fileId, userName);
        throw new SpaceSecurityRefusedException(KeptInsideRule.REFUSAL_CODE);
      }
      leftOut |= decision == KeptInsideDecision.LEFT_OUT;
    }
    return leftOut;
  }

  private void reportKeptInside(Space space, LinkedFile file, String fileId, String userName) {
    keptInsideRule.report(space, file.targetId() == null ? fileId : file.targetId(), userName);
  }

  /**
   * Leaves a shortcut out when the file it leads to is taken, or when a former
   * shortcut to that file is, and counts the other files left out.
   *
   * @param draftId the draft's id
   * @param linkedIds the ids of the draft's files, the first attached first, but
   *          for the documents their space keeps inside
   * @param targetIds the ids of the files the shortcuts lead to, by shortcut
   * @param files the files to take, by id, whose shortcuts left out are removed
   */
  private void keepOneFilePerTarget(long draftId,
                                    List<String> linkedIds,
                                    Map<String, String> targetIds,
                                    Map<String, RequestFile> files,
                                    RequestFiles requestFiles) {
    Map<String, RequestFile> firstShortcuts = new HashMap<>();
    for (String fileId : linkedIds) {
      String targetId = targetIds.get(fileId);
      RequestFile file = files.get(fileId);
      RequestFile original = targetId == null ? null : files.getOrDefault(targetId, firstShortcuts.get(targetId));
      if (original != null) {
        if (files.remove(fileId) != null) {
          original.getShortcuts().add(file);
        }
      } else if (file == null) {
        LOG.error("The file {} of the draft {} is no longer available: it is left out of its request", fileId, draftId);
        requestFiles.addUnavailable();
      } else if (targetId != null) {
        firstShortcuts.put(targetId, file);
      }
    }
  }

  /**
   * Keeps an attachment in the entity's folder in the process space's drive,
   * marked to be moved, and any other one only when the user's own session
   * reads it: one that {@code movable} accepts and the user may remove is marked
   * to be moved, and every other one to be copied. The platform's session moves
   * or copies them afterwards, so the user's rights are checked here, before
   * anything is written.
   *
   * @param movable tells whether an attachment, by its id, may be moved from
   *          where it lies
   */
  private List<Attachment> selectAttachments(long userId,
                                             List<Attachment> attachments,
                                             Predicate<String> movable,
                                             String entityType,
                                             long entityId,
                                             long projectId) throws IllegalAccessException {
    List<Attachment> selected = new ArrayList<>();
    if (attachments == null || attachments.isEmpty()) {
      return selected;
    }
    String entityFolderPath = entityId > 0 ? getEntityFolderPath(projectId, entityType, entityId) : null;
    SessionProvider userSessionProvider = getUserSessionProvider(userId);
    try {
      Session systemSession = Utils.getSystemSession(sessionProviderService, repositoryService);
      Session userSession = userSessionProvider.getSession(Utils.getCurrentWorkspace(repositoryService),
                                                           repositoryService.getCurrentRepository());
      for (Attachment attachment : attachments) {
        if (attachment == null || StringUtils.isBlank(attachment.getId())) {
          continue;
        }
        String attachmentId = attachment.getId();
        if (isInEntityFolder(systemSession, attachmentId, entityFolderPath, entityType, entityId)) {
          attachment.setEXoDrive(false);
          selected.add(attachment);
        } else {
          Node node = getReadableNode(userSession, attachmentId);
          if (node == null) {
            throw new IllegalAccessException("User " + userId + " can't read the attachment " + attachmentId);
          }
          attachment.setEXoDrive(!movable.test(attachmentId) || !PermissionUtil.canRemoveNode(node));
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
   * {@inheritDoc}
   */
  @Override
  public List<Attachment> getProcessDocuments(long userId, long workflowId) throws IllegalAccessException {
    List<Attachment> attachments = attachmentService.getAttachmentsByEntity(userId, workflowId, WORKFLOW_ENTITY_TYPE);
    List<Attachment> documents = new ArrayList<>();
    if (attachments == null || attachments.isEmpty()) {
      return documents;
    }
    Session systemSession;
    String workspace;
    try {
      systemSession = Utils.getSystemSession(sessionProviderService, repositoryService);
      workspace = Utils.getCurrentWorkspace(repositoryService);
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't read the documents of the process " + workflowId, e);
    }
    for (Attachment attachment : attachments) {
      if (attachment == null || StringUtils.isBlank(attachment.getId())) {
        continue;
      }
      if (attachment.getAcl() != null && attachment.getAcl().isCanAccess()) {
        documents.add(attachment);
        continue;
      }
      // The user's session lists a document it can't read by its id alone: its
      // title, stored name, type, size and update date are read as the
      // platform, and the user's denied access is kept
      Attachment document = readAsPlatform(systemSession, workspace, attachment.getId());
      if (document != null) {
        documents.add(withMetadataOnly(document, attachment.getAcl()));
      }
    }
    return documents;
  }

  /**
   * Keeps of a document read as the platform only its metadata: id, title,
   * path (its stored name), type, size and update date, with the user's own
   * permission; its links, preview breadcrumb, creator and last modifier,
   * creation date, version and drive are dropped.
   *
   * @param document the document read as the platform
   * @param userAcl the user's permission on it
   * @return a document holding its metadata only
   */
  private static Attachment withMetadataOnly(Attachment document, org.exoplatform.services.attachments.model.Permission userAcl) {
    Attachment metadata = new Attachment();
    metadata.setId(document.getId());
    metadata.setTitle(document.getTitle());
    metadata.setPath(document.getPath());
    metadata.setMimetype(document.getMimetype());
    metadata.setSize(document.getSize());
    metadata.setUpdated(document.getUpdated());
    metadata.setAcl(userAcl);
    return metadata;
  }

  /**
   * Builds a process document as the platform reads it, the way the
   * attachment service builds one for a user who may read it, so that its
   * update date compares with the request copy's.
   *
   * @param systemSession the platform's session
   * @param workspace the current workspace
   * @param attachmentId the document's node id
   * @return the document, or null when it is gone or trashed
   */
  private Attachment readAsPlatform(Session systemSession, String workspace, String attachmentId) {
    try {
      return EntityBuilder.fromAttachmentNode(repositoryService, documentService, linkManager, workspace, systemSession, attachmentId);
    } catch (ObjectNotFoundException | ItemNotFoundException | PathNotFoundException e) {
      LOG.debug("Process document {} can't be read and is left out: {}", attachmentId, e.getClass().getSimpleName());
      return null;
    } catch (Exception e) {
      throw new IllegalStateException("Can't read the process document " + attachmentId, e);
    }
  }

  /**
   * Reads the ids of a process's own attachments, as the attachment service
   * lists them for a user.
   *
   * @param userId the identity id of the user
   * @param workflowId the process id
   * @return the attachment ids
   * @throws IllegalAccessException when the attachment service refuses the user
   */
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
   * Reads the ids of the files an entity links, one that no longer exists
   * included.
   *
   * @return the ids, the first attached first
   */
  private List<String> getLinkIds(long entityId, String entityType) {
    List<String> linkedIds = new ArrayList<>(attachmentService.getEntityAttachmentLinks(entityId, entityType)
                                                              .stream()
                                                              .map(AttachmentLink::attachmentId)
                                                              .toList());
    Collections.reverse(linkedIds);
    return linkedIds;
  }

  private SessionProvider getUserSessionProvider(long userId) throws IllegalAccessException {
    return Utils.getUserSessionProvider(repositoryService, getCurrentUser(userId));
  }

  private Identity getCurrentUser(long userId) throws IllegalAccessException {
    org.exoplatform.social.core.identity.model.Identity userIdentity = identityManager.getIdentity(String.valueOf(userId));
    Identity aclIdentity = userIdentity == null ? null : userACL.getUserIdentity(userIdentity.getRemoteId());
    if (aclIdentity == null) {
      throw new IllegalAccessException("User " + userId + " isn't an active user");
    }
    // The session is opened as the current thread's user, whatever identity it is built with
    ConversationState conversationState = ConversationState.getCurrent();
    if (conversationState == null || !aclIdentity.getUserId().equals(conversationState.getIdentity().getUserId())) {
      throw new IllegalAccessException("User " + userId + " isn't the current user");
    }
    return aclIdentity;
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
        || (WORK_DRAFT_ENTITY_TYPE.equals(entityType)
            && (isEntityFolderInASpaceDrive(folder, entityType, entityId)
                || isEntityFolderInAPublicFolder(folder, entityType, entityId)));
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
    String rootPath = getEntityFolderRoot(folder, entityType, entityId);
    return rootPath != null && driveRoots.isSpaceDrive(rootPath);
  }

  /**
   * The draft of a process with no space has its folder in a user's Public
   * folder.
   *
   * @return true when the folder is the entity's folder at the root of a user's
   *         Public folder
   */
  private boolean isEntityFolderInAPublicFolder(Node folder, String entityType, long entityId) throws RepositoryException {
    String rootPath = getEntityFolderRoot(folder, entityType, entityId);
    return rootPath != null && driveRoots.isPublicFolder(rootPath);
  }

  /**
   * @return the path of the folder that holds the entity type's folder, null
   *         when the folder isn't named as the entity's
   */
  private static String getEntityFolderRoot(Node folder, String entityType, long entityId) throws RepositoryException {
    if (!String.valueOf(entityId).equals(folder.getName())) {
      return null;
    }
    Node entityTypeFolder = folder.getParent();
    return entityType.equals(entityTypeFolder.getName()) ? entityTypeFolder.getParent().getPath() : null;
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
   * Returns the child folder the processes keep under {@code parent}, hidden
   * from the Documents folder view as the other system folders are: created
   * hidden when missing and, when {@code hideExisting}, hidden when it exists
   * without the {@code exo:hiddenable} mixin, as one made by another path or
   * before the folders were hidden does. An existing folder that can't take
   * the mixin is returned as it is, so that the attachments still move into it.
   *
   * @param parent the folder that holds it
   * @param name the folder's name
   * @param hideExisting whether an existing folder is hidden too: false for a
   *          folder another add-on also writes, which keeps its visibility
   * @return the folder, not saved yet
   * @throws RepositoryException when the folder can't be read or created
   */
  private Node getHiddenFolder(Node parent, String name, boolean hideExisting) throws RepositoryException {
    if (!parent.hasNode(name)) {
      Node folder = parent.addNode(name, NodetypeConstant.NT_FOLDER);
      folder.addMixin(NodetypeConstant.EXO_HIDDENABLE);
      return folder;
    }
    Node folder = parent.getNode(name);
    if (hideExisting && !folder.isNodeType(NodetypeConstant.EXO_HIDDENABLE) && folder.canAddMixin(NodetypeConstant.EXO_HIDDENABLE)) {
      folder.addMixin(NodetypeConstant.EXO_HIDDENABLE);
    }
    return folder;
  }

  /**
   * Removes the owner of a folder a member made before the processes: they
   * would hold every right on the files placed in it, which have no owner of
   * their own.
   */
  private void removeMembersOwnership(Session session, Node folder) throws RepositoryException {
    if (folder.isNodeType(NodetypeConstant.EXO_OWNEABLE)
        && !IdentityConstants.SYSTEM.equals(((ExtendedNode) folder).getACL().getOwner())) {
      session.save();
      folder.removeMixin(NodetypeConstant.EXO_OWNEABLE);
      session.save();
    }
  }

  /**
   * Gives a copy the access of the folder it lies in, in place of the lists
   * its source and the nodes below it hold: neither the copy nor a node below
   * it keeps a list of its own. No read is checked here, whoever the copy is
   * made for: an editor of the process gave its documents to the requesters
   * by attaching them, and any other document was checked when it was
   * selected ({@link #selectAttachments}). The source is never written. When a
   * step fails, the copy is deleted; one whose deletion fails too is left
   * unlinked, logged.
   *
   * @param workspace the name of the workspace that holds the copy
   * @param copyPath the copy's path
   * @return true when the copy is kept as the attachment
   */
  private boolean takeFolderAccess(String workspace, String copyPath) {
    SessionProvider systemProvider = createSystemProvider();
    try {
      Session systemSession = systemProvider.getSession(workspace, repositoryService.getCurrentRepository());
      ExtendedNode copy = (ExtendedNode) systemSession.getItem(copyPath);
      removeOwnAccess(systemSession, copy, copy);
      return true;
    } catch (Exception e) {
      LOG.error("Copy at {} could not take its folder's access", copyPath, e);
      deleteCopy(workspace, copyPath);
      return false;
    } finally {
      systemProvider.close();
    }
  }

  /**
   * Makes a node, then each node below it, read its parent's access list: the
   * parent's entries are written on the node and saved before its own list is
   * removed, since removing the mixin alone leaves the list in effect. The owner
   * a copy keeps from its source, who holds every right on it, goes too.
   *
   * @param copy the copied document, checked out before the first write when
   *          it is kept checked in
   */
  private void removeOwnAccess(Session session, ExtendedNode node, ExtendedNode copy) throws RepositoryException {
    if (node.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
      if (!copy.isCheckedOut()) {
        copy.checkout();
      }
      Map<String, String[]> parentPermissions = new HashMap<>();
      for (AccessControlEntry entry : ((ExtendedNode) node.getParent()).getACL().getPermissionEntries()) {
        parentPermissions.merge(entry.getIdentity(), new String[] { entry.getPermission() }, ArrayUtils::addAll);
      }
      node.setPermissions(parentPermissions);
      session.save();
      node.removeMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
      session.save();
    }
    if (node.isNodeType(NodetypeConstant.EXO_OWNEABLE)) {
      if (!copy.isCheckedOut()) {
        copy.checkout();
      }
      node.removeMixin(NodetypeConstant.EXO_OWNEABLE);
      session.save();
    }
    NodeIterator children = node.getNodes();
    while (children.hasNext()) {
      removeOwnAccess(session, (ExtendedNode) children.nextNode(), copy);
    }
  }

  /**
   * Deletes, through a system session of its own, a copy that could not take
   * its folder's access.
   */
  private void deleteCopy(String workspace, String copyPath) {
    SessionProvider systemProvider = createSystemProvider();
    try {
      Session systemSession = systemProvider.getSession(workspace, repositoryService.getCurrentRepository());
      systemSession.getItem(copyPath).remove();
      systemSession.save();
    } catch (Exception e) {
      LOG.error("Copy at {} could not be deleted: it keeps its source's access list, or its folder's entries, and is to be deleted by hand",
                copyPath,
                e);
    } finally {
      systemProvider.close();
    }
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
        Node content = node.getNode(NodetypeConstant.JCR_CONTENT);
        content.setProperty(NodetypeConstant.JCR_MIME_TYPE, DOC_OFORM_MIMETYPE);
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
   * Creates, through the platform's session, the hidden
   * {@code <entity type>/<entity id>} folder of an entity that has no
   * attachment to move, in the drive of the project's space, or in the Public
   * folder of one of the project's managers when the project has no space,
   * hides both folders when they already exist and only the processes write
   * them, and gives the entity's folder the processes' explicit permissions.
   *
   * @param userId the identity id of the user the folder is made for
   * @param projectId the id of the Task project of the process
   * @param entityType the entity's type
   * @param entityId the entity's id
   */
  private void createWorkflowTaskFolder(long userId, long projectId, String entityType, long entityId) {
    org.exoplatform.social.core.identity.model.Identity userIdentity = identityManager.getIdentity(String.valueOf(userId));
    Map<String, String[]> permissions = new HashMap<>();
    ProjectDto projectDto;
    Space space = ProcessesUtils.getProjectParentSpace(projectId);
    try {
      projectDto = projectService.getProject(projectId);
      permissions.putAll(projectAccess.getPermissions(projectDto, space));
      permissions.put(userIdentity.getRemoteId(), PermissionType.ALL);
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
      boolean hideExisting = PROCESSES_ONLY_ENTITY_TYPES.contains(entityType);
      Node destEntityNode = getHiddenFolder(getHiddenFolder(rootNode, entityType, hideExisting),
                                            String.valueOf(entityId),
                                            hideExisting);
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
