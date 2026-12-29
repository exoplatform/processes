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
package org.exoplatform.processes.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.FixedDelayTask;

import io.meeds.common.ContainerTransactional;

import org.exoplatform.processes.service.ProcessesProjectMoveService;
import org.exoplatform.processes.service.RequestFolderService;

/**
 * The job that runs the moves of requests: glue only, silent until the server
 * is started, its period read from the settings.
 */
class ProcessesProjectMoveJobTest {

  private final RequestFolderService requestFolderService = mock(RequestFolderService.class);

  /**
   * The job runs the service's sweep once the server is started, never before.
   * Mutation: drop the condition and the first run sweeps.
   */
  @Test
  void theJobSweepsOnceTheServerIsStarted() {
    ProcessesProjectMoveService moveService = mock(ProcessesProjectMoveService.class);
    job(moveService, false).moveRequests();
    verify(moveService, never()).sweep();
    verify(requestFolderService, never()).sweep();
    job(moveService, true).moveRequests();
    verify(moveService).sweep();
    verify(requestFolderService).sweep();
  }

  /**
   * The annotations the platform reads: the schedule, its unit, and the
   * container bound to the scheduler's thread, with no transaction held for the
   * whole sweep. Mutation: remove any of them.
   *
   * @throws Exception when the method is renamed
   */
  @Test
  void theJobIsScheduledWithTheContainerBound() throws Exception {
    assertNotNull(ProcessesProjectMoveJob.class.getAnnotation(Configuration.class));
    assertNotNull(ProcessesProjectMoveJob.class.getAnnotation(EnableScheduling.class));
    Method run = ProcessesProjectMoveJob.class.getMethod("moveRequests");
    Scheduled scheduled = run.getAnnotation(Scheduled.class);
    assertEquals("#{@processesMoveSettings.sweepPeriodSeconds}", scheduled.fixedDelayString());
    assertEquals(TimeUnit.SECONDS, scheduled.timeUnit());
    ContainerTransactional transactional = run.getAnnotation(ContainerTransactional.class);
    assertNotNull(transactional);
    assertFalse(transactional.atomic());
  }

  /**
   * Spring schedules the job with the period of the settings, an invalid one
   * replaced by the default rather than stopping the context. Mutation: rename
   * the settings bean, or read the property in the annotation.
   *
   * @param value the property's value
   * @param seconds the period expected
   */
  @ParameterizedTest
  @CsvSource({ "120, 120", "0, 300", "never, 300" })
  void springSchedulesTheJobWithThePeriodOfTheSettings(String value, long seconds) {
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.getEnvironment()
             .getPropertySources()
             .addFirst(new MapPropertySource("test", java.util.Map.of(ProcessesMoveSettings.SWEEP_PERIOD, value)));
      context.registerBean(ProcessesProjectMoveService.class, () -> mock(ProcessesProjectMoveService.class));
      context.registerBean(RequestFolderService.class, () -> requestFolderService);
      context.register(ProcessesMoveSettings.class, ProcessesProjectMoveJob.class);
      context.refresh();
      FixedDelayTask task = (FixedDelayTask) context.getBean(ScheduledAnnotationBeanPostProcessor.class)
                                                    .getScheduledTasks()
                                                    .iterator()
                                                    .next()
                                                    .getTask();
      assertEquals(seconds, task.getIntervalDuration().toSeconds());
    }
  }

  /**
   * The period falls back to its default when it is missing, out of its range,
   * not a number, or can't be read. Mutation: widen a bound, or let the read's
   * failure escape.
   */
  @Test
  void thePeriodFallsBackToItsDefault() {
    assertEquals(300, period(null));
    assertEquals(300, period("59"));
    assertEquals(60, period("60"));
    assertEquals(86400, period("86400"));
    assertEquals(300, period("86401"));
    Environment failing = mock(Environment.class);
    when(failing.getProperty(ProcessesMoveSettings.SWEEP_PERIOD)).thenThrow(new IllegalArgumentException("placeholder"));
    assertEquals(300, new ProcessesMoveSettings(failing).getSweepPeriodSeconds());
  }

  private static long period(String value) {
    Environment environment = mock(Environment.class);
    when(environment.getProperty(ProcessesMoveSettings.SWEEP_PERIOD)).thenReturn(value);
    return new ProcessesMoveSettings(environment).getSweepPeriodSeconds();
  }

  private ProcessesProjectMoveJob job(ProcessesProjectMoveService moveService, boolean started) {
    return new ProcessesProjectMoveJob(moveService, requestFolderService) {
      @Override
      protected boolean isServerStarted() {
        return started;
      }
    };
  }
}
