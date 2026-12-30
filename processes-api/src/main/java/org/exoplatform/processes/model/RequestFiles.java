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
package org.exoplatform.processes.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import lombok.Data;

/**
 * The files a new request takes from its draft, and what its requester is told
 * of those it is sent without.
 */
@Data
public class RequestFiles {

  /** The files to take, the first attached first */
  private final List<RequestFile> files;

  /** The identifiers of all the files the draft links */
  private final Set<String>       linkedIds;

  /** The names of the files the platform failed to take */
  private final List<String>      failedNames = new ArrayList<>();

  /** Whether a document that its space keeps inside was left out */
  private boolean                 documentKeptInside;

  /** The number of files left out that the requester may no longer read */
  private int                     unavailableCount;

  /**
   * Counts a file that is no longer available to the requester.
   */
  public void addUnavailable() {
    unavailableCount++;
  }

  /**
   * Names a file the platform failed to take, or counts it when the requester
   * may not read it: its name is not told.
   *
   * @param file the file
   */
  public void addFailed(RequestFile file) {
    if (file.getTitle() == null) {
      addUnavailable();
    } else {
      failedNames.add(file.getTitle());
    }
  }

}
