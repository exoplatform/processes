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

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.jcr.Node;
import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;

import org.apache.commons.collections4.ListUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import io.meeds.common.ContainerTransactional;

import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.documents.service.PublicDocumentAccessService;
import org.exoplatform.processes.constant.KeptInsideDecision;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.constant.ProjectSyncKind;
import org.exoplatform.processes.dao.ProjectFolderDAO;
import org.exoplatform.processes.dao.ProjectLockDAO;
import org.exoplatform.processes.dao.ProjectSyncDAO;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.ProjectFolderEntity;
import org.exoplatform.processes.entity.ProjectSyncEntity;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.model.RequestFile;
import org.exoplatform.processes.model.RequestFiles;
import org.exoplatform.processes.storage.DraftCopyOriginStorage;
import org.exoplatform.processes.storage.LinkedFile;
import org.exoplatform.processes.storage.ProjectDrive;
import org.exoplatform.processes.storage.ProjectNode;
import org.exoplatform.processes.storage.RequestFileReader;
import org.exoplatform.processes.storage.RequestFolderStorage;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dao.ProjectQuery;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.TaskService;

import io.meeds.social.space.security.exception.SpaceSecurityRefusedException;

/**
 * Keeps the files of each request in a folder that follows its task project. A
 * request is recorded with the work of making its folder, held by its creation;
 * a creation that stops leaves that work, which the next run of the job
 * finishes. A work is held by one node at a time, and those of one project
 * exclude each other by its lock.
 */
public class RequestFolderService {

  private static final Log           LOG                    = ExoLogger.getLogger(RequestFolderService.class);

  private static final long          OTHER_FOLDER_NANOS     = 2_000_000_000L;

  private static final int           MAX_OTHER_FOLDERS      = 10_000;

  /** The most identifiers a query names */
  private static final int           MAX_IDS                = 500;

  private static final String        TASK_ENTITY_TYPE       = "task";

  private static final String        WORK_DRAFT_ENTITY_TYPE = "workdraft";

  private static final String        CREATION_TOKEN         = "creation-";

  private static final int           PAGE_SIZE              = 100;

  private static final int           ATTEMPTS_BEFORE_ERROR  = 10;

  /** The types a project's manager entry may give a space's group */
  private static final List<String>  MEMBERSHIP_TYPES       = List.of("*", "manager", "member", "redactor", "publisher");

  private static final int           MAX_MOVES              = 5;

  private static final int           RESTORE_PAGE_SIZE      = 200;

  private final RequestFolderStorage   requestFolderStorage;

  private final RequestDAO             requestDAO;

  private final WorkFlowDAO            workFlowDAO;

  private final ProjectSyncDAO         projectSyncDAO;

  private final ProjectLockDAO         projectLockDAO;

  private final ProjectFolderDAO       projectFolderDAO;

  private final AttachmentService      attachmentService;

  private final ManageDriveService     manageDriveService;

  private final RepositoryService      repositoryService;

  private final ProjectService         projectService;

  private final TaskService            taskService;

  private final SpaceService           spaceService;

  private final IdentityManager        identityManager;

  private final TrashService           trashService;

  private final RequestFileReader      requestFileReader;

  private final KeptInsideRule         keptInsideRule;

  private final DraftCopyOriginStorage draftCopyOriginStorage;

  private final PublicDocumentAccessService publicDocumentAccessService;

  private final ProjectAccess          projectAccess;

  /** The access to the files being sent, which no work writes again */
  private final ProjectAccess          draftAccess;

  private final DriveRoots             driveRoots;

  private final long                   leaseMillis;

  /** Folders read as a project's, which they stay: a list of files asks for the same one each time */
  private final Set<String>          knownProjectFolderIds  = ConcurrentHashMap.newKeySet();

  /**
   * Folders read as no project's, with the time each was: a list of files asks
   * for them again for each file. Kept for as long as a list takes, since any of
   * them may become a project's on another server.
   */
  private final Map<String, Long>    otherFolderIds         = new ConcurrentHashMap<>();

  /** How many folders this server recorded as a project's */
  private final AtomicLong           recordedFolders        = new AtomicLong();

  private LongSupplier               clock                  = System::currentTimeMillis;

  /** Never set back, unlike the time of day */
  private LongSupplier               nanoClock              = System::nanoTime;

  /** Runs the works after a commit; until it is given, the job runs them */
  private volatile Executor          executor;

  /** Records the works of the nodes restored */
  private volatile Executor          insertExecutor;

  /** Tries again to record a work; until it is given, it is not recorded */
  private volatile RequestWorkRecorder recorder;

  /**
   * @param params leaseSeconds, replaced by its default, with a WARN, when out
   *          of its range
   */
  @SuppressWarnings("java:S107")
  public RequestFolderService(RequestFolderStorage requestFolderStorage,
                              RequestDAO requestDAO,
                              WorkFlowDAO workFlowDAO,
                              ProjectSyncDAO projectSyncDAO,
                              ProjectLockDAO projectLockDAO,
                              ProjectFolderDAO projectFolderDAO,
                              AttachmentService attachmentService,
                              ManageDriveService manageDriveService,
                              RepositoryService repositoryService,
                              ProjectService projectService,
                              TaskService taskService,
                              SpaceService spaceService,
                              IdentityManager identityManager,
                              TrashService trashService,
                              Authenticator authenticator,
                              RequestFileReader requestFileReader,
                              KeptInsideRule keptInsideRule,
                              DraftCopyOriginStorage draftCopyOriginStorage,
                              PublicDocumentAccessService publicDocumentAccessService,
                              InitParams params) {
    this.requestFolderStorage = requestFolderStorage;
    this.requestDAO = requestDAO;
    this.workFlowDAO = workFlowDAO;
    this.projectSyncDAO = projectSyncDAO;
    this.projectLockDAO = projectLockDAO;
    this.projectFolderDAO = projectFolderDAO;
    this.attachmentService = attachmentService;
    this.manageDriveService = manageDriveService;
    this.repositoryService = repositoryService;
    this.projectService = projectService;
    this.taskService = taskService;
    this.spaceService = spaceService;
    this.identityManager = identityManager;
    this.trashService = trashService;
    this.requestFileReader = requestFileReader;
    this.keptInsideRule = keptInsideRule;
    this.draftCopyOriginStorage = draftCopyOriginStorage;
    this.publicDocumentAccessService = publicDocumentAccessService;
    this.projectAccess = new ProjectAccess(authenticator, true);
    this.draftAccess = new ProjectAccess(authenticator, false);
    this.driveRoots = new DriveRoots(manageDriveService, spaceService);
    String lease = params == null || params.getValueParam("leaseSeconds") == null ? null
                                                                                 : params.getValueParam("leaseSeconds").getValue();
    this.leaseMillis = ProcessesUtils.readSetting("exo.processes.move.leaseSeconds", lease, 600, 60, 86400) * 1000L;
  }

  /**
   * @param executor runs the works submitted after a commit
   */
  public void setExecutor(Executor executor) {
    this.executor = executor;
  }

  /**
   * @param insertExecutor records the works that no transaction of the caller's
   *          records
   */
  public void setInsertExecutor(Executor insertExecutor) {
    this.insertExecutor = insertExecutor;
  }

  /**
   * @param recorder tries again to record the work of a request
   */
  public void setRecorder(RequestWorkRecorder recorder) {
    this.recorder = recorder;
  }

  /**
   * Records a request with the work of making its folder, held by its creation.
   * When that work can't be recorded, the request is recorded alone. A request
   * made without a draft has no folder.
   *
   * @param request the request's record
   * @param projectId the id of its task's project
   * @param draftId the id of its draft, or null when it has none
   */
  public void recordRequest(RequestEntity request, long projectId, Long draftId) {
    if (draftId == null) {
      request.setFolderId(RequestEntity.NO_FOLDER);
      requestDAO.create(request);
      return;
    }
    try {
      createWithItsWork(request, projectId, draftId);
    } catch (RuntimeException e) {
      LOG.warn("The request {} is recorded without the work of its folder, which will be tried again", request.getTaskId(), e);
      requestDAO.create(request);
    }
  }

  /**
   * Records the work of finishing a request's folder, that no node holds yet,
   * and hands it to the threads that run the works.
   *
   * @param projectId the id of the project its folder is made for
   * @param taskId the request's task id
   * @param draftId the id of the request's draft
   */
  public void recordWork(long projectId, long taskId, long draftId) {
    submit(createWork(projectId, taskId, draftId));
  }

  @ContainerTransactional(atomic = true)
  public long createWork(long projectId, long taskId, long draftId) {
    ProjectSyncEntity work = new ProjectSyncEntity(ProjectSyncKind.REPAIR);
    work.setProjectId(projectId);
    work.setTaskId(taskId);
    work.setDraftId(draftId);
    return projectSyncDAO.create(work).getId();
  }

  /**
   * Records, in the transaction of the task's update, the move of its request's
   * folder, which starts once the update is committed.
   *
   * @param taskId a task's id
   * @param formerProjectId the id of the project it left, 0 for none
   */
  @ContainerTransactional(atomic = true)
  public void taskMoved(long taskId, long formerProjectId) {
    if (requestDAO.find(taskId) == null) {
      return;
    }
    ProjectSyncEntity work = new ProjectSyncEntity(ProjectSyncKind.TASK);
    work.setProjectId(formerProjectId);
    work.setTaskId(taskId);
    submitAfterCommit(projectSyncDAO.create(work).getId());
  }

  /**
   * Records the move of the folder of a request whose task already is in a
   * project while its folder is under none of that project's: the event of the
   * task's move was lost. A folder still to be made, or left by the upgrade, has
   * a work of its own, and so has one whose move is recorded already. The move
   * of one that can't be read is recorded too: its work tries again, and moves
   * nothing when the folder is in its place.
   *
   * @param taskId the request's task id
   * @param projectId the id of the project its task is in
   */
  public void followTaskInProject(long taskId, long projectId) {
    String folderId = requestDAO.findFolderId(taskId);
    if (folderId == null || RequestEntity.NO_FOLDER.equals(folderId) || RequestEntity.getLegacyProjectId(folderId) != null) {
      return;
    }
    if (isElsewhere(folderId, projectId) && !projectSyncDAO.hasMove(taskId)) {
      taskMoved(taskId, 0);
    }
  }

