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
package org.exoplatform.processes.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.meeds.common.ContainerTransactional;

import org.exoplatform.processes.service.RequestFolderService;
import org.exoplatform.processes.constant.ProcessesEvents;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.dao.WorkDraftDAO;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.model.Work;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dao.TaskQuery;
import org.exoplatform.task.dao.condition.AggregateCondition;
import org.exoplatform.task.dao.condition.Condition;
import org.exoplatform.task.dao.condition.PredicateCondition;
import org.exoplatform.task.dao.condition.SingleCondition;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.dto.StatusDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.StatusService;
import org.exoplatform.task.service.TaskService;

/**
 * The request's own state in the processes storage (EXO-94923): its write
 * with the task's completion, the cancel's broadcast, and the columns a new
 * process project starts with.
 */
@ExtendWith(MockitoExtension.class)
class ProcessesStorageRequestStateTest {

  private final RequestFolderService requestFolderService = org.mockito.Mockito.mock(RequestFolderService.class);

  @Mock
  private WorkFlowDAO          workFlowDAO;

  @Mock
  private WorkDraftDAO         workDraftDAO;

  @Mock
  private RequestDAO           requestDAO;

  @Mock
  private TaskService          taskService;

  @Mock
  private ProjectService       projectService;

  @Mock
  private StatusService        statusService;

  @Mock
  private SpaceService         spaceService;

  @Mock
  private ListenerService      listenerService;

  private ProcessesStorageImpl processesStorage;

  /**
   * Builds the storage over mocked DAOs and Task services.
   */
  @BeforeEach
  void setUp() {
    processesStorage = new ProcessesStorageImpl(workFlowDAO,
                                                workDraftDAO,
                                                requestDAO,
                                                taskService,
                                                projectService,
                                                statusService,
                                                null,
                                                spaceService,
                                                listenerService,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                requestFolderService);
  }

  /**
   * The state's write completes the task first, then sets the flags it is
   * given on the record and keeps the others; with no completion the task is
   * not written. Mutation: overwrite a flag given as null, write the record
   * before the task, or complete the task when not asked, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  void theStateWritesTheCompletionThenTheGivenFlags() throws Exception {
    RequestEntity record = new RequestEntity(40L, 3L, 1L, null, Boolean.TRUE);
    when(requestDAO.find(40L)).thenReturn(record);
    TaskDto task = openTask(40L);

    processesStorage.saveRequestState(40L, Boolean.TRUE, null, Boolean.TRUE);

    InOrder order = inOrder(requestDAO, taskService);
    order.verify(taskService).updateTask(task);
    order.verify(requestDAO).update(record);
    assertEquals(Boolean.TRUE, record.getCanceled());
    assertEquals(Boolean.TRUE, record.getArchived());
    assertTrue(task.isCompleted());

    processesStorage.saveRequestState(40L, null, Boolean.FALSE, null);
    assertEquals(Boolean.FALSE, record.getArchived());
    assertEquals(Boolean.TRUE, record.getCanceled());
    verify(taskService).updateTask(task);
  }

  /**
   * Every write of a request's state, column or completion is one atomic
   * transaction. Mutation: drop the annotation of one and this test fails.
   *
   * @throws NoSuchMethodException when a method is renamed
   */
  @Test
  void theWritesOfARequestAreAtomic() throws NoSuchMethodException {
    for (java.lang.reflect.Method write : java.util.List.of(ProcessesStorageImpl.class.getMethod("cancelRequest", long.class),
                                                            ProcessesStorageImpl.class.getMethod("updateWorkCompleted",
                                                                                                 Long.class,
                                                                                                 boolean.class),
                                                            ProcessesStorageImpl.class.getMethod("archiveFinishedRequests",
                                                                                                 long.class),
                                                            ProcessesStorageImpl.class.getMethod("updateRequest",
                                                                                                 Work.class,
                                                                                                 boolean.class),
                                                            ProcessesStorageImpl.class.getMethod("fillRequestStates",
                                                                                                 java.util.List.class,
                                                                                                 boolean.class,
                                                                                                 boolean.class,
                                                                                                 boolean.class),
                                                            ProcessesStorageImpl.class.getMethod("saveRequestState",
                                                                                                 long.class,
                                                                                                 Boolean.class,
                                                                                                 Boolean.class,
                                                                                                 Boolean.class))) {
      ContainerTransactional transactional = write.getAnnotation(ContainerTransactional.class);
      assertTrue(transactional != null && transactional.atomic(), write.getName());
    }
  }

