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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.task.service.TaskService;

import jakarta.annotation.PostConstruct;

/**
 * Pins that a requester keeps the task of their request, and the creator of
 * any other task does not (EXO-97360).
 */
@RunWith(MockitoJUnitRunner.class)
public class RequestCreatorAccessPluginTest {

  @Mock
  private ProcessesService           processesService;

  @Mock
  private TaskService                taskService;

  private RequestCreatorAccessPlugin plugin;

  /**
   * Builds the plug-in as the framework does, by its constructor.
   */
  @Before
  public void setUp() {
    plugin = new RequestCreatorAccessPlugin(processesService, taskService);
  }

  /**
   * The plug-in registers itself once built, the framework calling its
   * {@code init}. Mutations: drop the registration, or the
   * {@code @PostConstruct} annotation.
   *
   * @throws Exception never
   */
  @Test
  public void itRegistersWithTasksOnceBuilt() throws Exception {
    assertTrue(RequestCreatorAccessPlugin.class.getMethod("init").isAnnotationPresent(PostConstruct.class));

    plugin.init();

    verify(taskService).addCreatorAccessPlugin(plugin);
  }

  /**
   * Among the tasks asked about, the ones that are requests are kept, and no
   * other. Mutations: keep every task, or none.
   */
  @Test
  public void itKeepsTheRequestsOnly() {
    when(processesService.getRequestWorkFlowIds(List.of(1L, 2L, 3L))).thenReturn(Map.of(1L, 10L, 3L, 11L));
    when(processesService.getRequestWorkFlowIds(List.of(2L))).thenReturn(Map.of());

    assertEquals(Set.of(1L, 3L), plugin.getKeptTaskIds(List.of(1L, 2L, 3L)));
    assertEquals(Set.of(), plugin.getKeptTaskIds(List.of(2L)));
  }
}
