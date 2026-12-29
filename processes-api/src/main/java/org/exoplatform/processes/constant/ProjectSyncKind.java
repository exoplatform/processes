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
package org.exoplatform.processes.constant;

/**
 * What a recorded work on the request folders of a task project answers to.
 */
public enum ProjectSyncKind {
  /** A project's members changed: its folders' access lists are written again. */
  PROJECT,
  /** A request's task changed project: its folder follows. */
  TASK,
  /** A user joined a space. */
  JOIN,
  /** A user left a space. */
  LEAVE,
  /** A space's redactors changed. */
  REDACTOR,
  /** A space was deleted. */
  SPACE_REMOVED,
  /** A project's requests made before the project folders are moved into them. */
  RESTRUCTURE,
  /** A request's folder is checked, and finished when its creation stopped. */
  REPAIR,
  /** A folder was restored from the recycle bin. */
  RESTORE
}
