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
}
