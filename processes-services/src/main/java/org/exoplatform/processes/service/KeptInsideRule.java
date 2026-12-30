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

import java.util.List;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.processes.constant.KeptInsideDecision;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.social.space.security.SpaceSecurityAudit;
import io.meeds.social.space.security.service.SpaceSecurityService;

/**
 * Decides whether a request may take a document whose space has "Keep documents
 * inside the space" on (eXIP 7.3.0.51).
 */
public class KeptInsideRule {

  /** The code of the refusal, which the client shows with its label */
  public static final String  REFUSAL_CODE   = "documents.space.keptInside.copyMoveShortcut";

  private static final Log    LOG            = ExoLogger.getLogger(KeptInsideRule.class);

  private static final String REFUSED_ACTION = "attachToProcess";

  /** A request takes its files from a draft, which only the REST service sends */
  private static final String CHANNEL        = "REST";

  /**
   * Decides on the stored settings and members, never on cached ones. A space
   * whose settings can't be read is taken to keep its documents inside.
   *
   * @param documentSpace the space whose drive holds the document, a shortcut's
   *          target, or null when none does
   * @param requestSpace the space whose drive takes the request's files, or null
   * @param requester the name of the user who sends the request
   * @return the decision, the same for all the documents of the space
   */
  public KeptInsideDecision decide(Space documentSpace, Space requestSpace, String requester) {
    if (documentSpace == null || !isKeptInside(documentSpace)) {
      return KeptInsideDecision.TAKEN;
    }
    if (!isSame(documentSpace, requestSpace)) {
      return KeptInsideDecision.REFUSED;
    }
    return getSpaceSecurityService().getCommittedMembers(documentSpace.getSpaceId(), List.of(requester)).isEmpty() ? KeptInsideDecision.LEFT_OUT
                                                                                                                   : KeptInsideDecision.TAKEN;
  }

  /**
   * @param documentSpace a document's space
   * @param requestSpace the space whose drive takes the request's files, or null
   * @return whether the document stays in its space with the request
   */
  public static boolean isSame(Space documentSpace, Space requestSpace) {
    return requestSpace != null && documentSpace.getSpaceId() == requestSpace.getSpaceId();
  }

  /**
   * @param space a space
   * @return whether it keeps its documents inside; true when its settings can't
   *         be read
   */
  public boolean isKeptInside(Space space) {
    try {
      SpaceSecurityService spaceSecurityService = getSpaceSecurityService();
      return spaceSecurityService.isDocumentsKeptInside(spaceSecurityService.getSettings(space.getSpaceId()));
    } catch (ObjectNotFoundException | RuntimeException e) {
      LOG.warn("The settings of the space {} can't be read: its documents are kept inside", space.getSpaceId(), e);
      return true;
    }
  }

  /**
   * Logs, with the other refusals of the space's settings, a document that a
   * request didn't take.
   *
   * @param documentSpace the document's space
   * @param documentId the document's identifier
   * @param requester the name of the user who sends the request
   */
  public void report(Space documentSpace, String documentId, String requester) {
    SpaceSecurityAudit.actionRefused(documentSpace.getSpaceId(), documentId, REFUSED_ACTION, requester, CHANNEL);
  }

  protected SpaceSecurityService getSpaceSecurityService() {
    return CommonsUtils.getService(SpaceSecurityService.class);
  }

}
