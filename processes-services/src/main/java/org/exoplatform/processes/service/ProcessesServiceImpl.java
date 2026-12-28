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
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.file.services.FileStorageException;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.model.*;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.storage.ProcessesStorage;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.service.AttachmentEntityTypePlugin;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;

public class ProcessesServiceImpl implements ProcessesService {

  /** Largest process illustration stored, in decoded bytes */
  static final long                MAX_ILLUSTRATION_SIZE = 1024L * 1024L;

  private static final String      STATUS_CANCELED       = "Canceled";

  private static final Set<String> PENDING_STATUSES      = Set.of("Request", "RequestInProgress");

  private static final Set<String> DECIDED_STATUSES      = Set.of("Validated", "Refused");

  private static final String      BASE64_DATA_PREFIX    = "base64,";

  /** The message code of a process created without its requester list */
  private static final String      REQUESTERS_MANDATORY  = "processes.workflow.requestsCreators.mandatory";

  private final ProcessesStorage processesStorage;

  private final ProjectService   projectService;

  private final IdentityManager  identityManager;

  private final UserACL          userACL;

  private final SpaceService     spaceService;

  private final ProcessesAttachmentService processesAttachmentService;

  public ProcessesServiceImpl(ProcessesStorage processesStorage,
                              ProjectService projectService,
                              IdentityManager identityManager,
                              UserACL userACL,
                              SpaceService spaceService,
                              ProcessesAttachmentService processesAttachmentService) {
    this.processesStorage = processesStorage;
    this.projectService = projectService;
    this.identityManager = identityManager;
    this.userACL = userACL;
    this.spaceService = spaceService;
    this.processesAttachmentService = processesAttachmentService;
  }

  @Override
  public List<WorkFlow> getWorkFlows(ProcessesFilter filter,
                                     int offset,
                                     int limit,
                                     long userIdentityId) throws IllegalAccessException {
    // Only an active user lists processes
    getAclIdentity(userIdentityId);
    return processesStorage.findWorkFlows(filter, userIdentityId, offset, limit);
  }

  @Override
  public int countWorkFlows(ProcessesFilter filter, long userIdentityId) throws IllegalAccessException {
    return processesStorage.countWorkFlows(filter);
  }

  @Override
  public WorkFlow getWorkFlow(long id, Long userIdentityId) throws IllegalAccessException {
    if (userIdentityId == null) {
      // The platform's own read, for no user: every permission flag is false
      return processesStorage.getWorkFlowById(id, null);
    }
    getAclIdentity(userIdentityId);
    WorkFlow workFlow = processesStorage.getWorkFlowById(id, userIdentityId);
    if (workFlow != null) {
      checkCanSee(workFlow, id, userIdentityId);
    }
    return workFlow;
  }

  @Override
  public boolean isProcessesAdministrator(long userIdentityId) throws IllegalAccessException {
    return isProcessesAdministrator(getAclIdentity(userIdentityId));
  }

  @Override
  public WorkFlow createWorkFlow(WorkFlow workFlow, long userId) throws IllegalAccessException {
    if (workFlow == null) {
      throw new IllegalArgumentException("workFlow is mandatory");
    }
    if (workFlow.getId() != 0) {
      throw new IllegalArgumentException("workFlow id must be equal to 0");
    }
    if (!isProcessesAdministrator(getAclIdentity(userId))) {
      throw new IllegalAccessException("User " + userId + " isn't allowed to create a process");
    }
    checkIllustration(workFlow.getIllustrativeAttachment());
    if (workFlow.getRequestsCreators() == null) {
      // Refused before anything is written: the process's project included
      throw new IllegalArgumentException(REQUESTERS_MANDATORY);
    }
    // A new process always gets its own project and illustration file, never
    // existing ones the client names
    workFlow.setProjectId(0);
    if (workFlow.getIllustrativeAttachment() != null) {
      workFlow.getIllustrativeAttachment().setId(null);
    }
    Attachment[] attachments = processesAttachmentService.selectProcessAttachments(userId, 0, 0, workFlow.getAttachments());
    // Refused before anything is saved, against the requester entries the save stores
    processesAttachmentService.checkProcessAttachments(userId,
                                                       0,
                                                       0,
                                                       workFlow.getSpaceId(),
                                                       ProcessesUtils.getRequesterEntries(spaceService,
                                                                                          workFlow.getRequestsCreators()),
                                                       attachments);
    workFlow.setAttachments(attachments);
    return processesStorage.saveWorkFlow(workFlow, userId);
  }

