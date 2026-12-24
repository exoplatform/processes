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
package org.exoplatform.processes.notification.plugin;

import org.exoplatform.commons.api.notification.NotificationContext;
import org.exoplatform.commons.api.notification.model.NotificationInfo;
import org.exoplatform.commons.api.notification.plugin.BaseNotificationPlugin;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.processes.notification.utils.NotificationArguments;
import org.exoplatform.processes.notification.utils.NotificationUtils;

/**
 * The notification sent when the move of a process's requests to its new task
 * project stopped after its last attempt. Its recipients are the managers of
 * the process's managing space, who can save the process again, not the
 * members that receive the request notifications.
 */
public class ProjectMoveStoppedPlugin extends BaseNotificationPlugin {

  public static final String ID = "ProjectMoveStoppedPlugin";

  /**
   * @param initParams the plugin's configuration
   */
  public ProjectMoveStoppedPlugin(InitParams initParams) {
    super(initParams);
  }

  @Override
  public String getId() {
    return ID;
  }

  @Override
  public boolean isValid(NotificationContext notificationContext) {
    return notificationContext.value(NotificationArguments.WORKFLOW_ID) != null;
  }

  /**
   * Builds the notification, from no user: the platform sends it.
   *
   * @param notificationContext names the process and its link
   * @return the notification
   */
  @Override
  protected NotificationInfo makeNotification(NotificationContext notificationContext) {
    String workflowId = notificationContext.value(NotificationArguments.WORKFLOW_ID);
    return NotificationInfo.instance()
                           .to(NotificationUtils.getProcessManagers(workflowId))
                           .with(NotificationArguments.WORKFLOW_ID.getKey(), workflowId)
                           .with(NotificationArguments.REQUEST_PROCESS.getKey(),
                                 notificationContext.value(NotificationArguments.REQUEST_PROCESS))
                           .with(NotificationArguments.PROCESS_URL.getKey(),
                                 notificationContext.value(NotificationArguments.PROCESS_URL))
                           .key(getKey())
                           .end();
  }
}
