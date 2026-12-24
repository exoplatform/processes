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
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManager;

import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.commons.upgrade.UpgradeProductPlugin;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.storage.ProcessesStorage;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.TaskService;

/**
 * Carries the meaning of the requests created before EXO-94923 over to their
 * own state: a request's progress was then read from the names of the columns
 * processes created, which it now never reads. Those names are read here, as
 * data; the columns stay on the boards as ordinary columns, and each task stays
 * where it is. {@link LegacyRequestState} tells what each request becomes.
 * <p>
 * The requests of a page that become the same are written together, their
 * marks and the completion of their tasks in one transaction, by
 * {@link ProcessesStorage#fillRequestStates}: the completions are silent. When
 * that write fails, each of them is written alone; one that can't be read or
 * written is logged with its id and counted, and the upgrade goes on.
 * <p>
 * Only the records with no state are read, and a request created since names
 * its state. The upgrade runs once, after {@link ProcessesRequestUpgradePlugin},
 * which records the older requests; a request it could not write is not tried
 * again, since a completion made by a user since would read as an archive.
 */
public class ProcessesRequestStateUpgradePlugin extends UpgradeProductPlugin {

  private static final Log           LOG       = ExoLogger.getLogger(ProcessesRequestStateUpgradePlugin.class);

  /** How many records one page reads. */
  static final int                   PAGE_SIZE = 200;

  private final RequestDAO           requestDAO;

  private final TaskService          taskService;

  private final ProcessesStorage     processesStorage;

  private final EntityManagerService entityManagerService;

  /**
   * Builds the plugin.
   *
   * @param initParams the plugin's parameters
   * @param requestDAO the request records' storage
   * @param taskService the Task add-on's tasks
   * @param processesStorage writes the requests' states and their tasks'
   *          completion, both or neither
   * @param entityManagerService the entity manager of the startup, cleared
   *          after each page and after a failure
   */
  public ProcessesRequestStateUpgradePlugin(InitParams initParams,
                                            RequestDAO requestDAO,
                                            TaskService taskService,
                                            ProcessesStorage processesStorage,
                                            EntityManagerService entityManagerService) {
    super(initParams);
    this.requestDAO = requestDAO;
    this.taskService = taskService;
    this.processesStorage = processesStorage;
    this.entityManagerService = entityManagerService;
  }

  /**
   * Fills the state of every request record that has none, page by page in
   * task id order, as the system.
   *
   * @param oldVersion the version upgraded from
   * @param newVersion the version upgraded to
   */
  @Override
  public void processUpgrade(String oldVersion, String newVersion) {
    ProcessesUtils.runAsSystem(this::fillStates);
  }

  private void fillStates() {
    long start = System.currentTimeMillis();
    Map<LegacyRequestState, Integer> counts = new EnumMap<>(LegacyRequestState.class);
    int failed = 0;
    long afterTaskId = 0;
    List<Long> page;
    do {
      page = requestDAO.findWithoutStateAfter(afterTaskId, PAGE_SIZE).stream().map(RequestEntity::getTaskId).toList();
      if (!page.isEmpty()) {
        failed += fillPage(page, counts);
        afterTaskId = page.get(page.size() - 1);
      }
      clearEntityManager();
    } while (page.size() == PAGE_SIZE);
    LOG.info("Processes request state upgrade: {} cancelled, {} decided requests closed, {} archived, {} pending, {} with no task, {} failed, in {} ms",
             count(counts, LegacyRequestState.CANCELED) + count(counts, LegacyRequestState.CANCELED_ARCHIVED),
             count(counts, LegacyRequestState.DECIDED),
             count(counts, LegacyRequestState.ARCHIVED),
             count(counts, LegacyRequestState.PENDING),
             count(counts, LegacyRequestState.NO_TASK),
             failed,
             System.currentTimeMillis() - start);
  }

  /**
   * Fills the state of a page of requests.
   *
   * @param taskIds the requests' task ids
   * @param counts the requests written so far by state, incremented
   * @return how many requests could not be read or written
   */
  private int fillPage(List<Long> taskIds, Map<LegacyRequestState, Integer> counts) {
    int failed = 0;
    Map<LegacyRequestState, List<Long>> tasksByState = new EnumMap<>(LegacyRequestState.class);
    for (Long taskId : taskIds) {
      try {
        tasksByState.computeIfAbsent(readState(taskId), state -> new ArrayList<>()).add(taskId);
      } catch (RuntimeException e) {
        failed++;
        logFailure(taskId, e);
      }
    }
    for (Map.Entry<LegacyRequestState, List<Long>> entry : tasksByState.entrySet()) {
      int written = fillState(entry.getKey(), entry.getValue());
      counts.merge(entry.getKey(), written, Integer::sum);
      failed += entry.getValue().size() - written;
    }
    return failed;
  }

  /**
   * Reads what a request becomes from its task.
   *
   * @param taskId the request's task id
   * @return its state
   */
  private LegacyRequestState readState(long taskId) {
    try {
      return LegacyRequestState.of(taskService.getTask(taskId));
    } catch (EntityNotFoundException e) {
      return LegacyRequestState.NO_TASK;
    }
  }

  /**
   * Writes one state on requests, together, else one by one.
   *
   * @param state the state
   * @param taskIds the requests' task ids
   * @return how many requests were written
   */
  private int fillState(LegacyRequestState state, List<Long> taskIds) {
    try {
      write(state, taskIds);
      return taskIds.size();
    } catch (RuntimeException e) {
      LOG.debug("{} requests could not be written together, each is written alone", taskIds.size(), e);
      clearEntityManager();
    }
    int written = 0;
    for (Long taskId : taskIds) {
      try {
        write(state, List.of(taskId));
        written++;
      } catch (RuntimeException e) {
        logFailure(taskId, e);
      }
    }
    return written;
  }

  private void write(LegacyRequestState state, List<Long> taskIds) {
    processesStorage.fillRequestStates(taskIds, state.isCanceled(), state.isArchived(), state.isToComplete());
  }

  private void logFailure(long taskId, RuntimeException e) {
    LOG.warn("The state of the request {} could not be upgraded, and no later startup tries again", taskId, e);
    clearEntityManager();
  }

  private void clearEntityManager() {
    EntityManager entityManager = entityManagerService.getEntityManager();
    if (entityManager != null) {
      entityManager.clear();
    }
  }

  private static int count(Map<LegacyRequestState, Integer> counts, LegacyRequestState state) {
    return counts.getOrDefault(state, 0);
  }
}