  @Override
  public WorkFlow updateWorkFlow(WorkFlow workFlow,
                                 long userId) throws IllegalArgumentException, ObjectNotFoundException, IllegalAccessException {
    if (workFlow == null) {
      throw new IllegalArgumentException("Workflow Type is mandatory");
    }
    if (workFlow.getId() == 0) {
      throw new IllegalArgumentException("workflow type id must not be equal to 0");
    }
    WorkFlow oldWorkFlow = processesStorage.getWorkFlowById(workFlow.getId(), userId);
    if (oldWorkFlow == null) {
      throw new ObjectNotFoundException("oldWorkFlow is not exist");
    }
    if (oldWorkFlow.getAcl() == null || !oldWorkFlow.getAcl().isCanEdit()) {
      throw new IllegalAccessException("User " + userId + " isn't allowed to update the process " + workFlow.getId());
    }
    checkSpaceMove(oldWorkFlow, workFlow.getSpaceId(), userId);
    checkIllustration(workFlow.getIllustrativeAttachment());
    // The process keeps its project and its creation data, whatever the client sent
    workFlow.setProjectId(oldWorkFlow.getProjectId());
    workFlow.setCreatorId(oldWorkFlow.getCreatorId());
    workFlow.setCreatedDate(oldWorkFlow.getCreatedDate());
    // The illustration sent is kept, replaced or removed, but always as the
    // stored file: the client never names another one
    IllustrativeAttachment storedIllustration = oldWorkFlow.getIllustrativeAttachment();
    if (workFlow.getIllustrativeAttachment() != null) {
      workFlow.getIllustrativeAttachment().setId(storedIllustration == null ? null : storedIllustration.getId());
    }
    if (oldWorkFlow.equals(workFlow)) {
      throw new IllegalArgumentException("there are no changes to save");
    }
    Attachment[] attachments = processesAttachmentService.selectProcessAttachments(userId,
                                                                                   workFlow.getId(),
                                                                                   oldWorkFlow.getProjectId(),
                                                                                   workFlow.getAttachments());
    // Every document the process will hold, those already linked included, against
    // the space it will be in and the requester entries the save stores: the stored
    // ones when the update sends no requester list
    Set<String> requesterEntries = workFlow.getRequestsCreators() == null ? oldWorkFlow.getManager()
                                                                          : ProcessesUtils.getRequesterEntries(spaceService,
                                                                                                               workFlow.getRequestsCreators());
    processesAttachmentService.checkProcessAttachments(userId,
                                                       workFlow.getId(),
                                                       oldWorkFlow.getProjectId(),
                                                       workFlow.getSpaceId(),
                                                       requesterEntries,
                                                       attachments);
    workFlow.setAttachments(attachments);
    return processesStorage.saveWorkFlow(workFlow, userId);
  }

  @Override
  public List<Work> getWorks(long userIdentityId, WorkFilter workFilter, int offset, int limit) throws Exception {

    return processesStorage.getWorks(userIdentityId, workFilter, offset, limit);
  }

