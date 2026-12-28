package org.exoplatform.processes.storage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.file.model.FileInfo;
import org.exoplatform.commons.file.model.FileItem;
import org.exoplatform.commons.file.services.FileService;
import org.exoplatform.commons.file.services.FileStorageException;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.Utils.EntityMapper;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.dao.WorkDraftCopyOriginDAO;
import org.exoplatform.processes.dao.WorkDraftDAO;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.WorkDraftCopyOriginEntity;
import org.exoplatform.processes.entity.WorkEntity;
import org.exoplatform.processes.entity.WorkFlowEntity;
import org.exoplatform.processes.model.IllustrativeAttachment;
import org.exoplatform.processes.model.ProcessesFilter;
import org.exoplatform.processes.model.SkippedAttachment;
import org.exoplatform.processes.model.Work;
import org.exoplatform.processes.model.WorkFilter;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.model.WorkStatus;
import org.exoplatform.processes.service.ProcessesAttachmentService;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dao.OrderBy;
import org.exoplatform.task.dao.TaskQuery;
import org.exoplatform.task.dao.condition.Conditions;
import org.exoplatform.task.domain.Priority;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.dto.StatusDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.StatusService;
import org.exoplatform.task.service.TaskService;
import org.exoplatform.task.util.ProjectUtil;
import org.exoplatform.task.util.UserUtil;

public class ProcessesStorageImpl implements ProcessesStorage {

  private static final Log                 LOG                      = ExoLogger.getLogger(ProcessesStorageImpl.class);
  private static final String              WORK_DRAFT_ENTITY_TYPE   = "workdraft";
  private static final String              TASK_ENTITY_TYPE         = "task";
  private static final String              WORKFLOW_ENTITY_TYPE     = "workflow";
  private static final String[]            DEFAULT_PROCESS_STATUS   = { "Request", "RequestInProgress", "Validated", "Refused",
      "Canceled" };
  private static final String              PROCESS_FILES_NAME_SPACE = "processesApp";
  private final WorkFlowDAO                workFlowDAO;
  private final WorkDraftDAO               workDraftDAO;

  private final WorkDraftCopyOriginDAO     workDraftCopyOriginDAO;
  private final IdentityManager            identityManager;
  private final TaskService                taskService;
  private final ProjectService             projectService;
  private final StatusService              statusService;
  private final SpaceService               spaceService;
  private final ListenerService            listenerService;
  private final ProcessesAttachmentService processesAttachmentService;
  private final FileService                fileService;
  private final UserACL                    userACL;
  private final String                     DATE_FORMAT              = "yyyy/MM/dd";
  private final SimpleDateFormat           formatter                = new SimpleDateFormat(DATE_FORMAT);

  public ProcessesStorageImpl(WorkFlowDAO workFlowDAO,
                              WorkDraftDAO workDraftDAO,
                              WorkDraftCopyOriginDAO workDraftCopyOriginDAO,
                              TaskService taskService,
                              ProjectService projectService,
                              StatusService statusService,
                              IdentityManager identityManager,
                              SpaceService spaceService,
                              ListenerService listenerService,
                              ProcessesAttachmentService processesAttachmentService,
                              FileService fileService,
                              UserACL userACL) {
    this.workFlowDAO = workFlowDAO;
    this.workDraftDAO = workDraftDAO;
    this.workDraftCopyOriginDAO = workDraftCopyOriginDAO;
    this.identityManager = identityManager;
    this.taskService = taskService;
    this.projectService = projectService;
    this.statusService = statusService;
    this.spaceService = spaceService;
    this.listenerService = listenerService;
    this.processesAttachmentService = processesAttachmentService;
    this.fileService = fileService;
    this.userACL = userACL;
  }

  @Override
  public List<WorkFlow> findAllWorkFlowsByUser(ProcessesFilter filter, int offset, int limit, long userIdentityId) {
    // TODO: add filter props to the request
    return EntityMapper.fromWorkflowEntities(workFlowDAO.findAllWorkFlowsByUser(userIdentityId, offset, limit));
  }

