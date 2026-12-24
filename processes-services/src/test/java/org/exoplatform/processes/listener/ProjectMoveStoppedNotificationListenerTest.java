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
package org.exoplatform.processes.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.api.notification.NotificationContext;
import org.exoplatform.processes.constant.ProcessesEvents;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.notification.utils.NotificationArguments;
import org.exoplatform.processes.notification.utils.NotificationUtils;
import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.listener.Event;

/**
 * The listener of a stopped move names the process and the link that opens it.
 */
class ProjectMoveStoppedNotificationListenerTest {

  /**
   * The notification names the process by its id and its stored title and
   * links to its editor; a process deleted meanwhile is not notified. Mutation:
   * drop the guard and the deleted process fails.
   *
   * @throws Exception never, the service is a mock
   */
  @Test
  void theNotificationNamesTheProcessAndItsLink() throws Exception {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(7L);
    workFlow.setTitle("Leave");
    ProcessesService processesService = mock(ProcessesService.class);
    when(processesService.getWorkFlow(7L, null)).thenReturn(workFlow);
    ProjectMoveStoppedNotificationListener listener = new ProjectMoveStoppedNotificationListener(processesService);
    try (MockedStatic<NotificationUtils> utils = mockStatic(NotificationUtils.class)) {
      utils.when(() -> NotificationUtils.getProcessEditorLink(7L)).thenReturn("/processes/7/editProcess");
      NotificationContext ctx = listener.buildContext(new Event<>(ProcessesEvents.PROJECT_MOVE_STOPPED, 7L, 3L));
      assertEquals("7", ctx.value(NotificationArguments.WORKFLOW_ID));
      assertEquals("Leave", ctx.value(NotificationArguments.REQUEST_PROCESS));
      assertEquals("/processes/7/editProcess", ctx.value(NotificationArguments.PROCESS_URL));
      assertNull(listener.buildContext(new Event<>(ProcessesEvents.PROJECT_MOVE_STOPPED, 8L, 3L)));
      listener.onEvent(new Event<>(ProcessesEvents.PROJECT_MOVE_STOPPED, null, 3L));
    }
  }
}