  @Override
  public WorkFlow getWorkFlowByProjectId(long projectId) {
    return processesStorage.getWorkFlowByProjectId(projectId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Work createWork(Work work, long userId) throws IllegalAccessException, ObjectNotFoundException {
    if (work == null) {
      throw new IllegalArgumentException("work is mandatory");
    }
    if (work.getId() != 0) {
      throw new IllegalArgumentException("work id must be equal to 0");
    }
    WorkFlow workFlow = checkCanAddRequest(getWorkFlowIdByProjectId(work.getProjectId()), userId);
    if (!workFlow.isEnabled()) {
      throw new IllegalArgumentException("Workflow is disabled");
    }
    if (work.getDraftId() != null) {
      Work draft = getOwnWorkDraft(work.getDraftId(), userId);
      if (draft.getWorkFlow() == null || draft.getWorkFlow().getId() != workFlow.getId()) {
        throw new IllegalArgumentException("The request draft " + work.getDraftId() + " isn't a draft of the process "
            + workFlow.getId());
      }
      // The request takes its draft's stored attachments, never the ones the client names,
      // those its requester may take now: one that would leave its space refuses it
      List<Attachment> selectedAttachments = processesAttachmentService.selectRequestAttachments(userId,
                                                                                                 work.getDraftId(),
                                                                                                 workFlow.getId(),
                                                                                                 workFlow.getProjectId(),
                                                                                                 work.getAttachments());
      List<SkippedAttachment> skippedAttachments = new ArrayList<>();
      // Asked before the documents are decided: a setting turned on in between leaves the request the plain link, which
      // refuses, never a document of the process taken as the requester's own
      work.setOfOutsideRequester(processesAttachmentService.isOutsideRequester(userId, workFlow.getProjectId()));
      work.setAttachments(processesAttachmentService.checkRequestAttachments(userId,
                                                                             work.getDraftId(),
                                                                             workFlow.getId(),
                                                                             workFlow.getProjectId(),
                                                                             selectedAttachments,
                                                                             processesStorage.getWorkDraftCopyOrigins(work.getDraftId()),
                                                                             skippedAttachments));
      Work request = processesStorage.saveWork(work, userId);
      if (request != null) {
        if (request.getSkippedAttachments() != null) {
          skippedAttachments.addAll(request.getSkippedAttachments());
        }
        request.setSkippedAttachments(skippedAttachments);
      }
      return request;
    }
    return processesStorage.saveWork(work, userId);
  }

  @Override
  public Work updateWork(Work work,
                         long userId) throws IllegalArgumentException, ObjectNotFoundException, IllegalAccessException {
    if (work == null) {
      throw new IllegalArgumentException("Work is mandatory");
    }
    if (work.getId() == 0) {
      throw new IllegalArgumentException("work id must not be equal to 0");
    }
    Work oldWork = getManageableWork(work.getId(), userId);
    // The request stays in its process project, whatever the client sent
    work.setProjectId(oldWork.getProjectId());
    if (!checkRequesterChange(oldWork, work.getStatus(), work.isCompleted(), userId)) {
      // A requester who doesn't manage the process only cancels: the content stays
      work.setTitle(oldWork.getTitle());
      work.setDescription(oldWork.getDescription());
    }
    if (oldWork.equals(work)) {
      throw new IllegalArgumentException("there are no changes to save");
    }
    return processesStorage.saveWork(work, userId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @Deprecated(forRemoval = true)
  public void deleteWorkflowById(Long workflowId) {
    this.processesStorage.deleteWorkflowById(workflowId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void deleteWorkflowById(Long workflowId, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException {
    if (workflowId == null) {
      throw new IllegalArgumentException("Workflow id is mandatory");
    }
    WorkFlow workFlow = processesStorage.getWorkFlowById(workflowId, userIdentityId);
    if (workFlow == null) {
      throw new ObjectNotFoundException("Workflow " + workflowId + " not found");
    }
    if (workFlow.getAcl() == null || !workFlow.getAcl().isCanDelete()) {
      throw new IllegalAccessException("User " + userIdentityId + " isn't allowed to delete the process " + workflowId);
    }
    this.processesStorage.deleteWorkflowById(workflowId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public int countWorksByWorkflow(Long projectId, Boolean isCompleted) throws Exception {
    if (projectId == null) {
      throw new IllegalArgumentException("Project Id is mandatory");
    }
    if (isCompleted == null) {
      throw new IllegalArgumentException("isCompleted should not be null");
    }
    return processesStorage.countWorksByWorkflow(projectId, isCompleted);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public int countWorksByWorkflow(Long projectId, Boolean isCompleted, long userIdentityId) throws Exception {
    if (projectId == null) {
      throw new IllegalArgumentException("Project Id is mandatory");
    }
    if (isCompleted == null) {
      throw new IllegalArgumentException("isCompleted should not be null");
    }
    org.exoplatform.services.security.Identity aclIdentity = getAclIdentity(userIdentityId);
    WorkFlow workFlow = processesStorage.getWorkFlowById(getWorkFlowIdByProjectId(projectId), userIdentityId);
    if (workFlow == null) {
      throw new ObjectNotFoundException("No process found for project " + projectId);
    }
    try {
      checkCanSee(workFlow, workFlow.getId(), userIdentityId);
    } catch (IllegalAccessException e) {
      // A process the user can't see is answered as a missing one
      throw new ObjectNotFoundException("No process found for project " + projectId);
    }
    if (!canShowPending(projectId, aclIdentity.getUserId())) {
      // The counts are shown on the process card only (canShowPending): to
      // the members of the space owning the process's project, and to the
      // space super managers
      throw new ObjectNotFoundException("No process found for project " + projectId);
    }
    return processesStorage.countWorksByWorkflow(projectId, isCompleted);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @Deprecated(forRemoval = true)
  public void deleteWorkById(Long workId) {
    if (workId == null) {
      throw new IllegalArgumentException("Work Id is mandatory");
    }
    processesStorage.deleteWorkById(workId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void deleteWorkById(Long workId, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException {
    if (workId == null) {
      throw new IllegalArgumentException("Work Id is mandatory");
    }
    getManageableWork(workId, userIdentityId);
    processesStorage.deleteWorkById(workId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @Deprecated(forRemoval = true)
  public Work updateWorkCompleted(Long workId, boolean completed) {
    if (workId == null) {
      throw new IllegalArgumentException("Work id is mandatory");
    }
    return processesStorage.updateWorkCompleted(workId, completed);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Work updateWorkCompleted(Long workId, boolean completed, long userIdentityId) throws ObjectNotFoundException,
                                                                                       IllegalAccessException {
    if (workId == null) {
      throw new IllegalArgumentException("Work id is mandatory");
    }
    Work work = getManageableWork(workId, userIdentityId);
    checkRequesterChange(work, work.getStatus(), completed, userIdentityId);
    return processesStorage.updateWorkCompleted(workId, completed);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Work createWorkDraft(Work work, long userId) throws IllegalArgumentException,
                                                      ObjectNotFoundException,
                                                      IllegalAccessException {
    if (work == null) {
      throw new IllegalArgumentException("WorkDraft is mandatory");
    }
    if (work.getId() != 0) {
      throw new IllegalArgumentException("WorkDraft id must be equal to 0");
    }
    if (work.getWorkFlow() == null) {
      throw new IllegalArgumentException("WorkDraft workflow is mandatory");
    }
    // The draft is attached to the stored process, never to the one the client sent
    WorkFlow workFlow = checkCanAddRequest(work.getWorkFlow().getId(), userId);
    work.setWorkFlow(workFlow);
    // It copies the process's attachments its requester may take, never a list
    // the client sends; one that would leave its space refuses it
    List<SkippedAttachment> skippedAttachments = new ArrayList<>();
    work.setAttachments(processesAttachmentService.selectDraftAttachments(userId,
                                                                          workFlow.getId(),
                                                                          workFlow.getProjectId(),
                                                                          skippedAttachments));
    Work draft = processesStorage.saveWorkDraft(work, userId);
    if (draft != null) {
      draft.setSkippedAttachments(skippedAttachments);
    }
    return draft;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Work updateWorkDraft(Work work, long userId) throws IllegalArgumentException,
                                                      ObjectNotFoundException,
                                                      IllegalAccessException {
    if (work == null) {
      throw new IllegalArgumentException("WorkDraft Type is mandatory");
    }
    if (work.getId() == 0) {
      throw new IllegalArgumentException("WorkDraft type id must not be equal to 0");
    }

    Work oldWork = getOwnWorkDraft(work.getId(), userId);
    // The draft keeps its creator and its process, whatever the client sent
    work.setCreatorId(oldWork.getCreatorId());
    work.setWorkFlow(oldWork.getWorkFlow());
    if (oldWork.equals(work)) {
      throw new IllegalArgumentException("there are no changes to save");
    }
    return processesStorage.saveWorkDraft(work, userId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public List<Work> getWorkDrafts(long userIdentityId, WorkFilter workFilter, int offset, int limit) {
    return processesStorage.findAllWorkDraftsByUser(workFilter, offset, limit, userIdentityId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @Deprecated(forRemoval = true)
  public void deleteWorkDraftById(Long draftId) {
    if (draftId == null) {
      throw new IllegalArgumentException("WorkDraft id is mandatory");
    }
    processesStorage.deleteWorkDraftById(draftId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void deleteWorkDraftById(Long draftId, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException {
    if (draftId == null) {
      throw new IllegalArgumentException("WorkDraft id is mandatory");
    }
    getOwnWorkDraft(draftId, userIdentityId);
    processesStorage.deleteWorkDraftById(draftId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @Deprecated(forRemoval = true)
  public List<WorkStatus> getAvailableWorkStatuses() {
    return processesStorage.getAvailableWorkStatuses();
  }

  @Override
  public List<WorkStatus> getAvailableWorkStatuses(long userIdentityId) throws IllegalAccessException {
    getAclIdentity(userIdentityId);
    return processesStorage.getAvailableWorkStatuses(userIdentityId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Work getWorkById(long userIdentityId, Long workId) {
    if (workId == null) {
      throw new IllegalArgumentException("Work id is mandatory");
    }
    return processesStorage.getWorkById(userIdentityId, workId);
  }

  @Override
  public Work getWorkById(long workId) {
    return processesStorage.getWorkById(workId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public IllustrativeAttachment getIllustrationImageById(Long illustrationId) throws FileStorageException,
                                                                              ObjectNotFoundException,
                                                                              IOException {
    if (illustrationId == null) {
      throw new IllegalArgumentException("IllustrationId id is mandatory");
    }
    return processesStorage.getIllustrationImageById(illustrationId);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public IllustrativeAttachment getWorkFlowIllustration(long workflowId, long userIdentityId) throws ObjectNotFoundException,
                                                                                              IllegalAccessException,
                                                                                              FileStorageException,
                                                                                              IOException {
    getAclIdentity(userIdentityId);
    WorkFlow workFlow = processesStorage.getWorkFlowById(workflowId, userIdentityId);
    if (workFlow == null) {
      throw new ObjectNotFoundException("Workflow " + workflowId + " not found");
    }
    checkCanSee(workFlow, workflowId, userIdentityId);
    Long illustrationId = workFlow.getIllustrativeAttachment() == null ? null : workFlow.getIllustrativeAttachment().getId();
    if (illustrationId == null) {
      throw new ObjectNotFoundException("Workflow " + workflowId + " has no illustration");
    }
    return processesStorage.getIllustrationImageById(illustrationId);
  }

  /**
   * {@inheritDoc} The process's space is read from its project, the requester
   * entries as the process stores them, as the documents a process will hold
   * are checked when it is saved.
   */
  @Override
  public Set<Long> getWorkFlowSpaceIds(long workflowId) {
    WorkFlow workFlow = processesStorage.getWorkFlowById(workflowId, null);
    Space space = workFlow == null ? null : getProjectSpace(workFlow.getProjectId());
    if (space == null) {
      return Collections.emptySet();
    }
    return ProcessesUtils.isGrantedToMembersOnly(spaceService, space, workFlow.getManager()) ? Set.of(space.getSpaceId())
                                                                                           : Set.of(space.getSpaceId(),
                                                                                                    AttachmentEntityTypePlugin.OUTSIDE_SPACES);
  }

  /**
   * {@inheritDoc} The requester's membership is read as the request's
   * documents are decided when it is submitted.
   */
  @Override
  public Set<Long> getWorkDraftSpaceIds(long draftId) {
    Work draft = processesStorage.getWorkDraftyId(draftId);
    Space space = draft == null || draft.getWorkFlow() == null ? null : getProjectSpace(draft.getWorkFlow().getProjectId());
    if (space == null) {
      return Collections.emptySet();
    }
    Identity requester = identityManager.getIdentity(draft.getCreatorId());
    return requester != null && spaceService.isMember(space, requester.getRemoteId()) ? Set.of(space.getSpaceId())
                                                                                      : Set.of(space.getSpaceId(),
                                                                                               AttachmentEntityTypePlugin.OUTSIDE_SPACES);
  }

  /**
   * @return the space of a process's project, null when the process has no
   *         project or its project lies in no space
   */
  private Space getProjectSpace(long projectId) {
    return projectId > 0 ? ProcessesUtils.getProjectParentSpace(projectService, spaceService, projectId) : null;
  }

  private long getWorkFlowIdByProjectId(long projectId) throws ObjectNotFoundException {
    WorkFlow workFlow = processesStorage.getWorkFlowByProjectId(projectId);
    if (workFlow == null) {
      throw new ObjectNotFoundException("No process found for project " + projectId);
    }
    return workFlow.getId();
  }

  private WorkFlow checkCanAddRequest(long workFlowId, long userIdentityId) throws ObjectNotFoundException,
                                                                            IllegalAccessException {
    WorkFlow workFlow = processesStorage.getWorkFlowById(workFlowId, userIdentityId);
    if (workFlow == null) {
      throw new ObjectNotFoundException("Workflow " + workFlowId + " not found");
    }
    if (workFlow.getAcl() == null || !workFlow.getAcl().isCanAddRequest()) {
      throw new IllegalAccessException("User " + userIdentityId + " isn't allowed to add a request to the process " + workFlowId);
    }
    return workFlow;
  }

  private Work getManageableWork(long workId, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException {
    Work work = processesStorage.getWorkById(workId);
    if (work == null) {
      throw new ObjectNotFoundException("Work " + workId + " not found");
    }
    if (processesStorage.getWorkFlowByProjectId(work.getProjectId()) == null) {
      throw new IllegalAccessException("Task " + workId + " isn't a request of a process");
    }
    org.exoplatform.services.security.Identity aclIdentity = getAclIdentity(userIdentityId);
    if (!aclIdentity.getUserId().equals(work.getCreatedBy()) && !isWorkFlowManager(aclIdentity, work.getProjectId())) {
      throw new IllegalAccessException("User " + userIdentityId + " isn't allowed to manage the request " + workId);
    }
    return work;
  }

  private Work getOwnWorkDraft(long draftId, long userIdentityId) throws ObjectNotFoundException, IllegalAccessException {
    Work draft = processesStorage.getWorkDraftyId(draftId);
    if (draft == null) {
      throw new ObjectNotFoundException("oldWorkDraft is not exist");
    }
    if (draft.getCreatorId() != userIdentityId) {
      throw new IllegalAccessException("User " + userIdentityId + " isn't the creator of the request draft " + draftId);
    }
    return draft;
  }

  /**
   * Checks the change a user asks on a request they may manage: a manager of
   * the process may set any status, the requester alone may only cancel a
   * pending request, and never reopen a decided one
   *
   * @return true when the user manages the request's process, false when the
   *         user is its requester only
   */
  private boolean checkRequesterChange(Work storedWork,
                                       String status,
                                       boolean completed,
                                       long userIdentityId) throws IllegalAccessException {
    if (isWorkFlowManager(getAclIdentity(userIdentityId), storedWork.getProjectId())) {
      return true;
    }
    boolean statusChanged = status != null && !status.equals(storedWork.getStatus());
    if (statusChanged
        && !(STATUS_CANCELED.equals(status) && completed && PENDING_STATUSES.contains(storedWork.getStatus()))) {
      throw new IllegalAccessException("User " + userIdentityId + " can only cancel the pending request " + storedWork.getId());
    }
    if (!completed && DECIDED_STATUSES.contains(storedWork.getStatus())) {
      throw new IllegalAccessException("User " + userIdentityId + " can't reopen the decided request " + storedWork.getId());
    }
    return false;
  }

  /**
   * Checks a process update that moves the process to another space: the move
   * hands the process project, and so the management of its requests, to the
   * target space's managers, so it requires a processes administrator, or a
   * manager of both the current and the target space
   */
  private void checkSpaceMove(WorkFlow storedWorkFlow, String targetSpaceId, long userIdentityId) throws IllegalAccessException {
    if (targetSpaceId == null) {
      return;
    }
    Space currentSpace = ProcessesUtils.getProjectParentSpace(projectService, spaceService, storedWorkFlow.getProjectId());
    if (currentSpace == null || currentSpace.getId().equals(targetSpaceId)) {
      return;
    }
    org.exoplatform.services.security.Identity aclIdentity = getAclIdentity(userIdentityId);
    if (isProcessesAdministrator(aclIdentity)) {
      return;
    }
    Space targetSpace = spaceService.getSpaceById(targetSpaceId);
    if (targetSpace == null) {
      throw new IllegalArgumentException("Space " + targetSpaceId + " not found");
    }
    if (!spaceService.isManager(currentSpace, aclIdentity.getUserId())
        || !spaceService.isManager(targetSpace, aclIdentity.getUserId())) {
      throw new IllegalAccessException("User " + userIdentityId + " isn't allowed to move the process "
          + storedWorkFlow.getId() + " to the space " + targetSpaceId);
    }
  }

  private boolean isWorkFlowManager(org.exoplatform.services.security.Identity aclIdentity, long projectId) {
    if (isProcessesAdministrator(aclIdentity)) {
      return true;
    }
    try {
      ProjectDto project = projectService.getProject(projectId);
      return project != null && project.getManager() != null && project.canEdit(aclIdentity);
    } catch (EntityNotFoundException e) {
      return false;
    }
  }

  private boolean isProcessesAdministrator(org.exoplatform.services.security.Identity aclIdentity) {
    return ProcessesUtils.isProcessesAdministrator(userACL, aclIdentity);
  }

  private boolean canShowPending(long projectId, String userName) {
    Space space = ProcessesUtils.getProjectParentSpace(projectService, spaceService, projectId);
    return space != null && (spaceService.isSuperManager(userName) || spaceService.isMember(space, userName));
  }

  // A user sees a process they participate in or may add a request to
  private void checkCanSee(WorkFlow workFlow, long workflowId, long userIdentityId) throws IllegalAccessException {
    ProcessPermission acl = workFlow.getAcl();
    if (acl == null || !(acl.isCanAccess() || acl.isCanAddRequest())) {
      throw new IllegalAccessException("User " + userIdentityId + " can't see the process " + workflowId);
    }
  }

  /**
   * An illustration sent with a process is an image of a type
   * {@link IllustrativeAttachment#isImageType(String)} accepts, stored with
   * that type trimmed and lower-cased, of at most
   * {@link #MAX_ILLUSTRATION_SIZE} bytes once decoded. A body sent with no
   * {@code base64,} marker, or with no data after it, is refused: only a null
   * body makes the storage keep the stored illustration.
   */
  private void checkIllustration(IllustrativeAttachment illustration) {
    String body = illustration == null ? null : illustration.getFileBody();
    if (body == null) {
      // No image data sent: the storage keeps the stored illustration as it is
      return;
    }
    int dataIndex = body.indexOf(BASE64_DATA_PREFIX);
    if (dataIndex < 0 || dataIndex + BASE64_DATA_PREFIX.length() == body.length()) {
      throw new IllegalArgumentException("The process illustration isn't base64 data");
    }
    if (!IllustrativeAttachment.isImageType(illustration.getMimeType())) {
      throw new IllegalArgumentException("The process illustration must be an image");
    }
    illustration.setMimeType(illustration.getMimeType().trim().toLowerCase(Locale.ROOT));
    String data = body.substring(dataIndex + BASE64_DATA_PREFIX.length());
    // Decoded length, padded or not: each group of 4 characters holds 3
    // bytes, and a last group of 2 or 3 characters holds 1 or 2
    long padding = data.endsWith("==") ? 2 : data.endsWith("=") ? 1 : 0;
    long remainder = data.length() % 4L;
    long decodedLength = data.length() / 4L * 3L - padding + (remainder == 0 ? 0 : remainder - 1);
    if (decodedLength > MAX_ILLUSTRATION_SIZE) {
      throw new IllegalArgumentException("The process illustration exceeds " + MAX_ILLUSTRATION_SIZE + " bytes");
    }
    try {
      // The storage decodes it the same way: what it can't read is refused here
      Base64.getDecoder().decode(data);
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("The process illustration isn't base64 data", e);
    }
  }

  private org.exoplatform.services.security.Identity getAclIdentity(long userIdentityId) throws IllegalAccessException {
    Identity identity = identityManager.getIdentity(userIdentityId);
    if (identity == null || !OrganizationIdentityProvider.NAME.equals(identity.getProviderId()) || identity.isDeleted()
        || !identity.isEnable()) {
      throw new IllegalAccessException("User " + userIdentityId + " isn't an active user");
    }
    org.exoplatform.services.security.Identity aclIdentity = userACL.getUserIdentity(identity.getRemoteId());
    if (aclIdentity == null) {
      throw new IllegalAccessException("User " + userIdentityId + " isn't an active user");
    }
    return aclIdentity;
  }
}
