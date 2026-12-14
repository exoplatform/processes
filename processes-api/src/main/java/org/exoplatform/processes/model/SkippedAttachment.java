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
package org.exoplatform.processes.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * An attachment a request draft or a request left out under "Keep documents
 * inside the space": a document of a space keeping its documents inside, which
 * its requester, not a member of that space, may not take.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class SkippedAttachment {

  /** The id of the attachment left out */
  private String attachmentId;

  /** The id of the space keeping its documents inside */
  private long   spaceId;

  /** The id of the document decided, a shortcut's target's */
  private String documentId;
}
