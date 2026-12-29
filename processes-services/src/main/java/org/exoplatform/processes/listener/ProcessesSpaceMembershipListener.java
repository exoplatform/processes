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

import org.exoplatform.processes.constant.ProjectSyncKind;
import org.exoplatform.processes.service.RequestFolderService;
import org.exoplatform.social.core.space.SpaceListenerPlugin;
import org.exoplatform.social.core.space.spi.SpaceLifeCycleEvent;

/**
 * Makes the access to the files of the requests follow who joins, leaves or
 * writes in the space of their project.
 */
public class ProcessesSpaceMembershipListener extends SpaceListenerPlugin {

  private final RequestFolderService requestFolderService;

  public ProcessesSpaceMembershipListener(RequestFolderService requestFolderService) {
    this.requestFolderService = requestFolderService;
  }

  @Override
  public void joined(SpaceLifeCycleEvent event) {
    record(ProjectSyncKind.JOIN, event, event.getTarget());
  }

  @Override
  public void left(SpaceLifeCycleEvent event) {
    record(ProjectSyncKind.LEAVE, event, event.getTarget());
  }

  @Override
  public void addRedactorUser(SpaceLifeCycleEvent event) {
    record(ProjectSyncKind.REDACTOR, event, null);
  }

  @Override
  public void removeRedactorUser(SpaceLifeCycleEvent event) {
    record(ProjectSyncKind.REDACTOR, event, null);
  }

  @Override
  public void spaceRemoved(SpaceLifeCycleEvent event) {
    record(ProjectSyncKind.SPACE_REMOVED, event, null);
  }

  private void record(ProjectSyncKind change, SpaceLifeCycleEvent event, String userId) {
    requestFolderService.spaceChanged(change, event.getSpace().getGroupId(), userId);
  }

}
