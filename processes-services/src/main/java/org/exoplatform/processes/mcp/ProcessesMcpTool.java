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
package org.exoplatform.processes.mcp;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.processes.Utils.RequestFormValues;
import org.exoplatform.processes.mcp.model.MyRequestsModel;
import org.exoplatform.processes.mcp.model.PendingApprovalModel;
import org.exoplatform.processes.mcp.model.ProcessModel;
import org.exoplatform.processes.mcp.model.RequestModel;
import org.exoplatform.processes.model.ProcessesFilter;
import org.exoplatform.processes.model.RequestToDecide;
import org.exoplatform.processes.model.Work;
import org.exoplatform.processes.util.RequestState;
import org.exoplatform.processes.model.WorkFilter;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.service.ProcessTranslationService;
import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dao.OrderBy;
import org.exoplatform.task.dao.TaskQuery;
import org.exoplatform.task.dao.condition.PredicateCondition;
import org.exoplatform.task.domain.Task;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.service.TaskService;

import io.meeds.mcp.server.plugin.McpToolPlugin;

/**
 * MCP tools exposing the eXo Processes add-on to the AI agent (EVA).
 * <p>
 * A <b>process type</b> ({@link WorkFlow}) is backed by a Task/Kanban project
 * ({@code WorkFlow.projectId}); a <b>request</b> ({@link Work}) IS a task
 * ({@code Work.taskId}) whose status is the name of the task's Kanban column, a
 * label the board's owners word freely. A request is pending while its task is
 * not completed; its requester's cancel and archive are its own state.
 * <p>
 * Every method acts as the current user: the current user's social identity id
 * is resolved and passed to the self-scoping {@link ProcessesService} calls
 * ({@code getWorks} / {@code getWorkById} filter by {@code createdBy}), so
 * platform ACLs are enforced.
 * <p>
 * <b>Approver actions ride the existing Task MCP tools by design:</b> to respond
 * to a pending request, the agent calls the eXo Task tools on the request's task
 * id ({@code update_task_status} to the column that words the outcome,
 * {@code complete_task} to decide it, {@code add_task_comment}).
 * This class deliberately does NOT duplicate that task-write path; it only
 * surfaces the pending requests to act on via {@link #getPendingApprovals(Boolean)}.
 */
@Service
@Profile("mcp-server")
public class ProcessesMcpTool implements McpToolPlugin {

  /** The refusal of a request whose process has documents to fill. */
  static final String            DOCUMENT_TO_FILL       = "processes.request.documentToFill";

  private static final int       MAX_WORKFLOWS          = 200;

  /** The attachment entity type of a process's own documents. */
  private static final String    WORKFLOW_ENTITY_TYPE   = "workflow";

  private static final int       MAX_REQUESTS           = 50;

  private static final int       MAX_PENDING            = 100;

  private final ProcessesService processesService;

  private final TaskService      taskService;

  private final IdentityManager  identityManager;

  private final SpaceService     spaceService;

  private final ProcessSpaceScopeResolver processSpaceScopeResolver;

  private final ProcessTranslationService processTranslationService;

  private final AttachmentService attachmentService;

  /**
   * @param processesService reads and writes the processes and requests
   * @param taskService reads the pending requests' tasks
   * @param identityManager resolves the current user's identity
   * @param spaceService reads a listed space and its members
   * @param processSpaceScopeResolver tells the space of a process, so that a
   *          space's listing names only the processes its lookup accepts
   * @param processTranslationService reads a process's texts in the user's
   *          language
   * @param attachmentService reads the documents a process gives each
   *          request to fill in
   */
  public ProcessesMcpTool(ProcessesService processesService,
                          TaskService taskService,
                          IdentityManager identityManager,
                          SpaceService spaceService,
                          ProcessSpaceScopeResolver processSpaceScopeResolver,
                          ProcessTranslationService processTranslationService,
                          AttachmentService attachmentService) {
    this.processesService = processesService;
    this.taskService = taskService;
    this.identityManager = identityManager;
    this.spaceService = spaceService;
    this.processSpaceScopeResolver = processSpaceScopeResolver;
    this.processTranslationService = processTranslationService;
    this.attachmentService = attachmentService;
  }

