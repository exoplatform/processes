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
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

import io.meeds.common.ContainerTransactional;

/**
 * Every hour, hands EVA's alerts (EXO-97365) the process requests that wait
 * too long. On each node: EVA's alerts keep one row per user and request,
 * so a candidate handed over twice is kept once.
 */
@Component
public class ProcessesRequestAlertJob {

  private static final Log            LOG = ExoLogger.getLogger(ProcessesRequestAlertJob.class);

  @Autowired
  private ProcessesRequestAlertService alertService;

  /**
   * Runs the sweep; a failure waits for the next run.
   */
  @Scheduled(cron = "${meeds.processes.alerts.cron:0 7 * * * *}")
  @ContainerTransactional
  public void sweep() {
    try {
      int candidates = alertService.sweep();
      LOG.debug("{} waiting requests handed to EVA's alerts", candidates);
    } catch (RuntimeException | LinkageError e) {
      LOG.warn("The process requests waiting too long couldn't be handed to EVA's alerts", e);
    }
  }

}
