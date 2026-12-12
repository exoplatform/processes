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

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.exoplatform.services.listener.Event;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.service.TaskPayload;

import jakarta.annotation.PostConstruct;

/**
 * The glue that hands Task's updates to the request alerts (EXO-97365).
 */
@ExtendWith(MockitoExtension.class)
class ProcessesRequestReassignListenerTest {

  @Mock
  private ListenerService                  listenerService;

  @Mock
  private ProcessesRequestAlertService     alertService;

  @InjectMocks
  private ProcessesRequestReassignListener listener;

  /**
   * An update reaches both rules: a former decider's retirement and a closed
   * request's resolution. Mutant: the resolution not called.
   */
  @Test
  void anUpdateReachesBothRules() {
    TaskDto before = new TaskDto();
    TaskDto after = new TaskDto();

    listener.onEvent(new Event<>("exo.task.taskUpdate", null, new TaskPayload(before, after)));

    verify(alertService).retireFormerDeciders(before, after);
    verify(alertService).resolveClosed(before, after);
  }

  /**
   * It listens to Task's updates once its bean is built. Mutant: the
   * registration not run at start-up.
   *
   * @throws Exception never: the method exists
   */
  @Test
  void itListensToTaskUpdatesAtStartUp() throws Exception {
    assertTrue(ProcessesRequestReassignListener.class.getMethod("init").isAnnotationPresent(PostConstruct.class));
    listener.init();
    verify(listenerService).addListener("exo.task.taskUpdate", listener);
  }

  /**
   * An update reaches the service with the task before and after, and a
   * failure of one rule neither reaches Task's writer nor stops the other.
   * Mutants: the failure thrown; the second rule skipped.
   */
  @Test
  void anUpdateReachesTheServiceAndItsFailureStaysHere() {
    TaskDto before = new TaskDto();
    TaskDto after = new TaskDto();
    doThrow(new IllegalStateException("down")).when(alertService).retireFormerDeciders(any(), any());

    listener.onEvent(new Event<>("exo.task.taskUpdate", null, new TaskPayload(before, after)));

    verify(alertService).retireFormerDeciders(before, after);
    verify(alertService).resolveClosed(before, after);
  }

}
