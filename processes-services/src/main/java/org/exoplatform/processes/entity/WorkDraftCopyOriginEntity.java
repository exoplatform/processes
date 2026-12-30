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
package org.exoplatform.processes.entity;

import java.io.Serializable;

import io.meeds.common.persistence.PortableSequence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The space of the document that a file of a request draft's folder was copied
 * from: the request takes the copy as it would take that document, under "Keep
 * documents inside the space". A file moved into the folder has 0, the sending
 * that moves it having decided it, unless it is such a copy, which keeps its
 * space.
 */
@Entity(name = "ProcessesDraftCopyOrigin")
@Table(name = "PROCESSES_DRAFT_COPY_ORIGINS")
@NamedQuery(name = "ProcessesDraftCopyOrigin.findByDraftIds",
            query = "SELECT o FROM ProcessesDraftCopyOrigin o WHERE o.draftId IN (:draftIds)")
@NamedQuery(name = "ProcessesDraftCopyOrigin.updateSpace",
            query = "UPDATE ProcessesDraftCopyOrigin o SET o.spaceId = :spaceId WHERE o.draftId = :draftId AND o.attachmentId = :attachmentId")
@NamedQuery(name = "ProcessesDraftCopyOrigin.delete",
            query = "DELETE FROM ProcessesDraftCopyOrigin o WHERE o.draftId = :draftId AND o.attachmentId = :attachmentId")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WorkDraftCopyOriginEntity implements Serializable {

  private static final long serialVersionUID = 4512381946003270151L;

  @Id
  @PortableSequence(name = "SEQ_PROCESSES_DRAFT_COPY_ORIGIN_ID")
  @Column(name = "COPY_ORIGIN_ID", nullable = false)
  private Long              id;

  /** The request draft holding the copy */
  @Column(name = "DRAFT_ID", nullable = false)
  private long              draftId;

  /** The copy's attachment id */
  @Column(name = "ATTACHMENT_ID", nullable = false)
  private String            attachmentId;

  /** The id of the space the copy's source lay in, 0 for none */
  @Column(name = "SPACE_ID", nullable = false)
  private long              spaceId;
}