  /**
   * Lists the enabled process types (request types) the current user can see,
   * so the agent can discover what a user may request and get the process id
   * to pass to submit_work_request. With a space, it lists only the processes
   * of that space, by the rule of the {@value ProcessSpaceScopeResolver#NAME}
   * resolver, so the listing never names a process the space scope refuses;
   * an unknown space, or one the user isn't a member of, lists none. The
   * space's processes are read page by page over the user's processes, a
   * process met twice is listed once, and the reading stops once 200 are
   * found. The process query has no order, so a page boundary may still skip
   * a process. READ.
   *
   * @param spaceId the space whose processes to list, null or not positive
   *          for every process the user can see
   * @return at most 200 processes
   * @throws IllegalAccessException when the processes can't be read
   */
  public List<ProcessModel> listProcesses(Long spaceId) throws IllegalAccessException {
    long userIdentityId = getCurrentUserIdentityId();
    ProcessesFilter filter = buildEnabledProcessesFilter();
    Locale locale = getCurrentUserLocale();
    if (spaceId == null || spaceId <= 0) {
      List<WorkFlow> workFlows = processesService.getWorkFlows(filter, 0, MAX_WORKFLOWS, userIdentityId);
      return workFlows.stream().filter(Objects::nonNull).map(workFlow -> toProcessModel(workFlow, locale)).toList();
    }
    Space space = spaceService.getSpaceById(spaceId);
    if (space == null || !spaceService.isMember(space, getCurrentUserName())) {
      return new ArrayList<>();
    }
    List<ProcessModel> processes = new ArrayList<>();
    Set<Long> listed = new HashSet<>();
    int offset = 0;
    List<WorkFlow> page;
    do {
      page = processesService.getWorkFlows(filter, offset, MAX_WORKFLOWS, userIdentityId);
      for (WorkFlow workFlow : page) {
        if (workFlow != null
            && spaceId.equals(processSpaceScopeResolver.spaceOfWorkFlow(workFlow))
            && processes.size() < MAX_WORKFLOWS
            && listed.add(workFlow.getId())) {
          processes.add(toProcessModel(workFlow, locale));
        }
      }
      offset += MAX_WORKFLOWS;
    } while (page.size() == MAX_WORKFLOWS && processes.size() < MAX_WORKFLOWS);
    return processes;
  }

  /**
   * Lists the current user's OWN work requests (the requests they submitted),
   * optionally filtered by the name of the column of the process's task
   * project they sit in, archived ones included, and, with pending set to
   * true, to the requests still waiting for a decision: their task is not
   * completed, so a validated, refused or canceled request is left out and
   * leaves its place in the MAX_REQUESTS most recent ones to a pending one.
   * The page carries its number of requests, which an answer gives instead of
   * counting the list, and has_more, read from one request more than the page
   * holds. Self-scoped to the current user. READ.
   *
   * @param status a column name, or blank for every column
   * @param pending true for the requests still waiting for a decision only,
   *          null or false for every request
   * @return the page of requests, with their number and has_more
   * @throws Exception when the requests can't be read
   */
  public MyRequestsModel getMyRequests(String status, Boolean pending) throws Exception {
    long userIdentityId = getCurrentUserIdentityId();
    WorkFilter workFilter = new WorkFilter();
    if (StringUtils.isNotBlank(status)) {
      workFilter.setStatus(status);
    }
    if (Boolean.TRUE.equals(pending)) {
      workFilter.setCompleted(Boolean.FALSE);
    }
    // one more than the page, so that has_more is exact
    List<Work> works = processesService.getWorks(userIdentityId, workFilter, 0, MAX_REQUESTS + 1);
    boolean hasMore = works.size() > MAX_REQUESTS;
    List<RequestModel> requests = (hasMore ? works.subList(0, MAX_REQUESTS) : works).stream()
                                                                                    .filter(Objects::nonNull)
                                                                                    .map(this::toRequestModel)
                                                                                    .toList();
    return new MyRequestsModel(requests.size(), requests, MAX_REQUESTS, hasMore);
  }

