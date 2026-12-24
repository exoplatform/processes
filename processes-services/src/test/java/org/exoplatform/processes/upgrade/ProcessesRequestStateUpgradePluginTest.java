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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.storage.ProcessesStorage;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.task.dto.StatusDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.TaskService;

/**
 * The one-time upgrade that carries the meaning of the requests created before
 * EXO-94923, read from the names of the columns processes created, over to
 * their own state.
 */
@ExtendWith(MockitoExtension.class)
class ProcessesRequestStateUpgradePluginTest {

  @Mock
  private RequestDAO                         requestDAO;

  @Mock
  private TaskService                        taskService;

  @Mock
  private ProcessesStorage                   processesStorage;

  @Mock
  private EntityManagerService               entityManagerService;

  @Mock
  private EntityManager                      entityManager;

  private ProcessesRequestStateUpgradePlugin plugin;

  /**
   * Builds the plugin over mocked storages.
   */
  @BeforeEach
  void setUp() {
    InitParams params = new InitParams();
    ValueParam groupId = new ValueParam();
    groupId.setName("product.group.id");
    groupId.setValue("org.exoplatform.processes");
    params.addParameter(groupId);
    plugin = new ProcessesRequestStateUpgradePlugin(params, requestDAO, taskService, processesStorage, entityManagerService);
    lenient().when(entityManagerService.getEntityManager()).thenReturn(entityManager);
  }

  /**
   * Each legacy case gets its state, the requests that become the same in one
   * write: a cancelled request is cancelled, archived when its task was
   * completed, its open task completed; a request in a decided column is
   * completed when open, archived when completed; another completed request is
   * archived and stays completed; an open one stays pending; a record whose
   * task is gone gets a state too. The names are compared trimmed and case
   * aside. Mutation: archive the open decided request, leave the open cancelled
   * task open, or skip the record with no task, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  void eachLegacyCaseGetsItsState() throws Exception {
    page(0L, 1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L);
    task(1L, "Canceled", true);
    task(2L, " canceled ", false);
    task(3L, "Validated", false);
    task(4L, "REFUSED", true);
    task(5L, "To Do", true);
    task(6L, "RequestInProgress", false);
    when(taskService.getTask(7L)).thenThrow(new EntityNotFoundException(7L, TaskDto.class));
    task(8L, null, false);
    task(9L, "refused", false);

    plugin.processUpgrade("7.2", "7.3");

    verify(processesStorage).fillRequestStates(List.of(1L), true, true, false);
    verify(processesStorage).fillRequestStates(List.of(2L), true, false, true);
    verify(processesStorage).fillRequestStates(List.of(3L, 9L), false, false, true);
    verify(processesStorage).fillRequestStates(List.of(4L, 5L), false, true, false);
    verify(processesStorage).fillRequestStates(List.of(6L, 8L), false, false, false);
    verify(processesStorage).fillRequestStates(List.of(7L), false, false, false);
    verifyNoMoreInteractions(processesStorage);
    verify(taskService, never()).updateTask(any());
    verify(entityManager).clear();
  }

  /**
   * The records are read by pages after the last task id of the previous page,
   * each page's entity manager cleared, until a short page. Mutation: restart
   * every page from 0, or stop after the first page, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  void theRecordsAreReadPageByPageAfterTheLastTaskId() throws Exception {
    long[] first = LongStream.rangeClosed(1, ProcessesRequestStateUpgradePlugin.PAGE_SIZE).toArray();
    page(0L, first);
    page(ProcessesRequestStateUpgradePlugin.PAGE_SIZE, 900L);
    lenient().when(taskService.getTask(anyLong())).thenAnswer(invocation -> openTask(invocation.getArgument(0)));

    plugin.processUpgrade("7.2", "7.3");

    verify(processesStorage).fillRequestStates(LongStream.of(first).boxed().toList(), false, false, false);
    verify(processesStorage).fillRequestStates(List.of(900L), false, false, false);
    verify(entityManager, times(2)).clear();
  }

  /**
   * A request whose task can't be read, and one whose state can't be written,
   * are left, and every other one is written: the upgrade ends normally.
   * Mutation: throw the failure of either, or give up the page when its write
   * fails, and this test fails.
   *
   * @throws Exception never, the mocks throw only where stubbed
   */
  @Test
  void aRequestThatFailsStopsNoOther() throws Exception {
    page(0L, 1L, 2L, 3L, 4L);
    when(taskService.getTask(1L)).thenThrow(new IllegalStateException("unreadable"));
    task(2L, "Validated", false);
    task(3L, "Validated", false);
    task(4L, "Validated", false);
    lenient().doThrow(new IllegalStateException("page")).when(processesStorage).fillRequestStates(List.of(2L, 3L, 4L), false, false, true);
    lenient().doThrow(new IllegalStateException("row")).when(processesStorage).fillRequestStates(List.of(3L), false, false, true);

    plugin.processUpgrade("7.2", "7.3");

    verify(processesStorage).fillRequestStates(List.of(2L), false, false, true);
    verify(processesStorage).fillRequestStates(List.of(4L), false, false, true);
    // After the task, the page and the row that failed, then at the end of the page
    verify(entityManager, times(4)).clear();
  }

  /**
   * The upgrade runs as the system, whoever the thread's conversation names,
   * and gives the thread its conversation back. Mutation: run it without the
   * system's identity and this test fails.
   */
  @Test
  void theUpgradeRunsAsTheSystem() {
    ConversationState former = new ConversationState(new Identity("john"));
    ConversationState.setCurrent(former);
    try {
      List<String> users = new ArrayList<>();
      when(requestDAO.findWithoutStateAfter(anyLong(), anyInt())).thenAnswer(invocation -> {
        users.add(ConversationState.getCurrent().getIdentity().getUserId());
        return List.of();
      });

      plugin.processUpgrade("7.2", "7.3");

      assertEquals(List.of(IdentityConstants.SYSTEM), users);
      assertSame(former, ConversationState.getCurrent());
    } finally {
      ConversationState.setCurrent(null);
    }
  }

  /**
   * Makes the DAO answer a page of records without state.
   *
   * @param afterTaskId the page's start
   * @param taskIds the records' task ids
   */
  private void page(long afterTaskId, long... taskIds) {
    List<RequestEntity> records = new ArrayList<>();
    for (long taskId : taskIds) {
      records.add(new RequestEntity(taskId, 1L, 5L));
    }
    when(requestDAO.findWithoutStateAfter(afterTaskId, ProcessesRequestStateUpgradePlugin.PAGE_SIZE)).thenReturn(records);
  }

  /**
   * Makes Task answer a task in a column.
   *
   * @param id the task id
   * @param column the column's name, or null for a task with no column
   * @param completed its completion
   * @throws EntityNotFoundException never, the mock throws nothing
   */
  private void task(long id, String column, boolean completed) {
    TaskDto task = new TaskDto();
    task.setId(id);
    task.setCompleted(completed);
    if (column != null) {
      StatusDto status = new StatusDto();
      status.setName(column);
      task.setStatus(status);
    }
    try {
      when(taskService.getTask(id)).thenReturn(task);
    } catch (EntityNotFoundException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Builds an open task in a column that names no legacy state.
   *
   * @param id the task id
   * @return the task
   */
  private static TaskDto openTask(long id) {
    TaskDto task = new TaskDto();
    task.setId(id);
    StatusDto status = new StatusDto();
    status.setName("To Do");
    task.setStatus(status);
    return task;
  }
}