  private boolean isElsewhere(String folderId, long projectId) {
    try {
      if (requestFolderStorage.getPath(folderId) == null) {
        return false;
      }
      ProjectFolderEntity projectFolder = findProjectFolder(requestFolderStorage.getParentId(folderId));
      return projectFolder == null || projectFolder.getProjectId() != projectId;
    } catch (RepositoryException e) {
      LOG.warn("The request folder {} can't be read: its move is tried again", folderId, e);
      return true;
    }
  }

  /**
   * Records, in the transaction of the change of a project's members, that the
   * access list of its folders is to be written again.
   *
   * @param projectId the project's id
   */
  @ContainerTransactional(atomic = true)
  public void projectMembersChanged(long projectId) {
    ProjectSyncEntity work = new ProjectSyncEntity(ProjectSyncKind.PROJECT);
    work.setProjectId(projectId);
    submitAfterCommit(projectSyncDAO.create(work).getId());
  }

  /**
   * Records that a space changed who its projects grant.
   *
   * @param change JOIN, LEAVE, REDACTOR or SPACE_REMOVED
   * @param groupId the space's group
   * @param userId the user who joined or left, null for another change
   */
  @ContainerTransactional(atomic = true)
  public void spaceChanged(ProjectSyncKind change, String groupId, String userId) {
    ProjectSyncEntity work = new ProjectSyncEntity(change);
    work.setSpaceGroupId(groupId);
    work.setUserId(userId);
    submitAfterCommit(projectSyncDAO.create(work).getId());
  }

  /**
   * Records, on a thread of its own, that a node came back from the recycle
   * bin.
   *
   * @param nodeId the restored node's identifier
   */
  public void nodeRestored(String nodeId) {
    Executor executorOfInserts = insertExecutor;
    try {
      if (executorOfInserts == null) {
        throw new RejectedExecutionException("The server is not started");
      }
      executorOfInserts.execute(() -> recordRestore(nodeId));
    } catch (RejectedExecutionException e) {
      LOG.error("The request folders of the restored node {} are not looked for", nodeId, e);
    }
  }

  @ContainerTransactional(atomic = true)
  public long createRestoreWork(String nodeId) {
    ProjectSyncEntity work = new ProjectSyncEntity(ProjectSyncKind.RESTORE);
    work.setNodeId(nodeId);
    return projectSyncDAO.create(work).getId();
  }

  private void recordRestore(String nodeId) {
    try {
      submit(createRestoreWork(nodeId));
    } catch (RuntimeException e) {
      LOG.error("The request folders of the restored node {} are not looked for", nodeId, e);
    }
  }

  /**
   * Records, on a thread of its own, the works that take back the access a user
   * may have given by writing nodes below the folders of projects. The nodes of
   * one save take one place in its queue, however many they are, so that a large
   * copy doesn't fill it. The next save's are recorded once this one's are.
   *
   * @param paths the nodes' paths, in the workspace of the drives
   */
  public void nodesWritten(Collection<String> paths) {
    recordApart(() -> RequestFolderStorage.getPossibleProjectFolderPaths(paths), () -> {
      for (String path : findWrittenNodes(paths)) {
        try {
          Stream.ofNullable(createWriteWork(path)).forEach(this::submit);
        } catch (Exception e) {
          LOG.error("The access given at {} is not checked: its work can't be recorded", path, e);
        }
      }
      return List.of();
    });
  }

