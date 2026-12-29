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
package org.exoplatform.processes.upgrade;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import jakarta.persistence.EntityManager;

import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.commons.upgrade.UpgradeProductPlugin;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.constant.ProjectSyncKind;
import org.exoplatform.processes.dao.ProjectSyncDAO;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.ProjectSyncEntity;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.entity.WorkFlowEntity;
import org.exoplatform.processes.service.ProcessesServiceImpl;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dao.OrderBy;
import org.exoplatform.task.dao.TaskQuery;
import org.exoplatform.task.dao.condition.PredicateCondition;
import org.exoplatform.task.domain.Task;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.TaskService;

/**
 * Records the tasks of the processes created before each request named its
 * process as their requests, and gives those processes their managing space.
 * Before, a task project fed exactly one process, so every task of a project
 * fed by one process is a request of that process; a project several processes
 * feed is left as it is, with a warning. An existing record is never
 * overwritten, so a rerun records only what is missing.
 * <p>
 * A process, a project or a task that can't be upgraded, one whose creator has
 * no social identity included, is logged with its id and counted, and the
 * upgrade goes on. A page of tasks that can't be read is read a second time
 * before the rest of its project is left. No later startup tries again: once the platform runs, nothing tells
 * a task left by the upgrade from one a user has added to the project since,
 * which is no request.
 */
public class ProcessesRequestUpgradePlugin extends UpgradeProductPlugin {

  private static final Log      LOG       = ExoLogger.getLogger(ProcessesRequestUpgradePlugin.class);

  /** How many tasks one page reads. */
  static final int              PAGE_SIZE = 200;

  private final WorkFlowDAO     workFlowDAO;

  private final RequestDAO      requestDAO;

  private final ProjectSyncDAO  projectSyncDAO;

  private final TaskService     taskService;

  private final ProjectService  projectService;

  private final IdentityManager identityManager;

  private final SpaceService    spaceService;

  private final EntityManagerService entityManagerService;

  /**
   * @param initParams the plugin's parameters
   * @param workFlowDAO the processes' storage
   * @param requestDAO the request records' storage
   * @param projectSyncDAO the works on the request folders
   * @param taskService the Task add-on's tasks
   * @param projectService the Task add-on's projects
   * @param identityManager the social identities
   * @param spaceService the spaces
   * @param entityManagerService the entity manager of the startup, cleared
   *          after each page so that a page's flush does not grow with the
   *          pages before it
   */
  public ProcessesRequestUpgradePlugin(InitParams initParams,
                                       WorkFlowDAO workFlowDAO,
                                       RequestDAO requestDAO,
                                       ProjectSyncDAO projectSyncDAO,
                                       TaskService taskService,
                                       ProjectService projectService,
                                       IdentityManager identityManager,
                                       SpaceService spaceService,
                                       EntityManagerService entityManagerService) {
    super(initParams);
    this.workFlowDAO = workFlowDAO;
    this.requestDAO = requestDAO;
    this.projectSyncDAO = projectSyncDAO;
    this.taskService = taskService;
    this.projectService = projectService;
    this.identityManager = identityManager;
    this.spaceService = spaceService;
    this.entityManagerService = entityManagerService;
  }

  /**
   * Gives each process its managing space when it has none, then records the
   * tasks of each project fed by one process as that process's requests, as the
   * system.
   *
   * @param oldVersion the version upgraded from
   * @param newVersion the version upgraded to
   */
  @Override
  public void processUpgrade(String oldVersion, String newVersion) {
    ProcessesUtils.runAsSystem(this::upgradeProcesses);
  }

  private void upgradeProcesses() {
    long start = System.currentTimeMillis();
    Map<Long, List<Long>> processesOfProject = new LinkedHashMap<>();
    List<Long> processesWithNoSpace = new ArrayList<>();
    for (WorkFlowEntity workFlow : workFlowDAO.findAll()) {
      if (workFlow.getSpaceId() == null) {
        processesWithNoSpace.add(workFlow.getId());
      }
      if (hasProject(workFlow)) {
        processesOfProject.computeIfAbsent(workFlow.getProjectId(), projectId -> new ArrayList<>()).add(workFlow.getId());
      }
    }
    BackfillCount total = new BackfillCount();
    for (Long workFlowId : processesWithNoSpace) {
      backfillSpace(workFlowId, total);
    }
    int sharedProjects = 0;
    int unreadProjects = 0;
    for (Map.Entry<Long, List<Long>> entry : processesOfProject.entrySet()) {
      Long projectId = entry.getKey();
      if (entry.getValue().size() > 1) {
        sharedProjects++;
        LOG.warn("The task project {} feeds the processes {}: its tasks are not recorded as requests, since none tells which process created them",
                 projectId,
                 entry.getValue());
        continue;
      }
      Long workFlowId = entry.getValue().get(0);
      BackfillCount count = new BackfillCount();
      try {
        backfillRequests(projectId, workFlowId, count);
      } catch (RuntimeException e) {
        unreadProjects++;
        LOG.error("The tasks of the project {} could not all be read: those not read are not requests of the process {}, and no later startup records them",
                 projectId,
                 workFlowId,
                 e);
        clearEntityManager();
      }
      requestRestructuring(projectId);
      LOG.info("Processes requests upgrade, project {}: {} requests recorded, {} already recorded, {} skipped for a creator with no identity, {} failed",
               projectId,
               count.recorded,
               count.alreadyRecorded,
               count.noCreatorIdentity,
               count.failed);
      total.add(count);
    }
    LOG.info("Processes requests upgrade: {} process spaces set, {} not found, {} failed, {} requests recorded, {} already recorded, {} skipped for a creator with no identity, {} failed, {} shared projects skipped, {} projects not read, in {} ms",
             total.spacesSet,
             total.spacesNotFound,
             total.spacesFailed,
             total.recorded,
             total.alreadyRecorded,
             total.noCreatorIdentity,
             total.failed,
             sharedProjects,
             unreadProjects,
             System.currentTimeMillis() - start);
  }

