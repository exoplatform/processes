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

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

/**
 * Gives the period of the job that moves requests between task projects. It
 * never throws: an invalid value falls back to the default, with a WARN, where
 * a placeholder in the job's annotation would stop the add-on's Spring context.
 */
@Component("processesMoveSettings")
public class ProcessesMoveSettings {

  static final String      SWEEP_PERIOD         = "exo.processes.move.sweep.periodSeconds";

  static final long        DEFAULT_SWEEP_PERIOD = 300;

  private static final Log LOG                  = ExoLogger.getLogger(ProcessesMoveSettings.class);

  private final long       sweepPeriodSeconds;

  /**
   * Reads the settings.
   *
   * @param environment gives the platform's properties
   */
  public ProcessesMoveSettings(Environment environment) {
    this.sweepPeriodSeconds = ProcessesUtils.readSetting(SWEEP_PERIOD, readProperty(environment), DEFAULT_SWEEP_PERIOD, 60, 86400);
  }

  /**
   * @return the delay between two runs of the job on a node, in seconds
   */
  public long getSweepPeriodSeconds() {
    return sweepPeriodSeconds;
  }

  private static String readProperty(Environment environment) {
    try {
      return environment.getProperty(SWEEP_PERIOD);
    } catch (RuntimeException e) {
      LOG.warn("The property {} could not be read, its default {} is used", SWEEP_PERIOD, DEFAULT_SWEEP_PERIOD, e);
      return null;
    }
  }
}
