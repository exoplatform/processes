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

import java.util.List;

import org.exoplatform.commons.persistence.impl.GenericDAOJPAImpl;
import org.exoplatform.processes.constant.ProjectSyncKind;
import org.exoplatform.processes.entity.ProjectSyncEntity;

import jakarta.persistence.Query;

/**
 * Stores the works to do on the request folders, and their claims. Each write
 * of a claim is one conditional update, in the caller's transaction, that a
 * single node wins.
 */
public class ProjectSyncDAO extends GenericDAOJPAImpl<ProjectSyncEntity, Long> {

  /**
   * Reads a page of the works no node holds, or whose lease has expired: a
   * keyset read by id, so that a work that fails doesn't hold back the next.
   *
   * @param now the current time, in epoch milliseconds
   * @param afterId the last id of the previous page, 0 for the first
   * @param limit the page size, strictly positive
   * @return the ids, ascending
   */
  public List<Long> findClaimable(long now, long afterId, int limit) {
    return getEntityManager().createNamedQuery("ProcessesProjectSync.findClaimable", Long.class)
                             .setParameter("now", now)
                             .setParameter("afterId", afterId)
                             .setMaxResults(limit)
                             .getResultList();
  }

  /**
   * Claims a work: it succeeds only when no node holds it, or its lease has
   * expired.
   *
   * @param id the work's id
   * @param token the claimer's token
   * @param now the current time, in epoch milliseconds
   * @param until when the claim expires, in epoch milliseconds
   * @return true when the work is claimed
   */
  public boolean claim(long id, String token, long now, long until) {
    return onRow("claim", id, token).setParameter("now", now).setParameter("until", until).executeUpdate() == 1;
  }

  /**
   * Gives a work back, to be taken again, without counting a failure.
   *
   * @param id the work's id
   * @param token the claimer's token
   * @return true when the claim was still held
   */
  public boolean release(long id, String token) {
    return onRow("release", id, token).executeUpdate() == 1;
  }

  /**
   * Gives a failed work back, to be taken again, and counts the failure.
   *
   * @param id the work's id
   * @param token the claimer's token
   * @return true when the claim was still held
   */
  public boolean releaseFailed(long id, String token) {
    return onRow("releaseFailed", id, token).executeUpdate() == 1;
  }

  /**
   * Deletes a work that is done, unless its claim was lost to another node.
   *
   * @param id the work's id
   * @param token the claimer's token
   * @return true when the work is deleted
   */
  public boolean deleteClaimed(long id, String token) {
    return onRow("deleteClaimed", id, token).executeUpdate() == 1;
  }

  /**
   * @param token a claimer's token
   * @return the work it holds, or null when it holds none
   */
  public ProjectSyncEntity findByOwner(String token) {
    return getEntityManager().createNamedQuery("ProcessesProjectSync.findByOwner", ProjectSyncEntity.class)
                             .setParameter("token", token)
                             .getResultStream()
                             .findFirst()
                             .orElse(null);
  }

  /**
   * Deletes the works of a task that is no longer a request's.
   *
   * @param taskId the task id
   */
  public void deleteByTaskId(long taskId) {
    getEntityManager().createNamedQuery("ProcessesProjectSync.deleteByTaskId").setParameter("taskId", taskId).executeUpdate();
  }

  /**
   * @param taskId a request's task id
   * @return true while the creation of its folder is in flight, or stopped and
   *         not finished yet
   */
  public boolean hasCreation(long taskId) {
    return getEntityManager().createNamedQuery("ProcessesProjectSync.countCreations", Long.class)
                             .setParameter("taskId", taskId)
                             .getSingleResult() > 0;
  }

  /**
   * @param taskId a request's task id
   * @return true while a move of its folder is recorded and not done yet
   */
  public boolean hasMove(long taskId) {
    return getEntityManager().createNamedQuery("ProcessesProjectSync.countMoves", Long.class)
                             .setParameter("taskId", taskId)
                             .setParameter("kind", ProjectSyncKind.TASK)
                             .getSingleResult() > 0;
  }

  /**
   * @param taskId a request's task id
   * @param projectId the id of the project the task left
   * @return true while the move of its folder out of that project is recorded
   *         and not done yet
   */
  public boolean hasMoveFrom(long taskId, long projectId) {
    return getEntityManager().createNamedQuery("ProcessesProjectSync.countMovesFrom", Long.class)
                             .setParameter("taskId", taskId)
                             .setParameter("projectId", projectId)
                             .setParameter("kind", ProjectSyncKind.TASK)
                             .getSingleResult() > 0;
  }

  /**
   * Finds a work of a user's write or move that no thread has begun.
   *
   * @param kind the work's kind
   * @param projectId the project's id
   * @param taskId the request's task id, or null
   * @param nodeId the node's identifier, or null
   * @return the id of the first one, or null
   */
  public Long findWaiting(ProjectSyncKind kind, long projectId, Long taskId, String nodeId) {
    return getEntityManager().createNamedQuery("ProcessesProjectSync.findWaiting", Long.class)
                             .setParameter("kind", kind)
                             .setParameter("projectId", projectId)
                             .setParameter("taskId", taskId == null ? 0L : taskId)
                             .setParameter("nodeId", nodeId == null ? "-" : nodeId)
                             .setMaxResults(1)
                             .getResultStream()
                             .findFirst()
                             .orElse(null);
  }

  private Query onRow(String query, long id, String token) {
    return getEntityManager().createNamedQuery("ProcessesProjectSync." + query).setParameter("id", id).setParameter("token", token);
  }

}
