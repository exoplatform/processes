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
package org.exoplatform.processes.upgrade;

import java.util.List;

import org.exoplatform.task.dto.StatusDto;
import org.exoplatform.task.dto.TaskDto;

/**
 * What a request created before EXO-94923 was, read from the name of the
 * column its task sits in, one processes created, and from its task's
 * completion.
 */
enum LegacyRequestState {

  /** In « Canceled », its task open. */
  CANCELED(true, false, true),

  /** In « Canceled », its task completed: it was listed with the archived ones. */
  CANCELED_ARCHIVED(true, true, false),

  /** In « Validated » or « Refused », its task open. */
  DECIDED(false, false, true),

  /** In any column but « Canceled », its task completed. */
  ARCHIVED(false, true, false),

  /** In another column, or in none, its task open. */
  PENDING(false, false, false),

  /** Its task is gone: the record gets a state, so no run reads it again. */
  NO_TASK(false, false, false);

  /** The column of a cancelled request, as processes created it. */
  static final String       CANCELED_COLUMN = "Canceled";

  /** The columns of a decided request, as processes created them. */
  static final List<String> DECIDED_COLUMNS = List.of("Validated", "Refused");

  private final boolean     canceled;

  private final boolean     archived;

  private final boolean     toComplete;

  LegacyRequestState(boolean canceled, boolean archived, boolean toComplete) {
    this.canceled = canceled;
    this.archived = archived;
    this.toComplete = toComplete;
  }

  /**
   * Reads the state of a request from its task.
   *
   * @param task the request's task, or null when it is gone
   * @return the state
   */
  static LegacyRequestState of(TaskDto task) {
    if (task == null) {
      return NO_TASK;
    }
    String column = columnName(task.getStatus());
    if (CANCELED_COLUMN.equalsIgnoreCase(column)) {
      return task.isCompleted() ? CANCELED_ARCHIVED : CANCELED;
    }
    if (task.isCompleted()) {
      return ARCHIVED;
    }
    return DECIDED_COLUMNS.stream().anyMatch(name -> name.equalsIgnoreCase(column)) ? DECIDED : PENDING;
  }

  /**
   * @return true when the request is marked cancelled
   */
  boolean isCanceled() {
    return canceled;
  }

  /**
   * @return true when the request is marked archived
   */
  boolean isArchived() {
    return archived;
  }

  /**
   * @return true when the request's task is to be completed
   */
  boolean isToComplete() {
    return toComplete;
  }

  /**
   * Reads the trimmed name of a task's column.
   *
   * @param status the task's column, or null
   * @return its trimmed name, or an empty text when it has none
   */
  private static String columnName(StatusDto status) {
    return status == null || status.getName() == null ? "" : status.getName().trim();
  }
}
