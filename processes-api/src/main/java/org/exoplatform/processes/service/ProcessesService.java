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
package org.exoplatform.processes.service;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.file.services.FileStorageException;
import org.exoplatform.processes.model.*;
import org.exoplatform.social.core.identity.model.Identity;

public interface ProcessesService {

  /**
   * Retrieves a list of accessible WorkFlows, for a selected user, by applying
   * the designated filter. The returned results will be of type
   * {@link WorkFlow} only. The ownerId of filter object will be used to select
   * the list of accessible WorkFlows to retrieve.
   * 
   * @param filter {@link ProcessesFilter} that contains filtering criteria
   * @param offset Offset of the result list
   * @param limit Limit of the result list
   * @param userIdentityId {@link Identity} technical identifier of the user
   *          acessing files
   * @return {@link List} of {@link WorkFlow}
   * @throws IllegalAccessException when the identity isn't an active user
   */
  List<WorkFlow> getWorkFlows(ProcessesFilter filter,
                                    int offset,
                                    int limit,
                                    long userIdentityId) throws IllegalAccessException;


  int countWorkFlows(ProcessesFilter filter,
                     long userIdentityId) throws IllegalAccessException;

  /**
   * Retrieves a workflow by its id, with the user's permissions on it
   *
   * @param id workflow technical identifier
   * @param userIdentityId the user's identity technical identifier, or null for
   *          a read made by the platform itself, whose permissions are all
   *          false
   * @return the {@link WorkFlow}, or null when it doesn't exist
   * @throws IllegalAccessException when the identity isn't an active user, or
   *           neither participates in the workflow nor may add a request to it
   */
  WorkFlow getWorkFlow(long id, Long userIdentityId) throws IllegalAccessException;

  /**
   * Checks whether a user administers every process: a member of
   * /platform/processes or a platform administrator creates, edits and deletes
   * any process, and manages any request
   *
   * @param userIdentityId {@link Identity} technical identifier of the user
   * @return true when the user administers every process
   * @throws IllegalAccessException when the identity isn't an active user
   */
  boolean isProcessesAdministrator(long userIdentityId) throws IllegalAccessException;

  /**
   * Creates a process, with the documents selected for its creator.
   *
   * @param workFlow the process to create
   * @param userId identity id of the creator, the current user
   * @return the created process
   * @throws IllegalArgumentException with the message code
   *           {@code processes.workflow.requestsCreators.mandatory} when the
   *           process carries no requester list, before anything is written
   * @throws IllegalAccessException when the user may not create a process; a
   *           {@code DocumentKeptInsideRefusedException}, naming the space and
   *           the document, when the process may not hold one of its documents
   *           under "Keep documents inside the space"
   */
  WorkFlow createWorkFlow(WorkFlow workFlow, long userId) throws IllegalAccessException;

  /**
   * Updates a process, with the documents selected for its editor. An update
   * that carries no requester list keeps the stored requesters, which its
   * documents are checked against.
   *
   * @param workFlow the process to update
   * @param userId identity id of the editor, the current user
   * @return the updated process
   * @throws IllegalAccessException when the user may not edit the process, or
   *           move it to the space sent; a
   *           {@code DocumentKeptInsideRefusedException}, naming the space and
   *           the document, when the process may not hold one of the documents
   *           it would hold once saved under "Keep documents inside the space"
   */
  WorkFlow updateWorkFlow(WorkFlow workFlow,
                                long userId) throws IllegalArgumentException, ObjectNotFoundException, IllegalAccessException;

  /**
   * Retrieves list of filtered works
   *
   * @param userIdentityId user identity id
   * @param workFilter works filter
   * @param offset offset of the work lits result
   * @param limit limit of the queried result list
   * @return {@link List} of {@link Work}
   * @throws Exception
   */
  List<Work> getWorks(long userIdentityId, WorkFilter workFilter, int offset, int limit) throws Exception;

  WorkFlow getWorkFlowByProjectId(long projectId);

  /**
   * Creates a work from new work object or from exiting work draft
   *
   * @param work Work Object
   * @param userId user id
   * @return {@link Work}, created from a draft, whose
   *         {@code skippedAttachments} carries the draft's documents left out
   *         under "Keep documents inside the space"
   * @throws IllegalAccessException when the user can't add a request to the
   *           work's process; a {@code DocumentKeptInsideRefusedException},
   *           naming the space and the document, when the request would take a
   *           document out of its space
   * @throws ObjectNotFoundException when the work's project isn't a process
   *           project
   */
  Work createWork(Work work, long userId) throws IllegalAccessException, ObjectNotFoundException;

  Work updateWork(Work work, long userId) throws IllegalArgumentException,
            ObjectNotFoundException,
            IllegalAccessException;
  /**
   * Delete a workflow by its given Id, without any permission check.
   *
   * @param workflowId : workflow id
   * @deprecated use {@link #deleteWorkflowById(Long, long)} instead, which
   *             checks the user's permission. Since 7.3.0, for removal.
   */
  @Deprecated(forRemoval = true)
  void deleteWorkflowById(Long workflowId);

