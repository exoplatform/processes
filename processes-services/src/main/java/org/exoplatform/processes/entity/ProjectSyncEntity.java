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
package org.exoplatform.processes.entity;

import java.io.Serializable;

import org.exoplatform.processes.constant.ProjectSyncKind;

import io.meeds.common.persistence.PortableSequence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.Table;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A work to do on the request folders of a task project, recorded in the
 * transaction of the change that calls for it and deleted once done. One node
 * at a time holds it, by a token and until a lease expires; only the bulk
 * updates below write the claim and the attempts.
 */
@Entity(name = "ProcessesProjectSync")
@NamedQuery(name = "ProcessesProjectSync.findClaimable", query = "SELECT s.id FROM ProcessesProjectSync s WHERE (s.leaseUntil IS NULL OR s.leaseUntil < :now) AND s.id > :afterId ORDER BY s.id")
@NamedQuery(name = "ProcessesProjectSync.claim", query = "UPDATE ProcessesProjectSync s SET s.owner = :token, s.leaseUntil = :until WHERE s.id = :id AND (s.leaseUntil IS NULL OR s.leaseUntil < :now)")
@NamedQuery(name = "ProcessesProjectSync.release", query = "UPDATE ProcessesProjectSync s SET s.owner = NULL, s.leaseUntil = NULL WHERE s.id = :id AND s.owner = :token")
@NamedQuery(name = "ProcessesProjectSync.releaseFailed", query = "UPDATE ProcessesProjectSync s SET s.owner = NULL, s.leaseUntil = NULL, s.attempts = s.attempts + 1 WHERE s.id = :id AND s.owner = :token")
@NamedQuery(name = "ProcessesProjectSync.deleteClaimed", query = "DELETE FROM ProcessesProjectSync s WHERE s.id = :id AND s.owner = :token")
@NamedQuery(name = "ProcessesProjectSync.findByOwner", query = "SELECT s FROM ProcessesProjectSync s WHERE s.owner = :token")
@NamedQuery(name = "ProcessesProjectSync.deleteByTaskId", query = "DELETE FROM ProcessesProjectSync s WHERE s.taskId = :taskId")
@NamedQuery(name = "ProcessesProjectSync.countMoves", query = "SELECT COUNT(s) FROM ProcessesProjectSync s WHERE s.taskId = :taskId AND s.kind = :kind")
@NamedQuery(name = "ProcessesProjectSync.countMovesFrom", query = "SELECT COUNT(s) FROM ProcessesProjectSync s WHERE s.taskId = :taskId AND s.projectId = :projectId AND s.kind = :kind")
@NamedQuery(name = "ProcessesProjectSync.findWaiting", query = "SELECT s.id FROM ProcessesProjectSync s WHERE s.kind = :kind AND s.projectId = :projectId AND COALESCE(s.taskId, 0) = :taskId AND COALESCE(s.nodeId, '-') = :nodeId AND s.draftId IS NULL AND s.leaseUntil IS NULL ORDER BY s.id")
@NamedQuery(name = "ProcessesProjectSync.countCreations", query = "SELECT COUNT(s) FROM ProcessesProjectSync s WHERE s.taskId = :taskId AND s.draftId IS NOT NULL")
@Table(name = "PROCESSES_PROJECT_SYNC")
@Data
@NoArgsConstructor
public class ProjectSyncEntity implements Serializable {

  private static final long serialVersionUID = 5127034418826390175L;

  @Id
  @PortableSequence(name = "SEQ_PROCESSES_PROJECT_SYNC_ID")
  @Column(name = "ID", nullable = false)
  private Long              id;

  @Enumerated(EnumType.STRING)
  @Column(name = "KIND", nullable = false, updatable = false)
  private ProjectSyncKind   kind;

  /**
   * The project concerned; on a {@link ProjectSyncKind#TASK} work, the project
   * the task left, 0 when it had none.
   */
  @Column(name = "PROJECT_ID", updatable = false)
  private Long              projectId;

  /** The request's task */
  @Column(name = "TASK_ID", updatable = false)
  private Long              taskId;

  /** The draft a request is being created from, on its creation's repair only */
  @Column(name = "DRAFT_ID", updatable = false)
  private Long              draftId;

  /** The group of the space that changed: its record may be gone already */
  @Column(name = "SPACE_GROUP_ID", updatable = false)
  private String            spaceGroupId;

  /** The user name of who joined or left the space */
  @Column(name = "USER_ID", updatable = false)
  private String            userId;

  /** The identifier of the repository node concerned */
  @Column(name = "NODE_ID", updatable = false)
  private String            nodeId;

  /** The token of the work that holds the row, null when none does */
  @Column(name = "OWNER", updatable = false)
  private String            owner;

  /** When the claim expires, in epoch milliseconds */
  @Column(name = "LEASE_UNTIL", updatable = false)
  private Long              leaseUntil;

  /** How many times the work failed */
  @Column(name = "ATTEMPTS", nullable = false, updatable = false)
  private int               attempts;

  /**
   * @param kind what the work answers to
   */
  public ProjectSyncEntity(ProjectSyncKind kind) {
    this.kind = kind;
  }

}
