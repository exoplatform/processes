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

import org.exoplatform.commons.api.notification.NotificationContext;
import org.exoplatform.commons.api.notification.model.PluginKey;
import org.exoplatform.commons.notification.impl.NotificationContextImpl;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.notification.plugin.ProjectMoveStoppedPlugin;
import org.exoplatform.processes.notification.utils.NotificationArguments;
import org.exoplatform.processes.notification.utils.NotificationUtils;
import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.listener.Event;
import org.exoplatform.services.listener.Listener;

/**
 * Notifies the managers of a process that the move of its requests to its new
 * task project stopped.
 */
public class ProjectMoveStoppedNotificationListener extends Listener<Long, Long> {

  private final ProcessesService processesService;

  /**
   * Builds the listener.
   *
   * @param processesService reads the process
   */
  public ProjectMoveStoppedNotificationListener(ProcessesService processesService) {
    this.processesService = processesService;
  }

  /**
   * Sends the notification.
   *
   * @param event the process id and the number of requests left
   * @throws Exception when the process can't be read
   */
  @Override
  public void onEvent(Event<Long, Long> event) throws Exception {
    NotificationContext ctx = buildContext(event);
    if (ctx != null) {
      ctx.getNotificationExecutor().with(ctx.makeCommand(PluginKey.key(ProjectMoveStoppedPlugin.ID))).execute(ctx);
    }
  }

  /**
   * Builds the notification of a stopped move.
   *
   * @param event the process id and the number of requests left
   * @return the notification context, or null when the process no longer exists
   * @throws Exception when the process can't be read
   */
  NotificationContext buildContext(Event<Long, Long> event) throws Exception {
    WorkFlow workFlow = event.getSource() == null ? null : processesService.getWorkFlow(event.getSource(), null);
    if (workFlow == null) {
      return null;
    }
    NotificationContext ctx = NotificationContextImpl.cloneInstance();
    ctx.append(NotificationArguments.WORKFLOW_ID, String.valueOf(workFlow.getId()));
    ctx.append(NotificationArguments.REQUEST_PROCESS, workFlow.getTitle());
    ctx.append(NotificationArguments.PROCESS_URL, NotificationUtils.getProcessEditorLink(workFlow.getId()));
    return ctx;
  }
}
