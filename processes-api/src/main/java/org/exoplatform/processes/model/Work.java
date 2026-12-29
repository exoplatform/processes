/*
 * Copyright (C) 2022 eXo Platform SAS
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

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.exoplatform.services.attachments.model.Attachment;

import java.util.Date;
import java.util.List;
import java.util.Map;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class Work {

  private long     id;

  private String   title;

  private String   description;

  private String   status;

  private boolean  completed;

  private String   createdBy;

  private Date     startDate;

  private Date     endDate;

  private Date     dueDate;

  private long     projectId;

  private long     creatorId;

  private Date     createdDate;

  private Date     modifiedDate;

  private Long     taskId;

  private Boolean  isDraft;

  private Long     draftId;

  private WorkFlow workFlow;

  private List<Attachment> attachments;

  /**
   * The ids of the files a new request's sender uploaded, or created from the
   * form, since the form was opened: the only ones its creation may move from
   * where they lie. An upload that met a file of its name is not among them,
   * since it may be a version of that file. Read at the submission only and never saved, left out of
   * the comparison of two requests; null when none is sent.
   */
  @EqualsAndHashCode.Exclude
  private List<String> uploadedAttachmentIds;

  /**
   * The files a new request takes from its draft, and those it is sent
   * without: set by the server at the creation, never taken from a client nor
   * saved; null when the request has no draft.
   */
  @EqualsAndHashCode.Exclude
  private RequestFiles requestFiles;

  /**
   * The id of the process a new request is submitted to, which decides its task
   * project. A creation instruction, left out of the comparison of two
   * requests; 0 when not stated.
   */
  @EqualsAndHashCode.Exclude
  private long     workFlowId;

  /**
   * The form values a new request or a request draft's save sends: form id →
   * field key → values. A save instruction, left out of the comparison of two
   * requests; null when none is sent.
   */
  @EqualsAndHashCode.Exclude
  private Map<Long, Map<String, List<Object>>> formValues;

  /**
   * The number of comments on the request's task, replies included, set by a list read that asks
   * for it and never saved: a derived value the server computes, left out of
   * the comparison of two requests; null when not read.
   */
  @EqualsAndHashCode.Exclude
  private Integer  commentsCount;

  /**
   * Whether the requester cancelled the request, read from its request record:
   * set by the server, never taken from a client.
   */
  @EqualsAndHashCode.Exclude
  private boolean  canceled;

  /**
   * Whether the requester archived the request from « My requests », read
   * from its request record: set by the server, never taken from a client.
   */
  @EqualsAndHashCode.Exclude
  private boolean  archived;

  /**
   * Whether the user the request was read for edits, completes, reopens and
   * deletes it in the Process app: a manager of the project its task is in, or
   * a processes administrator. False on a request read for no user, and on a
   * draft
   */
  @EqualsAndHashCode.Exclude
  private boolean  canDecide;

  /**
   * constructor for Work task object
   *
   * @param id Work id
   * @param title Work title
   * @param description Work description
   * @param status Work task status
   * @param completed Work task completed property
   * @param createdBy Work task creator
   * @param createdDate Work task creation date
   * @param startDate Work task start date
   * @param endDate Work task end date
   * @param dueDate Work task due date
   * @param isDraft When the object is a draft object, which will be used to create the work
   * @param draftId The already saved draft id, which will be deleted once the work created from the draft
   * @param projectId Work task project
   */
  public Work(long id,
                  String title,
                  String description,
                  String status,
                  boolean completed,
                  String createdBy,
                  Date createdDate,
                  Date startDate,
                  Date endDate,
                  Date dueDate,
                  Boolean isDraft,
                  Long draftId,
                  long projectId) {
    this.id = id;
    this.title = title;
    this.description = description;
    this.status = status;
    this.completed = completed;
    this.createdBy = createdBy;
    this.createdDate = createdDate;
    this.startDate = startDate;
    this.endDate = endDate;
    this.dueDate = dueDate;
    this.isDraft = isDraft;
    this.draftId = draftId;
    this.projectId = projectId;
  }

  /**
   * Constructor for a work object, can be a work draft
   *
   * @param id Work id
   * @param title Work title
   * @param description Work description
   * @param creatorId Work creator id
   * @param createdDate Work created date
   * @param modifiedDate Work modified date
   * @param taskId Work task id if it's a draft of already created work or null
   * @param workFlow Related workflow
   */
  public Work(long id,
              String title,
              String description,
              long creatorId,
              Date createdDate,
              Date modifiedDate,
              Long taskId,
              Boolean isDraft,
              WorkFlow workFlow) {
    
    this.id = id;
    this.title = title;
    this.description = description;
    this.creatorId = creatorId;
    this.createdDate = createdDate;
    this.modifiedDate = modifiedDate;
    this.taskId = taskId;
    this.isDraft = isDraft;
    this.workFlow = workFlow;
  }
  
}
