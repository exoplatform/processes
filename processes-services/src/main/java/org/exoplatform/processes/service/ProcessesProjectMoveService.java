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
package org.exoplatform.processes.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import io.meeds.common.ContainerTransactional;

import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.constant.ProcessesEvents;
import org.exoplatform.processes.model.ProjectMovePass;
import org.exoplatform.processes.model.ProjectMoveState;
import org.exoplatform.processes.constant.TaskMoveResult;
import org.exoplatform.processes.storage.ProcessesStorage;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;

/**
 * Moves the requests of a process to the task project a save set, in the
 * background: {@link #sweep()}, which a scheduled job runs on every node, takes
 * the moves that are due. One mechanism serves the save, the retries and the
 * restart of a node: the process's move flag says that some of its requests
 * may be outside its project; a pass moves them, and only a pass that leaves
 * none behind clears it. A pass first claims the process with a token and a
 * lease, so one pass runs per process at a time across the cluster, and the
 * claim counts the attempt. The pass's writes of the move state after the claim
 * are conditioned on its token, and those that end or stop the move also on the
 * move sequence it started with, so a save committed during the pass is never
 * overwritten; each turn reads the stored project again before it moves a
 * task. A move stops after its last attempt, or when its project no longer
 * exists, and a save of the process restarts it. No state is kept in memory
 * per process.
 */
public class ProcessesProjectMoveService {

  /** The request records a pass reads at a time */
  static final int                   PAGE_SIZE                 = 100;

  private static final Log           LOG                       = ExoLogger.getLogger(ProcessesProjectMoveService.class);

  private static final long          MAX_SECONDS               = 86400;

  private static final String        PROPERTY_PREFIX           = "exo.processes.move.";

  private final ProcessesStorage     processesStorage;

  private final ProjectService       projectService;

  private final UserACL              userACL;

  private final ListenerService      listenerService;

  private final long                 leaseMillis;

  private final long                 initialDelaySeconds;

  private final long                 maxDelaySeconds;

  private final int                  maxAttempts;

  private final long                 verifyDelaySeconds;

  private LongSupplier               clock                     = System::currentTimeMillis;

  private LongSupplier               monotonicClock            = System::nanoTime;

  /**
   * @param processesStorage the processes storage
   * @param projectService the Task add-on's project service
   * @param userACL the platform's ACL, to resolve the user a pass acts as
   * @param listenerService tells that a move stopped
   * @param params leaseSeconds, retryInitialDelaySeconds,
   *          retryMaxDelaySeconds, retryMaxAttempts and verifyDelaySeconds,
   *          each replaced by its default, with a WARN, when out of its range
   */
  public ProcessesProjectMoveService(ProcessesStorage processesStorage,
                                     ProjectService projectService,
                                     UserACL userACL,
                                     ListenerService listenerService,
                                     InitParams params) {
    this.processesStorage = processesStorage;
    this.projectService = projectService;
    this.userACL = userACL;
    this.listenerService = listenerService;
    this.leaseMillis = readParam(params, "leaseSeconds", "leaseSeconds", 600, 60, MAX_SECONDS) * 1000L;
    long initialDelay = readParam(params, "retryInitialDelaySeconds", "retry.initialDelaySeconds", 60, 1, MAX_SECONDS);
    this.maxDelaySeconds = readParam(params, "retryMaxDelaySeconds", "retry.maxDelaySeconds", 3600, initialDelay, MAX_SECONDS);
    if (initialDelay > maxDelaySeconds) {
      // Only when the maximum fell back to its default, below this delay
      initialDelay = ProcessesUtils.readSetting(PROPERTY_PREFIX + "retry.initialDelaySeconds",
                                                String.valueOf(initialDelay),
                                                60,
                                                1,
                                                maxDelaySeconds);
    }
    this.initialDelaySeconds = initialDelay;
    this.maxAttempts = (int) readParam(params, "retryMaxAttempts", "retry.maxAttempts", 10, 1, 100);
    this.verifyDelaySeconds = readParam(params, "verifyDelaySeconds", "verifyDelaySeconds", 600, 0, MAX_SECONDS);
  }

