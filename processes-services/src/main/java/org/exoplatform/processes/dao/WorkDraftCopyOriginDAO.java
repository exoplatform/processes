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
package org.exoplatform.processes.dao;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

import jakarta.persistence.TypedQuery;

import org.exoplatform.commons.persistence.impl.GenericDAOJPAImpl;
import org.exoplatform.processes.entity.WorkDraftCopyOriginEntity;

public class WorkDraftCopyOriginDAO extends GenericDAOJPAImpl<WorkDraftCopyOriginEntity, Long> {

  /**
   * @param draftIds ids of request drafts
   * @return the recorded origins of those drafts' copies
   */
  public List<WorkDraftCopyOriginEntity> findByDraftIds(Collection<Long> draftIds) {
    if (draftIds == null || draftIds.isEmpty()) {
      return Collections.emptyList();
    }
    TypedQuery<WorkDraftCopyOriginEntity> query = getEntityManager().createNamedQuery("ProcessesDraftCopyOrigin.findByDraftIds",
                                                                                      WorkDraftCopyOriginEntity.class);
    query.setParameter("draftIds", draftIds);
    List<WorkDraftCopyOriginEntity> resultList = query.getResultList();
    return resultList == null ? Collections.emptyList() : resultList;
  }

  /**
   * Records the space of a copy's source, in place of the one recorded before,
   * committed apart from the caller's transaction.
   *
   * @param draftId the id of the draft, whose row is committed
   * @param attachmentId the copy's identifier
   * @param spaceId the space's id, 0 for none
   */
  public void record(long draftId, String attachmentId, long spaceId) {
    OwnTransaction.run(getEntityManager().getEntityManagerFactory(), entityManager -> {
      int updated = entityManager.createNamedQuery("ProcessesDraftCopyOrigin.updateSpace")
                                 .setParameter("spaceId", spaceId)
                                 .setParameter("draftId", draftId)
                                 .setParameter("attachmentId", attachmentId)
                                 .executeUpdate();
      if (updated == 0) {
        entityManager.persist(new WorkDraftCopyOriginEntity(null, draftId, attachmentId, spaceId));
      }
      return updated;
    });
  }

  /**
   * Removes the record of a copy, committed apart from the caller's transaction.
   *
   * @param draftId the draft's id
   * @param attachmentId the copy's identifier
   */
  public void remove(long draftId, String attachmentId) {
    OwnTransaction.run(getEntityManager().getEntityManagerFactory(),
                       entityManager -> entityManager.createNamedQuery("ProcessesDraftCopyOrigin.delete")
                                                     .setParameter("draftId", draftId)
                                                     .setParameter("attachmentId", attachmentId)
                                                     .executeUpdate());
  }

}
