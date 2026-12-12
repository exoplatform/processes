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
package org.exoplatform.processes.alert;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.persistence.criteria.CommonAbstractCriteria;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;

import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.notification.utils.NotificationUtils;
import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.task.dao.OrderBy;
import org.exoplatform.task.dao.TaskQuery;
import org.exoplatform.task.dao.condition.PredicateCondition;
import org.exoplatform.task.domain.Task;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.service.TaskService;

import io.meeds.social.timezone.service.UserTimeZoneService;

/**
 * Tells EVA's alerts (EXO-97365) which process requests wait too long: an
 * open request made between two weeks and two working days ago is a
 * candidate for its assignee and each coworker, the people who decide it.
 * Rules only, no model. The alerts belong to the AI add-on, which this one
 * does not depend on: each candidate is handed over through the
 * {@value #CANDIDATE_EVENT} event as a plain map. The working days are
 * counted Monday to Friday in each decider's own time zone. An alert not
 * sent yet is dropped once the request is closed; one already sent stays in
 * the user's list until the request is closed, then shows as resolved.
 * Someone who no longer decides a request, once it is reassigned, has its
 * alert retired.
 */
@Service
public class ProcessesRequestAlertService {

  /** The event EVA's alerts listen to, with a {@code Map<String, String>} as its data. */
  public static final String CANDIDATE_EVENT = "ai.alert.candidate";

  /** The kind of the alerts this service hands over. */
  static final String        KIND            = "APPROVAL_WAITING";

  /** The prefix of a request's item key. */
  static final String        ITEM_PREFIX     = "request:";

  /** How many requests one page of a sweep reads, in the order of their ids. */
  static final int           MAX_READ        = 500;

  /** How many pages one sweep reads at most. */
  static final int           MAX_PAGES       = 10;

  private static final Log   LOG             = ExoLogger.getLogger(ProcessesRequestAlertService.class);

  @Autowired
  private TaskService        taskService;

  @Autowired
  private ProcessesService   processesService;

  @Autowired
  private ListenerService    listenerService;

  @Autowired
  private UserTimeZoneService userTimeZoneService;

  @Value("${meeds.processes.alerts.workingDays:2}")
  private int                workingDays = 2;

  @Value("${meeds.processes.alerts.lookBackDays:14}")
  private int                lookBackDays = 14;

  private Clock              clock       = Clock.systemDefaultZone();

  /**
   * Hands EVA the requests that wait too long.
   *
   * @return how many candidates were handed over
   */
  public int sweep() {
    Instant now = clock.instant();
    TaskQuery query = openRequestsCreatedBetween(Date.from(now.minusSeconds(lookBackDays * 86_400L)), latestCreation(now));
    List<TaskDto> requests = new ArrayList<>();
    try {
      for (int page = 0; page < MAX_PAGES; page++) {
        List<TaskDto> read = taskService.findTasks(query, page * MAX_READ, MAX_READ);
        requests.addAll(read);
        if (read.size() < MAX_READ) {
          break;
        } else if (page == MAX_PAGES - 1) {
          LOG.warn("More than {} requests wait for a decision; the ones past them wait for the next sweep", MAX_PAGES * MAX_READ);
        }
      }
    } catch (Exception e) { // NOSONAR the task service declares Exception
      LOG.warn("The process requests waiting for a decision can't be read", e);
      return 0;
    }
    int candidates = 0;
    Map<String, ZoneId> zones = new HashMap<>();
    for (TaskDto request : requests) {
      if (request.getCreatedTime() == null) {
        continue;
      }
      Instant since = request.getCreatedTime().toInstant();
      Map<String, String> payload = null;
      for (String userName : deciders(request)) {
        if (!hasWaitedWorkingDays(since, now, zones.computeIfAbsent(userName, this::zone))) {
          continue;
        }
        if (payload == null) {
          payload = payload(request);
        }
        Map<String, String> candidate = new HashMap<>(payload);
        candidate.put("user", userName);
        broadcast(candidate);
        candidates++;
      }
    }
    return candidates;
  }

