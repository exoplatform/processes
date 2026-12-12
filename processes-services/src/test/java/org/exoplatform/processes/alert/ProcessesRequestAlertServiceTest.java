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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.annotation.Scheduled;

import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.notification.utils.NotificationUtils;
import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.dto.StatusDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.service.TaskService;

import io.meeds.common.ContainerTransactional;

/**
 * The requests waiting too long, handed to EVA's alerts (EXO-97365): an
 * open request made two working days ago or more, for its assignee and
 * each coworker.
 */
@ExtendWith(MockitoExtension.class)
class ProcessesRequestAlertServiceTest {

  /** A Tuesday, 10:00 UTC. */
  private static final Instant           NOW = Instant.parse("2027-03-09T10:00:00Z");

  @Mock
  private TaskService                    taskService;

  @Mock
  private ProcessesService               processesService;

  @Mock
  private ListenerService                listenerService;

  @InjectMocks
  private ProcessesRequestAlertService   service;

  private MockedStatic<NotificationUtils> notificationUtils;

  /** Reads the time from a fixed clock in UTC, links without a portal. */
  @BeforeEach
  void setUp() {
    service.setClock(Clock.fixed(NOW, ZoneOffset.UTC));
    service.setWorkingDays(2);
    notificationUtils = mockStatic(NotificationUtils.class);
    notificationUtils.when(() -> NotificationUtils.getRequestLink(anyLong()))
                     .thenAnswer(invocation -> "/tasks/taskDetail/" + invocation.getArgument(0));
  }

  /** Takes the stub away. */
  @AfterEach
  void forgetTheLinks() {
    notificationUtils.close();
  }

  /**
   * A request made on Friday at 10:00 waits two working days on Tuesday at
   * 10:00, one made on Friday at 10:01 not yet, one made on Saturday not
   * before Wednesday 00:00. Mutants: calendar days counted, a weekend day
   * counted.
   */
  @Test
  void twoWorkingDaysAreCountedMondayToFriday() {
    assertTrue(service.hasWaitedWorkingDays(Instant.parse("2027-03-05T10:00:00Z"), NOW));
    assertFalse(service.hasWaitedWorkingDays(Instant.parse("2027-03-05T10:01:00Z"), NOW));
    assertFalse(service.hasWaitedWorkingDays(Instant.parse("2027-03-06T10:00:00Z"), Instant.parse("2027-03-09T23:59:59Z")));
    assertTrue(service.hasWaitedWorkingDays(Instant.parse("2027-03-06T10:00:00Z"), Instant.parse("2027-03-10T00:00:00Z")));
  }

  /**
   * A request waiting since Friday goes to its assignee and its coworker,
   * named, linked and with its process's title; one made on Monday goes to
   * nobody. Mutants: a coworker left out, the wait not checked.
   *
   * @throws Exception never: the services declare it
   */
  @Test
  void aWaitingRequestGoesToEachDecider() throws Exception {
    TaskDto waiting = request(7L, Instant.parse("2027-03-05T09:00:00Z"), "mary", Set.of("john", "mary"));
    TaskDto recent = request(8L, Instant.parse("2027-03-08T09:00:00Z"), "mary", Set.of());
    when(taskService.findTasks(any(), eq(0), anyInt())).thenReturn(List.of(waiting, recent));
    // a short page ends the read
    WorkFlow holidays = new WorkFlow();
    holidays.setTitle("Holidays");
    when(processesService.getWorkFlowByProjectId(3L)).thenReturn(holidays);

    assertEquals(2, service.sweep());

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, String>> data = ArgumentCaptor.forClass(Map.class);
    verify(listenerService, times(2)).broadcast(eq(ProcessesRequestAlertService.CANDIDATE_EVENT), eq(null), data.capture());
    assertEquals(List.of("mary", "john"), data.getAllValues().stream().map(map -> map.get("user")).toList());
    Map<String, String> first = data.getAllValues().get(0);
    assertEquals("APPROVAL_WAITING", first.get("kind"));
    assertEquals("request:7", first.get("item"));
    assertEquals("request", first.get("approvalType"));
    assertEquals("Leave", first.get("title"));
    assertEquals("Holidays", first.get("processTitle"));
    assertEquals("2027-03-05T09:00:00Z", first.get("waitingSince"));
    assertEquals("/tasks/taskDetail/7", first.get("link"));
  }

  /**
   * A task service that fails hands over nothing and throws nothing.
   *
   * @throws Exception never: the services declare it
   */
  @Test
  void anUnreadableListHandsOverNothing() throws Exception {
    when(taskService.findTasks(any(), eq(0), anyInt())).thenThrow(new IllegalStateException("down"));

    assertEquals(0, service.sweep());
    verify(listenerService, never()).broadcast(any(String.class), any(), any());
  }

  /**
   * The job runs hourly by default, in a container.
   *
   * @throws Exception never: the method exists
   */
  @Test
  void theJobRunsHourlyInAContainer() throws Exception {
    Method sweep = ProcessesRequestAlertJob.class.getMethod("sweep");
    assertEquals("${meeds.processes.alerts.cron:0 7 * * * *}", sweep.getAnnotation(Scheduled.class).cron());
    assertTrue(sweep.isAnnotationPresent(ContainerTransactional.class));
  }

  /**
   * @param id the id
   * @param created when it was made
   * @param assignee its assignee
   * @param coworkers its coworkers
   * @return an open request of the project 3
   */
  private static TaskDto request(long id, Instant created, String assignee, Set<String> coworkers) {
    ProjectDto project = new ProjectDto();
    project.setId(3L);
    StatusDto status = new StatusDto();
    status.setProject(project);
    TaskDto task = new TaskDto();
    task.setId(id);
    task.setTitle("Leave");
    task.setAssignee(assignee);
    task.setCoworker(coworkers);
    task.setStatus(status);
    task.setCreatedTime(Date.from(created));
    return task;
  }

}
