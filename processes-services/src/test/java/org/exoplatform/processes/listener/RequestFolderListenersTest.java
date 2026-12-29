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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import org.junit.jupiter.api.Test;

import org.exoplatform.processes.constant.ProjectSyncKind;
import org.exoplatform.processes.service.RequestFolderService;
import org.exoplatform.services.listener.Event;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceLifeCycleEvent;
import org.exoplatform.social.core.space.spi.SpaceLifeCycleEvent.Type;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.service.ProjectPayload;
import org.exoplatform.task.service.TaskProjectPayload;

class RequestFolderListenersTest {

  private final RequestFolderService requestFolderService = mock(RequestFolderService.class);

  /**
   * Each change of a space records its own kind of work, and names a user for a
   * join or a leave only. Mutation: swap two kinds, or drop an event, and this
   * test fails.
   */
  @Test
  void aSpacesChangesAreRecorded() {
    ProcessesSpaceMembershipListener listener = new ProcessesSpaceMembershipListener(requestFolderService);

    listener.joined(spaceEvent(Type.JOINED));
    verify(requestFolderService).spaceChanged(ProjectSyncKind.JOIN, "/spaces/hr", "john");
    listener.left(spaceEvent(Type.LEFT));
    verify(requestFolderService).spaceChanged(ProjectSyncKind.LEAVE, "/spaces/hr", "john");
    listener.addRedactorUser(spaceEvent(Type.ADD_REDACTOR_USER));
    listener.removeRedactorUser(spaceEvent(Type.REMOVE_REDACTOR_USER));
    listener.spaceRemoved(spaceEvent(Type.SPACE_REMOVED));
    verify(requestFolderService).spaceChanged(ProjectSyncKind.SPACE_REMOVED, "/spaces/hr", null);
    verify(requestFolderService, times(2)).spaceChanged(ProjectSyncKind.REDACTOR, "/spaces/hr", null);
    verifyNoMoreInteractions(requestFolderService);
  }

  /**
   * Task's changes are recorded in its transaction: a failure reaches it.
   * Mutation: catch the failure, or name the project the task goes to, and this
   * test fails.
   */
  @Test
  void aTasksAndAProjectsChangesAreRecordedOrRefused() {
    RequestTaskProjectListener taskListener = new RequestTaskProjectListener(requestFolderService);
    ProjectMembersListener membersListener = new ProjectMembersListener(requestFolderService);
    ProjectDto project = new ProjectDto();
    project.setId(8);
    Event<Object, TaskProjectPayload> moved = new Event<>("exo.task.projectChanged", null, new TaskProjectPayload(5, 7, 8));
    Event<Object, ProjectPayload> members = new Event<>("exo.project.membersUpdated", null, new ProjectPayload(project, project));

    taskListener.onEvent(moved);
    membersListener.onEvent(members);
    verify(requestFolderService).taskMoved(5, 7);
    verify(requestFolderService).projectMembersChanged(8);

    doThrow(new IllegalStateException("down")).when(requestFolderService).taskMoved(5, 7);
    doThrow(new IllegalStateException("down")).when(requestFolderService).projectMembersChanged(8);
    assertThrows(IllegalStateException.class, () -> taskListener.onEvent(moved));
    assertThrows(IllegalStateException.class, () -> membersListener.onEvent(members));
  }

  @Test
  void aRestoredNodeIsNamedByItsId() {
    new RestoredFolderListener(requestFolderService).onEvent(new Event<>("documents.recycleBin.restored",
                                                                         "collaboration",
                                                                         "node"));

    verify(requestFolderService).nodeRestored("node");
  }

  private static SpaceLifeCycleEvent spaceEvent(Type type) {
    Space space = new Space();
    space.setGroupId("/spaces/hr");
    return new SpaceLifeCycleEvent(space, "john", type);
  }

}