  /**
   * Stops the moves whose attempts are used up without their last pass writing
   * its result, then runs a pass of every move that is due. A failure is
   * logged and never escapes, so the job keeps its schedule.
   */
  public void sweep() {
    try {
      getExhaustedMoves().forEach(this::stopExhausted);
    } catch (Exception e) {
      LOG.error("The processes moves whose attempts are used up could not be read", e);
    }
    try {
      for (Long workFlowId : getDueMoves()) {
        if (Thread.currentThread().isInterrupted()) {
          return;
        }
        runMove(workFlowId);
      }
    } catch (Exception e) {
      LOG.error("The sweep of the pending processes moves failed", e);
    }
  }

  /**
   * Reads the processes whose move a pass may claim now.
   *
   * @return their ids, the most overdue first
   */
  @ContainerTransactional
  public List<Long> getDueMoves() {
    return processesStorage.getDueProjectMoves(clock.getAsLong());
  }

  /**
   * Reads the moves whose attempts are used up and that no pass holds.
   *
   * @return the state of each, by process id
   */
  @ContainerTransactional
  public Map<Long, ProjectMoveState> getExhaustedMoves() {
    return processesStorage.getExhaustedProjectMoves(maxAttempts, clock.getAsLong());
  }

  /**
   * Ends a pass that read every page. When it left no request outside the
   * project, clears the flag, or schedules the verification pass if it moved
   * some; otherwise schedules a retry, with a doubling delay, or stops the move
   * when this was its last attempt. Each write is conditioned on the pass's
   * token, its lease and its starting sequence: when it writes nothing, a save
   * restarted the move or another pass took it, and the next sweep goes on.
   *
   * @param workFlowId the process id
   * @param token the pass's token
   * @param state the state the pass started from, its own attempt counted
   * @param result what the pass did, which gets the count of requests left
   * @return true when this call stopped the move
   */
  @ContainerTransactional(atomic = true)
  public boolean endPass(long workFlowId, String token, ProjectMoveState state, ProjectMovePass result) {
    long remaining = processesStorage.countRequestsOutsideProject(workFlowId, state.projectId());
    result.setRemaining(remaining);
    long now = clock.getAsLong();
    if (remaining == 0) {
      LOG.info("The move of the process {} passed: moved {}, failed {}, remaining 0", workFlowId, result.getMoved(), result.getFailed());
      if (result.getMoved() == 0) {
        processesStorage.clearProjectMove(workFlowId, state.seq(), token, now);
      } else {
        processesStorage.rescheduleProjectMove(workFlowId, state.seq(), token, now, now + verifyDelaySeconds * 1000L, false);
      }
      return false;
    }
    LOG.warn("The attempt {} of {} to move the process {} left requests behind: moved {}, failed {}, remaining {}, failing requests {}",
             state.attempts(),
             maxAttempts,
             workFlowId,
             result.getMoved(),
             result.getFailed(),
             remaining,
             result.getFailedIds());
    if (state.attempts() >= maxAttempts) {
      return processesStorage.stopProjectMove(workFlowId, state.seq(), token, now);
    }
    scheduleRetry(workFlowId, token, state, now);
    return false;
  }

  /**
   * Schedules the retry of a pass that failed before its end, conditioned as
   * the writes of {@link #endPass}.
   *
   * @param workFlowId the process id
   * @param token the pass's token
   * @param state the state the pass started from, its own attempt counted
   */
  @ContainerTransactional(atomic = true)
  public void retryMove(long workFlowId, String token, ProjectMoveState state) {
    scheduleRetry(workFlowId, token, state, clock.getAsLong());
  }

  /**
   * Claims a process's move for a pass, and counts the attempt.
   *
   * @param workFlowId the process id
   * @param token the pass's own random token
   * @return the state the pass starts from, or null when it holds no claim
   */
  @ContainerTransactional(atomic = true)
  public ProjectMoveState claimMove(long workFlowId, String token) {
    long now = clock.getAsLong();
    return processesStorage.claimProjectMove(workFlowId, token, now, now + leaseMillis, maxAttempts);
  }

  /**
   * Extends the claim a pass holds.
   *
   * @param workFlowId the process id
   * @param token the pass's token
   * @return the move's state, or null when the pass no longer holds the claim
   */
  @ContainerTransactional(atomic = true)
  public ProjectMoveState renewMove(long workFlowId, String token) {
    long now = clock.getAsLong();
    return processesStorage.renewProjectMove(workFlowId, token, now, now + leaseMillis);
  }

