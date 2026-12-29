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
package org.exoplatform.processes.listener;

import org.exoplatform.processes.service.RequestFolderService;
import org.exoplatform.services.listener.Event;
import org.exoplatform.services.listener.Listener;
import org.exoplatform.task.service.TaskProjectPayload;

/**
 * Makes the files of a request follow its task when its project changes, in the
 * transaction of that change: a failure here refuses it.
 */
public class RequestTaskProjectListener extends Listener<Object, TaskProjectPayload> {

  private final RequestFolderService requestFolderService;

  public RequestTaskProjectListener(RequestFolderService requestFolderService) {
    this.requestFolderService = requestFolderService;
  }

  @Override
  public void onEvent(Event<Object, TaskProjectPayload> event) {
    TaskProjectPayload change = event.getData();
    requestFolderService.taskMoved(change.taskId(), change.formerProjectId());
  }

}
