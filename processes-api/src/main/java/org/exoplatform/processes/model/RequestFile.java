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

import lombok.Data;

/**
 * A file that a new request takes from its draft.
 */
@Data
public class RequestFile {

  /** The identifier the draft links the file by */
  private final String            id;

  /** The file's title, null when the requester may not read the file */
  private final String            title;

  /** Whether the process holds the file, which is then copied as it is */
  private final boolean           processDocument;

  /**
   * Whether the file may be moved from where it lies, when the requester may
   * remove it and it is no shortcut; any other one is copied
   */
  private final boolean           movable;

  /** The shortcuts to this file the draft links too, which it stands for */
  private final List<RequestFile> shortcuts = new ArrayList<>();

}