  /**
   * A cancel completes the open task and marks the record, its own completion
   * never clearing its mark, a mark an interrupted cancel left included; done
   * again, it answers that nothing changed; on a request decided meanwhile it
   * is refused. Mutation: write the mark before the completion, drop the state
   * check, or answer true twice, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  void aCancelMarksTheRequestAfterItsOwnCompletion() throws Exception {
    for (Boolean formerMark : new Boolean[] { null, Boolean.TRUE }) {
      RequestEntity record = lockedRecord(new RequestEntity(40L, 3L, 1L, formerMark, null));
      TaskDto task = openTask(40L);

      assertTrue(processesStorage.cancelRequest(40L));
      assertEquals(Boolean.TRUE, record.getCanceled());
      assertTrue(task.isCompleted());
      assertFalse(processesStorage.cancelRequest(40L));
    }
    RequestEntity decided = lockedRecord(new RequestEntity(41L, 3L, 1L));
    openTask(41L).setCompleted(true);
    IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class, () -> processesStorage.cancelRequest(41L));
    assertEquals("processes.request.closed", refusal.getMessage());
    assertNull(decided.getCanceled());
    assertThrows(jakarta.persistence.EntityNotFoundException.class, () -> processesStorage.cancelRequest(42L));
  }

  /**
   * A decision clears the mark an interrupted cancel left, and is refused on a
   * request closed meanwhile, while a reopen is not. Mutation: drop the state
   * check, or apply it to a reopen, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  void aDecisionIsRefusedOnAClosedRequest() throws Exception {
    RequestEntity record = lockedRecord(new RequestEntity(40L, 3L, 1L, Boolean.TRUE, null));
    TaskDto task = openTask(40L);

    processesStorage.updateWorkCompleted(40L, true);
    assertEquals(Boolean.FALSE, record.getCanceled());
    assertTrue(task.isCompleted());

    assertEquals("processes.request.closed",
                 assertThrows(IllegalArgumentException.class, () -> processesStorage.updateWorkCompleted(40L, true)).getMessage());
    verify(taskService).updateTask(task);
    processesStorage.updateWorkCompleted(40L, false);
    assertFalse(task.isCompleted());
  }

  /**
   * An edit made on an open request is refused once the request is closed, so
   * it never reopens it; an edit of a request already closed is saved.
   * Mutation: drop the check, or refuse every edit of a closed request, and
   * this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  void anEditNeverReopensARequestClosedMeanwhile() throws Exception {
    lockedRecord(new RequestEntity(40L, 3L, 1L));
    TaskDto task = openTask(40L);
    task.setCompleted(true);
    Work edit = new Work();
    edit.setId(40L);
    edit.setTitle("Edited");

    assertEquals("processes.request.closed",
                 assertThrows(IllegalArgumentException.class, () -> processesStorage.updateRequest(edit, false)).getMessage());
    verify(taskService, never()).updateTask(any());

    edit.setCompleted(true);
    processesStorage.updateRequest(edit, true);
    assertEquals("Edited", task.getTitle());
    assertTrue(task.isCompleted());

    // Reopened since: the edit leaves it open
    task.setCompleted(false);
    processesStorage.updateRequest(edit, true);
    assertFalse(task.isCompleted());
  }

  /**
   * Stubs a request's record, read with and without its lock.
   *
   * @param record the record
   * @return the record
   */
  private RequestEntity lockedRecord(RequestEntity record) {
    lenient().when(requestDAO.findForUpdate(record.getTaskId())).thenReturn(record);
    lenient().when(requestDAO.find(record.getTaskId())).thenReturn(record);
    return record;
  }

  /**
   * Stubs an open task, whose update runs the completion's listener on the same
   * thread, as Task does.
   *
   * @param taskId the task id
   * @return the task
   * @throws Exception never, the mocks throw nothing
   */
  private TaskDto openTask(long taskId) throws Exception {
    TaskDto task = new TaskDto();
    task.setId(taskId);
    when(taskService.getTask(taskId)).thenReturn(task);
    lenient().when(taskService.updateTask(task)).thenAnswer(invocation -> {
      if (task.isCompleted()) {
        processesStorage.clearLeftoverCancel(taskId);
      }
      return task;
    });
    return task;
  }

  /**
   * A task with no request record gets no state, and nothing is written.
   * Mutation: create a record for it and the DAO is written.
   */
  @Test
  void aTaskWithoutRecordGetsNoState() {
    assertThrows(jakarta.persistence.EntityNotFoundException.class,
                 () -> processesStorage.saveRequestState(41L, Boolean.TRUE, null, Boolean.TRUE));
    verify(requestDAO, never()).update(any());
    verify(requestDAO, never()).create(any());
  }

  /**
   * A completed task with no request record, or a request without the mark,
   * is not written (EXO-94985). Mutation: write the record whatever its mark,
   * or without checking it exists, and this test fails.
   */
  @Test
  void aCompletionWithoutMarkWritesNothing() {
    when(requestDAO.find(42L)).thenReturn(new RequestEntity(42L, 3L, 1L, Boolean.FALSE, null));
    when(requestDAO.find(43L)).thenReturn(new RequestEntity(43L, 3L, 1L));

    assertFalse(processesStorage.clearLeftoverCancel(42L));
    assertFalse(processesStorage.clearLeftoverCancel(43L));
    assertFalse(processesStorage.clearLeftoverCancel(44L));
    verify(requestDAO, never()).update(any());
  }