  /**
   * Releases the claim a pass holds, if it still holds it.
   *
   * @param workFlowId the process id
   * @param token the pass's token
   */
  @ContainerTransactional(atomic = true)
  public void releaseMove(long workFlowId, String token) {
    processesStorage.releaseProjectMove(workFlowId, token);
  }

  /**
   * Stops the move of a process whose project no longer exists.
   *
   * @param workFlowId the process id
   * @param seq the move sequence the pass started with
   * @param token the pass's token
   * @return true when this call stopped the move
   */
  @ContainerTransactional(atomic = true)
  public boolean stopMove(long workFlowId, long seq, String token) {
    return processesStorage.stopProjectMove(workFlowId, seq, token, clock.getAsLong());
  }

  /**
   * Stops a move whose attempts are used up and that no pass holds.
   *
   * @param workFlowId the process id
   * @param seq the move sequence read with it
   * @return true when this call stopped the move
   */
  @ContainerTransactional(atomic = true)
  public boolean stopExhaustedMove(long workFlowId, long seq) {
    return processesStorage.stopExhaustedProjectMove(workFlowId, seq, maxAttempts, clock.getAsLong());
  }

  /**
   * Counts the requests of a process outside a project.
   *
   * @param workFlowId the process id
   * @param projectId the project the requests should be in
   * @return their number
   */
  @ContainerTransactional
  public long countRequestsLeft(long workFlowId, long projectId) {
    return processesStorage.countRequestsOutsideProject(workFlowId, projectId);
  }

  /**
   * Deletes the request record of a task that no longer exists.
   *
   * @param taskId the task id
   */
  @ContainerTransactional(atomic = true)
  public void deleteRequestRecord(long taskId) {
    processesStorage.deleteRequestRecord(taskId);
  }

  /**
   * Reads a page of a process's request records.
   *
   * @param workFlowId the process id
   * @param afterTaskId the last task id of the previous page, 0 for the first
   * @return the task ids after the given one, ascending
   */
  @ContainerTransactional
  public List<Long> readPage(long workFlowId, long afterTaskId) {
    return processesStorage.getRequestRecordTaskIds(workFlowId, afterTaskId, PAGE_SIZE);
  }

  /**
   * One turn of a pass: the stored project is read again from the database,
   * then the task is moved to it. A save that changes the project, or deletes
   * the process, committed between that read and the task's save still sends
   * this one task to the project read: the new project's pass moves it again,
   * and a deleted process's task stays a plain task.
   *
   * @param workFlowId the process id
   * @param projectId the project the pass moves the requests to
   * @param taskId the request's task id
   * @return what the move did, or null when the stored project changed
   */
  @ContainerTransactional
  public TaskMoveResult moveTask(long workFlowId, long projectId, long taskId) {
    Long storedProjectId = processesStorage.getStoredProjectId(workFlowId);
    if (storedProjectId == null || storedProjectId != projectId) {
      return null;
    }
    return processesStorage.moveTaskToProject(taskId, projectId);
  }

  /**
   * Tells whether a task project exists.
   *
   * @param projectId the project id
   * @return false when Task does not find it
   */
  @ContainerTransactional
  public boolean projectExists(long projectId) {
    if (projectId <= 0) {
      return false;
    }
    try {
      return projectService.getProject(projectId) != null;
    } catch (EntityNotFoundException e) {
      return false;
    }
  }

  /**
   * Runs one pass of a process's move under a fresh claim, as the editor who
   * requested it. Whatever stops it, the claim is released and the conversation
   * state removed; a throwable is logged at ERROR and never escapes, so the
   * other moves of the sweep run.
   *
   * @param workFlowId the process id
   */
  void runMove(long workFlowId) {
    String token = UUID.randomUUID().toString();
    try {
      RequestLifeCycle.restartTransaction();
      runClaimedMove(workFlowId, token);
    } catch (Throwable e) { // NOSONAR the claim is released and the next moves run whatever failed
      LOG.error("The move of the requests of the process {} failed", workFlowId, e);
    } finally {
      try {
        releaseMove(workFlowId, token);
      } catch (Throwable e) { // NOSONAR the claim then expires with its lease
        LOG.warn("The claim of the move of the process {} could not be released, it expires with its lease", workFlowId, e);
      }
      ConversationState.setCurrent(null);
    }
  }

