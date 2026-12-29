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
 * What the move of one request's task to its process's project did.
 */
public enum TaskMoveResult {
  /** The task was moved to the project */
  MOVED,
  /** The task already was in the project: only the move of its folder, left elsewhere, was recorded */
  IN_PROJECT,
  /** The task no longer exists */
  NOT_FOUND
}
