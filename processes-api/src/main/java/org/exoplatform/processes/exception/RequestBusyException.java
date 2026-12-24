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
package org.exoplatform.processes.exception;

/**
 * Thrown when another writer holds a request past the time a change waits for
 * it: nothing was written, and the user may try again.
 */
public class RequestBusyException extends RuntimeException {

  /** The message code, answered to the client and shown with its label */
  public static final String MESSAGE_CODE     = "processes.request.busy";

  private static final long  serialVersionUID = 4310577129361724096L;

  /**
   * @param cause the lock's failure
   */
  public RequestBusyException(Throwable cause) {
    super(MESSAGE_CODE, cause);
  }

}