  /**
   * Delete a workflow by its given Id, when the user is allowed to delete it
   *
   * @param workflowId workflow id
   * @param userIdentityId user identity id
   * @throws ObjectNotFoundException when the workflow doesn't exist
   * @throws IllegalAccessException when the user isn't allowed to delete it
   */
  void deleteWorkflowById(Long workflowId, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException;

  /**
   * @param projectId: Tasks project id
   * @param isCompleted: filter by completed and uncompleted tasks
   * @return Filtered tasks count
   * @throws Exception
   * @deprecated use {@link #countWorksByWorkflow(Long, Boolean, long)}
   *             instead, which checks the user's permission. Since 7.3.0, for
   *             removal.
   */
  @Deprecated(forRemoval = true)
  int countWorksByWorkflow(Long projectId, Boolean isCompleted) throws Exception;

  /**
   * Counts the requests of a process, for a user who can see the process and
   * who is a member of the space owning its project, or a space super manager
   *
   * @param projectId Tasks project id of the process
   * @param isCompleted filter by completed and uncompleted requests
   * @param userIdentityId user identity id
   * @return Filtered requests count
   * @throws ObjectNotFoundException when no process has this project, the
   *           user can't see it, or isn't a member of its project's space nor
   *           a space super manager
   * @throws IllegalAccessException when the identity isn't an active user
   * @throws Exception when the count fails
   */
  int countWorksByWorkflow(Long projectId, Boolean isCompleted, long userIdentityId) throws Exception;

  /**
   * Delete a work by its given id, without any permission check.
   *
   * @param workId: Work id
   * @deprecated use {@link #deleteWorkById(Long, long)} instead, which checks
   *             the user's permission. Since 7.3.0, for removal.
   */
  @Deprecated(forRemoval = true)
  void deleteWorkById(Long workId);

  /**
   * Delete a work by its given id, when the user is its creator or a manager
   * of its process
   *
   * @param workId Work id
   * @param userIdentityId user identity id
   * @throws ObjectNotFoundException when the work doesn't exist
   * @throws IllegalAccessException when the task isn't a request of a process,
   *           or when the user isn't allowed to manage it
   */
  void deleteWorkById(Long workId, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException;

  /**
   * update the completed property of the task of a work to completed or
   * uncompleted, without any permission check.
   *
   * @param workId work id
   * @param completed work completed property, can be true or false
   * @return {@link Work}
   * @deprecated use {@link #updateWorkCompleted(Long, boolean, long)} instead,
   *             which checks the user's permission. Since 7.3.0, for removal.
   */
  @Deprecated(forRemoval = true)
  Work updateWorkCompleted(Long workId, boolean completed);

  /**
   * update the completed property of the task of a work to completed or
   * uncompleted, when the user is its creator or a manager of its process
   *
   * @param workId work id
   * @param completed work completed property, can be true or false
   * @param userIdentityId user identity id
   * @return {@link Work}
   * @throws ObjectNotFoundException when the work doesn't exist
   * @throws IllegalAccessException when the task isn't a request of a process,
   *           or when the user isn't allowed to manage it
   */
  Work updateWorkCompleted(Long workId, boolean completed, long userIdentityId) throws ObjectNotFoundException,
                                                                                IllegalAccessException;

  /**
   * Creates a work draft
   *
   * @param work Work draft object
   * @param userId user identity
   * @return {@link Work}, whose {@code skippedAttachments} carries the
   *         process's documents left out under "Keep documents inside the
   *         space"
   * @throws IllegalArgumentException
   * @throws ObjectNotFoundException when the draft's process doesn't exist
   * @throws IllegalAccessException when the user can't add a request to the
   *           draft's process; a {@code DocumentKeptInsideRefusedException},
   *           naming the space and the document, when the draft would take a
   *           document out of its space
   */
  Work createWorkDraft(Work work, long userId) throws IllegalArgumentException, ObjectNotFoundException, IllegalAccessException;

  /**
   * Updates a work draft
   *
   * @param work Work draft object
   * @param userId user identity
   * @return {@link Work}
   * @throws IllegalArgumentException
   * @throws ObjectNotFoundException
   * @throws IllegalAccessException when the user isn't the draft's creator
   */
  Work updateWorkDraft(Work work, long userId) throws IllegalArgumentException, ObjectNotFoundException, IllegalAccessException;

  /**
   * Retrieves a list of accessible WorkDraft, for a selected user
   *
   * @param userIdentityId user identity
   * @param workFilter work filter
   * @param offset Offset of the result list
   * @param limit Limit of the result list
   * @return {@link List} of {@link Work}
   */
  List<Work> getWorkDrafts(long userIdentityId, WorkFilter workFilter, int offset, int limit);

  /**
   * Deletes a work draft by its given id, without any permission check.
   *
   * @param id Work draft id
   * @deprecated use {@link #deleteWorkDraftById(Long, long)} instead, which
   *             checks the user's permission. Since 7.3.0, for removal.
   */
  @Deprecated(forRemoval = true)
  void deleteWorkDraftById(Long id);

  /**
   * Deletes a work draft by its given id, when the user is its creator
   *
   * @param id Work draft id
   * @param userIdentityId user identity id
   * @throws ObjectNotFoundException when the draft doesn't exist
   * @throws IllegalAccessException when the user isn't the draft's creator
   */
  void deleteWorkDraftById(Long id, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException;

  /**
   * Retrieves the list of available statuses in all workflows
   *
   * @return {@link List} of {@link WorkStatus}
   * @deprecated use {@link #getAvailableWorkStatuses(long)} instead, which
   *             reads only the processes the user lists or holds requests
   *             in. Since 7.3.0, for removal.
   */
  @Deprecated(forRemoval = true)
  List<WorkStatus> getAvailableWorkStatuses();

  /**
   * Retrieves the request statuses of the processes a user lists: those managed
   * by or open to one of the user's memberships, every process for a processes
   * administrator, plus those of the processes holding requests the user created
   *
   * @param userIdentityId user identity id
   * @return {@link List} of {@link WorkStatus}
   * @throws IllegalAccessException when the identity isn't an active user
   */
  List<WorkStatus> getAvailableWorkStatuses(long userIdentityId) throws IllegalAccessException;

  /**
   * Retrieves a Work by its given id
   *
   * @param userIdentityId user identity id
   * @param workId Work id
   * @return {@link Work}
   */
  Work getWorkById(long userIdentityId, Long workId);

  /**
   * Retrieves a request by its id, whoever asks: for the platform itself, for
   * example the digest emails, never for a user request
   *
   * @param workId the request (work) id, the same as its task id
   * @return the request, or null when it doesn't exist any more
   */
  Work getWorkById(long workId);

  /**
   * Retrieves an illustration image by its given id
   *
   * @param illustrationId illustration file id
   * @return {@link IllustrativeAttachment}
   * @throws FileStorageException
   * @throws ObjectNotFoundException
   */
  IllustrativeAttachment getIllustrationImageById(Long illustrationId) throws FileStorageException,
                                                                       ObjectNotFoundException,
                                                                       IOException;

  /**
   * Retrieves the illustration image of a workflow, when the user can see the
   * workflow: a member of its participators or of its request creators, or a
   * processes manager
   *
   * @param workflowId workflow id
   * @param userIdentityId user identity id
   * @return {@link IllustrativeAttachment}
   * @throws ObjectNotFoundException when the workflow doesn't exist or has no
   *           illustration
   * @throws IllegalAccessException when the identity isn't an active user, or
   *           can't see the workflow
   * @throws FileStorageException
   * @throws IOException
   */
  IllustrativeAttachment getWorkFlowIllustration(long workflowId, long userIdentityId) throws ObjectNotFoundException,
                                                                                       IllegalAccessException,
                                                                                       FileStorageException,
                                                                                       IOException;

  /**
   * Names the spaces a process lies in for the documents attached to it,
   * whoever asks: for the attachment service, which attaches a document of a
   * space keeping its documents inside only to a process lying in that space
   * alone, never for a user request. A process lies in the space of its
   * project. Whoever may submit a request reads its documents, so when its
   * requester entries grant that right beyond the members of that space, the
   * process also lies outside it, as a process whose requesters go beyond its
   * space's members holds no document that space keeps inside (eXip 7.3.0.51,
   * D-44).
   *
   * @param workflowId the process id
   * @return the id of the process's space, with
   *         {@code AttachmentEntityTypePlugin#OUTSIDE_SPACES} when its
   *         requester entries go beyond the space's members; empty when the
   *         process doesn't exist or lies in no space
   */
  Set<Long> getWorkFlowSpaceIds(long workflowId);

  /**
   * Names the spaces a request draft lies in for the documents attached to
   * it, whoever asks: for the attachment service, never for a user request.
   * A draft lies in the space of its process. Its requester reads its
   * documents, so when the requester is not a member of that space, the
   * draft also lies outside it, as the request it becomes does for the
   * attachment service, that requester being the request's creator: a
   * document lying in the drive of a space keeping its documents inside is
   * then refused to the draft as it would be to the request, the draft's own
   * copies of its process's documents included, which lie in that drive
   * whatever space they were copied from.
   *
   * @param draftId the request draft id
   * @return the id of the space of the draft's process, with
   *         {@code AttachmentEntityTypePlugin#OUTSIDE_SPACES} when its
   *         requester is not a member of that space; empty when the draft
   *         doesn't exist or its process lies in no space
   */
  Set<Long> getWorkDraftSpaceIds(long draftId);
}