  /**
   * @param now the current instant
   * @return the creation instant after the requests that may have waited the
   *         working days somewhere: a day less than the working days, since a
   *         clock change on a working day makes one of them 23 hours long in
   *         a decider's time zone
   */
  Date latestCreation(Instant now) {
    return Date.from(now.minusSeconds(Math.max(0, workingDays - 1) * 86_400L));
  }

  /**
   * @param from the first creation instant, included
   * @param to the creation instant after the range, excluded
   * @return the query of the open requests made in the range that their
   *         requester did not archive, in the order of their ids
   */
  static TaskQuery openRequestsCreatedBetween(Date from, Date to) {
    TaskQuery query = new TaskQuery();
    query.setCompleted(false);
    query.setOrderBy(List.of(new OrderBy.ASC("id")));
    query.add(new PredicateCondition<Task>((cb, criteria, root) -> openRequestCreatedBetween(cb,
                                                                                            criteria,
                                                                                            root.<Date> get("createdTime"),
                                                                                            root.<Long> get("id"),
                                                                                            from,
                                                                                            to)));
    return query;
  }

  /**
   * @param cb the criteria builder of the query
   * @param query the query, to create the request subquery from
   * @param createdTime the task's creation date
   * @param taskId the task's id
   * @param from the first creation instant, included
   * @param to the creation instant after the range, excluded
   * @return the restriction to the requests made in the range that their
   *         requester did not archive
   */
  static Predicate openRequestCreatedBetween(CriteriaBuilder cb,
                                             CommonAbstractCriteria query,
                                             Expression<Date> createdTime,
                                             Expression<Long> taskId,
                                             Date from,
                                             Date to) {
    return cb.and(cb.greaterThanOrEqualTo(createdTime, from),
                  cb.lessThan(createdTime, to),
                  RequestDAO.isRequest(cb, query, taskId, Boolean.FALSE));
  }

  /**
   * Retires the alerts of the people who no longer decide a request once it
   * is reassigned: the former assignee, or a coworker removed. An update that
   * changes none of them, or of a task that is not a request, does nothing.
   *
   * @param before the task before its update
   * @param after the task after its update
   * @return how many people had their alert retired
   */
  public int retireFormerDeciders(TaskDto before, TaskDto after) {
    if (before == null || after == null) {
      return 0;
    }
    Set<String> former = deciders(before);
    former.removeAll(deciders(after));
    if (former.isEmpty() || !isRequest(after)) {
      return 0;
    }
    for (String userName : former) {
      Map<String, String> retire = new HashMap<>();
      retire.put("kind", KIND);
      retire.put("user", userName);
      retire.put("scope", ITEM_PREFIX + after.getId());
      retire.put("keep", "");
      broadcast(retire);
    }
    return former.size();
  }

  /**
   * Resolves every alert on a request once its task is completed, whether it
   * was decided, cancelled or closed otherwise: one not sent yet is never
   * sent, one sent shows as resolved and leaves the unread count. An update
   * that completes nothing, or of a task that is not a request, does nothing.
   *
   * @param before the task before its update
   * @param after the task after its update
   * @return true when the request's alerts were resolved
   */
  public boolean resolveClosed(TaskDto before, TaskDto after) {
    if (before == null || after == null || before.isCompleted() || !after.isCompleted() || !isRequest(after)) {
      return false;
    }
    Map<String, String> resolve = new HashMap<>();
    resolve.put("kind", KIND);
    resolve.put("resolve", ITEM_PREFIX + after.getId());
    broadcast(resolve);
    return true;
  }

  /**
   * @param task a task
   * @return true when it is a request: a task of a process's project
   */
  private boolean isRequest(TaskDto task) {
    if (task.getStatus() == null || task.getStatus().getProject() == null) {
      return false;
    }
    try {
      return processesService.getWorkFlowByProjectId(task.getStatus().getProject().getId()) != null;
    } catch (RuntimeException e) {
      LOG.debug("The process of task {} can't be read", task.getId(), e);
      return false;
    }
  }

