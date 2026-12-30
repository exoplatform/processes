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
package org.exoplatform.processes.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import org.junit.Test;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.processes.constant.KeptInsideDecision;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.social.space.security.model.SpaceSecuritySettings;
import io.meeds.social.space.security.service.SpaceSecurityService;

public class KeptInsideRuleTest {

  private static final Space         HR                   = space("3");

  private static final Space         SALES                = space("4");

  private final SpaceSecurityService spaceSecurityService = mock(SpaceSecurityService.class);

  private final KeptInsideRule       rule                 = rule(spaceSecurityService);

  /**
   * A document in no space, or in one that doesn't keep its documents inside, is
   * taken by any request. Mutation: drop either test and this test fails.
   */
  @Test
  public void aDocumentThatNoSpaceKeepsIsTaken() throws Exception {
    assertEquals(KeptInsideDecision.TAKEN, rule.decide(null, HR, "requester"));
    verifyNoInteractions(spaceSecurityService);
    keepInside(false);

    assertEquals(KeptInsideDecision.TAKEN, rule.decide(SALES, HR, "requester"));
    assertEquals(KeptInsideDecision.TAKEN, rule.decide(SALES, null, "requester"));
  }

  /**
   * A document its space keeps inside refuses a request whose files go to
   * another space, or to none, even for a member of the document's space.
   * Mutation: compare no space, or let a member take it, and this test fails.
   */
  @Test
  public void aKeptDocumentRefusesARequestOfAnotherSpace() throws Exception {
    keepInside(true);
    members(SALES, "requester");

    assertEquals(KeptInsideDecision.REFUSED, rule.decide(SALES, HR, "requester"));
    assertEquals(KeptInsideDecision.REFUSED, rule.decide(SALES, null, "requester"));
  }

  /**
   * In a request of its own space, it is taken for a member and left out for
   * anyone else. Mutation: swap the two, or refuse, and this test fails.
   */
  @Test
  public void aKeptDocumentIsLeftOutForWhoIsNoMember() throws Exception {
    keepInside(true);
    members(HR, "requester");

    assertEquals(KeptInsideDecision.TAKEN, rule.decide(space("3"), HR, "requester"));
    assertEquals(KeptInsideDecision.LEFT_OUT, rule.decide(HR, HR, "john"));
  }

  /**
   * A space whose settings can't be read keeps its documents inside. Mutation:
   * take the document when either read fails and this test fails.
   */
  @Test
  public void unreadableSettingsKeepTheDocumentInside() throws Exception {
    when(spaceSecurityService.getSettings(anyLong())).thenThrow(new ObjectNotFoundException("gone"))
                                                     .thenThrow(new IllegalStateException("down"));

    assertEquals(KeptInsideDecision.REFUSED, rule.decide(SALES, HR, "requester"));
    assertEquals(KeptInsideDecision.LEFT_OUT, rule.decide(HR, HR, "requester"));
  }

  static KeptInsideRule rule(SpaceSecurityService service) {
    return new KeptInsideRule() {
      @Override
      protected SpaceSecurityService getSpaceSecurityService() {
        return service;
      }
    };
  }

  private void keepInside(boolean kept) throws Exception {
    SpaceSecuritySettings settings = mock(SpaceSecuritySettings.class);
    when(spaceSecurityService.getSettings(anyLong())).thenReturn(settings);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(kept);
    when(spaceSecurityService.getCommittedMembers(anyLong(), any())).thenReturn(Set.of());
  }

  private void members(Space space, String username) {
    when(spaceSecurityService.getCommittedMembers(space.getSpaceId(), List.of(username))).thenReturn(Set.of(username));
  }

  private static Space space(String id) {
    Space space = new Space();
    space.setId(id);
    return space;
  }

}
