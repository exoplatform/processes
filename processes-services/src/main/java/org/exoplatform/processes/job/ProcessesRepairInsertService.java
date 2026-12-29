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
package org.exoplatform.processes.job;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import org.exoplatform.processes.service.RequestFolderService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * Tries again to record the work of a request's folder when it could not be
 * recorded with the request. The delays are waited for on a thread of its own,
 * which is no Spring bean: the context would run its scheduled jobs on it.
 */
@Service
public class ProcessesRepairInsertService {

  private static final Log           LOG            = ExoLogger.getLogger(ProcessesRepairInsertService.class);

  private static final long[]        DELAYS_SECONDS = { 5, 15, 45, 135 };

  private final RequestFolderService requestFolderService;

  private final Executor             executor;

  private final TimeUnit             delayUnit;

  private final Set<Long>            pendingTasks   = ConcurrentHashMap.newKeySet();

  private ScheduledExecutorService   scheduler;

  @Autowired
  public ProcessesRepairInsertService(RequestFolderService requestFolderService,
                                      @Qualifier("processesRepairInsertExecutor")
                                      Executor executor) {
    this(requestFolderService, executor, TimeUnit.SECONDS);
  }

  ProcessesRepairInsertService(RequestFolderService requestFolderService, Executor executor, TimeUnit delayUnit) {
    this.requestFolderService = requestFolderService;
    this.executor = executor;
    this.delayUnit = delayUnit;
  }

  @PostConstruct
  public void start() {
    scheduler = Executors.newSingleThreadScheduledExecutor(work -> {
      Thread thread = new Thread(work, "processes-request-works-retry");
      thread.setDaemon(true);
      return thread;
    });
    requestFolderService.setRecorder(this::record);
  }

  /**
   * Drops the attempts that wait, and names the requests they were for.
   */
  @PreDestroy
  public void stop() {
    requestFolderService.setRecorder(null);
    scheduler.shutdownNow();
    pendingTasks.forEach(taskId -> LOG.error("The server stops before the work of the request {} is known to be recorded", taskId));
  }

  /**
   * Records a work at once, then after each delay until it is recorded.
   *
   * @param projectId the id of the project the request's folder is made for
   * @param taskId the request's task id
   * @param draftId the id of the request's draft
   */
  public void record(long projectId, long taskId, long draftId) {
    pendingTasks.add(taskId);
    submit(projectId, taskId, draftId, 0);
  }

  private void submit(long projectId, long taskId, long draftId, int failures) {
    try {
      executor.execute(() -> attempt(projectId, taskId, draftId, failures));
    } catch (RejectedExecutionException e) {
      giveUp(taskId, e);
    }
  }

  private void attempt(long projectId, long taskId, long draftId, int failures) {
    try {
      requestFolderService.recordWork(projectId, taskId, draftId);
      pendingTasks.remove(taskId);
    } catch (RuntimeException e) {
      if (failures == DELAYS_SECONDS.length) {
        giveUp(taskId, e);
        return;
      }
      LOG.warn("The work of the request {} could not be recorded, it will be tried again", taskId, e);
      try {
        scheduler.schedule(() -> submit(projectId, taskId, draftId, failures + 1), DELAYS_SECONDS[failures], delayUnit);
      } catch (RejectedExecutionException stopped) {
        giveUp(taskId, stopped);
      }
    }
  }

  private void giveUp(long taskId, Exception e) {
    pendingTasks.remove(taskId);
    LOG.error("The files of the request {} stay in the folder of its draft: its work could not be recorded", taskId, e);
  }

}
