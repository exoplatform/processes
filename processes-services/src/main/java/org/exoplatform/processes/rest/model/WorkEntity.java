/*
 * Copyright (C) 2021 eXo Platform SAS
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

package org.exoplatform.processes.rest.model;

import java.util.Date;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.exoplatform.services.attachments.model.Attachment;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class WorkEntity {

  private long           id;

  private String         title;

  private String         description;

  private String         status;

  private boolean        completed;

  private String         createdBy;

  private Date           createdTime;

  private Date           modifiedTime;

  private Date           startDate;

  private Date           endDate;

  private Date           dueDate;

  private long           projectId;

  private WorkFlowEntity workFlow;

  private long           creatorId;

  private Long           draftId;

  private Long           taskId;

  private Boolean        isDraft;

  private List<Attachment> attachments;

  /**
   * The ids of the files uploaded, or created from the form, since the form
   * was opened, but for an upload that met a file of its name; read only on the
   * creation path.
   */
  private List<String>     uploadedAttachmentIds;

  /**
   * The names of the files the platform failed to put in the request, answered
   * by its creation; never read from a client.
   */
  private List<String>     leftOutAttachmentNames;

  /**
   * The number of files left out of the request because its sender may no
   * longer open them, answered by its creation; never read from a client.
   */
  private int              unavailableAttachmentsCount;

  /**
   * The code of the message for the documents left out of the request because
   * their space keeps them inside, null when none was, answered by its creation;
   * never read from a client.
   */
  private String           attachmentRefusalCode;

  /**
   * The form values a new request or a draft's save sends, as a string holding
   * a JSON object: form id → field key → array of values. A string, since the
   * REST provider binds no map of maps; read only on the creation and the
   * draft paths.
   */
  private String           formValues;

  /**
   * The number of comments on the request's task, replies included, sent when a list asks for
   * it; never read from a client.
   */
  private Integer          commentsCount;

  /**
   * Whether the requester cancelled the request, read from its record; never
   * read from a client.
   */
  private boolean          canceled;

  /**
   * Whether the requester archived the request in « My requests », read from
   * its record; never read from a client.
   */
  private boolean          archived;

  /** Whether the current user edits, completes, reopens and deletes the request */
  private boolean            canDecide;

  public WorkEntity(long id,
                    String title,
                    String description,
                    String status,
                    boolean completed,
                    String createdBy,
                    Date createdTime,
                    long projectId) {
    this.id = id;
    this.title = title;
    this.description = description;
    this.status = status;
    this.completed = completed;
    this.createdBy = createdBy;
    this.createdTime = createdTime;
    this.projectId = projectId;
  }

  public WorkEntity(long id,
                    String title,
                    String description,
                    long creatorId,
                    Date createdTime,
                    Date modifiedTime,
                    Long taskId,
                    Boolean isDraft,
                    WorkFlowEntity workFlow) {
    this.id = id;
    this.title = title;
    this.description = description;
    this.creatorId = creatorId;
    this.createdTime = createdTime;
    this.modifiedTime = modifiedTime;
    this.taskId = taskId;
    this.isDraft = isDraft;
    this.workFlow = workFlow;
  }
}
