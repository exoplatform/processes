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
package org.exoplatform.processes.storage;

import org.exoplatform.social.core.space.model.Space;

/**
 * A file linked to an entity, as a user may take it now.
 *
 * @param title the file's title, null when the user may not read the file
 * @param targetId the identifier of the file a shortcut leads to, null when the
 *          file is no shortcut
 * @param document false when the file, or the one a shortcut leads to, is a
 *          folder or any other node that is no file: a copy would take every
 *          node below it, whatever the user may read
 * @param available false when the file, or the one a shortcut leads to, no
 *          longer exists, is in the recycle bin or is quarantined
 * @param readable whether the user may read the file, and the one a shortcut
 *          leads to
 * @param removable whether the user may remove the file
 * @param space the space whose drive holds the file, or the one a shortcut leads
 *          to; null when none does, and when it is not available
 */
public record LinkedFile(String title, String targetId, boolean document, boolean available, boolean readable, boolean removable,
                         Space space) {
}
