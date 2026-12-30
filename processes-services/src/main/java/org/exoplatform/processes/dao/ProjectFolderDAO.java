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

import java.util.Collection;
import java.util.List;

import org.exoplatform.commons.persistence.impl.GenericDAOJPAImpl;
import org.exoplatform.processes.entity.ProjectFolderEntity;
import org.exoplatform.processes.entity.ProjectFolderId;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceException;

/**
 * Stores the folder of each task project in each drive that holds its requests.
 */
public class ProjectFolderDAO extends GenericDAOJPAImpl<ProjectFolderEntity, ProjectFolderId> {

  /**
   * Reads the folder of a project in a drive, as it is committed.
   *
   * @param projectId the project id
   * @param drive the drive's name
   * @return the folder, or null when none is recorded
   */
  public ProjectFolderEntity findCommitted(long projectId, String drive) {
    return OwnTransaction.run(getEntityManager().getEntityManagerFactory(),
                              entityManager -> entityManager.find(ProjectFolderEntity.class, new ProjectFolderId(projectId, drive)));
  }

  /**
   * Records the folder of a project in a drive, committed apart from the
   * caller's transaction.
   *
   * @param folder the folder
   * @param formerFolderId the identifier the record must still hold, or null
   *          when there must be no record
   * @return true when this call recorded it, false when another writer did
   */
  public boolean record(ProjectFolderEntity folder, String formerFolderId) {
    EntityManagerFactory factory = getEntityManager().getEntityManagerFactory();
    if (formerFolderId != null) {
      return OwnTransaction.run(factory,
                                entityManager -> entityManager.createNamedQuery("ProcessesProjectFolder.replaceFolder")
                                                              .setParameter("projectId", folder.getProjectId())
                                                              .setParameter("drive", folder.getDrive())
                                                              .setParameter("formerFolderId", formerFolderId)
                                                              .setParameter("folderId", folder.getFolderId())
                                                              .executeUpdate() == 1);
    }
    try {
      return OwnTransaction.run(factory, entityManager -> {
        entityManager.persist(folder);
        return true;
      });
    } catch (PersistenceException e) {
      if (findCommitted(folder.getProjectId(), folder.getDrive()) == null) {
        throw e;
      }
      return false;
    }
  }

  /**
   * @return the ids of the projects that have a folder, the latest first
   */
  public List<Long> findProjectIds() {
    return getEntityManager().createNamedQuery("ProcessesProjectFolder.findProjectIds", Long.class).getResultList();
  }

  /**
   * @param drive a drive's name
   * @return the ids of the projects that have a folder in it
   */
  public List<Long> findProjectIdsByDrive(String drive) {
    return getEntityManager().createNamedQuery("ProcessesProjectFolder.findProjectIdsByDrive", Long.class)
                             .setParameter("drive", drive)
                             .getResultList();
  }

  /**
   * Finds the projects whose folder is one of those given.
   *
   * @param folderIds identifiers of repository nodes, not empty
   * @return the records that name one of them
   */
  public List<ProjectFolderEntity> findByFolderIds(Collection<String> folderIds) {
    return getEntityManager().createNamedQuery("ProcessesProjectFolder.findByFolderIds", ProjectFolderEntity.class)
                             .setParameter("folderIds", folderIds)
                             .getResultList();
  }

  /**
   * Reads the folders of a project.
   *
   * @param projectId the project id
   * @return its folders, by drive name
   */
  public List<ProjectFolderEntity> findByProjectId(long projectId) {
    return getEntityManager().createNamedQuery("ProcessesProjectFolder.findByProjectId", ProjectFolderEntity.class)
                             .setParameter("projectId", projectId)
                             .getResultList();
  }

}