  @Override
  public List<WorkFlow> findEnabledWorkFlowsByUser(ProcessesFilter filter, int offset, int limit, long userIdentityId) {
    // TODO: add filter props to the request
    return EntityMapper.fromWorkflowEntities(workFlowDAO.findEnabledWorkFlowsByUser(userIdentityId, offset, limit));
  }

  @Override
  public List<WorkFlow> findAllWorkFlows(int offset, int limit) {
    return EntityMapper.fromWorkflowEntities(workFlowDAO.findAllWorkFlows(offset, limit));
  }

  @Override
  public List<WorkFlow> findEnabledWorkFlows(int offset, int limit) {
    return EntityMapper.fromWorkflowEntities(workFlowDAO.findEnabledWorkFlows(offset, limit));
  }

  @Override
  public List<WorkFlow> findDisabledWorkFlows(int offset, int limit) {
    return EntityMapper.fromWorkflowEntities(workFlowDAO.findDisabledWorkFlows(offset, limit));
  }

  @Override
  public WorkFlow getWorkFlowById(long id, Long userIdentityId) {
    Map.Entry<String, List<String>> userMemberships = getUserMemberships(userIdentityId);
    List<String> memberships = userMemberships.getValue();
    return EntityMapper.fromEntity(workFlowDAO.find(id), memberships);
  }

  @Override
  public WorkFlow getWorkFlowByProjectId(long projectId) {
    return EntityMapper.fromEntity(workFlowDAO.getWorkFlowByProjectId(projectId), null);
  }

