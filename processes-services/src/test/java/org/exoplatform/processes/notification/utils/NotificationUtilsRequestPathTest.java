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
package org.exoplatform.processes.notification.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.social.core.service.LinkProvider;

/**
 * The path of a request's task an alert links to (EXO-97365).
 */
class NotificationUtilsRequestPathTest {

  /**
   * The path names the portal, the site and the task, and no domain, so that
   * it opens on the host the user is on. Mutant: the domain prepended.
   */
  @Test
  void aRequestPathCarriesNoDomain() {
    try (MockedStatic<CommonsUtils> commonsUtils = mockStatic(CommonsUtils.class);
        MockedStatic<LinkProvider> linkProvider = mockStatic(LinkProvider.class)) {
      commonsUtils.when(CommonsUtils::getCurrentPortalOwner).thenReturn("dw");
      commonsUtils.when(CommonsUtils::getCurrentDomain).thenReturn("http://localhost:8080");
      linkProvider.when(() -> LinkProvider.getPortalName(null)).thenReturn("portal");

      assertEquals("/portal/dw/tasks/taskDetail/7", NotificationUtils.getRequestPath(7L));
    }
  }

}