  /**
   * Retrieves one of the current user's own work requests by its id (the
   * request / task id). Self-scoped to the current user. READ.
   *
   * @param requestId the request id
   * @return the request
   * @throws ObjectNotFoundException when no request of the user has that id
   */
  public RequestModel getRequestDetails(long requestId) throws ObjectNotFoundException {
    if (requestId <= 0) {
      throw new IllegalArgumentException("The 'request_id' parameter is mandatory (the id of one of your requests).");
    }
    long userIdentityId = getCurrentUserIdentityId();
    Work work = processesService.getWorkById(userIdentityId, requestId);
    if (work == null) {
      throw new ObjectNotFoundException(("No request found with id %d among your requests. Call get_my_requests to list your "
          + "requests and their ids.").formatted(requestId));
    }
    return toRequestModel(work);
  }

  /**
   * Submits a new work request under a given process type, on behalf of the
   * current user: a task in the process's project, in the project's first
   * column, named by the fixed rule « Process name - yyyy/MM/dd - Requester
   * name », followed by the agent's title when it sends one. The values of
   * the process's forms go in formValues, checked before the request is
   * created and written to its task; a refusal names a Forms or processes
   * code. WRITE (approval-gated).
   *
   * @param processId a process id from list_processes
   * @param title the agent's optional title, added after the fixed rule
   * @param description the optional details for the approver
   * @param formValues the optional form values, form id → field key → array of
   *          values, as the agent sent them, nulls kept
   * @return the created request
   * @throws IllegalAccessException when the user can't add a request to the
   *           process
   * @throws ObjectNotFoundException when the process does not exist
   * @throws IllegalArgumentException with a refusal code when the values are
   *           not such a map, or are refused
   */
  public RequestModel submitWorkRequest(long processId,
                                        String title,
                                        String description,
                                        Map<String, Object> formValues) throws IllegalAccessException,
                                                                        ObjectNotFoundException {
    if (processId <= 0) {
      throw new IllegalArgumentException("The 'process_id' parameter is mandatory (a process id from list_processes).");
    }
    long userIdentityId = getCurrentUserIdentityId();
    WorkFlow workFlow;
    try {
      workFlow = processesService.getWorkFlow(processId, userIdentityId);
    } catch (IllegalAccessException e) {
      // A process the user can't see: answer in the tool's terms, and name
      // the process by its id only
      throw new IllegalAccessException(("You are not allowed to submit a request under the process %d. Call list_processes to "
          + "see the process types available to you.").formatted(processId));
    }
    if (workFlow == null) {
      throw new ObjectNotFoundException(("No process found with id %d. Call list_processes to list the available process types "
          + "and their ids.").formatted(processId));
    }
    if (!workFlow.isEnabled()) {
      throw new IllegalArgumentException(("The process '%s' is disabled and does not accept new requests.")
          .formatted(processTranslationService.getTitle(workFlow, getCurrentUserLocale())));
    }
    if (workFlow.getAcl() == null || !workFlow.getAcl().isCanAddRequest()) {
      throw new IllegalAccessException(("You are not allowed to submit a request under '%s'. Call list_processes to see "
          + "the process types available to you.").formatted(processTranslationService.getTitle(workFlow,
                                                                                             getCurrentUserLocale())));
    }
    if (hasDocumentsToFill(workFlow.getId(), userIdentityId)) {
      // Its documents are filled in the Process app: no request is created
      // here, whatever the agent was told
      throw new IllegalArgumentException(DOCUMENT_TO_FILL);
    }
    Work work = new Work();
    work.setDescription(StringUtils.trimToEmpty(description));
    work.setWorkFlowId(workFlow.getId());
    if (formValues != null) {
      // Copied with its nulls, so that Forms refuses a null instead of it being dropped
      work.setFormValues(RequestFormValues.fromObject(formValues));
    }
    // The agent's title goes after the fixed rule: only this tool sends one
    Work created = processesService.createWork(work, userIdentityId, title);
    return toRequestModel(created);
  }

