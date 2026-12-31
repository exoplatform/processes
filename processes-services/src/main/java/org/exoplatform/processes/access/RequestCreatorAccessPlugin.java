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
package org.exoplatform.processes.access;

import java.util.Collection;
import java.util.Set;

import org.springframework.stereotype.Component;

import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.task.service.TaskService;

import io.meeds.task.plugin.TaskCreatorAccessPlugin;

import jakarta.annotation.PostConstruct;

/**
 * Keeps the access of a requester to the task of their request. The requester
 * is the task's creator and is often not a member of the space of its project,
 * where Tasks refuses a creator: they still see the task and comment on it. It
 * carries no rule of its own: {@link ProcessesService} tells which tasks are
 * requests.
 */
@Component
public class RequestCreatorAccessPlugin implements TaskCreatorAccessPlugin {

  private final ProcessesService processesService;

  private final TaskService      taskService;

  /**
   * Builds the plug-in.
   *
   * @param processesService the processes service, which knows the requests
   * @param taskService the task service, the plug-in's registry
   */
  public RequestCreatorAccessPlugin(ProcessesService processesService, TaskService taskService) {
    this.processesService = processesService;
    this.taskService = taskService;
  }

  /**
   * Registers the plug-in with Tasks once the bean is built: without it, a
   * requester outside the project's space loses the task of their request.
   */
  @PostConstruct
  public void init() {
    taskService.addCreatorAccessPlugin(this);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Set<Long> getKeptTaskIds(Collection<Long> taskIds) {
    return processesService.getRequestWorkFlowIds(taskIds).keySet();
  }

}
