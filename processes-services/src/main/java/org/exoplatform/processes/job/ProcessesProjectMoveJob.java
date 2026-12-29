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

import java.util.concurrent.TimeUnit;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import io.meeds.common.ContainerTransactional;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.monitor.jvm.ServerStartupWaiter;
import org.exoplatform.processes.service.ProcessesProjectMoveService;
import org.exoplatform.processes.service.RequestFolderService;

/**
 * Runs the moves of requests between task projects that are due. Every node
 * runs it, on Spring's node-local scheduler: the service claims each move in
 * the database, so one node runs it. It holds no logic of its own.
 */
@Configuration
@EnableScheduling
public class ProcessesProjectMoveJob {

  private static final String               SUBJECT = "Processes requests move";

  private final ProcessesProjectMoveService projectMoveService;

  private final RequestFolderService        requestFolderService;

  /**
   * Builds the job.
   *
   * @param projectMoveService runs the moves
   * @param requestFolderService runs the works on the request folders
   */
  public ProcessesProjectMoveJob(ProcessesProjectMoveService projectMoveService, RequestFolderService requestFolderService) {
    this.projectMoveService = projectMoveService;
    this.requestFolderService = requestFolderService;
  }

  /**
   * Runs the moves that are due, once the server is started; a run before that
   * does nothing and leaves them to the next one. The annotation binds the
   * portal container to the scheduler's thread, which has none.
   */
  @Scheduled(fixedDelayString = "#{@processesMoveSettings.sweepPeriodSeconds}", timeUnit = TimeUnit.SECONDS)
  @ContainerTransactional
  public void moveRequests() {
    if (isServerStarted()) {
      projectMoveService.sweep();
      requestFolderService.sweep();
    }
  }

  /**
   * @return true once the portal container is started and no HTTP connector is
   *         still starting
   */
  protected boolean isServerStarted() {
    ExoContainer container = PortalContainer.getInstance();
    return container != null && container.isStarted() && !ServerStartupWaiter.isHttpConnectorPending(container, SUBJECT);
  }
}