  @Override
  public WorkFlow saveWorkFlow(WorkFlow workFlow, long userId) throws IllegalArgumentException {
    if (workFlow == null) {
      throw new IllegalArgumentException("workflow argument is null");
    }
    Identity identity = identityManager.getIdentity(userId);
    if (identity == null) {
      throw new IllegalArgumentException("identity is not exist");
    }
    WorkFlowEntity workFlowEntity = EntityMapper.toEntity(workFlow);
    IllustrativeAttachment illustrativeAttachment = createIllustrativeImage(workFlow.getIllustrativeAttachment());
    if (illustrativeAttachment != null && !illustrativeAttachment.isToDelete()) {
      workFlowEntity.setIllustrationImageId(illustrativeAttachment.getId());
    } else if (illustrativeAttachment != null && illustrativeAttachment.isToDelete()) {
      workFlowEntity.setIllustrationImageId(null);
    }
    workFlowEntity.setModifiedDate(new Date());
    workFlowEntity.setModifierId(userId);
    if (workFlow.getId() == 0) {
      workFlowEntity.setId(null);
      workFlowEntity.setCreatedDate(new Date());
      workFlowEntity.setCreatorId(userId);
      if (workFlow.getProjectId() == 0) {
        workFlow = createProject(workFlow);
        workFlowEntity.setProjectId(workFlow.getProjectId());
        workFlowEntity.setParticipator(workFlow.getParticipator());
        workFlowEntity.setManager(ProcessesUtils.getRequesterEntries(spaceService, workFlow.getRequestsCreators()));
      }
      workFlowEntity = workFlowDAO.create(workFlowEntity);
      WorkFlow newWorkflow = EntityMapper.fromEntity(workFlowEntity, illustrativeAttachment, null);
      ProcessesUtils.broadcast(listenerService, "exo.process.created", userId, newWorkflow);
    } else {
      Space space = ProcessesUtils.getProjectParentSpace(workFlow.getProjectId());
      if (space != null && !space.getId().equals(workFlow.getSpaceId())) {
        Space newSpace = spaceService.getSpaceById(workFlow.getSpaceId());
        List<String> memberships = UserUtil.getSpaceMemberships(newSpace.getGroupId());
        Set<String> managers = new HashSet<>(Arrays.asList(memberships.get(0)));

        Set<String> participators = new HashSet<>(Arrays.asList(memberships.get(1)));
        try {
          ProjectDto project = projectService.getProject(workFlow.getProjectId());
          project.setManager(managers);
          project.setParticipator(participators);
          projectService.updateProjectNoReturn(project);
          workFlowEntity.setProjectId(project.getId());
          participators.addAll(managers);
          workFlowEntity.setParticipator(participators);
        } catch (EntityNotFoundException e) {
          throw new IllegalArgumentException("Process project does not exist");
        }
      } else {
        workFlowEntity.setParticipator(workFlowDAO.find(workFlowEntity.getId()).getParticipator());
      }
      // An update with no requester list keeps the stored entries, never the ones the client's DTO carries
      workFlowEntity.setManager(workFlow.getRequestsCreators() == null ? getStoredRequesterEntries(workFlowEntity.getId())
                                                                       : ProcessesUtils.getRequesterEntries(spaceService,
                                                                                                            workFlow.getRequestsCreators()));
      workFlowEntity = workFlowDAO.update(workFlowEntity);
    }
    processesAttachmentService.linkAttachmentsToEntity(workFlow.getAttachments(),
                                                       userId,
                                                       workFlowEntity.getId(),
                                                       WORKFLOW_ENTITY_TYPE,
                                                       workFlowEntity.getProjectId());
    WorkFlow savedWorkFlow = EntityMapper.fromEntity(workFlowEntity, illustrativeAttachment, null);
    // Same flag as the list, so a card replaced by this answer keeps its open requests line
    setCanShowPending(savedWorkFlow, identity.getRemoteId());
    return savedWorkFlow;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public IllustrativeAttachment getIllustrationImageById(Long illustrationId) throws FileStorageException,
                                                                              ObjectNotFoundException,
                                                                              IOException {
    if (illustrationId == null) {
      return null;
    }
    FileItem file = fileService.getFile(illustrationId);
    if (file == null) {
      throw new ObjectNotFoundException("Illustration image not found");
    }
    FileInfo fileInfo = file.getFileInfo();
    return new IllustrativeAttachment(fileInfo.getId(),
                                      fileInfo.getName(),
                                      file.getAsStream(),
                                      fileInfo.getMimetype(),
                                      fileInfo.getSize(),
                                      fileInfo.getUpdatedDate().getTime());
  }

  private Set<String> getStoredRequesterEntries(Long workflowId) {
    WorkFlowEntity storedEntity = workFlowDAO.find(workflowId);
    return storedEntity == null || storedEntity.getManager() == null ? new HashSet<>() : new HashSet<>(storedEntity.getManager());
  }

  private IllustrativeAttachment createIllustrativeImage(IllustrativeAttachment illustrativeAttachment) {
    if (illustrativeAttachment == null) {
      return null;
    }
    if (illustrativeAttachment.getFileName() == null) {
      illustrativeAttachment.setToDelete(true);
      return illustrativeAttachment;
    }
    if (illustrativeAttachment.getFileBody() == null) {
      return illustrativeAttachment;
    }
    FileItem fileItem;
    try {
      String data = illustrativeAttachment.getFileBody().split("base64,")[1];
      byte[] bytes = Base64.getDecoder().decode(data.getBytes(Charset.defaultCharset().name()));
      fileItem = new FileItem(illustrativeAttachment.getId(),
                              illustrativeAttachment.getFileName(),
                              illustrativeAttachment.getMimeType(),
                              PROCESS_FILES_NAME_SPACE,
                              // The stored size is the body's, never the one the client declares
                              (long) bytes.length,
                              new Date(),
                              null,
                              false,
                              new ByteArrayInputStream(bytes));
      if (illustrativeAttachment.getId() == null) {
        fileItem = fileService.writeFile(fileItem);
      } else {
        fileItem = fileService.updateFile(fileItem);
      }
      if (fileItem != null && fileItem.getFileInfo() != null) {
        FileInfo fileInfo = fileItem.getFileInfo();
        return new IllustrativeAttachment(fileInfo.getId(),
                                          fileInfo.getName(),
                                          fileInfo.getMimetype(),
                                          fileInfo.getSize(),
                                          fileInfo.getUpdatedDate().getTime());
      }
    } catch (Exception e) {
      LOG.error("Error while saving illustrative attachment", e);
    }
    return null;
  }

  @Override
  public List<Work> getWorks(long userIdentityId, WorkFilter workFilter, int offset, int limit) throws Exception {
    List<WorkFlow> workFlows = findAllWorkFlows(0, 0);
    List<Long> projectsIds = workFlows.stream().map(WorkFlow::getProjectId).collect(Collectors.toList());
    TaskQuery taskQuery = new TaskQuery();
    taskQuery.setProjectIds(projectsIds);
    if (workFilter.getStatus() != null) {
      taskQuery.setStatusName(workFilter.getStatus());
    }
    if (workFilter.getQuery() != null) {
      taskQuery.setKeyword(workFilter.getQuery());
    }
    if (workFilter.getCompleted() != null) {
      taskQuery.setCompleted(workFilter.getCompleted());
    }
    List<OrderBy> orderByList = new ArrayList<>();
    orderByList.add(new OrderBy("id", false));
    taskQuery.setOrderBy(orderByList);
    taskQuery.setCreatedBy(ProcessesUtils.getUserNameByIdentityId(identityManager, userIdentityId));
    List<TaskDto> tasks = taskService.findTasks(taskQuery, offset, limit);
    return (EntityMapper.tasksToWorkList(tasks));
  }

  @Override
  public Work getWorkById(long userIdentityId, long workId) {
    Identity identity = identityManager.getIdentity(userIdentityId);
    if (identity == null) {
      throw new IllegalArgumentException("identity is not exist");
    }
    TaskDto taskDto = null;
    TaskQuery taskQuery = new TaskQuery();
    try {
      taskQuery.setId(workId);
      taskQuery.setCreatedBy(identity.getRemoteId());
      List<TaskDto> list = taskService.findTasks(taskQuery, 0, 0);
      if (!list.isEmpty()) {
        taskDto = list.get(0);
      }
    } catch (EntityNotFoundException e) {
      throw new jakarta.persistence.EntityNotFoundException("work not found");
    } catch (Exception e) {
      LOG.error("Error while getting work");
    }
    return EntityMapper.taskToWork(taskDto);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public int countWorksByWorkflow(long projectId, boolean isCompleted) throws Exception {
    TaskQuery taskQuery = new TaskQuery();
    taskQuery.setProjectIds(Arrays.asList(projectId));
    taskQuery.setCompleted(isCompleted);
    int tasksCount = taskService.countTasks(taskQuery);
    return tasksCount;
  }

  @Override
  public Work getWorkById(long id) {
    try {
      return EntityMapper.taskToWork(taskService.getTask(id));
    } catch (EntityNotFoundException e) {
      return null;
    }
  }

  private TaskDto createWorkTask(Work work, Identity identity) {
    TaskDto taskDto;
    try {
      projectService.getProject(work.getProjectId());
    } catch (EntityNotFoundException e) {
      throw new IllegalArgumentException("Task's project not found");
    }
    taskDto = EntityMapper.workToTask(work);
    if (StringUtils.isEmpty(taskDto.getTitle())) {
      taskDto.setTitle(formatter.format(new Date()) + " - " + identity.getProfile().getFullName());
    }
    taskDto.setStatus(statusService.getDefaultStatus(work.getProjectId()));
    taskDto.setCreatedBy(identity.getRemoteId());
    taskDto.setCreatedTime(new Date());
    taskDto.setPriority(Priority.NONE);
    taskDto = taskService.createTask(taskDto);
    return taskDto;
  }

  private TaskDto updateWorkTask(Work work) {
    TaskDto taskDto;
    try {
      taskDto = taskService.getTask(work.getId());
    } catch (EntityNotFoundException e) {
      throw new IllegalArgumentException("Task not found");
    }
    taskDto.setDescription(work.getDescription());
    taskDto.setTitle(work.getTitle());
    taskDto.setCompleted(work.isCompleted());
    long projectId = work.getProjectId();
    List<StatusDto> statuses = statusService.getStatuses(projectId);
    StatusDto status = statuses.stream().filter(statusDto -> work.getStatus().equals(statusDto.getName())).findAny().orElse(null);
    if (status != null) {
      taskDto.setStatus(status);
    }
    taskDto = taskService.updateTask(taskDto);
    if (taskDto.isCompleted() && taskDto.getStatus().getName().equals(DEFAULT_PROCESS_STATUS[4])) {
      ProjectDto projectDto = taskDto.getStatus().getProject();
      ProcessesUtils.broadcast(listenerService, "exo.process.request.canceled", taskDto, projectDto);
    }
    return taskDto;
  }

  @Override
  public Work saveWork(Work work, long userId) throws IllegalArgumentException {
    if (work == null) {
      throw new IllegalArgumentException("work argument is null");
    }
    Identity identity = identityManager.getIdentity(userId);
    if (identity == null) {
      throw new IllegalArgumentException("identity is not exist");
    }
    if (work.getId() == 0) {
      TaskDto taskDto = createWorkTask(work, identity);
      ProjectDto projectDto = taskDto.getStatus().getProject();
      List<SkippedAttachment> skippedAttachments = null;
      if (work.getDraftId() != null) {
        if (work.isOfOutsideRequester()) {
          skippedAttachments = processesAttachmentService.moveOutsideRequesterAttachments(work.getAttachments(),
                                                                                          userId,
                                                                                          work.getDraftId(),
                                                                                          taskDto.getId(),
                                                                                          projectDto.getId());
        } else {
          processesAttachmentService.moveAttachmentsToEntity(work.getAttachments(),
                                                             userId,
                                                             work.getDraftId(),
                                                             WORK_DRAFT_ENTITY_TYPE,
                                                             taskDto.getId(),
                                                             TASK_ENTITY_TYPE,
                                                             projectDto.getId());
        }
        deleteWorkDraftById(work.getDraftId());
      }
      Work newWork = EntityMapper.taskToWork(taskDto);
      newWork.setCreatorId(userId);
      newWork.setSkippedAttachments(skippedAttachments);
      ProcessesUtils.broadcast(listenerService, "exo.process.request.created", newWork, projectDto);
      return newWork;
    } else {
      TaskDto taskDto = updateWorkTask(work);
      return EntityMapper.taskToWork(taskDto);
    }
  }

  private WorkFlow createProject(WorkFlow workFlow) {
    Space processSpace = spaceService.getSpaceById(workFlow.getSpaceId());
    if (processSpace == null) {
      throw new IllegalArgumentException("Space of processes not exist");
    }

    List<String> memberships = UserUtil.getSpaceMemberships(processSpace.getGroupId());
    Set<String> managers = new HashSet<>(Arrays.asList(memberships.get(0)));
    Set<String> participators = new HashSet<>(Arrays.asList(memberships.get(1)));
    ProjectDto project =
                       ProjectUtil.newProjectInstanceDto(workFlow.getTitle(), workFlow.getDescription(), managers, participators);
    project = projectService.createProject(project);
    for (String statusName : DEFAULT_PROCESS_STATUS) {
      statusService.createStatus(project, statusName);
    }
    workFlow.setProjectId(project.getId());
    workFlow.setProjectId(project.getId());
    participators.addAll(managers);
    workFlow.setManager(managers);
    workFlow.setParticipator(participators);
    return workFlow;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void deleteWorkflowById(Long workflowId) throws jakarta.persistence.EntityNotFoundException {
    WorkFlowEntity workFlowEntity = this.workFlowDAO.find(workflowId);
    if (workFlowEntity == null) {
      throw new jakarta.persistence.EntityNotFoundException("Workflow not found");
    }
    try {
      ProjectDto project = projectService.getProject(workFlowEntity.getProjectId());
      if (project != null) {
        projectService.removeProject(project.getId(), true);
      }
    } catch (EntityNotFoundException e) {
      LOG.error("Error while getting workflow project", e);
    }
    List<WorkEntity> drafts = this.workDraftDAO.getWorksByWorkflowId(workflowId);
    if (!drafts.isEmpty()) {
      deleteCopyOrigins(drafts.stream().map(WorkEntity::getId).toList());
      workDraftDAO.deleteAll(drafts);
    }
    this.workFlowDAO.delete(workFlowEntity);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void deleteWorkById(Long workId) {
    try {
      TaskDto taskDto = taskService.getTask(workId);
      if (taskDto != null) {
        taskService.removeTask(workId);
        ProjectDto projectDto = taskDto.getStatus().getProject();
        ProcessesUtils.broadcast(listenerService, "exo.process.request.removed", taskDto, projectDto);
      }
    } catch (EntityNotFoundException e) {
      LOG.error("Work not found", e);
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Work updateWorkCompleted(Long workId, boolean completed) {
    TaskDto taskDto;
    try {
      taskDto = taskService.getTask(workId);
      if (taskDto != null) {
        taskDto.setCompleted(completed);
        taskDto = taskService.updateTask(taskDto);
      }
    } catch (EntityNotFoundException e) {
      throw new jakarta.persistence.EntityNotFoundException("work not found");
    }
    return EntityMapper.taskToWork(taskDto);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public List<Work> findAllWorkDraftsByUser(WorkFilter workFilter, int offset, int limit, long userIdentityId) {
    return EntityMapper.fromWorkEntities(workDraftDAO.findAllWorkDraftsByUser(workFilter, userIdentityId, offset, limit));
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Work saveWorkDraft(Work work, long userId) {
    Identity identity = identityManager.getIdentity(userId);
    if (identity == null) {
      throw new IllegalArgumentException("identity is not exist");
    }
    WorkEntity workEntity = EntityMapper.toEntity(work);
    // A row saved here is a draft, whatever flag the client sent
    workEntity.setIsDraft(true);
    workEntity.setModifiedDate(new Date());
    if (work.getId() == 0) {
      workEntity.setId(null);
      workEntity.setCreatedDate(new Date());
      workEntity.setCreatorId(userId);
      workEntity = workDraftDAO.create(workEntity);
      // The process's attachments the service selected for the requester, each copy's origin recorded
      Map<String, Long> copyOrigins = processesAttachmentService.copyAttachmentsToEntity(work.getAttachments(),
                                                                                         userId,
                                                                                         work.getWorkFlow().getId(),
                                                                                         WORKFLOW_ENTITY_TYPE,
                                                                                         workEntity.getId(),
                                                                                         WORK_DRAFT_ENTITY_TYPE,
                                                                                         work.getWorkFlow().getProjectId());
      saveCopyOrigins(workEntity.getId(), copyOrigins);
    } else {
      workEntity = workDraftDAO.update(workEntity);
    }

    return EntityMapper.fromEntity(workEntity);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Map<String, Long> getWorkDraftCopyOrigins(long draftId) {
    Map<String, Long> copyOrigins = new HashMap<>();
    workDraftCopyOriginDAO.findByDraftIds(List.of(draftId))
                          .forEach(origin -> copyOrigins.put(origin.getAttachmentId(), origin.getSpaceId()));
    return copyOrigins;
  }

  private void saveCopyOrigins(Long draftId, Map<String, Long> copyOrigins) {
    if (copyOrigins == null || copyOrigins.isEmpty()) {
      return;
    }
    workDraftCopyOriginDAO.createAll(copyOrigins.entrySet()
                                                .stream()
                                                .map(origin -> new WorkDraftCopyOriginEntity(null,
                                                                                             draftId,
                                                                                             origin.getKey(),
                                                                                             origin.getValue()))
                                                .toList());
  }

  /**
   * Deletes the recorded origins of drafts' copies, before the drafts
   */
  private void deleteCopyOrigins(List<Long> draftIds) {
    List<WorkDraftCopyOriginEntity> copyOrigins = workDraftCopyOriginDAO.findByDraftIds(draftIds);
    if (!copyOrigins.isEmpty()) {
      workDraftCopyOriginDAO.deleteAll(copyOrigins);
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public Work getWorkDraftyId(long id) {
    return EntityMapper.fromEntity(workDraftDAO.find(id));
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void deleteWorkDraftById(long id) throws jakarta.persistence.EntityNotFoundException {
    WorkEntity workEntity = workDraftDAO.find(id);
    if (workEntity == null) {
      throw new jakarta.persistence.EntityNotFoundException("Work Draft not found");
    }
    deleteCopyOrigins(List.of(id));
    workDraftDAO.delete(workEntity);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public List<WorkStatus> getAvailableWorkStatuses() {
    List<WorkFlow> workFlows = findAllWorkFlows(0, 0);
    return getWorkStatuses(workFlows.stream().map(WorkFlow::getProjectId).collect(Collectors.toList()));
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public List<WorkStatus> getAvailableWorkStatuses(long userIdentityId) {
    // The processes the user lists, read without their illustrations
    ProcessesFilter processesFilter = new ProcessesFilter();
    processesFilter.setManager(false);
    Map.Entry<String, List<String>> userMemberships = getUserMemberships(userIdentityId);
    Set<Long> projectsIds = workFlowDAO.findWorkFlows(processesFilter, userMemberships.getValue(), 0, 0)
                                       .stream()
                                       .map(WorkFlowEntity::getProjectId)
                                       .collect(Collectors.toCollection(LinkedHashSet::new));
    // plus the processes holding requests the user created: "My requests" lists them
    // in every process, grouped by their status
    List<Long> otherProjectsIds = workFlowDAO.findAllWorkFlows(0, 0)
                                             .stream()
                                             .map(WorkFlowEntity::getProjectId)
                                             .filter(projectId -> !projectsIds.contains(projectId))
                                             .toList();
    if (!otherProjectsIds.isEmpty()) {
      Set<Long> withOwnWorks = getProjectsIdsWithWorksCreatedBy(otherProjectsIds, userMemberships.getKey());
      otherProjectsIds.stream().filter(withOwnWorks::contains).forEach(projectsIds::add);
    }
    return getWorkStatuses(new ArrayList<>(projectsIds));
  }

  // One query for every process: the distinct projects of the requests the user created
  private Set<Long> getProjectsIdsWithWorksCreatedBy(List<Long> projectsIds, String userName) {
    TaskQuery taskQuery = new TaskQuery();
    taskQuery.setProjectIds(projectsIds);
    taskQuery.setCreatedBy(userName);
    List<Long> projectsIdsWithWorks = taskService.selectTaskField(taskQuery, Conditions.TASK_PROJECT);
    return new HashSet<>(projectsIdsWithWorks);
  }

  private List<WorkStatus> getWorkStatuses(List<Long> projectsIds) {
    List<WorkStatus> statuses = new ArrayList<>();
    projectsIds.forEach(projectId -> statuses.addAll(EntityMapper.toWorkStatuses(statusService.getStatuses(projectId))));
    statuses.sort(Comparator.comparing(WorkStatus::getRank));
    return statuses;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public List<WorkFlow> findWorkFlows(ProcessesFilter processesFilter, long userIdentityId, int offset, int limit) {
    Map.Entry<String, List<String>> userMemberships = getUserMemberships(userIdentityId);
    String userName = userMemberships.getKey();
    List<String> memberships = userMemberships.getValue();
    List<String> listedMemberships = memberships;
    if (memberships != null && processesFilter != null && Boolean.TRUE.equals(processesFilter.getManager())) {
      // The processes a user manages are those whose managing space the user
      // administers, not every one whose space the user is a member of
      listedMemberships = memberships.stream()
                                     .filter(membership -> membership.startsWith(ProcessesUtils.MANAGER_MEMBERSHIP_TYPE + ":"))
                                     .toList();
      if (listedMemberships.isEmpty()) {
        return new ArrayList<>();
      }
    }
    List<WorkFlowEntity> workFlowEntities = workFlowDAO.findWorkFlows(processesFilter, listedMemberships, offset, limit);
    List<WorkFlow> workFlows = new ArrayList<>();
    List<String> finalMemberships = memberships;
    workFlowEntities.forEach(workflowEntity -> {
      IllustrativeAttachment illustrativeAttachment = null;
      try {
        illustrativeAttachment = getIllustrationImageById(workflowEntity.getIllustrationImageId());
        if (illustrativeAttachment != null) {
          illustrativeAttachment.setFileInputStream(null);
        }
      } catch (Exception e) {
        LOG.error("Error while getting workflow illustration image", e);
      }
      workFlows.add(EntityMapper.fromEntity(workflowEntity, illustrativeAttachment, finalMemberships));
    });
    String finalUserName = userName;
    workFlows.forEach(workflow -> {
      setCanShowPending(workflow, finalUserName);
    });
    return workFlows;
  }

  private void setCanShowPending(WorkFlow workflow, String userName) {
    if (workflow != null) {
      Space space = ProcessesUtils.getProjectParentSpace(workflow.getProjectId());
      workflow.setCanShowPending(space != null
                                 && (spaceService.isSuperManager(userName) || spaceService.isMember(space, userName)));
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public int countWorkFlows(ProcessesFilter processesFilter) {
    return workFlowDAO.countWorkFlows(processesFilter);
  }

  private Map.Entry<String, List<String>> getUserMemberships(Long userIdentityId) {
    if (userIdentityId == null || userIdentityId <= 0) {
      return Map.entry("", new ArrayList<>());
    }
    Identity identity = identityManager.getIdentity(userIdentityId);
    if (identity == null) {
      return Map.entry("", new ArrayList<>());
    }
    String userName = identity.getRemoteId();
    org.exoplatform.services.security.Identity aclIdentity = userACL.getUserIdentity(userName);
    if (ProcessesUtils.isProcessesAdministrator(userACL, aclIdentity)) {
      return new AbstractMap.SimpleEntry<>(userName, null);
    }
    List<String> memberships = new ArrayList<>();
    memberships.add(userName);
    if (CollectionUtils.isNotEmpty(aclIdentity.getMemberships())) {
      memberships.addAll(aclIdentity.getMemberships()
                                    .stream()
                                    .flatMap(m -> toQueriedMemberships(m.getMembershipType(), m.getGroup()))
                                    .distinct()
                                    .toList());
    }
    return Map.entry(userName, memberships);
  }

  /**
   * A process stores the memberships of its managing space as 'manager:' and
   * 'member:' entries, which the lists match as strings: a '*' membership,
   * which the permissions count as both, is queried as both too
   */
  private Stream<String> toQueriedMemberships(String membershipType, String group) {
    String membership = membershipType + ":" + group;
    if (!MembershipEntry.ANY_TYPE.equals(membershipType)) {
      return Stream.of(membership);
    }
    return Stream.of(membership,
                     ProcessesUtils.MANAGER_MEMBERSHIP_TYPE + ":" + group,
                     ProcessesUtils.MEMBER_MEMBERSHIP_TYPE + ":" + group);
  }
}
