package org.exoplatform.processes.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.ws.rs.ext.RuntimeDelegate;

import org.apache.commons.lang3.StringUtils;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.security.MembershipEntry;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.file.model.FileInfo;
import org.exoplatform.commons.file.model.FileItem;
import org.exoplatform.commons.file.services.FileService;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.processes.Utils.EntityMapper;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.dao.WorkDraftCopyOriginDAO;
import org.exoplatform.processes.dao.WorkDraftDAO;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.WorkEntity;
import org.exoplatform.processes.entity.WorkDraftCopyOriginEntity;
import org.exoplatform.processes.entity.WorkFlowEntity;
import org.exoplatform.processes.model.CreatorIdentityEntity;
import org.exoplatform.processes.model.IdentityEntity;
import org.exoplatform.processes.model.IllustrativeAttachment;
import org.exoplatform.processes.model.ProcessesFilter;
import org.exoplatform.processes.model.ProfileEntity;
import org.exoplatform.processes.model.SkippedAttachment;
import org.exoplatform.processes.model.Work;
import org.exoplatform.processes.model.WorkFilter;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.model.WorkStatus;
import org.exoplatform.processes.rest.util.EntityBuilder;
import org.exoplatform.processes.service.ProcessesAttachmentService;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.organization.Membership;
import org.exoplatform.services.organization.MembershipHandler;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.impl.MembershipImpl;
import org.exoplatform.services.rest.impl.RuntimeDelegateImpl;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dao.TaskQuery;
import org.exoplatform.task.dao.condition.AggregateCondition;
import org.exoplatform.task.dao.condition.SingleCondition;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.dto.StatusDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.StatusService;
import org.exoplatform.task.service.TaskService;
import org.exoplatform.task.util.ProjectUtil;
import org.exoplatform.task.util.UserUtil;

@RunWith(MockitoJUnitRunner.Silent.class)
public class ProcessesStorageImplTest {

  private static final MockedStatic<CommonsUtils>   COMMONS_UTILS   = mockStatic(CommonsUtils.class);

  private static final MockedStatic<EntityMapper>   ENTITY_MAPPER   = mockStatic(EntityMapper.class);

  private static final MockedStatic<UserUtil>       USER_UTIL       = mockStatic(UserUtil.class);

  private static final MockedStatic<ProcessesUtils> PROCESSES_UTILS = mockStatic(ProcessesUtils.class);

  private static final MockedStatic<ProjectUtil>    PROJECT_UTIL    = mockStatic(ProjectUtil.class);

  @Mock
  private WorkFlowDAO                workFlowDAO;

  @Mock
  private WorkDraftDAO               workDraftDAO;

  @Mock
  private WorkDraftCopyOriginDAO     workDraftCopyOriginDAO;

  @Mock
  private IdentityManager            identityManager;

  @Mock
  private TaskService                taskService;

  @Mock
  private ProjectService             projectService;

  @Mock
  private StatusService              statusService;

  @Mock
  private SpaceService               spaceService;

  @Mock
  private MembershipHandler          membershipHandler;

  private ListenerService            listenerService;

  @Mock
  private ProcessesAttachmentService processesAttachmentService;

  @Mock
  private FileService                fileService;

  @Mock
  private UserACL                    userACL;

  private ProcessesStorage           processesStorage;

  @AfterClass
  public static void afterRunBare() throws Exception { // NOSONAR
    COMMONS_UTILS.close();
    ENTITY_MAPPER.close();
    USER_UTIL.close();
    PROCESSES_UTILS.close();
    PROJECT_UTIL.close();
  }

  @Before
  public void setUp() throws Exception {
    RuntimeDelegate.setInstance(new RuntimeDelegateImpl());
    listenerService = new ListenerService(new ExoContainerContext(null));
    listenerService = spy(listenerService);
    this.processesStorage = new ProcessesStorageImpl(workFlowDAO,
                                                     workDraftDAO,
                                                     workDraftCopyOriginDAO,
                                                     taskService,
                                                     projectService,
                                                     statusService,
                                                     identityManager,
                                                     spaceService,
                                                     listenerService,
                                                     processesAttachmentService,
                                                     fileService,
                                                     userACL);

  }

  @Test
  public void deleteWorkflowById() throws EntityNotFoundException {
    WorkFlowEntity workFlowEntity = mock(WorkFlowEntity.class);
    ProjectDto projectDto = mock(ProjectDto.class);
    List<WorkEntity> drafts = new ArrayList<>();
    drafts.add(new WorkEntity());
    when(workFlowDAO.find(1l)).thenReturn(null);
    Throwable exception = assertThrows(jakarta.persistence.EntityNotFoundException.class,
                                       () -> this.processesStorage.deleteWorkflowById(1l));
    assertEquals("Workflow not found", exception.getMessage());
    verify(projectService, times(0)).getProject(0l);
    verify(workFlowDAO, times(0)).delete(workFlowEntity);
    when(workFlowDAO.find(1l)).thenReturn(workFlowEntity);
    when(projectService.getProject(1L)).thenReturn(projectDto);
    when(projectDto.getId()).thenReturn(1L);
    when(workFlowEntity.getProjectId()).thenReturn(1L);
    when(workDraftDAO.getWorksByWorkflowId(1L)).thenReturn(drafts);
    this.processesStorage.deleteWorkflowById(1L);
    verify(workDraftDAO, times(1)).deleteAll(drafts);
    verify(projectService, times(1)).getProject(1L);
    verify(workFlowDAO, times(1)).delete(workFlowEntity);
    when(projectService.getProject(1L)).thenThrow(new EntityNotFoundException(1L, Object.class));
    this.processesStorage.deleteWorkflowById(1L);
    Throwable exception2 = assertThrows(EntityNotFoundException.class, () -> this.projectService.getProject(1L));
    assertEquals("Object does not exist with ID: 1", exception2.getMessage());
  }

  /**
   * An illustration file is stored with the size of its body, never the one
   * the client declares. Mutation: store the declared size, and this test
   * fails.
   */
  @Test
  public void anIllustrationIsStoredWithTheSizeOfItsBody() throws Exception {
    when(identityManager.getIdentity(1L)).thenReturn(mock(Identity.class));
    IllustrativeAttachment illustration = new IllustrativeAttachment();
    illustration.setFileName("image.png");
    illustration.setMimeType("image/png");
    illustration.setFileSize(1L);
    illustration.setFileBody("data:image/png;base64," + Base64.getEncoder().encodeToString(new byte[10]));
    WorkFlow workFlow = new WorkFlow();
    workFlow.setIllustrativeAttachment(illustration);
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(workFlow)).thenReturn(new WorkFlowEntity());

    try {
      processesStorage.saveWorkFlow(workFlow, 1L);
    } catch (RuntimeException e) {
      // The rest of the process save, not stubbed here, is outside this test
    }

