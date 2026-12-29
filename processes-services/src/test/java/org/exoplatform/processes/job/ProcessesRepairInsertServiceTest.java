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
package org.exoplatform.processes.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import org.exoplatform.processes.service.RequestFolderService;

/**
 * The attempts to record a request's work, their delays counted in
 * milliseconds.
 */
class ProcessesRepairInsertServiceTest {

  private final RequestFolderService         requestFolderService = mock(RequestFolderService.class);

  private final ProcessesRepairInsertService service              = new ProcessesRepairInsertService(requestFolderService,
                                                                                                     Runnable::run,
                                                                                                     TimeUnit.MILLISECONDS);

  @BeforeEach
  void start() {
    service.start();
    verify(requestFolderService).setRecorder(any());
  }

  @AfterEach
  void stop() {
    service.stop();
  }

  /**
   * A work is tried again until it is recorded, then no more. Mutation: drop
   * the retry, or go on after a success, and this test fails.
   */
  @Test
  void aWorkIsTriedAgainUntilRecorded() {
    doThrow(new IllegalStateException("down")).doThrow(new IllegalStateException("down"))
                                              .doNothing()
                                              .when(requestFolderService)
                                              .recordWork(1, 2, 3);
    service.record(1, 2, 3);
    verify(requestFolderService, after(500).times(3)).recordWork(1, 2, 3);
  }

  /**
   * The context starts the executors and gives them to the service, each for
   * its own work. Mutation: name the wrong executor, or give none, and this
   * test fails.
   */
  @Test
  void springStartsTheExecutors() {
    RequestFolderService folders = mock(RequestFolderService.class);
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.registerBean(RequestFolderService.class, () -> folders);
      context.register(RequestFolderExecutorConfiguration.class, ProcessesRepairInsertService.class);
      context.refresh();
      verify(folders).setExecutor(context.getBean("processesRequestFolderExecutor", ThreadPoolTaskExecutor.class));
      ThreadPoolTaskExecutor inserts = context.getBean("processesRepairInsertExecutor", ThreadPoolTaskExecutor.class);
      assertEquals(1, inserts.getMaxPoolSize());
      verify(folders).setInsertExecutor(inserts);
      context.getBean(ProcessesRepairInsertService.class).record(1, 2, 3);
      verify(folders, timeout(2000)).recordWork(1, 2, 3);
      assertEquals(1, inserts.getThreadPoolExecutor().getTaskCount());
    }
    verify(folders).setRecorder(null);
  }

  /**
   * Five attempts, no more. Mutation: change the bound and this test fails.
   */
  @Test
  void aWorkIsTriedFiveTimes() {
    doThrow(new IllegalStateException("down")).when(requestFolderService).recordWork(anyLong(), anyLong(), anyLong());
    service.record(1, 2, 3);
    verify(requestFolderService, after(800).times(5)).recordWork(1, 2, 3);
  }

}
