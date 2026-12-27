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
import java.util.Collections;
import java.util.List;

import jakarta.persistence.criteria.CommonAbstractCriteria;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.file.services.FileStorageException;
import org.exoplatform.processes.model.*;
import org.exoplatform.processes.plugin.RequestValuesPlugin;
import org.exoplatform.social.core.identity.model.Identity;
import java.util.Collection;
import java.util.Map;
import java.util.Set;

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
   * Reads the categories a user may filter the processes by: those the
   * processes the user sees are filed under. A user sees a process they
   * participate in or may add a request to, and a disabled one only when they
   * manage it.
   *
   * @param userIdentityId the user's identity technical identifier
   * @return the category ids, without duplicates
   * @throws IllegalAccessException when the identity isn't an active user
   */
  default List<Long> getCategoryIds(long userIdentityId) throws IllegalAccessException {
    return Collections.emptyList();
  }

  /**
   * Reads the categories each process is filed under, in one read. It checks
   * no right: the caller reads processes the user already sees.
   *
   * @param workflowIds the process ids
   * @return the category ids by process id; a process filed under none is
   *         absent
   */
  default Map<Long, List<Long>> getCategoryIds(List<Long> workflowIds) {
    return Collections.emptyMap();
  }

  /**
   * Retrieves a workflow by its id, with the user's permissions on it
   *
   * @param id workflow technical identifier
   * @param userIdentityId the user's identity technical identifier, or null for
   *          a read made by the platform itself, whose permissions are all
   *          false
   * @return the {@link WorkFlow}, or null when it doesn't exist
   * @throws IllegalAccessException when the identity isn't an active user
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
   * Creates a process. Its task project is a new one named after it
   * ({@link org.exoplatform.processes.constant.ProjectMode#NEW}, or no mode
   * stated), or the existing one its project id names
   * ({@link org.exoplatform.processes.constant.ProjectMode#EXISTING}), which
   * must be one {@link #listEligibleProjects} returns for its managing space;
   * that project's columns are left as they are.
   *
   * @param workFlow the process to create
   * @param userId the creator's identity id
   * @return the created process
   * @throws IllegalAccessException when the user isn't a processes administrator
   * @throws IllegalArgumentException with the message code
   *           processes.project.notEligible when the existing project cannot
   *           be used
   */
  WorkFlow createWorkFlow(WorkFlow workFlow, long userId) throws IllegalAccessException;

  /**
   * Lists the labels of a task project a process of a space may feed, for the
   * process editor, by id order.
   *
   * @param spaceId the managing space id
   * @param projectId the project id
   * @param userIdentityId the reading user's identity id
   * @return the project's labels
   * @throws ObjectNotFoundException when the space does not exist, or the user
   *           can't see it
   * @throws IllegalAccessException when the user is neither a processes
   *           administrator nor a manager of the space
   * @throws IllegalArgumentException processes.project.notEligible when a
   *           process of the space may not feed the project
   */
  List<WorkFlowLabel> listProjectLabels(String spaceId, long projectId, long userIdentityId) throws ObjectNotFoundException,
                                                                                            IllegalAccessException;

  /**
   * Lists the task projects a process of a space may feed: the projects
   * attached to the space, whose managers hold the space's manager membership
   * and whose managers and participants hold no group membership but the
   * space's, users being allowed, whatever their columns. Each comes with the
   * processes of that space that already feed it.
   *
   * @param spaceId the managing space id
   * @param offset the index of the first project of the page
   * @param limit the page size, 0 for every project
   * @param userIdentityId the reading user's identity id
   * @return the page and the number of eligible projects
   * @throws ObjectNotFoundException when the space does not exist, or the user
   *           can't see it
   * @throws IllegalAccessException when the user is neither a processes
   *           administrator nor a manager of the space
   * @throws IllegalArgumentException processes.projects.invalidPage for a
   *           negative offset or limit
   */
  EligibleProjects listEligibleProjects(String spaceId,
                                        int offset,
                                        int limit,
                                        long userIdentityId) throws ObjectNotFoundException, IllegalAccessException;

  /**
   * Updates a process, which keeps its task project. Moving it to another space
   * is refused while it keeps that project, since the project may be fed by
   * other processes.
   *
   * @param workFlow the process as the client sent it
   * @param userId the editor's identity id
   * @return the updated process
   * @throws IllegalArgumentException processes.project.notEligible for a space
   *           change, processes.space.notFound for a space that does not
   *           exist, or when nothing changed
   * @throws ObjectNotFoundException when the process does not exist, or the user
   *           can't see it
   * @throws IllegalAccessException when the user may not edit it, or may not
   *           move it to the space sent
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

  /**
   * Counts the requests a user created that match a filter, as
   * {@link #getWorks(long, WorkFilter, int, int)} lists them.
   *
   * @param userIdentityId the creator's identity id
   * @param workFilter the filter: status, text and completion
   * @return the count
   * @throws Exception when the Task add-on fails to count
   */
  int countWorks(long userIdentityId, WorkFilter workFilter) throws Exception;

  /**
   * Archives every request of a user that is finished, decided or cancelled,
   * and not archived yet, in one statement whatever their number; their tasks
   * are not touched
   *
   * @param userIdentityId the user's identity id
   * @return how many requests were archived
   * @throws IllegalAccessException when the user isn't an active user
   */
  int archiveFinishedWorks(long userIdentityId) throws IllegalAccessException;

  /**
   * Counts the open requests of the processes of a page, in one query, for
   * those that show it to the user they were read for
   * ({@code WorkFlow#canShowPending})
   *
   * @param workFlows the processes, read for the user
   * @return the count of each process that shows it, by process id
   */
  Map<Long, Long> countOpenRequests(List<WorkFlow> workFlows);

  /**
   * Counts the requests left outside their process's task project by a move
   * that stopped, for the processes the user they were read for can edit: one
   * query finds the stopped moves, usually none, then one counts the requests
   * of each.
   *
   * @param workFlows the processes, read for the user
   * @return the count of each process whose move is stopped, by process id
   */
  Map<Long, Long> countStoppedMoveRequests(List<WorkFlow> workFlows);

  /**
   * Reads the first process feeding a task project.
   *
   * @param projectId the task project id
   * @return the process of lowest id feeding it, or null when none does
   * @deprecated a task project may now be fed by several processes: read the
   *             process of a request from its request record instead. Since
   *             7.3.0.50, for removal.
   */
  @Deprecated(since = "7.3.0.50", forRemoval = true)
  WorkFlow getWorkFlowByProjectId(long projectId);

  /**
   * Creates a request, from a new work object or from an existing draft, in
   * the stored task project of the process its {@code workFlowId}
   * names, whatever project id it carries, and records it as a request of
   * that process. Its task is named by the fixed rule « Process name -
   * yyyy/MM/dd - Requester name », whatever title the work carries.
   *
   * @param work the request
   * @param userId the requester's identity id
   * @return the created request
   * @throws IllegalAccessException when the user sees the process and can't
   *           add a request to it, or, as a SpaceSecurityRefusedException whose
   *           message is the refusal's code, when a document of the draft would
   *           leave the space that keeps it inside
   * @throws ObjectNotFoundException when the process or the draft does not
   *           exist, the user can't see the process, or the draft is another
   *           user's
   * @throws IllegalArgumentException processes.request.workflowRequired when no
   *           process is named, processes.request.draftMismatch when the draft
   *           is of another process
   */
  default Work createWork(Work work, long userId) throws IllegalAccessException, ObjectNotFoundException {
    return createWork(work, userId, null);
  }

  /**
   * Creates a request, its task named by the fixed rule « Process name -
   * yyyy/MM/dd - Requester name », followed by « - agent title » when one is
   * given; the title of the given work is ignored. Only the AI agent's tool
   * gives an agent title: every other channel calls
   * {@link #createWork(Work, long)}.
   *
   * @param work the request
   * @param userId the requester's identity id
   * @param agentTitle the title the AI agent sent, or null
   * @return the created request
   * @throws IllegalAccessException when the user sees the process and can't
   *           add a request to it, or, as a SpaceSecurityRefusedException whose
   *           message is the refusal's code, when a document of the draft would
   *           leave the space that keeps it inside
   * @throws ObjectNotFoundException when the process or the draft does not
   *           exist, the user can't see the process, or the draft is another
   *           user's
   * @throws IllegalArgumentException processes.request.workflowRequired when no
   *           process is named, processes.request.draftMismatch when the draft
   *           is of another process
   */
  Work createWork(Work work, long userId, String agentTitle) throws IllegalAccessException, ObjectNotFoundException;

  /**
   * Updates a request, its task staying in the project it is in, when the user
   * may decide it: a manager of that project, or a processes administrator
   *
   * @param work the request to save
   * @param userId the user identity id
   * @return the saved request
   * @throws IllegalArgumentException when the request is null, has no id or
   *           changes nothing, or with the code
   *           {@code processes.request.closed} when it was closed since
   * @throws org.exoplatform.processes.exception.RequestBusyException when
   *           another change holds the request
   * @throws ObjectNotFoundException when the request does not exist, the task
   *           isn't a request of a process, or the user is neither its requester
   *           nor a manager of its project
   * @throws IllegalAccessException when the user is the request's requester and
   *           may not decide it
   */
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
   * Counts every task of a task project, without any permission check.
   *
   * @param projectId Tasks project id
   * @param isCompleted filter by completed and uncompleted tasks
   * @return Filtered tasks count
   * @throws Exception when the tasks can't be counted
   * @deprecated use {@link #countWorksByWorkflow(Long, Boolean, long)}
   *             instead, which checks the user's permission. Since 7.3.0, for
   *             removal.
   */
  @Deprecated(forRemoval = true)
  int countWorksByWorkflow(Long projectId, Boolean isCompleted) throws Exception;

  /**
   * Counts the requests of every process feeding a task project, never the
   * tasks created in Tasks, for a user who can see the project's process and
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
   * Deletes a request, its task then its record, when the user may decide it:
   * a manager of the project its task is in, or a processes administrator. Its
   * requester cancels or archives it instead
   *
   * @param workId Work id
   * @param userIdentityId user identity id
   * @throws ObjectNotFoundException when the request does not exist, the task
   *           isn't a request of a process, or the user is neither its requester
   *           nor a manager of its project
   * @throws IllegalAccessException when the user is the request's requester and
   *           may not decide it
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
   * Completes or reopens the task of a request, when the user manages the
   * project it is in: a manager decides a request by completing it, the column
   * it sits in wording the outcome. A requester who doesn't manage that project is
   * refused: they cancel with {@link #cancelWork(long, long)} and archive with
   * {@link #archiveWork(long, boolean, long)}.
   *
   * @param workId work id
   * @param completed work completed property, can be true or false
   * @param userIdentityId user identity id
   * @return {@link Work}
   * @throws IllegalArgumentException with the code
   *           {@code processes.request.closed} when a request to complete is
   *           already closed
   * @throws org.exoplatform.processes.exception.RequestBusyException when
   *           another change holds the request
   * @throws ObjectNotFoundException when the request does not exist, the task
   *           isn't a request of a process, or the user is neither its requester
   *           nor a manager of its project
   * @throws IllegalAccessException when the user is the request's requester and
   *           may not decide it
   */
  Work updateWorkCompleted(Long workId, boolean completed, long userIdentityId) throws ObjectNotFoundException,
                                                                                IllegalAccessException;

  /**
   * Cancels a pending request, when the user is its requester: its task is
   * completed, its column left as it is, and its record says cancelled, both or
   * neither; its managers are then notified. An already cancelled request is
   * returned as it is.
   *
   * @param workId the request's task id
   * @param userIdentityId the user's identity id
   * @return the cancelled request
   * @throws ObjectNotFoundException when the request does not exist, the task
   *           isn't a request of a process, or the user is neither its requester
   *           nor a manager of its project
   * @throws IllegalAccessException when the user manages the request's project
   *           and isn't its requester
   * @throws IllegalArgumentException with the code
   *           {@code processes.request.closed} when the request is closed
   * @throws org.exoplatform.processes.exception.RequestBusyException when
   *           another change holds the request
   */
  Work cancelWork(long workId, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException;

  /**
   * Archives or restores a request in its requester's « My requests », when
   * the user is its requester: only its record's flag changes, never its
   * task. Only a finished request (decided or cancelled) is archived.
   *
   * @param workId the request's task id
   * @param archived true to archive, false to restore
   * @param userIdentityId the user's identity id
   * @return the request
   * @throws ObjectNotFoundException when the request does not exist, the task
   *           isn't a request of a process, or the user is neither its requester
   *           nor a manager of its project
   * @throws IllegalAccessException when the user manages the request's project
   *           and isn't its requester, or the request to archive is pending
   */
  Work archiveWork(long workId, boolean archived, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException;

  /**
   * Reacts to the reopening of a task, in Tasks or in processes: a request
   * whose task is not completed any more is pending again, so its record's
   * cancelled and archived flags are cleared. A task that is no request, or
   * a request with neither flag, is left as it is. It is the platform's own
   * call, for Task's update listener: it checks no user's right, so no user
   * path may call it.
   *
   * @param taskId the reopened task's id
   */
  void requestTaskReopened(long taskId);

  /**
   * Reacts to the completion of a task, in Tasks or in processes, otherwise
   * than by its request's own cancel: a cancelled mark left on the request's
   * record by a cancel interrupted before its task's completion is cleared,
   * so the completion reads as the manager's decision, never as a cancel. A
   * task that is no request, a request without the mark, or the completion a
   * cancel runs on this thread is left as it is. A failure to clear it is
   * logged, never thrown: the clear is a write of its own after Task's
   * commit, so a stop or a failed write between the two leaves the request
   * reading cancelled until its task is reopened. It is the platform's own
   * call, for Task's update
   * listener: it checks no user's right, so no user path may call it.
   *
   * @param taskId the completed task's id
   */
  void requestTaskCompleted(long taskId);

  /**
   * Creates a work draft
   *
   * @param work Work draft object
   * @param userId user identity
   * @return {@link Work}
   * @throws IllegalArgumentException
   * @throws ObjectNotFoundException when the draft's process doesn't exist
   * @throws IllegalAccessException when the user can't add a request to the
   *           draft's process
   */
  Work createWorkDraft(Work work, long userId) throws IllegalArgumentException, ObjectNotFoundException, IllegalAccessException;

  /**
   * Updates a work draft
   *
   * @param work Work draft object
   * @param userId user identity
   * @return {@link Work}
   * @throws ObjectNotFoundException when the draft doesn't exist, or it is
   *           another user's
   * @throws IllegalArgumentException
   * @throws IllegalAccessException when the user isn't active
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
   * @throws ObjectNotFoundException when the draft doesn't exist,
   *           or it is another user's
   * @throws IllegalAccessException when the user isn't active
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
   * @throws IllegalAccessException when the identity isn't an active user
   * @throws FileStorageException
   * @throws IOException
   */
  IllustrativeAttachment getWorkFlowIllustration(long workflowId, long userIdentityId) throws ObjectNotFoundException,
                                                                                       IllegalAccessException,
                                                                                       FileStorageException,
                                                                                       IOException;

  /**
   * Reads the process a task was created for, from its request record. It is
   * the platform's own read, with no user's permission: a caller that serves
   * a user checks that user's rights on what it returns.
   *
   * @param taskId the task id
   * @return the id of the process whose request the task is, or null when the
   *         task is no request
   */
  Long getRequestWorkFlowId(long taskId);

  /**
   * Reads the processes of the tasks that are requests, one query per page of
   * {@code 1000} task ids. It is the platform's own read, with no user's permission: a caller that serves a user checks first that
   * user's right on the process with {@link #getWorkFlow(long, Long)} given the user's identity id, and never
   * returns its answer to a client as it is.
   *
   * @param taskIds the task ids
   * @return task id → process id, for the tasks that are requests
   */
  Map<Long, Long> getRequestWorkFlowIds(Collection<Long> taskIds);

  /**
   * Reads one page of the tasks of a process's requests that still exist, by
   * ascending id. It is the platform's own read, with no user's permission: a caller that serves a user checks first that
   * user's right on the process with {@link #getWorkFlow(long, Long)} given the user's identity id, and never
   * returns its answer to a client as it is.
   *
   * @param workFlowId the process id
   * @param afterTaskId the last task id of the previous page, or null for the
   *          first page
   * @param limit the page size, strictly positive
   * @return the task ids of the page, ascending
   */
  List<Long> getRequestTaskIds(long workFlowId, Long afterTaskId, int limit);

  /**
   * Reads the task projects that hold the requests of a process, in one query:
   * the current projects of its request tasks, which may differ from the
   * process's stored project when a request was moved. It is the platform's own read, with no user's permission: a caller that serves a user checks first that
   * user's right on the process with {@link #getWorkFlow(long, Long)} given the user's identity id, and never
   * returns its answer to a client as it is.
   *
   * @param workFlowId the process id
   * @return the distinct project ids
   */
  Set<Long> getRequestProjectIds(long workFlowId);

  /**
   * Counts the requests of a process whose task still exists. It is the platform's own read, with no user's permission: a caller that serves a user checks first that
   * user's right on the process with {@link #getWorkFlow(long, Long)} given the user's identity id, and never
   * returns its answer to a client as it is.
   *
   * @param workFlowId the process id
   * @return the number of request tasks of the process
   */
  long countRequests(long workFlowId);

  /**
   * Counts the requests of a process, open, completed or all, whatever project
   * their task is in, for a user who can see the process and who is a member
   * of the space owning its project, or a space super manager, as
   * {@link #countWorksByWorkflow(Long, Boolean, long)} checks.
   *
   * @param workFlowId the process id
   * @param completed true to count the completed requests, false the open
   *          ones, null to count them all
   * @param userIdentityId the identity id of the user asking
   * @return the number of request tasks of the process in that state
   * @throws ObjectNotFoundException when the process does not exist, the user
   *           can't see it, or isn't a member of its project's space nor a
   *           space super manager
   * @throws IllegalAccessException when the identity isn't an active user
   */
  long countRequests(long workFlowId, Boolean completed, long userIdentityId) throws ObjectNotFoundException,
                                                                             IllegalAccessException;

  /**
   * Lists the documents a process asks its requesters to fill in: its own
   * documents, which each request's draft receives a copy of. A user who may
   * make a request on the process, or see it, gets them whatever their right
   * on the process's own files, which a requester outside the managing space
   * may not read: the request drawer tells the draft's copies by them.
   *
   * @param workFlowId the process id
   * @param userIdentityId the identity id of the user asking
   * @return the process's documents
   * @throws ObjectNotFoundException when the process does not exist, or the
   *           user may neither make a request on it nor see it
   * @throws IllegalAccessException when the attachment service refuses the
   *           user the process's documents, which it declares and does not
   *           throw at this version
   */
  List<org.exoplatform.services.attachments.model.Attachment> getDocumentsToFill(long workFlowId,
                                                                               long userIdentityId) throws ObjectNotFoundException,
                                                                                                    IllegalAccessException;

  /**
   * Reads the space that manages a process: its stored space when it still
   * exists, else the first space that manages its task project. It is the platform's own read, with no user's permission: a caller that serves a user checks first that
   * user's right on the process with {@link #getWorkFlow(long, Long)} given the user's identity id, and never
   * returns its answer to a client as it is.
   *
   * @param workFlowId the process id
   * @return the space id, or null when the process does not exist or no space
   *         manages it
   */
  Long getManagingSpaceId(long workFlowId);

  /**
   * Reads the forms of a process's task project that its requesters fill when
   * they create a request, as the process's editor chose them. It is the
   * platform's own read, with no user's permission: a caller that serves a
   * user checks first that user's right on the process with
   * {@link #getWorkFlow(long, Long)} given the user's identity id, and never
   * returns its answer to a client as it is.
   *
   * @param workFlowId the process id
   * @return the form ids, in id order; empty when the process does not exist
   *         or its requesters fill none of its project's forms
   */
  List<Long> getRequesterFormIds(long workFlowId);

  /**
   * Builds the restriction of a task query to the tasks that are requests of
   * some processes: an EXISTS on their request records, correlated by the task
   * id. It only narrows a query, and must stay out of any OR that would widen
   * it. It is the platform's own read, with no user's permission: a caller that serves a user checks first that
   * user's right on the process with {@link #getWorkFlow(long, Long)} given the user's identity id, and never
   * returns its answer to a client as it is.
   *
   * @param cb the criteria builder of the query
   * @param query the query, to create the subquery from
   * @param taskId the task id expression of the query
   * @param workFlowIds the process ids
   * @return the restriction; one that no task meets when no process is given
   */
  Predicate requestOf(CriteriaBuilder cb, CommonAbstractCriteria query, Expression<Long> taskId, Collection<Long> workFlowIds);

  /**
   * Lists the requests awaiting a decision that a user can take as a manager:
   * those whose task is not completed, whatever its column, in the projects the
   * user manages, by the rule of {@code ProjectDto#canEdit}, a project the task
   * was moved to by hand included; or in any project for a processes
   * administrator
   *
   * @param userIdentityId the user identity id
   * @param limit the most requests to return
   * @return the requests, the most recent first, each with the id of the
   *         process that created it
   * @throws Exception when the user isn't an active user, or the tasks can't
   *           be read
   */
  List<Work> getPendingRequests(long userIdentityId, int limit) throws Exception; // NOSONAR Task's query declares it

  /**
   * Reads the open requests that wait for a user's decision: those given to
   * them, as assignee or coworker, in any process, then those given to nobody
   * in the task projects they manage. A processes administrator gets the same
   * ones, not every request of the platform. A request given to someone else
   * is left out, even in a project the user manages.
   *
   * @param userIdentityId the user identity id
   * @return the requests, each once, the given ones first, the most recent
   *         first in each part
   * @throws IllegalAccessException when the user isn't an active user
   */
  List<RequestToDecide> getRequestsToDecide(long userIdentityId) throws IllegalAccessException;

  /**
   * Reads the stored titles of processes, in one query
   *
   * @param workFlowIds the process ids
   * @return the title of each process that exists, by process id
   */
  Map<Long, String> getWorkFlowTitles(Collection<Long> workFlowIds);

  /**
   * Registers the plugin that checks and writes the values a request carries
   * and the form of a process. At most one is registered: a second
   * registration replaces the first.
   *
   * @param plugin the plugin to register
   */
  void addRequestValuesPlugin(RequestValuesPlugin plugin);

  /**
   * Reads one of the user's own request drafts.
   *
   * @param draftId the draft id
   * @param userIdentityId the user's identity id
   * @return the draft
   * @throws ObjectNotFoundException when no such draft exists,
   *           or it is another user's
   * @throws IllegalAccessException when the user isn't active
   */
  Work getWorkDraft(long draftId, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException;

  /**
   * Reads the process of a request draft. It is the platform's own read, with no user's permission: a caller that serves a user checks that the
   * draft's owner is that user ({@link #getWorkDraft(long, long)}, or the owner id against the viewer), never only
   * the user's right on the process, which would show one requester's drafts to every user who may add a request
   * to it.
   *
   * @param draftId the draft id
   * @return the process id, or null when no such draft exists
   */
  Long getWorkDraftWorkFlowId(long draftId);

  /**
   * Reads the owner of a request draft. It is the platform's own read, with no user's permission: a caller that serves a user checks that the
   * draft's owner is that user ({@link #getWorkDraft(long, long)}, or the owner id against the viewer), never only
   * the user's right on the process, which would show one requester's drafts to every user who may add a request
   * to it.
   *
   * @param draftId the draft id
   * @return the owner's identity id, or null when no such draft exists
   */
  Long getWorkDraftOwnerId(long draftId);

  /**
   * Reads what describes some request drafts, one query per page of
   * {@code 1000} ids. It is the platform's own read, with no user's permission: a caller that serves a user checks that the
   * draft's owner is that user ({@link #getWorkDraft(long, long)}, or the owner id against the viewer), never only
   * the user's right on the process, which would show one requester's drafts to every user who may add a request
   * to it.
   *
   * @param draftIds the draft ids
   * @return draft id → its owner, process, title and dates, for the ids that
   *         are drafts
   */
  Map<Long, WorkDraftRef> getWorkDraftRefs(Collection<Long> draftIds);

  /**
   * Reads one page of a process's draft ids, by ascending id. It is the platform's own read, with no user's permission: a caller that serves a user checks that the
   * draft's owner is that user ({@link #getWorkDraft(long, long)}, or the owner id against the viewer), never only
   * the user's right on the process, which would show one requester's drafts to every user who may add a request
   * to it.
   *
   * @param workFlowId the process id
   * @param afterDraftId the last id of the previous page, or null for the
   *          first page
   * @param limit the page size, strictly positive
   * @return the draft ids of the page
   */
  List<Long> getWorkDraftIds(long workFlowId, Long afterDraftId, int limit);

  /**
   * Counts a process's drafts. It is the platform's own read, with no user's permission: a caller that serves a user checks that the
   * draft's owner is that user ({@link #getWorkDraft(long, long)}, or the owner id against the viewer), never only
   * the user's right on the process, which would show one requester's drafts to every user who may add a request
   * to it.
   *
   * @param workFlowId the process id
   * @return the number of drafts
   */
  long countWorkDrafts(long workFlowId);

  /**
   * Reads the forms bound to a process itself, for a user who can edit it.
   *
   * @param workFlowId the process id
   * @param userIdentityId the user's identity id
   * @return the ids of the process's own forms, empty when it has none or when
   *         no add-on registered a request values plugin
   * @throws ObjectNotFoundException when the process does not exist
   * @throws IllegalAccessException when the user may not edit the process
   */
  List<Long> getProcessFormIds(long workFlowId, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException;

  /**
   * Unregisters a plugin registered by
   * {@link #addRequestValuesPlugin(RequestValuesPlugin)}. A plugin that is not
   * the registered one leaves the registration as it is.
   *
   * @param plugin the plugin to unregister
   */
  void removeRequestValuesPlugin(RequestValuesPlugin plugin);
}
