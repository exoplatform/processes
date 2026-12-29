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
package org.exoplatform.processes.service;

/**
 * Records, after its creation, the work of finishing a request's folder.
 */
@FunctionalInterface
public interface RequestWorkRecorder {

  /**
   * @param projectId the id of the project its folder is made for
   * @param taskId the request's task id
   * @param draftId the id of the request's draft
   */
  void record(long projectId, long taskId, long draftId);

}