  /**
   * Records the work that brings the folders of a project's requests under the
   * project's own folder, done in the background once the platform runs.
   */
  private void requestRestructuring(long projectId) {
    try {
      ProjectSyncEntity work = new ProjectSyncEntity(ProjectSyncKind.RESTRUCTURE);
      work.setProjectId(projectId);
      projectSyncDAO.create(work);
    } catch (RuntimeException e) {
      LOG.error("The files of the existing requests of the project {} keep the access they have: their move is not recorded",
                projectId,
                e);
      clearEntityManager();
    }
  }

  /**
   * Sets the managing space of a process that has none: the space its own
   * participants name, else the space its task project is attached to.
   *
   * @param workFlowId the process id
   * @param count the counts of the upgrade, incremented
   */
  private void backfillSpace(long workFlowId, BackfillCount count) {
    try {
      // Read again: a failure on a former process clears the entity manager
      WorkFlowEntity workFlow = workFlowDAO.find(workFlowId);
      Space space = getParticipatorsSpace(workFlow.getParticipator());
      if (space == null && hasProject(workFlow)) {
        space = getAttachedSpace(workFlow.getProjectId());
      }
      if (space == null) {
        count.spacesNotFound++;
        LOG.warn("No managing space found for the process {}: it keeps none", workFlowId);
        return;
      }
      workFlow.setSpaceId(Long.parseLong(space.getId()));
      workFlowDAO.update(workFlow);
      count.spacesSet++;
    } catch (RuntimeException e) {
      count.spacesFailed++;
      LOG.warn("The managing space of the process {} could not be set", workFlowId, e);
      clearEntityManager();
    }
  }

  /**
   * Reads the space a task project is attached to, by the rule the process
   * editor applies to the projects it offers: the space whose manager
   * membership its managers hold, with no group membership of another space.
   *
   * @param projectId the task project
   * @return the space, or null when the project is attached to none
   */
  private Space getAttachedSpace(long projectId) {
    Space space = ProcessesUtils.getProjectParentSpace(projectService, spaceService, projectId);
    if (space == null) {
      return null;
    }
    try {
      ProjectDto project = projectService.getProject(projectId);
      return project != null && ProcessesServiceImpl.isAttachedToSpace(project, space.getGroupId()) ? space : null;
    } catch (EntityNotFoundException e) {
      return null;
    }
  }

  /**
   * @param workFlow a process
   * @return true when it names a task project
   */
  private static boolean hasProject(WorkFlowEntity workFlow) {
    return workFlow.getProjectId() != null && workFlow.getProjectId() > 0;
  }

  /**
   * Reads the space a process's participants name: processes writes them as
   * {@code manager:} and {@code member:} memberships of its managing space.
   *
   * @param participators the process's participants
   * @return the space, or null when none names an existing space
   */
  private Space getParticipatorsSpace(Set<String> participators) {
    if (participators == null) {
      return null;
    }
    for (String participator : participators) {
      String groupId = StringUtils.substringAfter(participator, ":");
      if (StringUtils.startsWith(groupId, "/spaces/")) {
        Space space = spaceService.getSpaceByGroupId(groupId);
        if (space != null) {
          return space;
        }
      }
    }
    return null;
  }

  /**
   * Records each task of a project as a request of the one process it feeds,
   * page by page in task id order, leaving the tasks already recorded as they
   * are. A page's records are written in one transaction, else each in its own,
   * then the entity manager is cleared, so the run grows linearly with the
   * tasks.
   *
   * @param projectId the task project
   * @param workFlowId the process it feeds
   * @param count the counts of the upgrade, incremented
   */
  private void backfillRequests(long projectId, long workFlowId, BackfillCount count) {
    Long afterTaskId = null;
    List<TaskDto> page;
    do {
      Long lastTaskId = afterTaskId;
      page = readTwice(() -> findTasks(projectId, lastTaskId));
      List<Long> taskIds = page.stream().map(TaskDto::getId).toList();
      Map<Long, Long> recorded = readTwice(() -> requestDAO.findWorkFlowIdsByTaskIds(taskIds));
      List<RequestEntity> records = new ArrayList<>();
      for (TaskDto task : page) {
        if (recorded.containsKey(task.getId())) {
          count.alreadyRecorded++;
          continue;
        }
        RequestEntity request = buildRequest(task, projectId, workFlowId, count);
        if (request != null) {
          records.add(request);
        }
      }
      saveRequests(records, count);
      if (!page.isEmpty()) {
        afterTaskId = page.get(page.size() - 1).getId();
      }
      clearEntityManager();
    } while (page.size() == PAGE_SIZE);
  }

