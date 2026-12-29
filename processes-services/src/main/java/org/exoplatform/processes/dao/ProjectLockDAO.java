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
package org.exoplatform.processes.dao;

import org.exoplatform.commons.persistence.impl.GenericDAOJPAImpl;
import org.exoplatform.processes.entity.ProjectLockEntity;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;

/**
 * Stores the row each task project that has held a request is locked by.
 */
public class ProjectLockDAO extends GenericDAOJPAImpl<ProjectLockEntity, Long> {

  /**
   * Adds the row of a project when it is missing, committed apart from the
   * caller's transaction, which a duplicate key would otherwise end.
   *
   * @param projectId the project id
   */
  public void createIfMissing(long projectId) {
    EntityManagerFactory factory = getEntityManager().getEntityManagerFactory();
    if (exists(factory, projectId)) {
      return;
    }
    try {
      OwnTransaction.run(factory, entityManager -> {
        entityManager.persist(new ProjectLockEntity(projectId));
        return null;
      });
    } catch (PersistenceException e) {
      if (!exists(factory, projectId)) {
        throw e;
      }
    }
  }

  private boolean exists(EntityManagerFactory factory, long projectId) {
    return OwnTransaction.run(factory, entityManager -> entityManager.find(ProjectLockEntity.class, projectId) != null);
  }

  /**
   * Locks a project until the end of the caller's transaction, waiting for
   * another writer's lock as long as a request's does.
   *
   * @param projectId the project id
   * @return true when the project is locked, false when it has no row
   */
  public boolean lock(long projectId) {
    return !getEntityManager().createNamedQuery("ProcessesProject.findById", ProjectLockEntity.class)
                              .setParameter("projectId", projectId)
                              .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                              .setHint("jakarta.persistence.lock.timeout", RequestDAO.LOCK_TIMEOUT_MS)
                              .getResultList()
                              .isEmpty();
  }

}