  /**
   * @param paths the paths of nodes a user wrote
   * @return the path of each node right under the folder of a project, or of
   *         that folder, that they lead to
   */
  @ContainerTransactional
  public Set<String> findWrittenNodes(Collection<String> paths) throws RepositoryException {
    Map<String, String> folderIds = requestFolderStorage.getPossibleProjectFolders(paths);
    Set<String> projectFolderIds = new HashSet<>();
    for (List<String> ids : ListUtils.partition(List.copyOf(folderIds.values()), MAX_IDS)) {
      projectFolderDAO.findByFolderIds(ids).forEach(folder -> projectFolderIds.add(folder.getFolderId()));
    }
    folderIds.values().retainAll(projectFolderIds);
    return paths.stream()
                .map(path -> RequestFolderStorage.getNodeOfProject(path, folderIds.keySet()))
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private void recordApart(Supplier<?> paths, Callable<List<Long>> creation) {
    Executor executorOfInserts = insertExecutor;
    try {
      if (executorOfInserts == null) {
        throw new RejectedExecutionException("The server is not started");
      }
      executorOfInserts.execute(() -> {
        try {
          creation.call().forEach(this::submit);
        } catch (Exception e) {
          LOG.error("The access given at {} is not checked: its work can't be recorded", paths.get(), e);
        }
      });
    } catch (RejectedExecutionException e) {
      LOG.warn("The access given at {} is not checked: its work can't be recorded", paths.get(), e);
    }
  }

  /**
   * @param path the path of a node a user wrote
   * @return the id of the work on the request's folder, the project's folder or
   *         the other node of that folder that the path leads to, one that waits
   *         for its turn being taken; null when it goes through no project's
   *         folder, or leads nowhere any more
   */
  @ContainerTransactional(atomic = true)
  public Long createWriteWork(String path) throws RepositoryException {
    for (ProjectNode node : requestFolderStorage.getProjectNodes(path)) {
      ProjectFolderEntity projectFolder = findProjectFolder(node.folderId());
      if (projectFolder != null) {
        long projectId = projectFolder.getProjectId();
        Long taskId = getRequestOfFolder(node, projectId);
        return taskId == null ? getOrCreateWork(ProjectSyncKind.PROJECT, projectId, null, node.childId())
                              : getOrCreateWork(ProjectSyncKind.REPAIR, projectId, taskId, null);
      }
    }
    return null;
  }

  /**
   * Records, on a thread of its own, the work of each project whose folder a
   * user moved: it puts the folder back, and writes its access list again.
   *
   * @param path the path that the folder of a project, or the folder that holds
   *          them, had
   */
  public void folderMoved(String path) {
    recordApart(() -> path, () -> createMoveWorks(path));
  }

  /**
   * @param path the path that the folder of a project, or the folder that holds
   *          them, had
   * @return the ids of the works that put back the folders of the projects, none
   *         when it held no project's
   */
  @ContainerTransactional(atomic = true)
  public List<Long> createMoveWorks(String path) throws Exception {
    int nameIndex = path.lastIndexOf('/');
    Long projectId = RequestFolderStorage.getProjectId(path.substring(nameIndex + 1));
    List<Long> projectIds;
    if (projectId != null) {
      projectIds = projectFolderDAO.findByProjectId(projectId).isEmpty() ? List.of() : List.of(projectId);
    } else {
      ProjectDrive drive = driveRoots.findDrive(path);
      projectIds = drive == null || !drive.rootPath().equals(path.substring(0, nameIndex)) ? List.of()
                                                                                         : projectFolderDAO.findProjectIdsByDrive(drive.name());
    }
    return projectIds.stream().map(id -> getOrCreateWork(ProjectSyncKind.PROJECT, id, null, null)).toList();
  }

  /**
   * Has the folder of a project that a user moved put back by a work of its own,
   * one that waits for its turn being taken.
   *
   * @param projectId the project's id, 0 for none
   */
  @ContainerTransactional(atomic = true)
  public void putBackLater(long projectId) {
    submitAfterCommit(getOrCreateWork(ProjectSyncKind.PROJECT, projectId, null, null));
  }

  /** A work no thread has begun will see all that is written until now */
  private Long getOrCreateWork(ProjectSyncKind kind, long projectId, Long taskId, String nodeId) {
    Long waitingId = projectSyncDAO.findWaiting(kind, projectId, taskId, nodeId);
    if (waitingId != null) {
      return waitingId;
    }
    ProjectSyncEntity work = new ProjectSyncEntity(kind);
    work.setProjectId(projectId);
    work.setTaskId(taskId);
    work.setNodeId(nodeId);
    return projectSyncDAO.create(work).getId();
  }

  /**
   * Finds the request whose folder a node right under the folder of a project
   * is: the one it is recorded for, whatever its name or, while that request has
   * none recorded, the one it is named after, whose creation makes it in its
   * task's project, or in the one its task has just left.
   *
   * @return the request's task id, or null when it is no request's folder
   */
  private Long getRequestOfFolder(ProjectNode node, long projectId) {
    if (node.childId() == null) {
      return null;
    }
    Long recordedTaskId = requestDAO.findTaskIdsByFolderIds(List.of(node.childId())).stream().findFirst().orElse(null);
    if (recordedTaskId != null) {
      return recordedTaskId;
    }
    long taskId = RequestFolderStorage.getId(node.childName());
    RequestEntity request = taskId > 0 ? requestDAO.find(taskId) : null;
    if (request == null || requestDAO.findFolderId(taskId) != null) {
      return null;
    }
    boolean ownedByRequester = getUserName(request.getCreatorId()).equals(node.owner());
    if (!node.folder() || !ownedByRequester && node.owner() != null) {
      return null;
    }
    TaskDto task = getTask(taskId);
    boolean made = task != null && getProjectId(task) == projectId
                   || ownedByRequester && projectSyncDAO.hasMoveFrom(taskId, projectId);
    return made ? taskId : null;
  }

  /**
   * Submits a work once the transaction that records it is committed; when no
   * hook can tell it, the job runs the work.
   */
  private void submitAfterCommit(long workId) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          submit(workId);
        }
      });
    }
  }

  /**
   * Brings the files a submission selected into the folder of its draft, before
   * its task exists, so that a request depends on no file that lies elsewhere.
   * Each one is read again right before. One that can't be brought is left out,
   * its original untouched, and told to the requester, unless the draft no
   * longer links it. A document outside the draft's folder that its space keeps
   * inside since the selection is decided as there: one of another space refuses
   * the request, whose task doesn't exist yet, and the draft keeps every file.
   * A file already in the draft's folder isn't decided again: a setting or a
   * membership that changes since the selection doesn't count for it. The
   * draft's copies the selection left out are deleted last, and any other file
   * left out that lies in its folder is unlinked: a work would give the request
   * any linked file its draft's folder holds.
   *
   * @param draftId the draft's id
   * @param projectId the id of the process's project
   * @param requesterId the identity id of the requester, the current user
   * @param requestFiles the files selected, given those left out here
   * @return the files that lie in the draft's folder, in the same order
   * @throws SpaceSecurityRefusedException when a document would leave the space
   *           that keeps it inside
   * @throws IllegalStateException when the place of a file left out can't be read
   */
  public List<Attachment> bringFiles(long draftId,
                                     long projectId,
                                     long requesterId,
                                     RequestFiles requestFiles) throws SpaceSecurityRefusedException {
    if (requestFiles == null) {
      return List.of();
    }
    List<Attachment> attachments = requestFiles.getFiles().isEmpty() ? List.of()
                                                                     : bringSelectedFiles(draftId,
                                                                                          projectId,
                                                                                          requesterId,
                                                                                          requestFiles);
    removeLeftOutFiles(draftId, requestFiles, attachments);
    return attachments;
  }

  private List<Attachment> bringSelectedFiles(long draftId,
                                              long projectId,
                                              long requesterId,
                                              RequestFiles requestFiles) throws SpaceSecurityRefusedException {
    String folderId = null;
    try {
      folderId = getDraftFolder(draftId, projectId, requesterId, requestFiles.getFiles());
    } catch (Exception e) {
      LOG.error("The folder of the draft {} can't be written: no file is brought into it", draftId, e);
    }
    String requester = getUserName(requesterId);
    String copySuffix = getCopySuffix(requesterId);
    List<Attachment> attachments = new ArrayList<>();
    for (RequestFile file : requestFiles.getFiles()) {
      String broughtId = bringFileOrItsShortcut(draftId,
                                                projectId,
                                                folderId,
                                                file,
                                                requestFiles,
                                                requester,
                                                copySuffix);
      if (broughtId != null) {
        Attachment attachment = new Attachment();
        attachment.setId(broughtId);
        attachments.add(attachment);
      }
    }
    return attachments;
  }

  /**
   * Takes the files left out away from a draft's folder, whose linked files a
   * work would give to the request. The draft's copies are deleted, their
   * documents being kept inside their space, where each stays: only the copy is
   * lost when its requester has become a member since the selection. The record
   * of each stays with the draft: a second sending tells its requester again.
   * Any other file there, such as a shortcut to a copy, and a copy that can't be
   * deleted, is only unlinked from the draft: a second sending may not tell of
   * it. A file that lies elsewhere keeps its link.
   *
   * @throws IllegalStateException when the place of a file can't be read: the
   *           request is refused before its task exists
   */
  private void removeLeftOutFiles(long draftId, RequestFiles requestFiles, List<Attachment> attachments) {
    Set<String> leftOutIds = new LinkedHashSet<>(requestFiles.getLinkedIds());
    requestFiles.getFiles().forEach(file -> leftOutIds.remove(file.getId()));
    attachments.forEach(attachment -> leftOutIds.remove(attachment.getId()));
    if (leftOutIds.isEmpty()) {
      return;
    }
    // All read first: a place that can't be read unlinks none
    leftOutIds.removeIf(fileId -> !liesInDraftFolder(draftId, fileId));
    Set<String> copyIds = draftCopyOriginStorage.getOrigins(draftId).keySet();
    for (String fileId : leftOutIds) {
      if (!copyIds.contains(fileId) || !deleteLeftOutCopy(draftId, fileId)) {
        attachmentService.removeEntityAttachmentLink(draftId, WORK_DRAFT_ENTITY_TYPE, fileId);
      }
    }
  }

  private boolean liesInDraftFolder(long draftId, String fileId) {
    try {
      return getDraftRoot(fileId, draftId) != null;
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't read where the file " + fileId + " left out of the draft " + draftId + " lies", e);
    }
  }

  private boolean deleteLeftOutCopy(long draftId, String copyId) {
    try {
      requestFolderStorage.removeFile(copyId);
      return true;
    } catch (Exception e) {
      LOG.error("The copy {} left out of its request stays in the folder of the draft {}", copyId, draftId, e);
      return false;
    }
  }

  /**
   * Removes from a draft, once its request exists, the links of the files the
   * request was sent without. Until then a submission that is refused loses
   * none, but for those that lay in the draft's folder. A link that can't be
   * removed changes nothing: no work takes a file that lies outside the draft's
   * folder.
   *
   * @param draftId the draft's id
   * @param requestFiles the files selected, or null
   * @param attachments the files brought
   */
  public void removeLeftOutLinks(long draftId, RequestFiles requestFiles, List<Attachment> attachments) {
    if (requestFiles == null) {
      return;
    }
    Set<String> leftOutIds = new LinkedHashSet<>(requestFiles.getLinkedIds());
    attachments.forEach(attachment -> leftOutIds.remove(attachment.getId()));
    for (String fileId : leftOutIds) {
      try {
        attachmentService.removeEntityAttachmentLink(draftId, WORK_DRAFT_ENTITY_TYPE, fileId);
      } catch (RuntimeException e) {
        LOG.warn("The file {} left out of its request stays linked to the draft {}", fileId, draftId, e);
      }
    }
  }

  /**
   * Records a request and its work, both or none.
   */
  @ContainerTransactional(atomic = true)
  public void createWithItsWork(RequestEntity request, long projectId, long draftId) {
    ProjectSyncEntity work = new ProjectSyncEntity(ProjectSyncKind.REPAIR);
    work.setProjectId(projectId);
    work.setTaskId(request.getTaskId());
    work.setDraftId(draftId);
    work.setOwner(getCreationToken(request.getTaskId()));
    work.setLeaseUntil(clock.getAsLong() + leaseMillis);
    requestDAO.create(request);
    projectSyncDAO.create(work);
  }

  /**
   * Deletes the works of a request that is removed.
   *
   * @param taskId the request's task id
   */
  @ContainerTransactional(atomic = true)
  public void deleteWorks(long taskId) {
    projectSyncDAO.deleteByTaskId(taskId);
  }

  /**
   * Links the files of a new request to its task and moves them into its
   * folder, made for it. It never fails the submission: what a failure leaves is
   * finished by the request's work.
   *
   * @param taskId the request's task id
   * @param projectId the id of the task's project
   * @param draftId the id of the request's draft
   * @param requesterId the requester's identity id
   * @param attachments the files that lie in the draft's folder
   */
  public void createRequestFolder(long taskId, long projectId, long draftId, long requesterId, List<Attachment> attachments) {
    String token = getCreationToken(taskId);
    ProjectSyncEntity work = findWork(token);
    List<String> linkedIds = new ArrayList<>();
    boolean done = linkDraftFiles(taskId, draftId, attachments == null ? List.of() : attachments, linkedIds);
    if (work == null) {
      retryWork(projectId, taskId, draftId);
      return;
    }
    try {
      ProjectDrive drive = getDrive(projectId, requesterId);
      String projectFolderId = getProjectFolder(projectId, drive);
      String folderId = getRequestFolder(taskId, projectFolderId, requesterId);
      done &= moveLinkedFiles(draftId, folderId, linkedIds, drive);
      done &= !requestFolderStorage.hasFixedPermissions(projectFolderId);
      done &= requestFolderStorage.getNodesAside(projectFolderId, taskId).isEmpty();
      // The task's project is read from the database, not as this thread loaded it
      RequestLifeCycle.restartTransaction();
      done &= getProjectId(getTask(taskId)) == projectId;
    } catch (Exception e) {
      LOG.error("The folder of the request {} is not finished: its work will finish it", taskId, e);
      done = false;
    }
    endCreation(work, token, done);
  }

  /**
   * Runs the works no node holds, one after the other. A failure is logged and
   * never escapes, so the job keeps its schedule.
   */
  public void sweep() {
    long afterId = 0;
    try {
      List<Long> ids;
      do {
        ids = getClaimableWorks(afterId);
        for (Long id : ids) {
          if (Thread.currentThread().isInterrupted()) {
            return;
          }
          run(id);
          afterId = id;
        }
      } while (ids.size() == PAGE_SIZE);
    } catch (Exception e) {
      LOG.error("The sweep of the works on the request folders failed", e);
    }
  }

  @ContainerTransactional
  public List<Long> getClaimableWorks(long afterId) {
    return projectSyncDAO.findClaimable(clock.getAsLong(), afterId, PAGE_SIZE);
  }

  /**
   * Runs a work, if no other node holds it, and deletes it once done; a work
   * that fails is given back for the job's next run.
   *
   * @param workId the work's id
   */
  @ContainerTransactional
  public void run(long workId) {
    String token = UUID.randomUUID().toString();
    if (!claim(workId, token)) {
      return;
    }
    ProjectSyncEntity work = null;
    try {
      RequestLifeCycle.restartTransaction();
      work = projectSyncDAO.find(workId);
      boolean ended = switch (work.getKind()) {
      case REPAIR -> repair(work);
      case TASK -> followTask(work);
      case RESTORE -> followRestore(work.getNodeId());
      case PROJECT -> work.getNodeId() == null ? followMembers(List.of(work.getProjectId())) : followNode(work);
      case JOIN -> followMembers(findProjects(work.getSpaceGroupId(), List.of(work.getUserId())));
      // Whoever leaves may own files in any project of the space
      case LEAVE -> followMembers(findProjects(work.getSpaceGroupId(),
                                               Stream.concat(Stream.of(work.getUserId()),
                                                             getMemberships(work.getSpaceGroupId()).stream()).toList()));
      case REDACTOR, SPACE_REMOVED -> followMembers(findProjects(work.getSpaceGroupId(), getMemberships(work.getSpaceGroupId())));
      case RESTRUCTURE -> restructure(work.getProjectId());
      };
      if (ended) {
        delete(workId, token);
      } else {
        release(workId, token);
      }
    } catch (Exception e) {
      logFailure(workId, work, e);
      releaseFailed(workId, token);
    }
  }

  @ContainerTransactional(atomic = true)
  public boolean claim(long workId, String token) {
    long now = clock.getAsLong();
    return projectSyncDAO.claim(workId, token, now, now + leaseMillis);
  }

  @ContainerTransactional(atomic = true)
  public boolean release(long workId, String token) {
    return projectSyncDAO.release(workId, token);
  }

  @ContainerTransactional(atomic = true)
  public boolean releaseFailed(long workId, String token) {
    return projectSyncDAO.releaseFailed(workId, token);
  }

  @ContainerTransactional(atomic = true)
  public boolean delete(long workId, String token) {
    return projectSyncDAO.deleteClaimed(workId, token);
  }

  /**
   * Finishes the folder of a request, made when missing, then the rest under
   * its project's lock.
   *
   * @return false when the folder is in the recycle bin: the work waits
   */
  private boolean repair(ProjectSyncEntity work) throws Exception {
    long taskId = work.getTaskId();
    long projectId = work.getProjectId();
    RequestEntity request = requestDAO.find(taskId);
    String recordedId = requestDAO.findFolderId(taskId);
    if (request == null || RequestEntity.getLegacyProjectId(recordedId) != null) {
      return true;
    }
    if (getTask(taskId) == null) {
      if (recordedId != null && work.getDraftId() == null) {
        projectLockDAO.createIfMissing(projectId);
        RequestLifeCycle.restartTransaction();
        putBackFolderWithNoTask(projectId, recordedId);
      }
      return true;
    }
    if (recordedId != null && isInBin(requestFolderStorage.getPath(recordedId))) {
      LOG.debug("The folder of the request {} is in the recycle bin: its work waits", taskId);
      return false;
    }
    long requesterId = request.getCreatorId();
    ProjectDrive drive = getSpace(projectId) == null ? getCurrentDrive(recordedId) : null;
    if (drive == null) {
      if (getSpace(projectId) == null && isDeletedWithItsDrive(work, recordedId, requesterId)) {
        LOG.debug("The folder of the request {} was deleted with the space or the user that held it: it is not made again", taskId);
        return true;
      }
      drive = getDrive(projectId, requesterId);
    }
    String projectFolderId = getProjectFolder(projectId, drive);
    String folderId = getRequestFolder(taskId, projectFolderId, requesterId);
    // The reads made under the lock reach the database
    RequestLifeCycle.restartTransaction();
    Long movedTaskWork = finishFolder(projectId, projectFolderId, taskId, folderId, work.getDraftId(), drive);
    if (movedTaskWork != null) {
      submit(movedTaskWork);
    }
    return true;
  }

  /**
   * Takes back the access given on the folder of a request whose task is
   * deleted, which is neither made nor moved any more.
   */
  @ContainerTransactional(atomic = true)
  public void putBackFolderWithNoTask(long projectId, String folderId) throws RepositoryException {
    projectLockDAO.lock(projectId);
    String projectFolderId = getProjectFolderOf(projectId, folderId);
    if (projectFolderId != null) {
      requestFolderStorage.removeOwnList(folderId, projectFolderId);
      requestFolderStorage.putChildrenBackOnInheritance(folderId);
    }
  }

  private boolean followNode(ProjectSyncEntity work) throws RepositoryException {
    projectLockDAO.createIfMissing(work.getProjectId());
    RequestLifeCycle.restartTransaction();
    putNodeBack(work.getProjectId(), work.getNodeId());
    return true;
  }

  /**
   * Has a node right under the folder of a project, and all that lies below it,
   * read the project's list. One that became the folder of a request meanwhile
   * is left to the work of its creation.
   *
   * @param projectId the project's id
   * @param nodeId the node's identifier
   */
  @ContainerTransactional(atomic = true)
  public void putNodeBack(long projectId, String nodeId) throws RepositoryException {
    projectLockDAO.lock(projectId);
    String projectFolderId = getProjectFolderOf(projectId, nodeId);
    if (projectFolderId != null && requestDAO.findTaskIdsByFolderIds(List.of(nodeId)).isEmpty() && !isBeingCreated(nodeId)) {
      requestFolderStorage.putBranchBackOnInheritance(nodeId, projectFolderId);
    }
  }

  /**
   * @return the identifier of the project's folder that a node lies right
   *         under, null when it lies elsewhere or no longer exists
   */
  private String getProjectFolderOf(long projectId, String nodeId) throws RepositoryException {
    if (requestFolderStorage.getPath(nodeId) == null) {
      return null;
    }
    String parentId = requestFolderStorage.getParentId(nodeId);
    ProjectFolderEntity projectFolder = findProjectFolder(parentId);
    return projectFolder != null && projectFolder.getProjectId() == projectId ? parentId : null;
  }

  /**
   * Moves the folder of a request under its task's project. The project is read
   * again under the locks: when it changed meanwhile, the move starts again.
   *
   * @return false when the folder is in the recycle bin: the work waits
   */
  private boolean followTask(ProjectSyncEntity work) throws Exception {
    long taskId = work.getTaskId();
    RequestEntity request = requestDAO.find(taskId);
    if (request == null) {
      return true;
    }
    String folderId = findFolder(taskId, work.getProjectId(), request.getCreatorId());
    if (folderId == null) {
      // While its creation runs, which may have read the project the task left, the move waits
      return requestDAO.findFolderId(taskId) != null;
    }
    if (RequestEntity.getLegacyProjectId(requestDAO.findFolderId(taskId)) != null) {
      removeSharing(taskId, folderId);
    }
    return moveToItsProject(request, folderId);
  }

  /**
   * @return false when the folder is in the recycle bin
   */
  private boolean moveToItsProject(RequestEntity request, String folderId) throws Exception {
    long taskId = request.getTaskId();
    for (int attempt = 0; attempt < MAX_MOVES; attempt++) {
      String path = requestFolderStorage.getPath(folderId);
      RequestLifeCycle.restartTransaction();
      TaskDto task = path == null ? null : getTask(taskId);
      if (task == null) {
        return true;
      }
      if (isInBin(path)) {
        LOG.debug("The folder of the request {} is in the recycle bin: its move waits", taskId);
        return false;
      }
      long targetId = getProjectId(task);
      String sourceFolderId = requestFolderStorage.getParentId(folderId);
      ProjectFolderEntity source = findProjectFolder(sourceFolderId);
      // A project with no space keeps the folder in the drive it is in
      ProjectDrive drive = getSpace(targetId) == null ? getCurrentDrive(path, source) : null;
      if (drive == null) {
        drive = getDrive(targetId, request.getCreatorId());
      }
      String targetFolderId = getProjectFolder(targetId, drive);
      Long sourceId = source == null ? null : source.getProjectId();
      if (sourceId != null) {
        projectLockDAO.createIfMissing(sourceId);
      }
      String recordedId = requestDAO.findFolderId(taskId);
      if (RequestEntity.getLegacyProjectId(recordedId) != null) {
        requestDAO.recordFolderId(taskId, folderId, recordedId);
      }
      // The reads made under the locks reach the database
      RequestLifeCycle.restartTransaction();
      if (moveFolder(request, folderId, sourceId, sourceFolderId, targetId, targetFolderId)) {
        return true;
      }
    }
    throw new IllegalStateException("The task " + taskId + " changes project faster than its folder moves");
  }

  /**
   * Moves the folder of a request between two projects, both locked in the
   * order of their ids. The target's list is written when its folder never had
   * it.
   *
   * @return false, nothing being moved, when the task or the folder is no longer
   *         where it was read
   */
  @ContainerTransactional(atomic = true)
  public boolean moveFolder(RequestEntity request,
                            String folderId,
                            Long sourceId,
                            String sourceFolderId,
                            long targetId,
                            String targetFolderId) throws RepositoryException {
    long taskId = request.getTaskId();
    Stream.of(sourceId, targetId).filter(Objects::nonNull).distinct().sorted().forEach(projectLockDAO::lock);
    TaskDto task = getTask(taskId);
    if (task == null || requestDAO.find(taskId) == null) {
      return true;
    }
    if (getProjectId(task) != targetId || !requestFolderStorage.getParentId(folderId).equals(sourceFolderId)) {
      return false;
    }
    requestFolderStorage.moveRequestFolder(folderId, targetFolderId, taskId);
    // Out of a project's folder it had a list of its own, which a move that stopped may have left
    requestFolderStorage.finishRequestFolder(folderId, getUserName(request.getCreatorId()));
    requestFolderStorage.putChildrenBackOnInheritance(folderId);
    requestFolderStorage.putNodesAsideBackOnInheritance(targetFolderId, taskId);
    writeFirstList(targetId, targetFolderId);
    return true;
  }

  /**
   * Brings the folders of the requests made before the project folders under
   * them, one request at a time: one that fails leaves the others, and the work
   * is run again on all of them, each step already made being skipped.
   */
  private boolean restructure(long projectId) {
    List<Long> workFlowIds = workFlowDAO.findWorkFlowIdsByProjectId(projectId);
    int failures = 0;
    long afterTaskId = 0;
    List<Long> taskIds = requestDAO.findTaskIdsToRestructure(workFlowIds, projectId, 0, PAGE_SIZE);
    while (!taskIds.isEmpty()) {
      for (Long taskId : taskIds) {
        afterTaskId = taskId;
        try {
          restructureRequest(taskId, projectId);
        } catch (Exception e) {
          failures++;
          LOG.warn("The folder of the request {} is not brought under its project's yet", taskId, e);
        }
        RequestLifeCycle.restartTransaction();
      }
      taskIds = requestDAO.findTaskIdsToRestructure(workFlowIds, projectId, afterTaskId, PAGE_SIZE);
    }
    if (failures > 0) {
      throw new IllegalStateException(failures + " request folders of the project " + projectId + " are left to restructure");
    }
    return true;
  }

  private void restructureRequest(long taskId, long projectId) throws Exception {
    RequestEntity request = requestDAO.find(taskId);
    if (request == null || getTask(taskId) == null) {
      return;
    }
    String folderId = findFolder(taskId, projectId, request.getCreatorId());
    if (folderId != null) {
      // Before the move, which replaces the record that finds the request again when its process leaves the project
      removeSharing(taskId, folderId);
      // One in the recycle bin has its own work once restored
      moveToItsProject(request, folderId);
    }
  }

  /**
   * Removes the shortcuts and the public links given on a request's folder and
   * on the files it holds, wherever it lies. A run that stops leaves what the
   * next one finds. Each document is looked for again at its turn: one moved
   * out of the folder meanwhile keeps what was shared of it. It runs before the
   * folder moves under its project's: a link or a shortcut made between the two
   * stays, the link serving nothing and the shortcut giving no access.
   */
  private void removeSharing(long taskId, String folderId) throws RepositoryException {
    Set<String> linkedIds = getLinkedIds(taskId, TASK_ENTITY_TYPE);
    for (String documentId : requestFolderStorage.getDocumentsFrom(folderId)) {
      if (!documentId.equals(folderId) && !requestFolderStorage.getAncestors(documentId).contains(folderId)) {
        continue;
      }
      for (String shortcutId : requestFolderStorage.findShortcuts(documentId)) {
        if (linkedIds.contains(shortcutId)) {
          // A task whose project has members of several spaces may list a shortcut in place of the file
          attachmentService.addEntityAttachmentLink(taskId, TASK_ENTITY_TYPE, documentId);
          attachmentService.removeEntityAttachmentLink(taskId, TASK_ENTITY_TYPE, shortcutId);
        }
        requestFolderStorage.removeShortcut(shortcutId);
      }
      publicDocumentAccessService.removeDocumentPublicAccess(documentId);
    }
  }

  /**
   * Finds the folder a request had before the project folders, in the drive of
   * the project the upgrade found it in. It is recorded when it moves: until
   * then, a run that fails still knows that project.
   *
   * @return the folder's identifier, or null when there is none, which is
   *         recorded
   */
  private String findLegacyFolder(long taskId, String legacyFolder) throws Exception {
    for (ProjectDrive drive : getLegacyDrives(Set.of(RequestEntity.getLegacyProjectId(legacyFolder)))) {
      String folderId = requestFolderStorage.findLegacyFolder(getLegacyPath(drive, taskId));
      if (folderId != null) {
        return folderId;
      }
    }
    Long legacyProjectId = RequestEntity.getLegacyProjectId(legacyFolder);
    if (getProject(legacyProjectId) == null) {
      LOG.warn("The folder of the request {} can't be found: its project {} no longer exists", taskId, legacyProjectId);
    } else {
      LOG.debug("The request {} has no folder", taskId);
    }
    requestDAO.recordFolderId(taskId, RequestEntity.NO_FOLDER, legacyFolder);
    return null;
  }

  /**
   * @return the drives where the folders of a project's requests were made: its
   *         space's, or the public folder of one of its managers
   */
  private List<ProjectDrive> getLegacyDrives(Set<Long> projectIds) throws Exception {
    List<ProjectDrive> drives = new ArrayList<>();
    for (Long projectId : projectIds) {
      ProjectDto project = getProject(projectId);
      Space space = getSpace(projectId);
      if (space != null) {
        drives.add(getSpaceDrive(space));
      } else if (project != null) {
        for (String user : project.getManager().stream().filter(ProjectAccess::isUser).sorted().toList()) {
          if (manageDriveService.getUserDrive(user) != null) {
            drives.add(getPublicDrive(user));
          }
        }
      }
    }
    return drives;
  }

  private static String getLegacyPath(ProjectDrive drive, long taskId) {
    return drive.rootPath() + "/" + TASK_ENTITY_TYPE + "/" + taskId;
  }

  /**
   * @param folderId the identifier recorded for a request's folder, may be null
   * @return the drive it is in, or null when it is in none, or doesn't exist
   */
  private ProjectDrive getCurrentDrive(String folderId) throws Exception {
    String path = folderId == null ? null : requestFolderStorage.getPath(folderId);
    return path == null ? null : getCurrentDrive(path, findProjectFolder(requestFolderStorage.getParentId(folderId)));
  }

  /**
   * @return the drive a request's folder is in or, once its space or its user is
   *         deleted, that of its project's folder; null when it is in neither
   */
  private ProjectDrive getCurrentDrive(String path, ProjectFolderEntity source) throws Exception {
    ProjectDrive drive = driveRoots.findDrive(path);
    int requestsIndex = path.lastIndexOf("/" + RequestFolderStorage.REQUESTS_FOLDER + "/");
    return drive != null || source == null || requestsIndex < 0 ? drive
                                                                 : new ProjectDrive(source.getDrive(),
                                                                                    path.substring(0, requestsIndex));
  }

  private ProjectFolderEntity findProjectFolder(String folderId) {
    return projectFolderDAO.findByFolderIds(List.of(folderId)).stream().findFirst().orElse(null);
  }

  /**
   * Writes again the access list of each project's folders, that all their
   * requests read. A project that fails holds back no other one.
   */
  private boolean followMembers(List<Long> projectIds) {
    int failures = 0;
    for (Long projectId : projectIds) {
      try {
        if (!projectFolderDAO.findByProjectId(projectId).isEmpty()) {
          projectLockDAO.createIfMissing(projectId);
          // The members are read once the lock is taken, from the database
          RequestLifeCycle.restartTransaction();
          writeLists(projectId);
        }
      } catch (Exception e) {
        failures++;
        LOG.warn("The access to the folders of the project {} is not written yet", projectId, e);
        RequestLifeCycle.restartTransaction();
      }
    }
    if (failures > 0) {
      throw new IllegalStateException("The access to the folders of " + failures + " projects is left to write");
    }
    return true;
  }

  /**
   * Writes the access list of a project's folders whole, wherever they are,
   * from the members read under the project's lock: the last writer writes the
   * latest. What gives a file to someone the project doesn't is removed too: a
   * list written on it around the platform's refusal, and its owner, the member
   * who added it. The folders of the requests with no project get the fixed
   * list again; those of a deleted project keep theirs. A folder a user moved is
   * put back in its place first.
   *
   * @param projectId the project's id, 0 for none
   */
  @ContainerTransactional(atomic = true)
  public void writeLists(long projectId) throws RepositoryException {
    projectLockDAO.lock(projectId);
    List<ProjectFolderEntity> folders = projectFolderDAO.findByProjectId(projectId);
    for (ProjectFolderEntity folder : folders) {
      putInPlace(folder);
    }
    ProjectDto project = getProject(projectId);
    if (project == null && projectId > 0) {
      return;
    }
    Map<String, String[]> permissions = projectAccess.getPermissions(project, getSpace(projectId));
    for (ProjectFolderEntity folder : folders) {
      requestFolderStorage.writeProjectFolderPermissions(folder.getFolderId(), permissions);
      putBackOnProjectList(folder.getFolderId());
    }
  }

  private void putInPlace(ProjectFolderEntity folder) throws RepositoryException {
    String path = requestFolderStorage.getPath(folder.getFolderId());
    // Asking for the drive of a deleted user would make their home again
    if (path == null || isInBin(path) || isDriveDeleted(folder.getDrive())) {
      return;
    }
    ProjectDrive drive;
    try {
      drive = driveRoots.getDrive(folder.getDrive());
    } catch (Exception e) {
      throw new RepositoryException("The drive " + folder.getDrive() + " can't be read", e);
    }
    if (drive != null) {
      requestFolderStorage.putProjectFolderBack(drive, folder.getProjectId(), folder.getFolderId());
    }
  }

  /**
   * Has everything below the folder of a project read its list. The folder of a
   * request is finished as its creation does, its requester made its owner; the
   * one of a request being created is left to its own work.
   */
  private void putBackOnProjectList(String projectFolderId) throws RepositoryException {
    for (String nodeId : requestFolderStorage.getChildrenWithOwnList(projectFolderId)) {
      Long taskId = requestDAO.findTaskIdsByFolderIds(List.of(nodeId)).stream().findFirst().orElse(null);
      if (taskId == null) {
        if (!isBeingCreated(nodeId)) {
          requestFolderStorage.putChildBackOnInheritance(nodeId, projectFolderId);
        }
        continue;
      }
      Identity requester = identityManager.getIdentity(String.valueOf(requestDAO.find(taskId).getCreatorId()));
      if (requester == null || isDeleted(requester)) {
        requestFolderStorage.removeOwnList(nodeId, projectFolderId);
      } else {
        requestFolderStorage.finishRequestFolder(nodeId, requester.getRemoteId());
      }
    }
    requestFolderStorage.removeOwnAccessBelowRequestFolders(projectFolderId);
  }

  /**
   * @param nodeId the identifier of a node right under a project's folder that
   *          no request has recorded as its folder
   * @return true when it has the name of a request whose folder isn't recorded
   *         yet and whose creation has its work
   */
  private boolean isBeingCreated(String nodeId) throws RepositoryException {
    String path = requestFolderStorage.getPath(nodeId);
    String name = path == null ? "" : path.substring(path.lastIndexOf('/') + 1);
    long taskId = RequestFolderStorage.getId(name);
    return taskId > 0 && requestDAO.findFolderId(taskId) == null && projectSyncDAO.hasCreation(taskId);
  }

  void setNanoClock(LongSupplier nanoClock) {
    this.nanoClock = nanoClock;
  }

  /**
   * Tells whether a document is one of a request, that its project alone gives
   * access to: it lies in the folder of a project, or is that folder.
   *
   * @param workspace the document's workspace
   * @param path the document's path; for one in the recycle bin, the path it
   *          was removed from
   * @return true too when a folder named as a project's is no longer on its
   *         path: whose it was can't be told. A folder that another server has
   *         just made a project's is told two seconds later at most
   * @throws RepositoryException when it can't be read
   */
  @ContainerTransactional
  public boolean isInProjectFolder(String workspace, String path) throws RepositoryException {
    List<String> folderIds;
    try {
      folderIds = requestFolderStorage.getPossibleProjectFolders(workspace, path);
    } catch (PathNotFoundException e) {
      LOG.debug("The folder that held {} is no longer there", path, e);
      return true;
    }
    if (folderIds.isEmpty()) {
      return false;
    }
    if (folderIds.stream().anyMatch(knownProjectFolderIds::contains)) {
      return true;
    }
    long now = nanoClock.getAsLong();
    List<String> unreadIds = folderIds.stream().filter(id -> !isOtherFolder(id, now)).toList();
    if (unreadIds.isEmpty()) {
      return false;
    }
    long recorded = recordedFolders.get();
    List<String> projectFolderIds = projectFolderDAO.findByFolderIds(unreadIds).stream().map(ProjectFolderEntity::getFolderId).toList();
    knownProjectFolderIds.addAll(projectFolderIds);
    if (otherFolderIds.size() > MAX_OTHER_FOLDERS) {
      otherFolderIds.clear();
    }
    unreadIds.stream().filter(id -> !projectFolderIds.contains(id)).forEach(id -> otherFolderIds.put(id, now));
    if (recordedFolders.get() != recorded) {
      // One of them may have become a project's since it was read
      otherFolderIds.keySet().removeAll(unreadIds);
    }
    return !projectFolderIds.isEmpty();
  }

  private boolean isOtherFolder(String folderId, long now) {
    Long readTime = otherFolderIds.get(folderId);
    return readTime != null && now - readTime <= OTHER_FOLDER_NANOS;
  }

  /**
   * Finds the projects of a space that name one of the memberships given. Task
   * answers no project when its query fails: a project known to exist is asked
   * for with them, and its absence fails the work, which is run again.
   *
   * @param groupId the space's group
   * @param memberships entries of the projects' managers and participants
   * @return the projects' ids, none when no project has a folder
   */
  private List<Long> findProjects(String groupId, List<String> memberships) {
    Long knownId = projectFolderDAO.findProjectIds().stream().filter(id -> getProject(id) != null).findFirst().orElse(null);
    if (knownId == null) {
      return List.of();
    }
    ProjectQuery query = new ProjectQuery().setMembershipOrProjects(memberships, List.of(knownId));
    List<ProjectDto> projects = projectService.findProjects(query, 0, Integer.MAX_VALUE);
    if (projects.stream().noneMatch(project -> project.getId() == knownId)) {
      throw new IllegalStateException("The projects of the group " + groupId + " can't be read");
    }
    return projects.stream()
                   .filter(project -> project.getManager().stream().anyMatch(manager -> manager.endsWith(":" + groupId)))
                   .map(ProjectDto::getId)
                   .toList();
  }

  /**
   * Finds the folder of a request, looked up once under the project the task
   * left when none is recorded.
   *
   * @return its identifier, or null when the request has none that follows its
   *         task
   */
  private String findFolder(long taskId, long formerProjectId, long requesterId) throws Exception {
    String recordedId = requestDAO.findFolderId(taskId);
    if (recordedId != null) {
      if (RequestEntity.getLegacyProjectId(recordedId) != null) {
        return findLegacyFolder(taskId, recordedId);
      }
      return RequestEntity.NO_FOLDER.equals(recordedId) ? null : recordedId;
    }
    for (ProjectFolderEntity projectFolder : projectFolderDAO.findByProjectId(formerProjectId)) {
      String folderId = requestFolderStorage.findRequestFolder(projectFolder.getFolderId(), taskId, getUserName(requesterId));
      if (folderId != null) {
        requestDAO.recordFolderId(taskId, folderId, null);
        return folderId;
      }
    }
    if (!projectSyncDAO.hasCreation(taskId)) {
      requestDAO.recordFolderId(taskId, RequestEntity.NO_FOLDER, null);
    }
    return null;
  }

  /**
   * Records a work for each request and each project whose folder a restored
   * node is, holds or lies in.
   */
  private boolean followRestore(String nodeId) throws RepositoryException {
    createRestoredWorks(requestFolderStorage.getAncestors(nodeId), false).forEach(this::submit);
    List<String> folderIds = requestFolderStorage.getFoldersFrom(nodeId);
    for (int from = 0; from < folderIds.size(); from += RESTORE_PAGE_SIZE) {
      createRestoredWorks(folderIds.subList(from, Math.min(from + RESTORE_PAGE_SIZE, folderIds.size())), true).forEach(this::submit);
    }
    return true;
  }

  /**
   * @param folderIds identifiers of nodes
   * @param restored false for the nodes that only hold the restored one: their
   *          projects' lists haven't changed
   */
  @ContainerTransactional(atomic = true)
  public List<Long> createRestoredWorks(List<String> folderIds, boolean restored) {
    if (folderIds.isEmpty()) {
      return List.of();
    }
    List<ProjectSyncEntity> works = new ArrayList<>();
    for (Long taskId : requestDAO.findTaskIdsByFolderIds(folderIds)) {
      TaskDto task = getTask(taskId);
      if (task != null) {
        ProjectSyncEntity work = new ProjectSyncEntity(ProjectSyncKind.REPAIR);
        work.setProjectId(getProjectId(task));
        work.setTaskId(taskId);
        works.add(work);
      }
    }
    for (ProjectFolderEntity folder : restored ? projectFolderDAO.findByFolderIds(folderIds) : List.<ProjectFolderEntity> of()) {
      ProjectSyncEntity work = new ProjectSyncEntity(ProjectSyncKind.PROJECT);
      work.setProjectId(folder.getProjectId());
      works.add(work);
    }
    return works.stream().map(work -> projectSyncDAO.create(work).getId()).toList();
  }

  private void writeFirstList(long projectId, String projectFolderId) throws RepositoryException {
    ProjectDto project = getProject(projectId);
    if (project != null && requestFolderStorage.hasFixedPermissions(projectFolderId)) {
      requestFolderStorage.writeProjectFolderPermissions(projectFolderId,
                                                         projectAccess.getPermissions(project, getSpace(projectId)));
    }
  }

  private static List<String> getMemberships(String groupId) {
    return MEMBERSHIP_TYPES.stream().map(type -> type + ":" + groupId).toList();
  }

  private boolean isInBin(String path) throws RepositoryException {
    if (path == null) {
      return false;
    }
    Node bin = trashService.getTrashHomeNode();
    if (bin == null) {
      throw new RepositoryException("The recycle bin can't be read");
    }
    return path.startsWith(bin.getPath() + "/");
  }

  /**
   * Writes the project's list if its folder never had it, moves the draft's
   * files into the request's folder and makes each node below it follow it.
   *
   * @return the id of the work that moves the folder, when it isn't in its
   *         task's project, or null
   */
  @ContainerTransactional(atomic = true)
  public Long finishFolder(long projectId,
                           String projectFolderId,
                           long taskId,
                           String folderId,
                           Long draftId,
                           ProjectDrive drive) throws RepositoryException {
    projectLockDAO.lock(projectId);
    TaskDto task = getTask(taskId);
    if (task == null) {
      return null;
    }
    writeFirstList(projectId, projectFolderId);
    if (draftId != null) {
      moveDraftFiles(taskId, draftId, folderId, drive);
    }
    requestFolderStorage.putChildrenBackOnInheritance(folderId);
    requestFolderStorage.putNodesAsideBackOnInheritance(projectFolderId, taskId);
    if (getProjectId(task) == projectId && requestFolderStorage.getParentId(folderId).equals(projectFolderId)) {
      return null;
    }
    ProjectSyncEntity move = new ProjectSyncEntity(ProjectSyncKind.TASK);
    move.setProjectId(projectId);
    move.setTaskId(taskId);
    return projectSyncDAO.create(move).getId();
  }

  /**
   * Moves the files of a draft's folder that are linked to the task or to the
   * draft, each link and place read at the file's turn; a file linked to the
   * draft only is linked to the task first.
   */
  private void moveDraftFiles(long taskId, long draftId, String folderId, ProjectDrive drive) throws RepositoryException {
    Set<String> fileIds = new LinkedHashSet<>(getLinkedIds(taskId, TASK_ENTITY_TYPE));
    fileIds.addAll(getLinkedIds(draftId, WORK_DRAFT_ENTITY_TYPE));
    Set<String> roots = new HashSet<>(Set.of(drive.rootPath()));
    for (String fileId : fileIds) {
      String root = getDraftRoot(fileId, draftId);
      if (root == null) {
        continue;
      }
      roots.add(root);
      if (getLinkedIds(draftId, WORK_DRAFT_ENTITY_TYPE).contains(fileId)) {
        linkToTask(taskId, draftId, fileId);
      } else if (!getLinkedIds(taskId, TASK_ENTITY_TYPE).contains(fileId)) {
        continue;
      }
      requestFolderStorage.placeFile(fileId, folderId, false);
    }
    for (String root : roots) {
      requestFolderStorage.removeEmptyDraftFolder(root, draftId);
    }
  }

  /**
   * Links the draft's files to the task, whatever happens to its folder next;
   * one the draft no longer links was detached meanwhile.
   *
   * @return false when a file could not be linked
   */
  private boolean linkDraftFiles(long taskId, long draftId, List<Attachment> files, List<String> linkedIds) {
    boolean done = true;
    for (Attachment file : files) {
      try {
        if (getLinkedIds(draftId, WORK_DRAFT_ENTITY_TYPE).contains(file.getId())) {
          linkToTask(taskId, draftId, file.getId());
          linkedIds.add(file.getId());
        }
      } catch (Exception e) {
        LOG.warn("The file {} of the draft {} is not linked to the request {} yet", file.getId(), draftId, taskId, e);
        done = false;
      }
    }
    return done;
  }

  private void linkToTask(long taskId, long draftId, String fileId) {
    attachmentService.addEntityAttachmentLink(taskId, TASK_ENTITY_TYPE, fileId);
    attachmentService.removeEntityAttachmentLink(draftId, WORK_DRAFT_ENTITY_TYPE, fileId);
  }

  /**
   * @return false when a file could not be moved
   */
  private boolean moveLinkedFiles(long draftId, String folderId, List<String> fileIds, ProjectDrive drive) throws RepositoryException {
    boolean done = true;
    Set<String> roots = new HashSet<>(Set.of(drive.rootPath()));
    for (String fileId : fileIds) {
      try {
        String root = getDraftRoot(fileId, draftId);
        if (root != null) {
          roots.add(root);
          requestFolderStorage.placeFile(fileId, folderId, false);
        }
      } catch (Exception e) {
        LOG.error("The file {} of the draft {} could not be moved into the folder of its request", fileId, draftId, e);
        done = false;
      }
    }
    for (String root : roots) {
      requestFolderStorage.removeEmptyDraftFolder(root, draftId);
    }
    return done;
  }

  /**
   * Finds the folder of a draft, in the drive its files are already in or in
   * its project's. When the project's space keeps its documents inside, it is
   * always in that space's drive: the files may be in the one of a space the
   * process has left. The access list of each folder that holds a file of the
   * draft is written whole.
   */
  private String getDraftFolder(long draftId,
                                long projectId,
                                long requesterId,
                                List<RequestFile> files) throws RepositoryException {
    Set<String> roots = new LinkedHashSet<>();
    for (RequestFile file : files) {
      String root = getDraftRoot(file.getId(), draftId);
      if (root != null) {
        roots.add(root);
      }
    }
    Space space = getSpace(projectId);
    boolean inProjectDrive = roots.isEmpty() || (space != null && keptInsideRule.isKeptInside(space));
    String folderRoot = inProjectDrive ? getDrive(projectId, requesterId, draftAccess).rootPath() : roots.iterator().next();
    roots.add(folderRoot);
    Map<String, String[]> permissions = draftAccess.getPermissions(getProject(projectId), space);
    permissions.put(getUserName(requesterId), PermissionType.ALL);
    String folderId = null;
    for (String root : roots) {
      String rootFolderId = requestFolderStorage.getOrCreateDraftFolder(root, draftId);
      requestFolderStorage.writeDraftFolderPermissions(rootFolderId, permissions);
      folderId = root.equals(folderRoot) ? rootFolderId : folderId;
    }
    return folderId;
  }

  /**
   * Brings a file, or the first of its shortcuts that can be when the file was
   * detached or became unavailable meanwhile. When the platform fails to bring
   * it, its shortcuts are left out with it, the requester being told its name.
   *
   * @return the identifier of the file in the draft's folder, null when it is
   *         left out
   */
  private String bringFileOrItsShortcut(long draftId,
                                        long projectId,
                                        String folderId,
                                        RequestFile selectedFile,
                                        RequestFiles requestFiles,
                                        String requester,
                                        String copySuffix) throws SpaceSecurityRefusedException {
    List<RequestFile> files = new ArrayList<>(selectedFile.getShortcuts());
    files.add(0, selectedFile);
    for (int i = 0; i < files.size(); i++) {
      RequestFile file = files.get(i);
      try {
        if (!getLinkedIds(draftId, WORK_DRAFT_ENTITY_TYPE).contains(file.getId())) {
          LOG.debug("The file {} was detached from the draft {} while it was sent", file.getId(), draftId);
          continue;
        }
        if (getDraftRoot(file.getId(), draftId) != null) {
          return file.getId();
        }
        LinkedFile linkedFile = requestFileReader.read(file.getId(), requester);
        if (!linkedFile.available() || !(file.isProcessDocument() || linkedFile.readable())) {
          LOG.error("The file {} of the draft {} is no longer available: it is left out of its request", file.getId(), draftId);
          requestFiles.addUnavailable();
          continue;
        }
        // Its space may have begun to keep it inside, or the requester have left that space, since the selection
        Space originSpace = getOriginSpace(draftId, file.getId(), linkedFile.targetId());
        Space keeper = getKeeper(originSpace, linkedFile.space(), projectId, requester);
        KeptInsideDecision decision = keeper == null ? KeptInsideDecision.TAKEN
                                                     : keptInsideRule.decide(keeper, getSpace(projectId), requester);
        if (decision == KeptInsideDecision.LEFT_OUT && !linkedFile.readable()) {
          LOG.error("The file {} of the draft {} can't be opened by its requester: it is left out of its request",
                    file.getId(),
                    draftId);
          requestFiles.addUnavailable();
          continue;
        }
        if (decision != KeptInsideDecision.TAKEN) {
          keptInsideRule.report(keeper,
                                linkedFile.targetId() == null ? file.getId() : linkedFile.targetId(),
                                requester);
          if (decision == KeptInsideDecision.REFUSED) {
            throw new SpaceSecurityRefusedException(KeptInsideRule.REFUSAL_CODE);
          }
          requestFiles.setDocumentKeptInside(true);
          continue;
        }
        if (!linkedFile.document()) {
          throw new IllegalStateException("The node " + file.getId() + " isn't a file");
        }
        if (folderId == null) {
          throw new IllegalStateException("The draft " + draftId + " has no folder");
        }
        List<String> shortcutIds = files.subList(i + 1, files.size()).stream().map(RequestFile::getId).toList();
        String broughtId = bringFile(draftId, folderId, file, linkedFile, originSpace, shortcutIds, copySuffix);
        if (broughtId != null) {
          return broughtId;
        }
      } catch (SpaceSecurityRefusedException e) {
        throw e;
      } catch (Exception e) {
        if (isInDraftFolder(file.getId(), draftId)) {
          LOG.warn("The file {} was moved into the folder of the draft {}, but not all its properties were written",
                   file.getId(),
                   draftId,
                   e);
          return file.getId();
        }
        LOG.error("The file {} of the draft {} can't be brought: it is left out of its request", file.getId(), draftId, e);
        requestFiles.addFailed(file);
        return null;
      }
    }
    return null;
  }

  /**
   * @return the space of the document that a file, or the one a shortcut leads
   *         to, was copied from for this draft, null when none is recorded or it
   *         no longer exists
   */
  private Space getOriginSpace(long draftId, String fileId, String targetId) {
    long spaceId = DraftCopyOriginStorage.getSpaceId(draftCopyOriginStorage.getOrigins(draftId), fileId, targetId);
    return spaceId == 0 ? null : spaceService.getSpaceById(String.valueOf(spaceId));
  }

  /**
   * @param originSpace the space of the document the file was copied from, or
   *          null
   * @param fileSpace the space the file lies in or leads to, or null
   * @return the space that keeps the file from the request, one that refuses it
   *         first, or null when it is taken
   */
  private Space getKeeper(Space originSpace, Space fileSpace, long projectId, String requester) {
    Space keeper = null;
    for (Space space : Stream.of(originSpace, fileSpace).filter(Objects::nonNull).toList()) {
      KeptInsideDecision decision = keptInsideRule.decide(space, getSpace(projectId), requester);
      if (decision == KeptInsideDecision.REFUSED) {
        return space;
      }
      keeper = decision == KeptInsideDecision.LEFT_OUT ? space : keeper;
    }
    return keeper;
  }

  /**
   * Moves a file into the draft's folder, or puts a copy in its place on the
   * draft. A shortcut gives a copy of the file it leads to, but for one the
   * process holds, which stays a shortcut. The space of its source is recorded
   * first: a file whose record can't be saved isn't brought.
   *
   * @param originSpace the space of the document the file, or the one a shortcut
   *          leads to, was itself copied from, which stays the recorded one, or
   *          null
   * @param shortcutIds the shortcuts a copy stands for, whose links to the draft
   *          are removed with its original's
   * @return the identifier of the file in the draft's folder, null when the
   *         draft no longer links it
   */
  private String bringFile(long draftId,
                           String folderId,
                           RequestFile file,
                           LinkedFile linkedFile,
                           Space originSpace,
                           List<String> shortcutIds,
                           String copySuffix) throws RepositoryException {
    String broughtId;
    if (file.isMovable() && linkedFile.targetId() == null && linkedFile.removable()) {
      draftCopyOriginStorage.save(draftId, file.getId(), originSpace);
      broughtId = requestFolderStorage.moveFile(file.getId(), folderId);
    } else {
      String sourceId = file.isProcessDocument() || linkedFile.targetId() == null ? file.getId() : linkedFile.targetId();
      broughtId = requestFolderStorage.copyFile(sourceId, folderId, copySuffix);
      boolean replaced = false;
      try {
        draftCopyOriginStorage.save(draftId, broughtId, originSpace == null ? linkedFile.space() : originSpace);
        replaced = attachmentService.replaceEntityAttachmentLink(draftId,
                                                                 WORK_DRAFT_ENTITY_TYPE,
                                                                 file.getId(),
                                                                 broughtId,
                                                                 shortcutIds);
      } finally {
        if (!replaced) {
          removeCopy(draftId, broughtId);
        }
      }
      if (!replaced) {
        return null;
      }
    }
    try {
      requestFolderStorage.putBackOnInheritance(broughtId);
    } catch (RepositoryException e) {
      LOG.warn("The file {} keeps an access list of its own until it is moved into its request's folder", broughtId, e);
    }
    return broughtId;
  }

  private void removeCopy(long draftId, String copyId) {
    try {
      requestFolderStorage.removeFile(copyId);
    } catch (Exception e) {
      LOG.warn("The copy {} stays in its draft's folder, linked to nothing", copyId, e);
      return;
    }
    try {
      draftCopyOriginStorage.remove(draftId, copyId);
    } catch (Exception e) {
      LOG.warn("The copy {} of the draft {} was removed, but its record stays", copyId, draftId, e);
    }
  }

  private boolean isInDraftFolder(String fileId, long draftId) {
    try {
      return getDraftRoot(fileId, draftId) != null;
    } catch (Exception e) {
      LOG.debug("The place of the file {} can't be read", fileId, e);
      return false;
    }
  }

  private Set<String> getLinkedIds(long entityId, String entityType) {
    return attachmentService.getEntityAttachmentLinks(entityId, entityType)
                            .stream()
                            .map(AttachmentLink::attachmentId)
                            .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /**
   * @return the root of the drive whose draft's folder holds the file, null when
   *         the file lies elsewhere, a folder that only has the same name
   *         included
   */
  private String getDraftRoot(String fileId, long draftId) throws RepositoryException {
    String root = requestFolderStorage.getDraftFolderRoot(fileId, draftId);
    return root != null && (driveRoots.isSpaceDrive(root) || driveRoots.isPublicFolder(root)) ? root : null;
  }

  private ProjectSyncEntity findWork(String token) {
    try {
      return projectSyncDAO.findByOwner(token);
    } catch (RuntimeException e) {
      LOG.warn("The work of a request's creation can't be read", e);
      return null;
    }
  }

  private void endCreation(ProjectSyncEntity work, String token, boolean done) {
    long workId = work.getId();
    try {
      if (done ? delete(workId, token) : release(workId, token)) {
        if (!done) {
          submit(workId);
        }
      } else {
        // Another node took the work once its lease expired
        retryWork(work.getProjectId(), work.getTaskId(), work.getDraftId());
      }
    } catch (RuntimeException e) {
      LOG.warn("The work {} stays held until its lease expires", workId, e);
    }
  }

  private void retryWork(long projectId, long taskId, long draftId) {
    RequestWorkRecorder workRecorder = recorder;
    if (workRecorder == null) {
      LOG.error("The files of the request {} stay in the folder of its draft {}: its work can't be recorded", taskId, draftId);
      return;
    }
    workRecorder.record(projectId, taskId, draftId);
  }

  private void submit(long workId) {
    Executor workExecutor = executor;
    if (workExecutor == null) {
      return;
    }
    try {
      workExecutor.execute(() -> run(workId));
    } catch (RejectedExecutionException e) {
      LOG.debug("The work {} waits for the job", workId, e);
    }
  }

  /**
   * Finds the folder of a project in a drive, made and recorded when missing.
   * The one recorded is used wherever it is, as long as it exists out of the
   * recycle bin: its requests would otherwise no longer be known as the
   * project's. When a user moved it, a work of its own puts it back, since this
   * may run on a submission's thread, which waits for no lock. A work that can't
   * be recorded fails the caller's, which is run again.
   */
  private String getProjectFolder(long projectId, ProjectDrive drive) throws RepositoryException {
    projectLockDAO.createIfMissing(projectId);
    ProjectFolderEntity recorded = projectFolderDAO.findCommitted(projectId, drive.name());
    String recordedId = recorded == null ? null : recorded.getFolderId();
    String path = recordedId == null ? null : requestFolderStorage.getPath(recordedId);
    if (path != null && !isInBin(path) && !RequestFolderStorage.isInPlace(drive, projectId, path)) {
      putBackLater(projectId);
      return recordedId;
    }
    String folderId = requestFolderStorage.getOrCreateProjectFolder(drive,
                                                                    projectId,
                                                                    recordedId,
                                                                    projectAccess.getPermissions(getProject(projectId),
                                                                                                 getSpace(projectId)));
    if (!folderId.equals(recordedId)) {
      String workspace = repositoryService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName();
      projectFolderDAO.record(new ProjectFolderEntity(projectId, drive.name(), folderId, workspace), recordedId);
      recordedFolders.incrementAndGet();
      otherFolderIds.remove(folderId);
    }
    return folderId;
  }

  private String getRequestFolder(long taskId, String projectFolderId, long requesterId) throws RepositoryException {
    String requester = getUserName(requesterId);
    String recorded = requestDAO.findFolderId(taskId);
    String recordedId = RequestEntity.NO_FOLDER.equals(recorded) ? null : recorded;
    String folderId = requestFolderStorage.getOrCreateRequestFolder(projectFolderId, taskId, requester, recordedId);
    if (!folderId.equals(recordedId)) {
      requestDAO.recordFolderId(taskId, folderId, recordedId);
    }
    requestFolderStorage.finishRequestFolder(folderId, requester);
    return folderId;
  }

  /**
   * @return the drive of the project's space or, when it has none, the Public
   *         folder of the first of its managers named by id whom it grants and
   *         who has one, or of the requester
   */
  private ProjectDrive getDrive(long projectId, long requesterId) {
    return getDrive(projectId, requesterId, projectAccess);
  }

  private ProjectDrive getDrive(long projectId, long requesterId, ProjectAccess access) {
    Space space = getSpace(projectId);
    try {
      if (space != null) {
        return getSpaceDrive(space);
      }
      ProjectDto project = getProject(projectId);
      if (project != null) {
        Set<String> withdrawnUsers = access.getWithdrawnUsers(project);
        for (String user : project.getManager().stream().filter(ProjectAccess::isUser).sorted().toList()) {
          if (!withdrawnUsers.contains(user) && manageDriveService.getUserDrive(user) != null) {
            return getPublicDrive(user);
          }
        }
      }
      return getPublicDrive(getUserName(requesterId));
    } catch (Exception e) {
      throw new IllegalStateException("The project " + projectId + " has no drive for its requests", e);
    }
  }

  private ProjectDrive getSpaceDrive(Space space) throws Exception {
    DriveData drive = manageDriveService.getGroupDrive(space.getGroupId());
    return new ProjectDrive(drive.getName(), drive.getHomePath());
  }

  private ProjectDrive getPublicDrive(String user) throws Exception {
    return DriveRoots.getPublicDrive(user, manageDriveService.getUserDrive(user));
  }

  private Space getSpace(long projectId) {
    return projectId > 0 ? ProcessesUtils.getProjectParentSpace(projectService, spaceService, projectId) : null;
  }

  /**
   * Tells whether the folder of a request no longer exists and was deleted with
   * the space or the user that held it. Its record doesn't name its drive:
   * a project that lost one of its drives is taken to have lost it there. A
   * folder that was never recorded went with the files of its draft; one whose
   * only files were deleted by hand is taken for such a folder.
   */
  private boolean isDeletedWithItsDrive(ProjectSyncEntity work, String recordedId, long requesterId) throws RepositoryException {
    if (recordedId == null || RequestEntity.NO_FOLDER.equals(recordedId)) {
      return work.getDraftId() != null && isDraftDeleted(work.getTaskId(), work.getDraftId(), requesterId);
    }
    // One moved out of every drive still exists, and is brought back
    return requestFolderStorage.getPath(recordedId) == null && projectFolderDAO.findByProjectId(work.getProjectId())
                                                                               .stream()
                                                                               .anyMatch(projectFolder -> isDriveDeleted(projectFolder.getDrive()));
  }

  /**
   * @return true when no file is left in the draft's folder, while some were
   *         deleted or the requester was
   */
  private boolean isDraftDeleted(long taskId, long draftId, long requesterId) throws RepositoryException {
    Set<String> fileIds = new LinkedHashSet<>(getLinkedIds(taskId, TASK_ENTITY_TYPE));
    fileIds.addAll(getLinkedIds(draftId, WORK_DRAFT_ENTITY_TYPE));
    boolean deleted = isDeleted(identityManager.getIdentity(String.valueOf(requesterId)));
    for (String fileId : fileIds) {
      if (requestFolderStorage.getPath(fileId) == null) {
        deleted = true;
      } else if (getDraftRoot(fileId, draftId) != null) {
        return false;
      }
    }
    return deleted;
  }

  /**
   * @param drive the name a project folder's drive is recorded with: a space's
   *          group with dots, or a personal drive's name and its user
   * @return true when that space or that user no longer exists
   */
  private boolean isDriveDeleted(String drive) {
    int userIndex = drive.lastIndexOf('/') + 1;
    return userIndex > 0 ? isDeleted(identityManager.getOrCreateUserIdentity(drive.substring(userIndex)))
                         : spaceService.getSpaceByGroupId(drive.replace('.', '/')) == null;
  }

  private static boolean isDeleted(Identity user) {
    return user == null || user.isDeleted();
  }

  private ProjectDto getProject(long projectId) {
    try {
      return projectId > 0 ? projectService.getProject(projectId) : null;
    } catch (EntityNotFoundException e) {
      LOG.debug("The project {} no longer exists", projectId);
      return null;
    }
  }

  private TaskDto getTask(long taskId) {
    try {
      return taskService.getTask(taskId);
    } catch (EntityNotFoundException e) {
      LOG.debug("The task {} no longer exists", taskId);
      return null;
    }
  }

  private static long getProjectId(TaskDto task) {
    ProjectDto project = task == null || task.getStatus() == null ? null : task.getStatus().getProject();
    return project == null ? 0 : project.getId();
  }

  private String getUserName(long identityId) {
    Identity identity = identityManager.getIdentity(String.valueOf(identityId));
    if (identity == null) {
      throw new IllegalStateException("The user " + identityId + " can't be read");
    }
    return identity.getRemoteId();
  }

  private String getCopySuffix(long requesterId) {
    Identity identity = identityManager.getIdentity(String.valueOf(requesterId));
    return identity == null || identity.getProfile() == null ? ""
                                                             : " - " + identity.getProfile().getFullName() + " - "
                                                                 + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
  }

  private void logFailure(long workId, ProjectSyncEntity work, Exception e) {
    String message = "The work {} ({}, project {}, task {}) failed, it will be run again";
    Object kind = work == null ? null : work.getKind();
    Object projectId = work == null ? null : work.getProjectId();
    Object taskId = work == null ? null : work.getTaskId();
    if (work != null && work.getAttempts() + 1 >= ATTEMPTS_BEFORE_ERROR) {
      LOG.error(message, workId, kind, projectId, taskId, e);
    } else {
      LOG.warn(message, workId, kind, projectId, taskId, e);
    }
  }

  private static String getCreationToken(long taskId) {
    return CREATION_TOKEN + taskId;
  }

}