  /**
   * Reads, and reads a second time when the first one fails.
   *
   * @param <T> what is read
   * @param read the read
   * @return what was read
   */
  private <T> T readTwice(Supplier<T> read) {
    try {
      return read.get();
    } catch (RuntimeException e) {
      LOG.warn("A page of tasks could not be read, it is read again", e);
      clearEntityManager();
      return read.get();
    }
  }

  /**
   * Builds the request record of a task, made by the task's creator.
   *
   * @param task the task
   * @param projectId the project it is in
   * @param workFlowId the process
   * @param count the counts of the upgrade, incremented
   * @return the record, or null when the creator's identity can't be found
   */
  private RequestEntity buildRequest(TaskDto task, long projectId, long workFlowId, BackfillCount count) {
    try {
      Identity creator = StringUtils.isBlank(task.getCreatedBy()) ? null
                                                                  : identityManager.getOrCreateUserIdentity(task.getCreatedBy());
      if (creator != null) {
        RequestEntity request = new RequestEntity(task.getId(), workFlowId, Long.parseLong(creator.getId()));
        request.setFolderId(RequestEntity.getLegacyFolder(projectId));
        return request;
      }
    } catch (RuntimeException e) {
      logFailure(task.getId(), workFlowId, count, e);
      return null;
    }
    count.noCreatorIdentity++;
    LOG.warn("The task {} of the process {} is not recorded as a request: its creator has no identity", task.getId(), workFlowId);
    return null;
  }

  /**
   * Writes the records of a page together, else one by one.
   *
   * @param records the records
   * @param count the counts of the upgrade, incremented
   */
  private void saveRequests(List<RequestEntity> records, BackfillCount count) {
    if (records.isEmpty()) {
      return;
    }
    try {
      requestDAO.createAll(records);
      count.recorded += records.size();
      return;
    } catch (RuntimeException e) {
      LOG.debug("{} requests could not be recorded together, each is recorded alone", records.size(), e);
      clearEntityManager();
    }
    for (RequestEntity request : records) {
      try {
        requestDAO.create(request);
        count.recorded++;
      } catch (RuntimeException e) {
        logFailure(request.getTaskId(), request.getWorkFlowId(), count, e);
      }
    }
  }

  private void logFailure(long taskId, long workFlowId, BackfillCount count, RuntimeException e) {
    count.failed++;
    LOG.warn("The task {} of the process {} could not be recorded as a request, and no later startup records it", taskId, workFlowId, e);
    clearEntityManager();
  }

  private void clearEntityManager() {
    EntityManager entityManager = entityManagerService.getEntityManager();
    if (entityManager != null) {
      entityManager.clear();
    }
  }

  /**
   * Reads a page of a project's tasks, in task id order, after a task id.
   *
   * @param projectId the task project
   * @param afterTaskId the last task id of the previous page, null for the
   *          first page
   * @return the page
   */
  private List<TaskDto> findTasks(long projectId, Long afterTaskId) {
    TaskQuery taskQuery = new TaskQuery();
    taskQuery.setProjectIds(List.of(projectId));
    if (afterTaskId != null) {
      taskQuery.add(new PredicateCondition<Task>((cb, query, root) -> cb.greaterThan(root.<Long> get("id"), afterTaskId)));
    }
    taskQuery.setOrderBy(List.of(new OrderBy.ASC("id")));
    try {
      return taskService.findTasks(taskQuery, 0, PAGE_SIZE);
    } catch (Exception e) {
      throw new IllegalStateException("The tasks of the project " + projectId + " could not be read", e);
    }
  }

  /**
   * The counts an upgrade logs.
   */
  static class BackfillCount {

    /** The requests recorded. */
    int recorded;

    /** The tasks that already had a record. */
    int alreadyRecorded;

    /** The tasks skipped for a creator with no identity. */
    int noCreatorIdentity;

    /** The tasks that could not be recorded. */
    int failed;

    /** The processes given their managing space. */
    int spacesSet;

    /** The processes for which no managing space was found. */
    int spacesNotFound;

    /** The processes whose managing space could not be written. */
    int spacesFailed;

    /**
     * Adds the requests' counts of a project.
     *
     * @param count the project's counts
     */
    void add(BackfillCount count) {
      recorded += count.recorded;
      alreadyRecorded += count.alreadyRecorded;
      noCreatorIdentity += count.noCreatorIdentity;
      failed += count.failed;
    }
  }
}
