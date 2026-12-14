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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import org.exoplatform.processes.model.CreatorIdentityEntity;
import org.exoplatform.processes.model.IdentityEntity;
import org.exoplatform.processes.model.ProfileEntity;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;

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

  private CreatorIdentityEntity requester(String remoteId, String providerId) {
    return new CreatorIdentityEntity(new IdentityEntity("", remoteId, providerId, new ProfileEntity(null, remoteId)));
  }
}