  /**
   * Cancels one of the current user's own pending requests: it closes as
   * cancelled, its column left as it is, and its managers are notified. An
   * already cancelled request is returned as it is; a closed one is refused.
   * WRITE (approval-gated).
   *
   * @param requestId the id of one of the user's requests
   * @return the cancelled request
   * @throws IllegalArgumentException when the id is missing, or the request is
   *           closed
   * @throws ObjectNotFoundException when no request of the user has that id
   * @throws IllegalAccessException when the user is not its requester
   */
  public RequestModel cancelWorkRequest(long requestId) throws IllegalArgumentException, ObjectNotFoundException, IllegalAccessException {
    if (requestId <= 0) {
      throw new IllegalArgumentException("The 'request_id' parameter is mandatory (the id of one of your requests to cancel).");
    }
    long userIdentityId = getCurrentUserIdentityId();
    Work work = processesService.getWorkById(userIdentityId, requestId);
    if (work == null) {
      throw new ObjectNotFoundException(("No request found with id %d among your requests. Call get_my_requests to list your "
          + "requests and their ids.").formatted(requestId));
    }
    if (RequestState.isCanceled(work)) {
      return toRequestModel(work);
    }
    if (!RequestState.isPending(work)) {
      throw new IllegalArgumentException(("Request %d is already closed (column '%s') and can no longer be canceled.")
          .formatted(requestId, work.getStatus()));
    }
    return toRequestModel(processesService.cancelWork(requestId, userIdentityId));
  }

  /**
   * Lists the requests awaiting a decision the current user can take as a
   * manager: tasks a process created whose task is not completed, whatever
   * column they sit in, in the projects the user manages, a project the task
   * was moved to by hand included; or in any project for a processes
   * administrator. It answers at most MAX_PENDING requests, the most recent
   * first, each named by the title of the process that created it in the
   * user's language. A task created in Tasks, in a project processes feed, is
   * not listed. Use the returned task_id with the Task MCP tools to respond:
   * update_task_status to the project's column that words the outcome,
   * complete_task to decide it, add_task_comment. READ.
   *
   * @param forMe true to list instead exactly the requests
   *          {@link ProcessesService#getRequestsToDecide(long)} counts, each
   *          saying whether it is given to the user or to nobody
   * @return the pending requests
   * @throws Exception when the projects or the tasks can't be read
   */
  public List<PendingApprovalModel> getPendingApprovals(Boolean forMe) throws Exception {
    long userIdentityId = getCurrentUserIdentityId();
    if (Boolean.TRUE.equals(forMe)) {
      return getRequestsToDecide(userIdentityId);
    }
    TaskQuery taskQuery = new TaskQuery();
    if (!processesService.isProcessesAdministrator(userIdentityId)) {
      List<Long> projectIds = processesService.getManagedProjectIds(userIdentityId);
      if (projectIds.isEmpty()) {
        return new ArrayList<>();
      }
      taskQuery.setProjectIds(projectIds);
    }
    // A request is pending while its task is not completed, whatever column
    // of its project it sits in
    taskQuery.setCompleted(Boolean.FALSE);
    // Only requests: the other tasks of the projects are left out
    taskQuery.add(new PredicateCondition<Task>((cb, query, root) -> processesService.isRequest(cb,
                                                                                               query,
                                                                                               root.<Long> get("id"))));
    List<OrderBy> orderByList = new ArrayList<>();
    orderByList.add(new OrderBy("id", false));
    taskQuery.setOrderBy(orderByList);
    List<TaskDto> tasks = taskService.findTasks(taskQuery, 0, MAX_PENDING);
    Map<Long, Long> processOfTask = processesService.getRequestWorkFlowIds(tasks.stream().map(TaskDto::getId).toList());
    Map<Long, String> processTitles = getProcessTitles(processOfTask.values());
    List<PendingApprovalModel> pending = new ArrayList<>();
    for (TaskDto task : tasks) {
      Long workFlowId = processOfTask.get(task.getId());
      pending.add(toPendingApprovalModel(task, workFlowId == null ? null : processTitles.get(workFlowId), null));
    }
    return pending;
  }