  /**
   * The pending requests are the open tasks a process created, read in one
   * query that names no column (EXO-94923), in the given projects or, with
   * none given, in any; each names the process of its record, even when two
   * processes share its project. Mutation: drop the restriction to the
   * requests, the projects or the open tasks, or query by a column name, and
   * this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  void thePendingRequestsAreTheOpenTasksOfTheGivenProjects() throws Exception {
    TaskDto first = new TaskDto();
    first.setId(22L);
    TaskDto second = new TaskDto();
    second.setId(21L);
    when(taskService.findTasks(any(TaskQuery.class), anyInt(), anyInt())).thenReturn(java.util.List.of(first, second));
    when(requestDAO.findWorkFlowIdsByTaskIds(any())).thenReturn(java.util.Map.of(21L, 7L, 22L, 8L));

    assertEquals(java.util.List.of(8L, 7L),
                 processesStorage.getPendingRequests(java.util.List.of(5L, 6L), 100).stream().map(Work::getWorkFlowId).toList());
    processesStorage.getPendingRequests(null, 100);

    ArgumentCaptor<TaskQuery> queries = ArgumentCaptor.forClass(TaskQuery.class);
    verify(taskService, org.mockito.Mockito.times(2)).findTasks(queries.capture(), org.mockito.ArgumentMatchers.eq(0), org.mockito.ArgumentMatchers.eq(100));
    assertEquals(java.util.List.of(5L, 6L), queries.getAllValues().get(0).getProjectIds());
    assertNull(queries.getAllValues().get(1).getProjectIds());
    for (TaskQuery query : queries.getAllValues()) {
      java.util.List<Condition> conditions = ((AggregateCondition) query.getCondition()).getConditions();
      assertEquals(1, conditions.stream().filter(PredicateCondition.class::isInstance).count());
      java.util.List<String> fields = conditions.stream()
                                                .filter(SingleCondition.class::isInstance)
                                                .map(condition -> ((SingleCondition<?>) condition).getField())
                                                .toList();
      assertTrue(fields.contains("completed"), fields.toString());
      assertTrue(fields.stream().noneMatch(field -> field.startsWith("status.name")), fields.toString());
    }
  }

  /**
   * The cancel's broadcast carries the request's task and its project, as
   * the cancel's notification reads them; a task gone or in no project
   * broadcasts nothing. Mutation: broadcast another payload, or broadcast a
   * task with no project, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  void theCancelBroadcastsTheTaskAndItsProject() throws Exception {
    ProjectDto project = new ProjectDto();
    project.setId(9L);
    StatusDto status = new StatusDto();
    status.setProject(project);
    TaskDto task = new TaskDto();
    task.setId(40L);
    task.setStatus(status);
    when(taskService.getTask(40L)).thenReturn(task);
    when(taskService.getTask(41L)).thenReturn(new TaskDto());
    when(taskService.getTask(42L)).thenThrow(new EntityNotFoundException(42L, TaskDto.class));

    processesStorage.broadcastRequestCanceled(40L);
    processesStorage.broadcastRequestCanceled(41L);
    processesStorage.broadcastRequestCanceled(42L);

    verify(listenerService).broadcast(ProcessesEvents.REQUEST_CANCELED, task, project);
    verify(listenerService, org.mockito.Mockito.times(1)).broadcast(anyString(), nullable(Object.class), nullable(Object.class));
  }

  /**
   * A process's own new project starts with Task's initial columns, those
   * every new board of Tasks gets, never the former process columns: no
   * column name is chosen by processes (EXO-94923). Mutation: create the
   * former five columns again and the never() fails.
   */
  @Test
  void aNewProcessProjectGetsTasksInitialColumns() {
    Space space = new Space();
    space.setId("4");
    space.setGroupId("/spaces/hr");
    when(spaceService.getSpaceById("4")).thenReturn(space);
    when(projectService.createProject(any(ProjectDto.class))).thenAnswer(invocation -> {
      ProjectDto created = invocation.getArgument(0);
      created.setId(9L);
      return created;
    });
    WorkFlow workFlow = new WorkFlow();
    workFlow.setTitle("Leave");
    workFlow.setSpaceId("4");

    WorkFlow created = processesStorage.createProject(workFlow);

    assertEquals(9L, created.getProjectId());
    ArgumentCaptor<ProjectDto> project = ArgumentCaptor.forClass(ProjectDto.class);
    verify(statusService).createInitialStatuses(project.capture());
    assertEquals(9L, project.getValue().getId());
    verify(statusService, never()).createStatus(nullable(ProjectDto.class), nullable(String.class));
    assertFalse(created.getManager().isEmpty());
    assertNull(created.getIllustrativeAttachment());
  }
}