    ArgumentCaptor<FileItem> stored = ArgumentCaptor.forClass(FileItem.class);
    verify(fileService).writeFile(stored.capture());
    assertEquals(10L, stored.getValue().getFileInfo().getSize());
  }

  @Test
  public void saveWorkflow() throws EntityNotFoundException {
    IllustrativeAttachment illustrativeAttachment = new IllustrativeAttachment(null,
                                                                               "image.png",
                                                                               "image/png",
                                                                               1365L,
                                                                               new Date().getTime());
    List<Attachment> attachments = new ArrayList<>();
    Attachment attachment = new Attachment();
    attachment.setId("1");
    attachments.add(attachment);
    Identity identity = mock(Identity.class);
    WorkFlow workFlow = mock(WorkFlow.class);
    List<String> memberships = new ArrayList<>();
    memberships.add("manager");
    memberships.add("participator");
    Set<String> managers = new HashSet<>(Arrays.asList(memberships.get(0)));
    Set<String> participators = new HashSet<>(Arrays.asList(memberships.get(1)));
    ProjectDto projectDto = new ProjectDto();
    Space space = mock(Space.class);
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesStorage.saveWorkFlow(null, 1l));
    assertEquals("workflow argument is null", exception1.getMessage());

    when(identityManager.getIdentity(1)).thenReturn(null);
    Throwable exception2 = assertThrows(IllegalArgumentException.class, () -> this.processesStorage.saveWorkFlow(workFlow, 1l));
    assertEquals("identity is not exist", exception2.getMessage());

    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(workFlow)).thenReturn(workFlowEntity);
    when(workFlow.getId()).thenReturn(0L);
    when(workFlow.getProjectId()).thenReturn(0L);
    when(workFlow.getSpaceId()).thenReturn("1");
    when(projectService.getProject(workFlow.getProjectId())).thenReturn(projectDto);
    when(identityManager.getIdentity(1)).thenReturn(identity);
    when(space.getGroupId()).thenReturn("/spaces/processes_space");
    when(space.getId()).thenReturn("2");
    when(spaceService.getSpaceByGroupId("/spaces/processes_space")).thenReturn(space);
    when(spaceService.getSpaceById("1")).thenReturn(space);
    USER_UTIL.when(() -> UserUtil.getSpaceMemberships(space.getGroupId())).thenReturn(memberships);
    workFlow.setDescription("anything");
    workFlow.setTitle("title");
    workFlow.setProjectId(1L);
    workFlow.setSpaceId("1");
    List<CreatorIdentityEntity> identityEntities = new ArrayList<>();
    ProfileEntity profile =
                          new ProfileEntity(StringUtils.isNotEmpty(space.getAvatarUrl()) ? space.getAvatarUrl()
                                                                                         : "/portal/rest/v1/social/spaces/"
                                                                                             + space.getPrettyName() + "/avatar",
                                            space.getDisplayName());
    IdentityEntity identityEntity = new IdentityEntity("", space.getPrettyName(), "space", profile);
    identityEntities.add(new CreatorIdentityEntity(identityEntity));
    profile = new ProfileEntity(null, "users");
    identityEntity = new IdentityEntity("group:users", "platform/users", "group", profile);
    identityEntities.add(new CreatorIdentityEntity(identityEntity));
    workFlow.setRequestsCreators(identityEntities);
    PROJECT_UTIL.when(() -> ProjectUtil.newProjectInstanceDto(workFlow.getTitle(),
                                           workFlow.getDescription(),
                                           managers,
                                           participators)).thenReturn(projectDto);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(workFlow.getProjectId())).thenReturn(space);
    projectDto.setId(1L);
    when(projectService.createProject(projectDto)).thenReturn(projectDto);
    doNothing().when(statusService).createInitialStatuses(projectDto);
    when(workFlow.getAttachments()).thenReturn(attachments.toArray(new Attachment[attachments.size()]));
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(workFlow)).thenReturn(workFlowEntity);
    WorkFlowEntity newWorkFlowEntity = new WorkFlowEntity();
    newWorkFlowEntity.setId(1L);
    newWorkFlowEntity.setProjectId(1L);
    newWorkFlowEntity.hashCode();
    newWorkFlowEntity.toString();
    newWorkFlowEntity.equals(workFlow);
    when(workFlowDAO.create(workFlowEntity)).thenReturn(newWorkFlowEntity);
    when(workFlowDAO.update(workFlowEntity)).thenReturn(newWorkFlowEntity);
    when(workFlow.getIllustrativeAttachment()).thenReturn(illustrativeAttachment);
    this.processesStorage.saveWorkFlow(workFlow, 1L);
    verify(workFlowDAO, times(1)).create(workFlowEntity);
    PROCESSES_UTILS.verify(() -> ProcessesUtils.broadcast(listenerService,
                                                          "exo.process.created",
                                                          1L,
                                                          EntityMapper.fromEntity(workFlowEntity, illustrativeAttachment, memberships)), times(1));
    verify(processesAttachmentService,
           times(1)).linkAttachmentsToEntity(attachments.toArray(new Attachment[0]), 1L, 1L, "workflow", 1L);
    when(workFlow.getId()).thenReturn(1L);
    this.processesStorage.saveWorkFlow(workFlow, 1L);
    verify(workFlowDAO, times(1)).update(workFlowEntity);
  }

  /**
   * The answer of a process save carries the same open requests flag as the
   * list, since the card the answer replaces shows its open requests line
   * only when the flag is set. Mutation: stop setting the flag on the saved
   * process and this test fails.
   */
  @Test
  public void saveWorkFlowAnswerCarriesTheFlagToShowOpenRequests() throws Exception {
    Identity identity = mock(Identity.class);
    when(identity.getRemoteId()).thenReturn("john");
    when(identityManager.getIdentity(5L)).thenReturn(identity);
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(1L);
    workFlow.setProjectId(1L);
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    workFlowEntity.setId(1L);
    workFlowEntity.setProjectId(1L);
    WorkFlow savedWorkFlow = new WorkFlow();
    savedWorkFlow.setId(1L);
    savedWorkFlow.setProjectId(1L);
    Space space = new Space();
    space.setId("1");
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(workFlow)).thenReturn(workFlowEntity);
    ENTITY_MAPPER.when(() -> EntityMapper.fromEntity(eq(workFlowEntity), any(), any())).thenReturn(savedWorkFlow);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(1L)).thenReturn(space);
    when(workFlowDAO.find(1L)).thenReturn(workFlowEntity);
    when(workFlowDAO.update(workFlowEntity)).thenReturn(workFlowEntity);
    workFlow.setSpaceId("1");
    workFlow.setRequestsCreators(new ArrayList<>());

    try {
      when(spaceService.isMember(space, "john")).thenReturn(true);
      assertTrue(this.processesStorage.saveWorkFlow(workFlow, 5L).isCanShowPending());

      when(spaceService.isMember(space, "john")).thenReturn(false);
      assertFalse(this.processesStorage.saveWorkFlow(workFlow, 5L).isCanShowPending());
    } finally {
      // The static mock is shared by the class
      PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(1L)).thenReturn(null);
    }
  }

  /**
   * A process stores its requester list as the shared conversion gives it,
   * the one the check of the documents the process may hold reads, so the
   * check decides the entries the save stores. Mutation: convert the list
   * here in another way and this test fails.
   */
  @Test
  public void saveWorkFlowStoresTheRequesterEntriesOfTheSharedConversion() throws Exception {
    when(identityManager.getIdentity(5L)).thenReturn(mock(Identity.class));
    List<CreatorIdentityEntity> requesters = List.of(new CreatorIdentityEntity(new IdentityEntity("",
                                                                                                  "hr",
                                                                                                  "space",
                                                                                                  new ProfileEntity(null,
                                                                                                                    "hr"))));
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(1L);
    workFlow.setProjectId(1L);
    workFlow.setRequestsCreators(requesters);
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    workFlowEntity.setId(1L);
    workFlowEntity.setProjectId(1L);
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(workFlow)).thenReturn(workFlowEntity);
    when(workFlowDAO.find(1L)).thenReturn(workFlowEntity);
    when(workFlowDAO.update(workFlowEntity)).thenReturn(workFlowEntity);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getRequesterEntries(spaceService, requesters))
                   .thenReturn(Set.of("/spaces/hr", "john"));

    this.processesStorage.saveWorkFlow(workFlow, 5L);

    assertEquals(Set.of("/spaces/hr", "john"), workFlowEntity.getManager());
  }

  /**
   * An update that sends no requester list keeps the stored requester
   * entries, never the ones the client's DTO carries. Mutation: store the
   * DTO's entries, or convert the missing list to none, and this test fails.
   */
  @Test
  public void saveWorkFlowWithoutARequesterListKeepsTheStoredEntries() throws Exception {
    when(identityManager.getIdentity(5L)).thenReturn(mock(Identity.class));
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(1L);
    workFlow.setProjectId(1L);
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    workFlowEntity.setId(1L);
    workFlowEntity.setProjectId(1L);
    workFlowEntity.setManager(new HashSet<>(List.of("/platform/users")));
    WorkFlowEntity storedEntity = new WorkFlowEntity();
    storedEntity.setId(1L);
    storedEntity.setManager(new HashSet<>(List.of("/spaces/hr", "john")));
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(workFlow)).thenReturn(workFlowEntity);
    when(workFlowDAO.find(1L)).thenReturn(storedEntity);
    when(workFlowDAO.update(workFlowEntity)).thenReturn(workFlowEntity);
    PROCESSES_UTILS.when(() -> ProcessesUtils.getRequesterEntries(spaceService, null)).thenReturn(new HashSet<>());

    this.processesStorage.saveWorkFlow(workFlow, 5L);

    assertEquals(Set.of("/spaces/hr", "john"), workFlowEntity.getManager());
  }

  /**
   * A new draft records the space each of its copies was copied from, as the
   * copy returns it, and gives it back by the copy's attachment id; deleting
   * the draft, or its process, deletes those records before the drafts.
   * Mutation: drop the record, give back another draft's, or leave the
   * records of a deleted draft or process, and this test fails.
   */
  @Test
  public void aDraftRecordsItsCopiesOriginsAndDeletesThemWithIt() throws Exception {
    when(identityManager.getIdentity(1L)).thenReturn(mock(Identity.class));
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(2L);
    workFlow.setProjectId(3L);
    Work work = new Work();
    work.setWorkFlow(workFlow);
    work.setAttachments(new ArrayList<>(List.of(new Attachment())));
    org.exoplatform.processes.entity.WorkEntity workEntity = new org.exoplatform.processes.entity.WorkEntity();
    workEntity.setId(7L);
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(work)).thenReturn(workEntity);
    // The draft's id is the one its creation gives it
    when(workDraftDAO.create(workEntity)).thenAnswer(invocation -> {
      workEntity.setId(7L);
      return workEntity;
    });
    when(processesAttachmentService.copyAttachmentsToEntity(work.getAttachments(), 1L, 2L, "workflow", 7L, "workdraft", 3L))
        .thenReturn(Map.of("copy", 5L));

    processesStorage.saveWorkDraft(work, 1L);

    verify(workDraftCopyOriginDAO).createAll(List.of(new WorkDraftCopyOriginEntity(null, 7L, "copy", 5L)));

    when(workDraftCopyOriginDAO.findByDraftIds(List.of(7L))).thenReturn(List.of(new WorkDraftCopyOriginEntity(1L, 7L, "copy", 5L),
                                                                                new WorkDraftCopyOriginEntity(2L,
                                                                                                              7L,
                                                                                                              "personal",
                                                                                                              0L)));
    assertEquals(Map.of("copy", 5L, "personal", 0L), processesStorage.getWorkDraftCopyOrigins(7L));

    List<WorkDraftCopyOriginEntity> origins = workDraftCopyOriginDAO.findByDraftIds(List.of(7L));
    when(workDraftDAO.find(7L)).thenReturn(workEntity);
    processesStorage.deleteWorkDraftById(7L);
    InOrder order = inOrder(workDraftCopyOriginDAO, workDraftDAO);
    order.verify(workDraftCopyOriginDAO).deleteAll(origins);
    order.verify(workDraftDAO).delete(workEntity);

    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    workFlowEntity.setProjectId(3L);
    when(workFlowDAO.find(2L)).thenReturn(workFlowEntity);
    when(workDraftDAO.getWorksByWorkflowId(2L)).thenReturn(List.of(workEntity));
    processesStorage.deleteWorkflowById(2L);
    verify(workDraftCopyOriginDAO, times(2)).deleteAll(origins);
  }

  @Test
  public void countWorksByWorkflow() throws Exception {
    processesStorage.countWorksByWorkflow(1L, false);
    verify(taskService, times(1)).countTasks(any());
    processesStorage.countWorksByWorkflow(1L, true);
    verify(taskService, times(2)).countTasks(any());
  }

  @Test
  public void deleteWorkById() throws EntityNotFoundException {
    TaskDto taskDto = mock(TaskDto.class);
    ProjectDto projectDto = mock(ProjectDto.class);
    StatusDto statusDto = mock(StatusDto.class);
    when(taskService.getTask(1L)).thenReturn(taskDto);
    when(taskDto.getStatus()).thenReturn(statusDto);
    when(statusDto.getProject()).thenReturn(projectDto);
    processesStorage.deleteWorkById(1L);
    verify(taskService, times(1)).removeTask(1L);
    when(taskService.getTask(1L)).thenThrow(EntityNotFoundException.class);
    processesStorage.deleteWorkById(1L);
    verify(taskService, times(1)).removeTask(1L);
  }

  @Test
  public void saveWork() throws EntityNotFoundException, IllegalAccessException, ObjectNotFoundException {
    List<Attachment> attachments = new ArrayList<>();
    Attachment attachment = new Attachment();
    attachment.setId("1");
    attachments.add(attachment);
    Work work = new Work();
    ProjectDto projectDto = new ProjectDto();
    projectDto.setId(1L);
    StatusDto statusDto = mock(StatusDto.class);
    TaskDto taskDto = mock(TaskDto.class);
    Identity identity = mock(Identity.class);
    Profile profile = new Profile();
    profile.setProperty("fullName", "Root root");
    org.exoplatform.processes.entity.WorkEntity WorkEntity = mock(org.exoplatform.processes.entity.WorkEntity.class);
    when(identity.getProfile()).thenReturn(profile);
    when(taskDto.getStatus()).thenReturn(statusDto);
    when(statusDto.getProject()).thenReturn(projectDto);
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesStorage.saveWork(null, 1l));
    assertEquals("work argument is null", exception1.getMessage());
    when(identityManager.getIdentity(1)).thenReturn(null);
    Throwable exception2 = assertThrows(IllegalArgumentException.class, () -> this.processesStorage.saveWork(work, 1l));
    assertEquals("identity is not exist", exception2.getMessage());
    work.setId(0L);
    work.setProjectId(1L);
    when(identityManager.getIdentity(1)).thenReturn(identity);
    when(projectService.getProject(work.getProjectId())).thenReturn(projectDto);
    ENTITY_MAPPER.when(() -> EntityMapper.workToTask(work)).thenReturn(taskDto);
    ENTITY_MAPPER.when(() -> EntityMapper.taskToWork(taskDto)).thenReturn(work);
    when(taskDto.getTitle()).thenReturn("");
    when(taskService.createTask(taskDto)).thenReturn(taskDto);
    processesStorage.saveWork(work, 1L);
    PROCESSES_UTILS.verify(() -> ProcessesUtils.broadcast(listenerService, "exo.process.request.created", work, projectDto), times(1));

    work.setIsDraft(true);
    work.setId(0);
    work.setDraftId(1L);
    work.setAttachments(new ArrayList<Attachment>());
    WorkFlow workFlow = new WorkFlow();
    workFlow.setProjectId(1L);
    when(taskDto.getId()).thenReturn(1L);
    when(workDraftDAO.find(1L)).thenReturn(WorkEntity);
    processesStorage.saveWork(work, 1L);
    verify(processesAttachmentService, times(1)).moveAttachmentsToEntity(new ArrayList<Attachment>(), 1L, 1L, "workdraft", 1L, "task", 1L);
    verify(workDraftDAO, times(1)).delete(WorkEntity);

    // the own files of a requester outside a protected space take their own way, and those not linked are answered
    work.setId(0);
    work.setOfOutsideRequester(true);
    List<SkippedAttachment> notLinked = List.of(new SkippedAttachment("own", 3L, "own", true));
    when(processesAttachmentService.moveOutsideRequesterAttachments(work.getAttachments(), 1L, 1L, 1L, 1L)).thenReturn(notLinked);
    assertEquals(notLinked, processesStorage.saveWork(work, 1L).getSkippedAttachments());
    verify(processesAttachmentService, times(1)).moveAttachmentsToEntity(any(), any(), any(), any(), any(), any(), any());
    work.setOfOutsideRequester(false);

    when(projectService.getProject(work.getProjectId())).thenThrow(EntityNotFoundException.class);

    work.setId(1L);
    when(taskService.getTask(work.getId())).thenReturn(taskDto);
    TaskDto updatedTask = new TaskDto();
    updatedTask.setCompleted(true);
    StatusDto statusDto1 = new StatusDto();
    statusDto1.setName("Canceled");
    statusDto1.setProject(projectDto);
    updatedTask.setStatus(statusDto1);
    when(taskService.updateTask(taskDto)).thenReturn(updatedTask);
    List<StatusDto> statuses = new ArrayList<>();
    statuses.add(statusDto1);
    when(statusService.getStatuses(1L)).thenReturn(statuses);
    work.setStatus("Canceled");
    processesStorage.saveWork(work, 1L);
    PROCESSES_UTILS.verify(() -> ProcessesUtils.broadcast(listenerService, "exo.process.request.canceled", updatedTask, updatedTask.getStatus().getProject()), times(1));
    verify(taskService, times(1)).updateTask(taskDto);

    when(taskService.getTask(work.getId())).thenThrow(EntityNotFoundException.class);
    Throwable exception3 = assertThrows(IllegalArgumentException.class, () -> this.processesStorage.saveWork(work, 1l));
    assertEquals("Task not found", exception3.getMessage());

    work.setId(0L);
    Throwable exception4 = assertThrows(IllegalArgumentException.class, () -> this.processesStorage.saveWork(work, 1l));
    assertEquals("Task's project not found", exception4.getMessage());
  }

  @Test
  public void saveWorkDraft() {
    Work work = new Work();
    work.setId(0L);
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(1L);
    workFlow.setProjectId(1L);
    org.exoplatform.processes.entity.WorkEntity workEntity = new org.exoplatform.processes.entity.WorkEntity();
    workEntity.setId(1L);
    workEntity.hashCode();
    workEntity.equals(workEntity);
    workEntity.toString();
    Identity identity = mock(Identity.class);
    when(identityManager.getIdentity(1)).thenReturn(null);
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesStorage.saveWorkDraft(work, 1l));
    assertEquals("identity is not exist", exception1.getMessage());
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(work)).thenReturn(workEntity);
    when(identityManager.getIdentity(1)).thenReturn(identity);
    work.setWorkFlow(workFlow);
    // The process's attachments the service selected for the requester: the draft copies that list
    List<Attachment> selectedAttachments = new ArrayList<>(List.of(new Attachment()));
    work.setAttachments(selectedAttachments);
    when(workDraftDAO.create(workEntity)).thenReturn(workEntity);
    processesStorage.saveWorkDraft(work, 1L);
    verify(processesAttachmentService, times(1)).copyAttachmentsToEntity(selectedAttachments,
                                                                         1L,
                                                                         work.getWorkFlow().getId(),
                                                                         "workflow",
                                                                         workEntity.getId(),
                                                                         "workdraft",
                                                                         1L);
    verify(processesAttachmentService, never()).copyAttachmentsToEntity(nullable(Long.class),
                                                                        nullable(Long.class),
                                                                        nullable(String.class),
                                                                        nullable(Long.class),
                                                                        nullable(String.class),
                                                                        nullable(Long.class));
    verify(workDraftDAO, times(1)).create(workEntity);
    work.setId(1L);
    processesStorage.saveWorkDraft(work, 1L);
    verify(workDraftDAO, times(1)).update(workEntity);
  }

  /**
   * A row saved as a request draft is a draft, whatever flag the client sent.
   * Mutation: keep the client's flag, and this test fails.
   */
  @Test
  public void aSavedRequestDraftIsADraft() {
    Identity identity = mock(Identity.class);
    when(identityManager.getIdentity(1L)).thenReturn(identity);
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(1L);
    Work created = new Work();
    created.setId(0L);
    created.setWorkFlow(workFlow);
    created.setIsDraft(false);
    org.exoplatform.processes.entity.WorkEntity createdEntity = new org.exoplatform.processes.entity.WorkEntity();
    createdEntity.setIsDraft(false);
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(created)).thenReturn(createdEntity);
    when(workDraftDAO.create(createdEntity)).thenReturn(createdEntity);
    Work updated = new Work();
    updated.setId(2L);
    updated.setWorkFlow(workFlow);
    updated.setIsDraft(false);
    org.exoplatform.processes.entity.WorkEntity updatedEntity = new org.exoplatform.processes.entity.WorkEntity();
    updatedEntity.setIsDraft(false);
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(updated)).thenReturn(updatedEntity);
    when(workDraftDAO.update(updatedEntity)).thenReturn(updatedEntity);

    processesStorage.saveWorkDraft(created, 1L);
    processesStorage.saveWorkDraft(updated, 1L);

    assertEquals(Boolean.TRUE, createdEntity.getIsDraft());
    assertEquals(Boolean.TRUE, updatedEntity.getIsDraft());
  }

  @Test
  public void deleteWorkDraftById() {
    org.exoplatform.processes.entity.WorkEntity WorkEntity = new org.exoplatform.processes.entity.WorkEntity();
    when(workDraftDAO.find(1L)).thenReturn(null);
    Throwable exception1 = assertThrows(jakarta.persistence.EntityNotFoundException.class,
                                        () -> this.processesStorage.deleteWorkDraftById(1l));
    assertEquals("Work Draft not found", exception1.getMessage());
    when(workDraftDAO.find(1L)).thenReturn(WorkEntity);
    processesStorage.deleteWorkDraftById(1L);
    verify(workDraftDAO, times(1)).delete(WorkEntity);
  }

  @Test
  public void getWorkById() throws Exception {
    TaskDto taskDto = mock(TaskDto.class);
    Identity identity = mock(Identity.class);
    List<TaskDto> list = new ArrayList<>();
    list.add(taskDto);
    when(identity.getRemoteId()).thenReturn("root");
    when(identityManager.getIdentity(1)).thenReturn(null);
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesStorage.getWorkById(1L, 1L));
    assertEquals("identity is not exist", exception1.getMessage());
    when(identityManager.getIdentity(1)).thenReturn(identity);
    when(taskService.findTasks(any(), ArgumentMatchers.anyInt(), ArgumentMatchers.anyInt())).thenReturn(list);
    processesStorage.getWorkById(1L, 1L);
    EntityMapper.taskToWork(taskDto);
    when(taskService.findTasks(any(), anyInt(), anyInt())).thenThrow(new EntityNotFoundException(1L, Object.class));
    Throwable exception2 = assertThrows(jakarta.persistence.EntityNotFoundException.class,
                                        () -> this.processesStorage.getWorkById(1L, 1L));
    assertEquals("work not found", exception2.getMessage());
  }

  @Test
  public void updateWorkCompleted() throws EntityNotFoundException {
    COMMONS_UTILS.when(() -> CommonsUtils.getService(SpaceService.class)).thenReturn(spaceService);
    TaskDto taskDto = new TaskDto();
    StatusDto statusDto = new StatusDto();
    statusDto.setId(1L);
    List<StatusDto> statusDtos = new ArrayList<>();
    List<TaskDto> taskDtos = new ArrayList<>();
    statusDto.setProject(new ProjectDto());
    taskDto.setStatus(statusDto);
    taskDto.setId(1);
    taskDto.setDescription("description");
    taskDto.setTitle("task");
    EntityMapper.toWorkStatuses(statusDtos);
    EntityMapper.tasksToWorkList(taskDtos);
    Work work = new Work();
    work.setId(1);
    List<Work> works = new ArrayList<>();
    works.add(work);
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    workFlowEntity.setId(1L);
    workFlowEntity.setCreatorId(1L);
    workFlowEntity.setModifierId(1L);
    workFlowEntity.setProjectId(22L);
    WorkFlow workFlow1 = new WorkFlow();
    workFlow1.setProjectId(1L);
    WorkFlow workFlow2 = new WorkFlow();
    workFlow2.setProjectId(2L);
    List<WorkFlow> workFlows = new ArrayList<>();
    workFlows.add(workFlow1);
    workFlows.add(workFlow2);
    WorkEntity workEntity = new WorkEntity();
    workEntity.setId(11L);
    workEntity.setCreatorId(1L);
    workEntity.setWorkFlow(workFlowEntity);
    workEntity.setIsDraft(true);
    workEntity.setWorkFlow(workFlowEntity);
    List<WorkEntity> workEntities = new ArrayList<>();
    workEntities.add(workEntity);
    EntityMapper.toEntity(work);
    EntityMapper.toEntity(workFlow2);
    List<WorkFlowEntity> workFlowEntities2 = EntityMapper.fromWorkFlows(workFlows);
    assertNotNull(workFlowEntities2);
    EntityMapper.workToTask(work);
    EntityMapper.toWorkStatus(statusDto);
    EntityMapper.fromEntity(workEntity);
    List<Work> works1 = EntityMapper.fromWorkEntities(workEntities);

    assertNotNull(works1);

    when(taskService.getTask(1L)).thenReturn(taskDto);
    processesStorage.updateWorkCompleted(1L, true);
    verify(taskService, times(1)).updateTask(taskDto);
    when(taskService.getTask(1L)).thenThrow(new EntityNotFoundException(1L, Object.class));
    Throwable exception2 = assertThrows(jakarta.persistence.EntityNotFoundException.class,
                                        () -> this.processesStorage.updateWorkCompleted(1L, true));
    assertEquals("work not found", exception2.getMessage());
  }

  @Test
  public void getWorks() throws Exception {
    TaskQuery taskQuery = mock(TaskQuery.class);
    WorkFilter workFilter = new WorkFilter();
    TaskDto taskDto = new TaskDto();
    taskDto.setTitle("task");
    taskDto.setId(11);
    List<TaskDto> tasks = new ArrayList<>();
    tasks.add(taskDto);
    Work work = new Work();
    List<Work> works = new ArrayList<>();
    List<org.exoplatform.processes.rest.model.WorkEntity> workEntities = EntityBuilder.toWorkEntityList(works);
    Assert.assertEquals(0, workEntities.size());
    works.add(work);
    workEntities = EntityBuilder.toWorkEntityList(works);
    Assert.assertEquals(1, workEntities.size());
    workFilter.setStatus("Request");
    workFilter.setQuery("test");
    workFilter.setCompleted(true);
    WorkFlow workFlow1 = new WorkFlow();
    workFlow1.setProjectId(1L);
    WorkFlow workFlow2 = new WorkFlow();
    workFlow2.setProjectId(2L);
    List<WorkFlow> workFlows = new ArrayList<>();
    workFlows.add(workFlow1);
    workFlows.add(workFlow2);
    ProjectDto projectDto = mock(ProjectDto.class);
    projectDto.setId(1L);
    String username = "testuser";
    org.exoplatform.services.security.Identity root = new org.exoplatform.services.security.Identity(username);
    ConversationState.setCurrent(new ConversationState(root));
    long currentOwnerId = 2;
    org.exoplatform.social.core.identity.model.Identity currentIdentity =
                                                                        new org.exoplatform.social.core.identity.model.Identity(OrganizationIdentityProvider.NAME,
                                                                                                                                username);
    currentIdentity.setId(String.valueOf(currentOwnerId));
    Profile currentProfile = new Profile();
    currentProfile.setProperty(Profile.FULL_NAME, username);
    currentIdentity.setProfile(currentProfile);

    when(identityManager.getIdentity(currentOwnerId)).thenReturn(currentIdentity);

    PROCESSES_UTILS.when(() -> ProcessesUtils.getUserNameByIdentityId(any(), anyLong())).thenCallRealMethod();
    String user = ProcessesUtils.getUserNameByIdentityId(identityManager, 1l);
    assertNotNull(user);
    COMMONS_UTILS.when(() -> CommonsUtils.getService(ProjectService.class)).thenReturn(projectService);
    when(projectService.getProject(1l)).thenReturn(projectDto);
    Space space = ProcessesUtils.getProjectParentSpace(1l);
    assertNull(space);
    when(processesStorage.findWorkFlows(any(), anyLong(), anyInt(), anyInt())).thenReturn(workFlows);
    when(taskService.findTasks(taskQuery, 0, 0)).thenReturn(tasks);
    ENTITY_MAPPER.when(() -> EntityMapper.tasksToWorkList(tasks)).thenReturn(works);
    processesStorage.getWorks(1L, workFilter, 0, 0);
    verify(taskService, times(1)).findTasks(any(), anyInt(), anyInt());
  }

  @Test
  public void getAvailableWorkStatuses() {
    WorkFlow workFlow1 = new WorkFlow();
    workFlow1.setProjectId(1L);
    WorkFlow workFlow2 = new WorkFlow();
    workFlow2.setProjectId(2L);
    List<WorkFlow> workFlows = new ArrayList<>();
    workFlows.add(workFlow1);
    workFlows.add(workFlow2);
    StatusDto statusDto = mock(StatusDto.class);
    List<StatusDto> statuses = new ArrayList<>();
    statuses.add(statusDto);
    WorkStatus workStatus = new WorkStatus();
    workStatus.setName("Request");
    workStatus.setId(1L);
    workStatus.setRank(20);
    List<WorkStatus> workStatuses = new ArrayList<>();
    workStatuses.add(workStatus);
    when(statusService.getStatuses(1L)).thenReturn(statuses);
    when(processesStorage.findAllWorkFlows(anyInt(), anyInt())).thenReturn(workFlows);
    ENTITY_MAPPER.when(() -> EntityMapper.toWorkStatuses(statuses)).thenReturn(workStatuses);

    List<WorkStatus> workStatusList = processesStorage.getAvailableWorkStatuses();
    assertEquals(1, workStatusList.size());
  }

  /**
   * A user gets the request statuses of the processes the user lists only.
   * Mutation: read every process instead, and this test fails.
   */
  @Test
  public void getAvailableWorkStatusesOfAUser() {
    Identity identity = mock(Identity.class);
    when(identityManager.getIdentity(5L)).thenReturn(identity);
    when(identity.getRemoteId()).thenReturn("user");
    org.exoplatform.services.security.Identity aclIdentity = mock(org.exoplatform.services.security.Identity.class);
    when(userACL.getUserIdentity("user")).thenReturn(aclIdentity);
    WorkFlowEntity listed = new WorkFlowEntity();
    listed.setProjectId(1L);
    ProcessesFilter filter = new ProcessesFilter();
    filter.setManager(false);
    when(workFlowDAO.findWorkFlows(filter, List.of("user"), 0, 0)).thenReturn(List.of(listed));
    WorkFlowEntity hidden = new WorkFlowEntity();
    hidden.setProjectId(2L);
    List<WorkFlowEntity> every = List.of(listed, hidden);
    when(workFlowDAO.findAllWorkFlows(0, 0)).thenReturn(every);
    WorkFlow listedWorkFlow = new WorkFlow();
    listedWorkFlow.setProjectId(1L);
    WorkFlow hiddenWorkFlow = new WorkFlow();
    hiddenWorkFlow.setProjectId(2L);
    ENTITY_MAPPER.when(() -> EntityMapper.fromWorkflowEntities(every)).thenReturn(List.of(listedWorkFlow, hiddenWorkFlow));
    List<StatusDto> listedStatuses = List.of(mock(StatusDto.class));
    List<StatusDto> hiddenStatuses = List.of(mock(StatusDto.class));
    when(statusService.getStatuses(1L)).thenReturn(listedStatuses);
    when(statusService.getStatuses(2L)).thenReturn(hiddenStatuses);
    WorkStatus listedStatus = new WorkStatus();
    listedStatus.setRank(10);
    WorkStatus hiddenStatus = new WorkStatus();
    hiddenStatus.setRank(20);
    ENTITY_MAPPER.when(() -> EntityMapper.toWorkStatuses(listedStatuses)).thenReturn(new ArrayList<>(List.of(listedStatus)));
    ENTITY_MAPPER.when(() -> EntityMapper.toWorkStatuses(hiddenStatuses)).thenReturn(new ArrayList<>(List.of(hiddenStatus)));

    assertEquals(List.of(listedStatus), processesStorage.getAvailableWorkStatuses(5L));
  }

  /**
   * A user also gets the request statuses of a process they no longer list, when
   * it holds requests they created, and not those of one holding none.
   * Mutation: drop the processes of the user's own requests, drop the
   * creator criterion, or query each process apart, and this test fails.
   */
  @Test
  @SuppressWarnings("unchecked")
  public void getAvailableWorkStatusesIncludeThoseOfTheUsersOwnRequests() throws Exception {
    Identity identity = mock(Identity.class);
    when(identityManager.getIdentity(5L)).thenReturn(identity);
    when(identity.getRemoteId()).thenReturn("user");
    org.exoplatform.services.security.Identity aclIdentity = mock(org.exoplatform.services.security.Identity.class);
    when(userACL.getUserIdentity("user")).thenReturn(aclIdentity);
    WorkFlowEntity listed = new WorkFlowEntity();
    listed.setProjectId(1L);
    ProcessesFilter filter = new ProcessesFilter();
    filter.setManager(false);
    when(workFlowDAO.findWorkFlows(filter, List.of("user"), 0, 0)).thenReturn(List.of(listed));
    WorkFlowEntity withOwnRequests = new WorkFlowEntity();
    withOwnRequests.setProjectId(2L);
    WorkFlowEntity withNone = new WorkFlowEntity();
    withNone.setProjectId(3L);
    when(workFlowDAO.findAllWorkFlows(0, 0)).thenReturn(List.of(listed, withOwnRequests, withNone));
    // Process 2 holds a request of the user, process 3 only a request of
    // someone else: the answer follows the query's creator criterion
    when(taskService.selectTaskField(any(TaskQuery.class), eq("status.project.id"))).thenAnswer(invocation -> {
      TaskQuery query = invocation.getArgument(0);
      Map<String, Object> criteria = criteriaOf(query);
      List<Long> projectsIds = (List<Long>) criteria.get("in status.project.id");
      Object creator = criteria.get("eq createdBy");
      return projectsIds.stream().filter(id -> id == 2L ? (creator == null || "user".equals(creator)) : id == 3L && creator == null).toList();
    });
    List<StatusDto> listedStatuses = List.of(mock(StatusDto.class));
    List<StatusDto> ownStatuses = List.of(mock(StatusDto.class));
    when(statusService.getStatuses(1L)).thenReturn(listedStatuses);
    when(statusService.getStatuses(2L)).thenReturn(ownStatuses);
    WorkStatus listedStatus = new WorkStatus();
    listedStatus.setRank(10);
    WorkStatus ownStatus = new WorkStatus();
    ownStatus.setRank(20);
    ENTITY_MAPPER.when(() -> EntityMapper.toWorkStatuses(listedStatuses)).thenReturn(new ArrayList<>(List.of(listedStatus)));
    ENTITY_MAPPER.when(() -> EntityMapper.toWorkStatuses(ownStatuses)).thenReturn(new ArrayList<>(List.of(ownStatus)));

    assertEquals(List.of(listedStatus, ownStatus), processesStorage.getAvailableWorkStatuses(5L));
    verify(statusService, never()).getStatuses(3L);
    ArgumentCaptor<TaskQuery> query = ArgumentCaptor.forClass(TaskQuery.class);
    verify(taskService, times(1)).selectTaskField(query.capture(), eq("status.project.id"));
    assertEquals("one query, for the processes the user doesn't list, on the requests the user created",
                 Map.of("in status.project.id", List.of(2L, 3L), "eq createdBy", "user"),
                 criteriaOf(query.getValue()));
  }

  /**
   * A processes administrator gets the request statuses of every process.
   * Mutation: query an empty membership list instead of none, or query the
   * requests of the processes the administrator lists already, and this test
   * fails.
   */
  @Test
  public void getAvailableWorkStatusesOfAProcessesAdministrator() {
    Identity identity = mock(Identity.class);
    when(identityManager.getIdentity(6L)).thenReturn(identity);
    when(identity.getRemoteId()).thenReturn("admin");
    org.exoplatform.services.security.Identity aclIdentity = mock(org.exoplatform.services.security.Identity.class);
    when(userACL.getUserIdentity("admin")).thenReturn(aclIdentity);
    PROCESSES_UTILS.when(() -> ProcessesUtils.isProcessesAdministrator(userACL, aclIdentity)).thenReturn(true);
    WorkFlowEntity process = new WorkFlowEntity();
    process.setProjectId(3L);
    ProcessesFilter filter = new ProcessesFilter();
    filter.setManager(false);
    when(workFlowDAO.findWorkFlows(filter, null, 0, 0)).thenReturn(List.of(process));
    when(workFlowDAO.findAllWorkFlows(0, 0)).thenReturn(List.of(process));
    List<StatusDto> statuses = List.of(mock(StatusDto.class));
    when(statusService.getStatuses(3L)).thenReturn(statuses);
    WorkStatus status = new WorkStatus();
    status.setRank(10);
    ENTITY_MAPPER.when(() -> EntityMapper.toWorkStatuses(statuses)).thenReturn(new ArrayList<>(List.of(status)));

    assertEquals(List.of(status), processesStorage.getAvailableWorkStatuses(6L));
    verify(taskService, never()).selectTaskField(any(), any());
  }

  @Test
  public void getIllustrationImageById() throws Exception {
    FileInfo fileInfo = new FileInfo(1L, "file", "image/png", "processesApp", 1253L, new Date(), null, "", false);
    FileItem fileItem = new FileItem(fileInfo.getId(),
                                     fileInfo.getName(),
                                     fileInfo.getMimetype(),
                                     fileInfo.getNameSpace(),
                                     fileInfo.getSize(),
                                     fileInfo.getUpdatedDate(),
                                     fileInfo.getUpdater(),
                                     fileInfo.isDeleted(),
                                     null);
    IllustrativeAttachment illustrativeAttachment = processesStorage.getIllustrationImageById(null);
    assertNull(illustrativeAttachment);
    when(fileService.getFile(1L)).thenReturn(null);
    Throwable exception = assertThrows(ObjectNotFoundException.class, () -> this.processesStorage.getIllustrationImageById(1L));
    assertEquals("Illustration image not found", exception.getMessage());
    when(fileService.getFile(1L)).thenReturn(fileItem);
    IllustrativeAttachment illustrativeAttachment1 = processesStorage.getIllustrationImageById(1L);
    assertNotNull(illustrativeAttachment1);
  }

  @Test
  public void testFindWorkflow() throws Exception {
    IllustrativeAttachment illustrativeAttachment = new IllustrativeAttachment(null,
                                                                               "image.png",
                                                                               "image/png",
                                                                               1365L,
                                                                               new Date().getTime());
    List<Attachment> attachments = new ArrayList<>();
    Attachment attachment = new Attachment();
    attachment.setId("1");
    attachments.add(attachment);
    Identity identity = mock(Identity.class);
    WorkFlow workFlow = mock(WorkFlow.class);
    List<String> memberships = new ArrayList<>();
    memberships.add("manager");
    memberships.add("participator");
    Set<String> managers = new HashSet<>(Arrays.asList(memberships.get(0)));
    Set<String> participators = new HashSet<>(Arrays.asList(memberships.get(1)));
    ProjectDto projectDto = new ProjectDto();
    Space space = mock(Space.class);
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(workFlow)).thenReturn(workFlowEntity);
    when(workFlow.getId()).thenReturn(0L);
    when(workFlow.getProjectId()).thenReturn(0L);
    when(workFlow.getSpaceId()).thenReturn("1");

    when(identityManager.getIdentity(1)).thenReturn(identity);
    when(identity.getRemoteId()).thenReturn("user");
    when(identity.getId()).thenReturn("1");
    org.exoplatform.services.security.Identity aclIdentity = mock(org.exoplatform.services.security.Identity.class);
    when(userACL.getUserIdentity("user")).thenReturn(aclIdentity);
    when(space.getGroupId()).thenReturn("/spaces/processes_space");
    when(spaceService.getSpaceByGroupId("/spaces/processes_space")).thenReturn(space);
    when(spaceService.getSpaceById("1")).thenReturn(space);
    USER_UTIL.when(() -> UserUtil.getSpaceMemberships(space.getGroupId())).thenReturn(memberships);
    workFlow.setDescription("anything");
    workFlow.setTitle("title");
    workFlow.setProjectId(1L);
    workFlow.setSpaceId("1");
    PROJECT_UTIL.when(() -> ProjectUtil.newProjectInstanceDto(workFlow.getTitle(),
                                           workFlow.getDescription(),
                                           managers,
                                           participators)).thenReturn(projectDto);
    projectDto.setId(1L);
    when(projectService.createProject(projectDto)).thenReturn(projectDto);
    doNothing().when(statusService).createInitialStatuses(projectDto);
    when(workFlow.getAttachments()).thenReturn(attachments.toArray(new Attachment[attachments.size()]));
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(workFlow)).thenReturn(workFlowEntity);
    WorkFlowEntity newWorkFlowEntity = new WorkFlowEntity();
    newWorkFlowEntity.setId(1L);
    newWorkFlowEntity.setProjectId(1L);
    newWorkFlowEntity.hashCode();
    newWorkFlowEntity.toString();
    newWorkFlowEntity.equals(workFlow);
    WorkFlowEntity newWorkFlowEntity1 = new WorkFlowEntity();
    newWorkFlowEntity1.setId(1L);
    newWorkFlowEntity1.setProjectId(1L);
    when(workFlowDAO.create(workFlowEntity)).thenReturn(newWorkFlowEntity);
    ProcessesFilter filter = new ProcessesFilter("", null, null, true);
    List<WorkFlowEntity> workFlowEntities = new ArrayList<>();
    workFlowEntities.add(newWorkFlowEntity);
    memberships = new ArrayList<>();
    memberships.add(identity.getRemoteId());
    memberships.add("member:/platform/administrators");
    memberships.add("*:/platform/administrators");
    memberships.add("manager:/platform/administrators");
    memberships.add("*:/platform/users");
    memberships.add("manager:/platform/users");
    memberships.add("member:/platform/users");
    when(workFlowDAO.findWorkFlows(filter, memberships, 0, 0)).thenReturn(workFlowEntities);
    when(workFlow.getIllustrativeAttachment()).thenReturn(illustrativeAttachment);
    this.processesStorage.saveWorkFlow(workFlow, 1L);
    assertEquals(null, this.processesStorage.getWorkFlowById(1, null));

    Collection<Membership> memberships_ = new ArrayList();
    MembershipImpl membership;
    membership = new MembershipImpl();
    membership.setMembershipType("member");
    membership.setUserName("user");
    membership.setGroupId("/platform/administrators");
    memberships_.add(membership);
    MembershipImpl admin = new MembershipImpl();
    admin.setMembershipType("*");
    admin.setUserName("user");
    admin.setGroupId("/platform/administrators");
    memberships_.add(admin);

    membership = new MembershipImpl();
    membership.setMembershipType("*");
    membership.setUserName("user");
    membership.setGroupId("/platform/users");
    memberships_.add(membership);

    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(workFlow.getProjectId())).thenReturn(space);
    ENTITY_MAPPER.when(() -> EntityMapper.fromEntity(newWorkFlowEntity1, null)).thenReturn(workFlow);
    when(aclIdentity.getMemberships()).thenReturn(memberships_.stream().map(m -> new MembershipEntry(m.getGroupId(), m.getMembershipType())).toList());
    assertEquals(1, this.processesStorage.findWorkFlows(filter, Long.parseLong(identity.getId()), 0, 0).size());

    MembershipImpl adminProcesses = new MembershipImpl();
    adminProcesses.setMembershipType("*");
    adminProcesses.setUserName("user");
    adminProcesses.setGroupId("/platform/processes");
    memberships_.add(adminProcesses);

    PROCESSES_UTILS.when(() -> ProcessesUtils.getProjectParentSpace(workFlow.getProjectId())).thenReturn(space);
    ENTITY_MAPPER.when(() -> EntityMapper.fromEntity(newWorkFlowEntity1, null)).thenReturn(workFlow);

    when(aclIdentity.getMemberships()).thenReturn(memberships_.stream().map(m -> new MembershipEntry(m.getGroupId(), m.getMembershipType())).toList());
    assertEquals(0, this.processesStorage.findWorkFlows(filter, Long.parseLong(identity.getId()), 0, 0).size());
  }

  @Test
  public void countWorkflow() {
    IllustrativeAttachment illustrativeAttachment = new IllustrativeAttachment(null,
                                                                               "image.png",
                                                                               "image/png",
                                                                               1365L,
                                                                               new Date().getTime());
    List<Attachment> attachments = new ArrayList<>();
    Attachment attachment = new Attachment();
    attachment.setId("1");
    attachments.add(attachment);
    Identity identity = mock(Identity.class);
    WorkFlow workFlow = mock(WorkFlow.class);
    List<String> memberships = new ArrayList<>();
    memberships.add("manager");
    memberships.add("participator");
    Set<String> managers = new HashSet<>(Arrays.asList(memberships.get(0)));
    Set<String> participators = new HashSet<>(Arrays.asList(memberships.get(1)));
    ProjectDto projectDto = new ProjectDto();
    Space space = mock(Space.class);
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(workFlow)).thenReturn(workFlowEntity);
    when(workFlow.getId()).thenReturn(0L);
    when(workFlow.getProjectId()).thenReturn(0L);
    when(workFlow.getSpaceId()).thenReturn("1");

    when(identityManager.getIdentity(1)).thenReturn(identity);
    when(space.getGroupId()).thenReturn("/spaces/processes_space");
    when(spaceService.getSpaceByGroupId("/spaces/processes_space")).thenReturn(space);
    when(spaceService.getSpaceById("1")).thenReturn(space);
    USER_UTIL.when(() -> UserUtil.getSpaceMemberships(space.getGroupId())).thenReturn(memberships);
    workFlow.setDescription("anything");
    workFlow.setTitle("title");
    workFlow.setProjectId(1L);
    workFlow.setSpaceId("1");
    PROJECT_UTIL.when(() -> ProjectUtil.newProjectInstanceDto(workFlow.getTitle(),
                                           workFlow.getDescription(),
                                           managers,
                                           participators)).thenReturn(projectDto);
    projectDto.setId(1L);
    when(projectService.createProject(projectDto)).thenReturn(projectDto);
    doNothing().when(statusService).createInitialStatuses(projectDto);
    when(workFlow.getAttachments()).thenReturn(attachments.toArray(new Attachment[attachments.size()]));
    ENTITY_MAPPER.when(() -> EntityMapper.toEntity(workFlow)).thenReturn(workFlowEntity);
    WorkFlowEntity newWorkFlowEntity = new WorkFlowEntity();
    newWorkFlowEntity.setId(1L);
    newWorkFlowEntity.setProjectId(1L);
    newWorkFlowEntity.hashCode();
    newWorkFlowEntity.toString();
    newWorkFlowEntity.equals(workFlow);
    when(workFlowDAO.create(workFlowEntity)).thenReturn(newWorkFlowEntity);
    ProcessesFilter filter = new ProcessesFilter("", null, true, true);
    when(workFlowDAO.countWorkFlows(filter)).thenReturn(1);
    when(workFlow.getIllustrativeAttachment()).thenReturn(illustrativeAttachment);
    List<CreatorIdentityEntity> identityEntities = new ArrayList<>();
    ProfileEntity profile =
                          new ProfileEntity(StringUtils.isNotEmpty(space.getAvatarUrl()) ? space.getAvatarUrl()
                                                                                         : "/portal/rest/v1/social/spaces/"
                                                                                             + space.getPrettyName() + "/avatar",
                                            space.getDisplayName());
    IdentityEntity identityEntity = new IdentityEntity("", space.getPrettyName(), "space", profile);
    identityEntities.add(new CreatorIdentityEntity(identityEntity));
    profile = new ProfileEntity(null, "users");
    identityEntity = new IdentityEntity("group:users", "platform/users", "group", profile);
    identityEntities.add(new CreatorIdentityEntity(identityEntity));
    workFlow.setRequestsCreators(identityEntities);
    this.processesStorage.saveWorkFlow(workFlow, 1L);
    assertEquals(1, this.processesStorage.countWorkFlows(filter));
  }

  /**
   * The processes a user manages are those whose managing space the user
   * administers: the manager filter queries the manager memberships only,
   * while the other lists query all of them, and a '*' membership, which the
   * permissions count as both, is queried as a manager and a member one too.
   * Mutation: query every membership with the manager filter, or stop
   * expanding the '*' membership, and this test fails.
   */
  @Test
  public void findWorkFlowsManagedByTheUserQueriesTheManagerMembershipsOnly() {
    mockAclIdentity(5L,
                    "john",
                    new MembershipEntry("/spaces/hr", "member"),
                    new MembershipEntry("/spaces/hr", "manager"),
                    new MembershipEntry("/spaces/legal", "*"));
    ProcessesFilter managedFilter = new ProcessesFilter("managed", null, true, false);
    ProcessesFilter allFilter = new ProcessesFilter("all", null, null, false);

    this.processesStorage.findWorkFlows(managedFilter, 5L, 0, 10);
    this.processesStorage.findWorkFlows(allFilter, 5L, 0, 10);

    verify(workFlowDAO).findWorkFlows(eq(managedFilter),
                                      argThat(memberships -> memberships.size() == 2
                                          && memberships.containsAll(List.of("manager:/spaces/hr", "manager:/spaces/legal"))),
                                      eq(0),
                                      eq(10));
    verify(workFlowDAO).findWorkFlows(eq(allFilter),
                                      argThat(memberships -> memberships.size() == 6
                                          && memberships.containsAll(List.of("john",
                                                                             "member:/spaces/hr",
                                                                             "manager:/spaces/hr",
                                                                             "*:/spaces/legal",
                                                                             "manager:/spaces/legal",
                                                                             "member:/spaces/legal"))),
                                      eq(0),
                                      eq(10));
  }

  /**
   * A user who administers no space manages no process: the manager filter
   * lists nothing, without a query. Mutation: query with every membership and
   * this test fails.
   */
  @Test
  public void findWorkFlowsManagedByASpaceMemberListsNothing() {
    mockAclIdentity(5L, "jane", new MembershipEntry("/spaces/hr", "member"));
    ProcessesFilter managedFilter = new ProcessesFilter("managed", null, true, false);

    assertTrue(this.processesStorage.findWorkFlows(managedFilter, 5L, 0, 10).isEmpty());
    verify(workFlowDAO, never()).findWorkFlows(eq(managedFilter), any(), anyInt(), anyInt());
  }

  /**
   * A processes administrator, platform administrators included, holds every
   * permission on every process: the storage maps the process without
   * membership restriction. Mutation: test the /platform/processes membership
   * alone and this test fails.
   */
  @Test
  public void getWorkFlowByIdGivesTheProcessesAdministratorsEveryPermission() {
    org.exoplatform.services.security.Identity aclIdentity = mockAclIdentity(6L, "admin");
    PROCESSES_UTILS.when(() -> ProcessesUtils.isProcessesAdministrator(userACL, aclIdentity)).thenReturn(true);
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    when(workFlowDAO.find(1L)).thenReturn(workFlowEntity);

    this.processesStorage.getWorkFlowById(1L, 6L);

    ENTITY_MAPPER.verify(() -> EntityMapper.fromEntity(workFlowEntity, null));
  }

  private org.exoplatform.services.security.Identity mockAclIdentity(long identityId,
                                                                    String username,
                                                                    MembershipEntry... memberships) {
    Identity identity = mock(Identity.class);
    when(identity.getRemoteId()).thenReturn(username);
    when(identityManager.getIdentity(identityId)).thenReturn(identity);
    org.exoplatform.services.security.Identity aclIdentity = new org.exoplatform.services.security.Identity(username,
                                                                                                             List.of(memberships));
    when(userACL.getUserIdentity(username)).thenReturn(aclIdentity);
    return aclIdentity;
  }

  private static Map<String, Object> criteriaOf(TaskQuery query) {
    Map<String, Object> criteria = new HashMap<>();
    ((AggregateCondition) query.getCondition()).getConditions().forEach(condition -> {
      SingleCondition<?> single = (SingleCondition<?>) condition;
      criteria.put(single.getType() + " " + single.getField(), single.getValue());
    });
    return criteria;
  }
}
