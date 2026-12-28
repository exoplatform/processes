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
package org.exoplatform.processes.Utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import org.exoplatform.processes.model.CreatorIdentityEntity;
import org.exoplatform.processes.model.IdentityEntity;
import org.exoplatform.processes.model.ProfileEntity;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.service.ProjectService;

class ProcessesUtilsTest {

  /**
   * The requester list is stored as the entries that grant the right to
   * submit a request: a space as its group, a group or a user as its remote
   * id, and a space that no longer exists is left out. The same conversion
   * serves the save and the check of the documents a process may hold, so
   * the check reads what the save stores. Mutation: store a space by its
   * pretty name, or keep a space that no longer exists, and this test fails.
   */
  @Test
  void getRequesterEntriesStoresASpaceAsItsGroupAndAnyOtherIdentityAsItsRemoteId() {
    SpaceService spaceService = mock(SpaceService.class);
    Space space = mock(Space.class);
    when(space.getGroupId()).thenReturn("/spaces/hr");
    when(spaceService.getSpaceByPrettyName("hr")).thenReturn(space);

    Set<String> entries = ProcessesUtils.getRequesterEntries(spaceService,
                                                             List.of(requester("hr", "space"),
                                                                     requester("gone", "space"),
                                                                     requester("/platform/users", "group"),
                                                                     requester("john", "organization")));

    assertEquals(Set.of("/spaces/hr", "/platform/users", "john"), entries);
  }

  /**
   * A process saved without a requester list stores no entry, as one saved
   * with an empty list, and its documents are checked against no entry.
   * Mutation: drop the null guard and this test fails.
   */
  @Test
  void getRequesterEntriesOfNoListIsEmpty() {
    assertTrue(ProcessesUtils.getRequesterEntries(mock(SpaceService.class), List.of()).isEmpty());
    assertTrue(ProcessesUtils.getRequesterEntries(mock(SpaceService.class), null).isEmpty());
  }

  /**
   * A project belongs to a space when its managers name one; a participant or
   * a manager named by id, whatever its place among them, names no space. Of
   * several spaces, the one both name is taken, whatever its place, else the
   * first by group id, one that no longer exists being passed over.
   * Mutation: read the first participant only, take a user name for a group,
   * drop the managers' space, take the first space whoever names it, the first
   * or the last in the order given, or stop at a space that is gone, and this
   * test fails.
   */
  @Test
  void getProjectParentSpaceSkipsTheUsersNamedById() throws Exception {
    ProjectService projectService = mock(ProjectService.class);
    SpaceService spaceService = mock(SpaceService.class);
    Space hr = new Space();
    Space sales = new Space();
    when(spaceService.getSpaceByGroupId("/spaces/hr")).thenReturn(hr);
    when(spaceService.getSpaceByGroupId("/spaces/sales")).thenReturn(sales);
    when(spaceService.getSpaceByGroupId("/spaces/alpha")).thenReturn(new Space());
    when(spaceService.getSpaceByGroupId("/spaces/zeta")).thenReturn(new Space());
    ProjectDto project = new ProjectDto();
    when(projectService.getProject(1L)).thenReturn(project);

    project.setManager(inOrder("john", "manager:/spaces/hr"));
    project.setParticipator(inOrder("john", "*:/platform/users", "member:/spaces/hr"));
    assertSame(hr, ProcessesUtils.getProjectParentSpace(projectService, spaceService, 1L));

    project.setParticipator(inOrder("john", "member:/spaces/sales"));
    assertSame(sales, ProcessesUtils.getProjectParentSpace(projectService, spaceService, 1L));

    project.setParticipator(inOrder("member:/spaces/sales", "member:/spaces/hr", "member:/spaces/alpha"));
    assertSame(hr, ProcessesUtils.getProjectParentSpace(projectService, spaceService, 1L));

    project.setParticipator(inOrder("member:/spaces/zeta", "member:/spaces/sales", "member:/spaces/team"));
    assertSame(sales, ProcessesUtils.getProjectParentSpace(projectService, spaceService, 1L));

    project.setParticipator(inOrder("member:/spaces/gone", "member:/spaces/sales"));
    assertSame(sales, ProcessesUtils.getProjectParentSpace(projectService, spaceService, 1L));

    project.setParticipator(inOrder("member:/spaces/gone"));
    assertSame(hr, ProcessesUtils.getProjectParentSpace(projectService, spaceService, 1L));

    project.setParticipator(inOrder("john"));
    assertSame(hr, ProcessesUtils.getProjectParentSpace(projectService, spaceService, 1L));

    project.setManager(inOrder("manager:/spaces/zeta", "manager:/spaces/hr", "manager:/spaces/sales"));
    assertSame(hr, ProcessesUtils.getProjectParentSpace(projectService, spaceService, 1L));

    project.setManager(inOrder("john"));
    project.setParticipator(inOrder("member:/spaces/hr"));
    assertNull(ProcessesUtils.getProjectParentSpace(projectService, spaceService, 1L));
  }

  private Set<String> inOrder(String... permissions) {
    return new LinkedHashSet<>(List.of(permissions));
  }

  private CreatorIdentityEntity requester(String remoteId, String providerId) {
    return new CreatorIdentityEntity(new IdentityEntity("", remoteId, providerId, new ProfileEntity(null, remoteId)));
  }
}