  /**
   * @param userName a user
   * @return the time zone of the user's profile, the server's when none or
   *         unreadable
   */
  private ZoneId zone(String userName) {
    try {
      String zone = userTimeZoneService.getUserTimeZone(userName);
      return StringUtils.isBlank(zone) ? clock.getZone() : ZoneId.of(zone.trim());
    } catch (RuntimeException e) { // NOSONAR an unknown zone is a DateTimeException, a RuntimeException
      LOG.debug("The time zone of user {} can't be read, the server's is used", userName, e);
      return clock.getZone();
    }
  }

  /**
   * @param since when the wait started
   * @param now the current instant
   * @param zone the time zone of the one who decides
   * @return true when the wait has lasted the working days, Monday to Friday
   *         in that time zone, a wait started on a weekend starting on the
   *         next Monday
   */
  boolean hasWaitedWorkingDays(Instant since, Instant now, ZoneId zone) {
    ZonedDateTime date = since.atZone(zone);
    if (isDayOff(date.getDayOfWeek())) {
      do {
        date = date.plusDays(1);
      } while (isDayOff(date.getDayOfWeek()));
      date = date.toLocalDate().atStartOfDay(date.getZone());
    }
    int added = 0;
    while (added < workingDays) {
      date = date.plusDays(1);
      if (!isDayOff(date.getDayOfWeek())) {
        added++;
      }
    }
    return !date.toInstant().isAfter(now);
  }

  /**
   * @param day a day of the week
   * @return true on Saturday and Sunday
   */
  private static boolean isDayOff(DayOfWeek day) {
    return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY;
  }

  /**
   * @param request a request
   * @return what EVA says of it, without its user
   */
  private Map<String, String> payload(TaskDto request) {
    Map<String, String> payload = new HashMap<>();
    payload.put("kind", KIND);
    payload.put("item", ITEM_PREFIX + request.getId());
    payload.put("state", "waiting");
    payload.put("approvalType", "request");
    payload.put("title", StringUtils.defaultString(request.getTitle()));
    payload.put("processTitle", processTitle(request));
    payload.put("waitingSince", request.getCreatedTime().toInstant().toString());
    payload.put("link", NotificationUtils.getRequestPath(request.getId()));
    return payload;
  }

  /**
   * @param request a request
   * @return the title of its process, empty when unknown
   */
  private String processTitle(TaskDto request) {
    if (request.getStatus() == null || request.getStatus().getProject() == null) {
      return "";
    }
    try {
      WorkFlow workFlow = processesService.getWorkFlowByProjectId(request.getStatus().getProject().getId());
      return workFlow == null ? "" : StringUtils.defaultString(workFlow.getTitle());
    } catch (RuntimeException e) {
      LOG.debug("The process of request {} can't be read", request.getId(), e);
      return "";
    }
  }

  /**
   * @param request a request
   * @return its assignee and coworkers, each once
   */
  static Set<String> deciders(TaskDto request) {
    Set<String> deciders = new LinkedHashSet<>();
    if (StringUtils.isNotBlank(request.getAssignee())) {
      deciders.add(request.getAssignee());
    }
    if (request.getCoworker() != null) {
      request.getCoworker().stream().filter(StringUtils::isNotBlank).forEach(deciders::add);
    }
    return deciders;
  }

  /**
   * @param data the map EVA's alerts read
   */
  private void broadcast(Map<String, String> data) {
    try {
      listenerService.broadcast(CANDIDATE_EVENT, null, data);
    } catch (Exception e) { // NOSONAR the listener service declares Exception
      LOG.warn("A waiting request couldn't be handed to EVA's alerts", e);
    }
  }

  /**
   * @param clock the clock the sweep reads, for tests
   */
  void setClock(Clock clock) {
    this.clock = clock;
  }

  /**
   * @param workingDays how many working days a request may wait, for tests
   */
  void setWorkingDays(int workingDays) {
    this.workingDays = workingDays;
  }

}