  /**
   * Computes the delay before the next attempt of a move: the initial delay,
   * doubled at each failed attempt, up to the maximum. The exponent is capped
   * before the product, so it never overflows.
   *
   * @param attempts the attempts started, the last one included
   * @return the delay, in seconds
   */
  long retryDelaySeconds(int attempts) {
    int exponent = Math.min(Math.max(attempts - 1, 0), 20);
    return Math.min(initialDelaySeconds * (1L << exponent), maxDelaySeconds);
  }

  /**
   * Replaces the clocks, for tests.
   *
   * @param clock the epoch-milliseconds clock
   * @param monotonicClock the nanoseconds monotonic clock
   */
  void setClocks(LongSupplier clock, LongSupplier monotonicClock) {
    this.clock = clock;
    this.monotonicClock = monotonicClock;
  }

  /**
   * Writes the next attempt of a move, after the delay of the attempt that
   * failed.
   */
  private void scheduleRetry(long workFlowId, String token, ProjectMoveState state, long now) {
    long nextAttempt = now + retryDelaySeconds(state.attempts()) * 1000L;
    processesStorage.rescheduleProjectMove(workFlowId, state.seq(), token, now, nextAttempt, true);
  }

  /**
   * Claims a process's move, then runs its pass. When this pass stops the
   * move, it is reported once the stop is committed.
   *
   * @param workFlowId the process id
   * @param token the pass's token
   */
  private void runClaimedMove(long workFlowId, String token) {
    ProjectMoveState state = claimMove(workFlowId, token);
    if (state == null) {
      return;
    }
    try {
      runPass(workFlowId, token, state);
    } catch (Throwable e) { // NOSONAR rethrown once the retry is scheduled
      delayNextAttempt(workFlowId, token, state);
      throw e;
    }
  }

  /**
   * Schedules the retry of a pass that failed before its end, with the delay of
   * its attempt. After the last one nothing is scheduled: the next sweep stops
   * the move. A failure is logged and never hides the pass's own.
   *
   * @param workFlowId the process id
   * @param token the pass's token
   * @param state the state the pass started from
   */
  private void delayNextAttempt(long workFlowId, String token, ProjectMoveState state) {
    if (state.attempts() >= maxAttempts) {
      return;
    }
    try {
      RequestLifeCycle.restartTransaction();
      retryMove(workFlowId, token, state);
    } catch (Exception e) {
      LOG.warn("The retry of the move of the process {} could not be delayed, the next sweep runs it", workFlowId, e);
    }
  }

  /**
   * Runs the pass of a claimed move.
   *
   * @param workFlowId the process id
   * @param token the pass's token
   * @param state the state read under the claim
   */
  private void runPass(long workFlowId, String token, ProjectMoveState state) {
    long lastRenewal = monotonicClock.getAsLong();
    setConversationState(state.requestedBy());
    if (!projectExists(state.projectId())) {
      if (stopMove(workFlowId, state.seq(), token)) {
        LOG.error("The move of the process {} stopped: its project {} was not found, {} requests are left outside it until a save of the process restarts the move",
                  workFlowId,
                  state.projectId(),
                  findRequestsLeft(workFlowId, state.projectId()));
      }
      return;
    }
    ProjectMovePass result = new ProjectMovePass();
    String stopReason = movePages(workFlowId, token, state, result, lastRenewal);
    if (stopReason != null) {
      LOG.info("A pass of the move of the process {} ended early: moved {}, failed {}, {}",
               workFlowId,
               result.getMoved(),
               result.getFailed(),
               stopReason);
    } else if (endPass(workFlowId, token, state, result)) {
      reportStoppedMove(workFlowId, state.attempts(), result.getRemaining());
    }
  }

  /**
   * Stops a move whose attempts are used up, and reports it when this node
   * stopped it. A failure is logged and never escapes, so the other moves of
   * the sweep run.
   *
   * @param workFlowId the process id
   * @param state the move's state, as read
   */
  private void stopExhausted(long workFlowId, ProjectMoveState state) {
    try {
      if (stopExhaustedMove(workFlowId, state.seq())) {
        reportStoppedMove(workFlowId, state.attempts(), findRequestsLeft(workFlowId, state.projectId()));
      }
    } catch (Exception e) {
      LOG.error("The move of the process {}, whose attempts are used up, could not be stopped", workFlowId, e);
    }
  }

