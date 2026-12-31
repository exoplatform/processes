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
package org.exoplatform.processes.storage;

/**
 * What a path goes through at a folder named as a project's.
 *
 * @param folderId the identifier of that folder
 * @param childId the identifier of the node right under it, null when the path
 *          ends at the folder
 * @param childName the name of that node, null when there is none
 * @param folder true when that node is a folder
 * @param owner the user who owns that node, null when the platform or no one
 *          does
 */
public record ProjectNode(String folderId, String childId, String childName, boolean folder, String owner) {
}