  // ---------------------------------------------------------------------------
  // Helpers
  // ---------------------------------------------------------------------------

  /**
   * Lists the requests that wait for the user's decision, at most MAX_PENDING:
   * the ones given to them first, then the ones given to nobody.
   *
   * @param userIdentityId the user's identity id
   * @return the requests
   * @throws Exception when the requests or their tasks can't be read
   */
  private List<PendingApprovalModel> getRequestsToDecide(long userIdentityId) throws Exception {
    List<RequestToDecide> requests = processesService.getRequestsToDecide(userIdentityId).stream().limit(MAX_PENDING).toList();
    if (requests.isEmpty()) {
      return new ArrayList<>();
    }
    List<Long> taskIds = requests.stream().map(RequestToDecide::taskId).toList();
    TaskQuery taskQuery = new TaskQuery();
    taskQuery.add(new PredicateCondition<Task>((cb, query, root) -> root.<Long> get("id").in(taskIds)));
    Map<Long, TaskDto> tasks = new HashMap<>();
    taskService.findTasks(taskQuery, 0, MAX_PENDING).forEach(task -> tasks.put(task.getId(), task));
    Map<Long, String> processTitles = getProcessTitles(requests.stream()
                                                               .map(RequestToDecide::workFlowId)
                                                               .filter(Objects::nonNull)
                                                               .toList());
    List<PendingApprovalModel> pending = new ArrayList<>();
    for (RequestToDecide request : requests) {
      TaskDto task = tasks.get(request.taskId());
      if (task != null) {
        String processTitle = request.workFlowId() == null ? null : processTitles.get(request.workFlowId());
        PendingApprovalModel model = toPendingApprovalModel(task, processTitle, request.givenToUser());
        pending.add(request.givenToUser() && !canOpenProject(task) ? withoutProject(model) : model);
      }
    }
    return pending;
  }

  /**
   * @param task a request's task
   * @return true when the user may open its project, or it has none
   */
  private boolean canOpenProject(TaskDto task) {
    return task.getStatus() == null || task.getStatus().getProject() == null
        || task.getStatus().getProject().canView(getCurrentUserAclIdentity());
  }

  /**
   * Leaves out what a request says of its project: a user given a request in a
   * project they can't open reads that request, and nothing else of the
   * project.
   *
   * @param request the request
   * @return it, without its project's id nor its column's name
   */
  private static PendingApprovalModel withoutProject(PendingApprovalModel request) {
    return new PendingApprovalModel(request.taskId(),
                                    request.title(),
                                    request.description(),
                                    null,
                                    request.requestedBy(),
                                    request.createdDate(),
                                    0,
                                    request.processTitle(),
                                    request.givenToMe());
  }

  // Reads the titles of processes, in the current user's language, by process id
  private Map<Long, String> getProcessTitles(Collection<Long> workFlowIds) {
    Locale locale = getCurrentUserLocale();
    Map<Long, String> titles = new HashMap<>();
    processesService.getWorkFlowTitles(workFlowIds).forEach((id, storedTitle) -> {
      WorkFlow workFlow = new WorkFlow();
      workFlow.setId(id);
      workFlow.setTitle(storedTitle);
      titles.put(id, processTranslationService.getTitle(workFlow, locale));
    });
    return titles;
  }

  // Builds the filter used to list the enabled process types the current user
  // sees.
  private ProcessesFilter buildEnabledProcessesFilter() {
    ProcessesFilter filter = new ProcessesFilter();
    filter.setEnabled(true);
    return filter;
  }