  /**
   * Logs that a move stopped after its last attempt, and tells it to the
   * listeners. Called after the commit, by the node that stopped the move.
   *
   * @param workFlowId the process id
   * @param attempts the attempts started
   * @param remaining the requests left outside the project, null when unknown
   */
  private void reportStoppedMove(long workFlowId, int attempts, Long remaining) {
    LOG.error("The move of the process {} stopped after {} attempts: {} requests are left outside its project until a save of the process restarts the move",
              workFlowId,
              attempts,
              remaining);
    ProcessesUtils.broadcast(listenerService, ProcessesEvents.PROJECT_MOVE_STOPPED, workFlowId, remaining);
  }

  /**
   * Counts the requests a stopped move left, for its report.
   *
   * @return their number, or null when it could not be read: the stop, already
   *         committed, is reported without it
   */
  private Long findRequestsLeft(long workFlowId, long projectId) {
    try {
      return countRequestsLeft(workFlowId, projectId);
    } catch (Exception e) {
      LOG.warn("The requests of the process {} outside the project {} could not be counted", workFlowId, projectId, e);
      return null;
    }
  }

  /**
   * Moves the requests of a process page by page, renewing the claim when a
   * third of the lease has passed since the last renewal. Each request's turn
   * starts a new persistence context: the job holds one for its whole sweep,
   * and a task loaded earlier would be read from it rather than the database.
   *
   * @return null when the pages were all read, else why the pass stopped
   */
  private String movePages(long workFlowId, String token, ProjectMoveState state, ProjectMovePass result, long lastRenewal) {
    result.setLastRenewal(lastRenewal);
    long afterTaskId = 0;
    List<Long> page = readPage(workFlowId, afterTaskId);
    while (!page.isEmpty()) {
      for (Long taskId : page) {
        afterTaskId = taskId;
        if (Thread.currentThread().isInterrupted()) {
          return "its thread was stopped";
        }
        if (monotonicClock.getAsLong() - result.getLastRenewal() >= TimeUnit.MILLISECONDS.toNanos(leaseMillis / 3)) {
          if (renewMove(workFlowId, token) == null) {
            return "its claim was lost";
          }
          result.setLastRenewal(monotonicClock.getAsLong());
        }
        TaskMoveResult moveResult;
        try {
          RequestLifeCycle.restartTransaction();
          moveResult = moveTask(workFlowId, state.projectId(), taskId);
        } catch (RuntimeException e) {
          LOG.warn("The request {} of the process {} could not move to the project {}", taskId, workFlowId, state.projectId(), e);
          result.countFailed(taskId);
          continue;
        }
        if (moveResult == null) {
          return "its project was changed";
        }
        if (moveResult == TaskMoveResult.MOVED) {
          result.countMoved();
        } else if (moveResult == TaskMoveResult.NOT_FOUND) {
          deleteRequestRecord(taskId);
        }
      }
      page = readPage(workFlowId, afterTaskId);
    }
    return null;
  }

  /**
   * Sets the conversation state of the user a pass acts as: Task's label
   * events read it, and the realizations of the moved tasks are credited to
   * that user. The system acts when the user is not known.
   *
   * @param userId the user id of the editor who changed the project
   */
  private void setConversationState(String userId) {
    Identity identity = userId == null ? null : userACL.getUserIdentity(userId);
    if (identity == null) {
      identity = new Identity(IdentityConstants.SYSTEM);
    }
    ConversationState.setCurrent(new ConversationState(identity));
  }

  /**
   * Reads an integer parameter, replaced by its default when missing, and with
   * a WARN naming its property when not a number or out of its range.
   */
  private static long readParam(InitParams params, String name, String property, long defaultValue, long min, long max) {
    ValueParam param = params == null ? null : params.getValueParam(name);
    return ProcessesUtils.readSetting(PROPERTY_PREFIX + property, param == null ? null : param.getValue(), defaultValue, min, max);
  }
}
