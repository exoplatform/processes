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

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import org.exoplatform.services.listener.Event;
import org.exoplatform.services.listener.Listener;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.task.service.TaskPayload;

import jakarta.annotation.PostConstruct;

/**
 * Hands Task's task updates to {@link ProcessesRequestAlertService}, so that
 * the people who no longer decide a reassigned request lose its alert, and a
 * closed request's alerts show as resolved (EXO-97365). Glue only: the service tells which update matters. Task
 * broadcasts its update synchronously, on the thread that wrote the task;
 * the service reads nothing unless a decider changed.
 */
@Component
public class ProcessesRequestReassignListener extends Listener<Object, TaskPayload> {

  /** The event Task broadcasts on a task's update. */
  static final String                  TASK_UPDATED = "exo.task.taskUpdate";

  private static final Log             LOG          = ExoLogger.getLogger(ProcessesRequestReassignListener.class);

  @Autowired
  private ListenerService              listenerService;

  @Autowired
  private ProcessesRequestAlertService alertService;

  /**
   * Listens to the task updates.
   */
  @PostConstruct
  public void init() {
    listenerService.addListener(TASK_UPDATED, this);
  }

  /**
   * @param event Task's update, its data the task before and after
   */
  @Override
  public void onEvent(Event<Object, TaskPayload> event) {
    TaskPayload payload = event.getData();
    if (payload == null) {
      return;
    }
    try {
      alertService.retireFormerDeciders(payload.before(), payload.after());
    } catch (RuntimeException e) {
      LOG.warn("The alerts of a reassigned request couldn't be retired", e);
    }
    try {
      alertService.resolveClosed(payload.before(), payload.after());
    } catch (RuntimeException e) {
      LOG.warn("The alerts of a closed request couldn't be resolved", e);
    }
  }

}
