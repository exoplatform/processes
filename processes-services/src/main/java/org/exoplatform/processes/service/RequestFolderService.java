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
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.jcr.Node;
import javax.jcr.RepositoryException;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import io.meeds.common.ContainerTransactional;

import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.constant.ProjectSyncKind;
import org.exoplatform.processes.dao.ProjectFolderDAO;
import org.exoplatform.processes.dao.ProjectLockDAO;
import org.exoplatform.processes.dao.ProjectSyncDAO;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.entity.ProjectFolderEntity;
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

/**
 * Keeps the files of each request in a folder that follows its task project. A
 * request is recorded with the work of making its folder, held by its creation;
 * a creation that stops leaves that work, which the next run of the job
 * finishes. A work is held by one node at a time, and those of one project
 * exclude each other by its lock.
 */
public class RequestFolderService {

  private static final Log           LOG                    = ExoLogger.getLogger(RequestFolderService.class);

  private static final String        TASK_ENTITY_TYPE       = "task";

  private static final String        WORK_DRAFT_ENTITY_TYPE = "workdraft";

  private static final String        PRIVATE_FOLDER         = "/Private";

  private static final String        PUBLIC_FOLDER          = "/Public";

  private static final String        CREATION_TOKEN         = "creation-";

  private static final int           PAGE_SIZE              = 100;

  private static final int           ATTEMPTS_BEFORE_ERROR  = 10;

  /** The types a project's manager entry may give a space's group */
  private static final List<String>  MEMBERSHIP_TYPES       = List.of("*", "manager", "member", "redactor", "publisher");

  private static final int           MAX_MOVES              = 5;

  private static final int           RESTORE_PAGE_SIZE      = 200;

  private final RequestFolderStorage requestFolderStorage;

  private final RequestDAO           requestDAO;

  private final ProjectSyncDAO       projectSyncDAO;

  private final ProjectLockDAO       projectLockDAO;

  private final ProjectFolderDAO     projectFolderDAO;

  private final AttachmentService    attachmentService;

  private final ManageDriveService   manageDriveService;

  private final RepositoryService    repositoryService;

  private final ProjectService       projectService;

  private final TaskService          taskService;

  private final SpaceService         spaceService;

  private final IdentityManager      identityManager;

  private final TrashService         trashService;

  private final ProjectAccess        projectAccess;

  private final DriveRoots           driveRoots;

  private final long                 leaseMillis;