  // Resolves the current user's social identity id (the long expected by the
  // self-scoping ProcessesService calls); throws if no user is bound.
  private long getCurrentUserIdentityId() {
    String username = getCurrentUserName();
    if (StringUtils.isBlank(username)) {
      throw new IllegalStateException("Cannot resolve the current user, so no process request can be accessed.");
    }
    Identity identity = identityManager.getOrCreateUserIdentity(username);
    if (identity == null) {
      throw new IllegalStateException("Cannot resolve the identity of user " + username + ".");
    }
    return Long.parseLong(identity.getId());
  }

  /**
   * Builds the model of a process, its texts in the user's language.
   *
   * @param workFlow the process
   * @param locale the user's language
   * @return the model
   */
  private ProcessModel toProcessModel(WorkFlow workFlow, Locale locale) {
    return new ProcessModel(workFlow.getId(),
                            processTranslationService.getTitle(workFlow, locale),
                            processTranslationService.getDescription(workFlow, locale),
                            processTranslationService.getSummary(workFlow, locale),
                            workFlow.isEnabled(),
                            workFlow.getProjectId(),
                            workFlow.getSpaceId(),
                            workFlow.isCanShowPending(),
                            requestUrl(workFlow.getId()));
  }

  /**
   * Tells whether a process gives each request documents to fill in: the
   * documents attached to the process, which the Process app copies into
   * each request for its requester to fill.
   *
   * Every document of the process counts, whatever the requester may open,
   * as the Process app copies them all into the request.
   *
   * @param workFlowId the process id
   * @param userIdentityId the requester's identity id, for whom the attachment
   *          read computes each document's rights
   * @return true when the process has at least one such document
   * @throws IllegalAccessException as the attachment read declares it
   */
  boolean hasDocumentsToFill(long workFlowId, long userIdentityId) throws IllegalAccessException {
    return !attachmentService.getAttachmentsByEntity(userIdentityId, workFlowId, WORKFLOW_ENTITY_TYPE).isEmpty();
  }

  /**
   * Builds the link that opens a process's request form in the Process app,
   * as the app's own create-request route reads it, on the portal request's
   * site, or on the platform's main site for a call that has no portal
   * request, such as the assistant's.
   *
   * @param workFlowId the process id
   * @return the link, or null when no site is known
   */
  String requestUrl(long workFlowId) {
    String site = CommonsUtils.getCurrentPortalOwner();
    if (StringUtils.isBlank(site)) {
      return null;
    }
    return CommonsUtils.getCurrentDomain() + "/" + PortalContainer.getCurrentPortalContainerName() + "/" + site + "/processes/"
        + workFlowId + "/createRequest";
  }

  private RequestModel toRequestModel(Work work) {
    return new RequestModel(work.getId(),
                            work.getTitle(),
                            work.getDescription(),
                            work.getStatus(),
                            work.isCompleted(),
                            work.isCanceled(),
                            work.isArchived(),
                            work.getCreatedBy(),
                            work.getCreatedDate(),
                            work.getDueDate(),
                            work.getProjectId());
  }

  /**
   * Builds the model of a pending request.
   *
   * @param task the request's task
   * @param processTitle the title of the process that created it, in the
   *          user's language, or null when unknown
   * @param givenToMe whether the request is given to the user, or null when
   *          the list doesn't say it
   * @return the model
   */
  private PendingApprovalModel toPendingApprovalModel(TaskDto task, String processTitle, Boolean givenToMe) {
    long projectId = 0;
    String statusName = null;
    if (task.getStatus() != null) {
      statusName = task.getStatus().getName();
      if (task.getStatus().getProject() != null) {
        projectId = task.getStatus().getProject().getId();
      }
    }
    return new PendingApprovalModel(task.getId(),
                                    task.getTitle(),
                                    task.getDescription(),
                                    statusName,
                                    task.getCreatedBy(),
                                    task.getCreatedTime(),
                                    projectId,
                                    processTitle,
                                    givenToMe);
  }

}