  private LongSupplier               clock                  = System::currentTimeMillis;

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
                              InitParams params) {
    this.requestFolderStorage = requestFolderStorage;
    this.requestDAO = requestDAO;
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
    this.projectAccess = new ProjectAccess(authenticator);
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
   * A file that can't be brought is left out, its original untouched.
   *
   * @param draftId the draft's id
   * @param projectId the id of the process's project
   * @param requesterId the requester's identity id
   * @param attachments the files selected, those to copy marked as picked from
   *          a drive
   * @return the files that lie in the draft's folder, in the same order
   */
  public List<Attachment> bringFiles(long draftId, long projectId, long requesterId, List<Attachment> attachments) {
    if (attachments == null || attachments.isEmpty()) {
      return List.of();
    }
    String folderId = null;
    try {
      folderId = getDraftFolder(draftId, projectId, requesterId, attachments);
    } catch (Exception e) {
      LOG.error("The folder of the draft {} can't be written: no file is brought into it", draftId, e);
    }
    String copySuffix = getCopySuffix(requesterId);
    List<Attachment> files = new ArrayList<>();
    for (Attachment attachment : attachments) {
      try {
        if (getDraftRoot(attachment.getId(), draftId) != null
            || (folderId != null && bringFile(draftId, folderId, attachment, copySuffix))) {
          files.add(attachment);
          continue;
        }
      } catch (Exception e) {
        LOG.debug("The file {} can't be brought into the folder of the draft {}", attachment.getId(), draftId, e);
      }
      LOG.error("The file {} of the draft {} is left out of its request", attachment.getId(), draftId);
    }
    return files;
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
      case PROJECT -> followMembers(List.of(work.getProjectId()));
      case JOIN, LEAVE -> followMembers(findProjects(work.getSpaceGroupId(), List.of(work.getUserId())));
      case REDACTOR, SPACE_REMOVED -> followMembers(findProjects(work.getSpaceGroupId(), getMemberships(work.getSpaceGroupId())));
      case RESTRUCTURE -> false;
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
    if (request == null || getTask(taskId) == null || RequestEntity.LEGACY_FOLDER.equals(recordedId)) {
      return true;
    }
    if (recordedId != null && isInBin(requestFolderStorage.getPath(recordedId))) {
      LOG.debug("The folder of the request {} is in the recycle bin: its work waits", taskId);
      return false;
    }
    long requesterId = request.getCreatorId();
    ProjectDrive drive = getDrive(projectId, requesterId);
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
   * Moves the folder of a request under its task's project. The project is read
   * again under the locks: when it changed meanwhile, the move starts again.
   *
   * @return false when the folder is in the recycle bin: the work waits
   */
  private boolean followTask(ProjectSyncEntity work) throws Exception {
    long taskId = work.getTaskId();
    RequestEntity request = requestDAO.find(taskId);
    String folderId = request == null ? null : findFolder(taskId, work.getProjectId(), request.getCreatorId());
    for (int attempt = 0; attempt < MAX_MOVES; attempt++) {
      String path = folderId == null ? null : requestFolderStorage.getPath(folderId);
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
      ProjectFolderEntity source = projectFolderDAO.findByFolderIds(List.of(sourceFolderId)).stream().findFirst().orElse(null);
      // A project with no space keeps the folder in the drive it is in
      ProjectDrive drive = source != null && getSpace(targetId) == null ? new ProjectDrive(source.getDrive(), getDriveRoot(path))
                                                                        : getDrive(targetId, request.getCreatorId());
      String targetFolderId = getProjectFolder(targetId, drive);
      Long sourceId = source == null ? null : source.getProjectId();
      if (sourceId != null) {
        projectLockDAO.createIfMissing(sourceId);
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
    if (sourceId == null) {
      // Restored out of a project's folder, it was given a list of its own
      requestFolderStorage.finishRequestFolder(folderId, getUserName(request.getCreatorId()));
      requestFolderStorage.putChildrenBackOnInheritance(folderId);
    }
    requestFolderStorage.putNodesAsideBackOnInheritance(targetFolderId, taskId);
    writeFirstList(targetId, targetFolderId);
    return true;
  }

  /**
   * Writes again the access list of each project's folders, that all their
   * requests read.
   */
  private boolean followMembers(List<Long> projectIds) throws RepositoryException {
    for (Long projectId : projectIds) {
      if (projectFolderDAO.findByProjectId(projectId).isEmpty()) {
        continue;
      }
      projectLockDAO.createIfMissing(projectId);
      // The members are read once the lock is taken, from the database
      RequestLifeCycle.restartTransaction();
      writeLists(projectId);
    }
    return true;
  }

  /**
   * Writes the access list of a project's folders whole, wherever they are,
   * from the members read under the project's lock: the last writer writes the
   * latest.
   *
   * @param projectId the project's id
   */
  @ContainerTransactional(atomic = true)
  public void writeLists(long projectId) throws RepositoryException {
    projectLockDAO.lock(projectId);
    ProjectDto project = getProject(projectId);
    if (project == null) {
      return;
    }
    Map<String, String[]> permissions = projectAccess.getPermissions(project, getSpace(projectId));
    for (ProjectFolderEntity folder : projectFolderDAO.findByProjectId(projectId)) {
      requestFolderStorage.writeProjectFolderPermissions(folder.getFolderId(), permissions);
    }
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
  private String findFolder(long taskId, long formerProjectId, long requesterId) throws RepositoryException {
    String recordedId = requestDAO.findFolderId(taskId);
    if (recordedId != null) {
      return RequestEntity.NO_FOLDER.equals(recordedId) || RequestEntity.LEGACY_FOLDER.equals(recordedId) ? null : recordedId;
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
    List<String> folderIds = requestFolderStorage.getFoldersAround(nodeId);
    for (int from = 0; from < folderIds.size(); from += RESTORE_PAGE_SIZE) {
      createRestoredWorks(folderIds.subList(from, Math.min(from + RESTORE_PAGE_SIZE, folderIds.size()))).forEach(this::submit);
    }
    return true;
  }

  @ContainerTransactional(atomic = true)
  public List<Long> createRestoredWorks(List<String> folderIds) {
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
    for (ProjectFolderEntity folder : projectFolderDAO.findByFolderIds(folderIds)) {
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
    Node bin = path == null ? null : trashService.getTrashHomeNode();
    return bin != null && path.startsWith(bin.getPath() + "/");
  }

  /**
   * @return the root of the drive that holds a request's folder, three levels
   *         above it
   */
  private static String getDriveRoot(String requestFolderPath) {
    String root = requestFolderPath;
    for (int level = 0; level < 3; level++) {
      root = root.substring(0, root.lastIndexOf('/'));
    }
    return root;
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
   * its project's, and writes its access list whole.
   */
  private String getDraftFolder(long draftId,
                                long projectId,
                                long requesterId,
                                List<Attachment> attachments) throws RepositoryException {
    String root = null;
    for (Attachment attachment : attachments) {
      root = root == null ? getDraftRoot(attachment.getId(), draftId) : root;
    }
    if (root == null) {
      root = getDrive(projectId, requesterId).rootPath();
    }
    String folderId = requestFolderStorage.getOrCreateDraftFolder(root, draftId);
    Map<String, String[]> permissions = projectAccess.getPermissions(getProject(projectId), getSpace(projectId));
    permissions.put(getUserName(requesterId), PermissionType.ALL);
    requestFolderStorage.writeProjectFolderPermissions(folderId, permissions);
    return folderId;
  }

  /**
   * Moves a file into the draft's folder, or puts a copy in its place on the
   * draft.
   *
   * @return false when the draft no longer links it
   */
  private boolean bringFile(long draftId, String folderId, Attachment attachment, String copySuffix) throws RepositoryException {
    String fileId = attachment.getId();
    if (!getLinkedIds(draftId, WORK_DRAFT_ENTITY_TYPE).contains(fileId)) {
      return false;
    }
    String broughtId = fileId;
    if (attachment.isEXoDrive()) {
      broughtId = requestFolderStorage.copyFile(fileId, folderId, copySuffix);
      boolean replaced = false;
      try {
        replaced = attachmentService.replaceEntityAttachmentLink(draftId, WORK_DRAFT_ENTITY_TYPE, fileId, broughtId, List.of());
      } finally {
        if (!replaced) {
          requestFolderStorage.removeFile(broughtId);
        }
      }
      if (!replaced) {
        return false;
      }
      attachment.setId(broughtId);
      attachment.setEXoDrive(false);
    } else {
      requestFolderStorage.moveFile(fileId, folderId);
    }
    try {
      requestFolderStorage.putBackOnInheritance(broughtId);
    } catch (RepositoryException e) {
      LOG.warn("The file {} keeps an access list of its own until it is moved into its request's folder", broughtId, e);
    }
    return true;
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
   */
  private String getProjectFolder(long projectId, ProjectDrive drive) throws RepositoryException {
    projectLockDAO.createIfMissing(projectId);
    ProjectFolderEntity recorded = projectFolderDAO.findCommitted(projectId, drive.name());
    String recordedId = recorded == null ? null : recorded.getFolderId();
    String folderId = requestFolderStorage.getOrCreateProjectFolder(drive,
                                                                    projectId,
                                                                    recordedId,
                                                                    projectAccess.getPermissions(getProject(projectId),
                                                                                                 getSpace(projectId)));
    if (!folderId.equals(recordedId)) {
      String workspace = repositoryService.getCurrentRepository().getConfiguration().getDefaultWorkspaceName();
      projectFolderDAO.record(new ProjectFolderEntity(projectId, drive.name(), folderId, workspace), recordedId);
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
   *         folder of the first of its managers named by id whom it grants, or
   *         of the requester
   */
  private ProjectDrive getDrive(long projectId, long requesterId) {
    Space space = getSpace(projectId);
    try {
      if (space != null) {
        DriveData drive = manageDriveService.getGroupDrive(space.getGroupId());
        return new ProjectDrive(drive.getName(), drive.getHomePath());
      }
      ProjectDto project = getProject(projectId);
      String user = project == null ? null
                                    : project.getManager()
                                             .stream()
                                             .filter(ProjectAccess::isUser)
                                             .filter(manager -> !projectAccess.getWithdrawnUsers(project).contains(manager))
                                             .sorted()
                                             .findFirst()
                                             .orElse(null);
      String owner = user == null ? getUserName(requesterId) : user;
      DriveData drive = manageDriveService.getUserDrive(owner);
      // A personal drive has one name for every user
      return new ProjectDrive(drive.getName() + "/" + owner, drive.getHomePath().replace(PRIVATE_FOLDER, PUBLIC_FOLDER));
    } catch (Exception e) {
      throw new IllegalStateException("The project " + projectId + " has no drive for its requests", e);
    }
  }

  private Space getSpace(long projectId) {
    return projectId > 0 ? ProcessesUtils.getProjectParentSpace(projectService, spaceService, projectId) : null;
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
