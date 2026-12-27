package org.exoplatform.processes.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.processes.exception.RequestBusyException;
import org.exoplatform.processes.model.WorkFlowLabel;
import org.exoplatform.processes.Utils.EntityMapper;
import org.exoplatform.task.dao.ProjectQuery;
import org.exoplatform.task.dao.condition.AggregateCondition;
import org.exoplatform.task.dao.condition.Condition;
import org.exoplatform.task.dao.condition.Conditions;
import org.exoplatform.task.dao.condition.SingleCondition;
import org.exoplatform.task.dto.LabelDto;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.task.service.LabelService;
import org.exoplatform.commons.file.services.FileStorageException;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.model.IllustrativeAttachment;
import org.exoplatform.processes.model.ProcessPermission;
import org.exoplatform.processes.model.ProcessesFilter;
import org.exoplatform.processes.model.RequestFile;
import org.exoplatform.processes.model.RequestFiles;
import org.exoplatform.processes.model.RequestToDecide;
import org.exoplatform.processes.model.Work;
import org.exoplatform.processes.model.WorkFilter;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.model.WorkStatus;
import org.exoplatform.processes.storage.ProcessesStorage;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.StatusService;

@RunWith(MockitoJUnitRunner.Silent.class)
public class ProcessesServiceImplTest {

  private static final String    PROCESS_SPACE_GROUP = "/spaces/hr";

  private static final long      PROCESS_PROJECT_ID  = 10L;

  private static final long      OTHER_PROJECT_ID    = 20L;

  private static final long      WORKFLOW_ID         = 7L;

  private static final long      WORK_ID             = 100L;

  private static final long      NON_PROCESS_TASK_ID = 200L;

  /** A task created in Tasks, in the project the process feeds. */
  private static final long      PLAIN_TASK_ID       = 201L;

  private static final long      DECIDED_WORK_ID     = 101L;

  private static final long      UNKNOWN_ID          = 999L;

  private static final long      DRAFT_ID            = 50L;

  private static final long      CREATOR_ID          = 1L;

  private static final long      PROJECT_MANAGER_ID  = 2L;

  private static final long      NON_MEMBER_ID       = 3L;

  private static final long      OTHER_SPACE_ID      = 4L;

  private static final long      PARTICIPANT_ID      = 5L;

  private static final long      PROCESSES_ADMIN_ID  = 6L;

  private static final long      PLATFORM_ADMIN_ID   = 7L;

  private static final long      DISABLED_USER_ID    = 8L;

  @Mock
  private LabelService labelService;

  @Mock
  private ListenerService listenerService;

  @Mock
  private ProcessesStorage       processesStorage;

  @Mock
  private ProjectService         projectService;

  @Mock
  private IdentityManager        identityManager;

  @Mock
  private UserACL                userACL;

  @Mock
  private SpaceService           spaceService;

  @Mock
  private ProcessesAttachmentService processesAttachmentService;

  @Mock
  private StatusService          statusService;

  @Mock
  private ProcessTranslationService processTranslationService;

  private ProcessesServiceImpl   processesService;

  private WorkFlow               disabledWorkFlow, enabledWorkFlow;

  private Work                   work1, work2;

  private final List<WorkFlow>   enabledWorkFlowList  = new ArrayList<>();

  private final List<WorkFlow>   disabledWorkFlowList = new ArrayList<>();

  private final List<WorkFlow>   allWorkFlowList      = new ArrayList<>();

  private final List<Work>       allWorkList          = new ArrayList<>();

  @FunctionalInterface
  private interface WorkWrite {
    void run(long workId, long userIdentityId) throws Exception;
  }

  @Before
  public void setUp() throws Exception {
    this.processesService = spy(new ProcessesServiceImpl(processesStorage,
                                                     projectService,
                                                     identityManager,
                                                     userACL,
                                                     spaceService,
                                                     processesAttachmentService,
                                                     statusService,
                                                     labelService,
                                                     listenerService,
                                                     processTranslationService));
    // The save of a process's rows runs in a transaction the platform aspect
    // begins; the unit tests call its body directly
    doAnswer(invocation -> processesService.writeWorkFlowRows(invocation.getArgument(0),
                                                              invocation.getArgument(1))).when(processesService)
                                                                                         .saveWorkFlowRows(any(), anyLong());
    when(processesStorage.createProject(any())).thenAnswer(invocation -> invocation.getArgument(0));
    when(processesStorage.saveWorkFlow(any(), anyLong())).thenAnswer(invocation -> invocation.getArgument(0));
    disabledWorkFlow = new WorkFlow();
    disabledWorkFlow.setEnabled(false);
    enabledWorkFlow = new WorkFlow();
    enabledWorkFlow.setId(1L);
    enabledWorkFlow.setEnabled(true);

    allWorkFlowList.add(disabledWorkFlow);
    allWorkFlowList.add(disabledWorkFlow);

    enabledWorkFlowList.add(enabledWorkFlow);
    disabledWorkFlowList.add(disabledWorkFlow);

    allWorkList.add(work1);
    allWorkList.add(work2);

    mockUser(CREATOR_ID, "creator", new MembershipEntry(PROCESS_SPACE_GROUP, "member"));
    mockUser(PROJECT_MANAGER_ID, "manager", new MembershipEntry(PROCESS_SPACE_GROUP, "manager"));
    mockUser(NON_MEMBER_ID, "nonmember");
    mockUser(OTHER_SPACE_ID, "otherspace", new MembershipEntry("/spaces/sales", "manager"));
    mockUser(PARTICIPANT_ID, "participant", new MembershipEntry(PROCESS_SPACE_GROUP, "member"));
    mockUser(PROCESSES_ADMIN_ID, "processesadmin", new MembershipEntry("/platform/processes", "*"));
    org.exoplatform.services.security.Identity platformAdmin = mockUser(PLATFORM_ADMIN_ID, "admin");
    when(userACL.isAdministrator(platformAdmin)).thenReturn(true);
    mockUser(DISABLED_USER_ID, "disabled", new MembershipEntry(PROCESS_SPACE_GROUP, "manager"));
    when(identityManager.getIdentity(DISABLED_USER_ID)).thenReturn(socialIdentity(DISABLED_USER_ID, "disabled", false));

    ProjectDto project = new ProjectDto();
    project.setId(PROCESS_PROJECT_ID);
    project.setManager(new HashSet<>(Collections.singletonList(new MembershipEntry(PROCESS_SPACE_GROUP,
                                                                                   "manager").toString())));
    project.setParticipator(new HashSet<>(Collections.singletonList(new MembershipEntry(PROCESS_SPACE_GROUP,
                                                                                        "member").toString())));
    when(projectService.getProject(PROCESS_PROJECT_ID)).thenReturn(project);

    WorkFlow processWorkFlow = new WorkFlow();
    processWorkFlow.setId(WORKFLOW_ID);
    processWorkFlow.setProjectId(PROCESS_PROJECT_ID);
    processWorkFlow.setEnabled(true);
    when(processesStorage.getWorkFlowByProjectId(PROCESS_PROJECT_ID)).thenReturn(processWorkFlow);
    when(processesStorage.getWorkFlowByProjectId(OTHER_PROJECT_ID)).thenReturn(null);
    // Every stored task is a request of the process but the plain tasks
    when(processesStorage.getRequestWorkFlowId(anyLong())).thenReturn(WORKFLOW_ID);
    when(processesStorage.getRequestWorkFlowId(NON_PROCESS_TASK_ID)).thenReturn(null);
    when(processesStorage.getRequestWorkFlowId(PLAIN_TASK_ID)).thenReturn(null);
    when(processesStorage.getWorkById(PLAIN_TASK_ID)).thenReturn(storedWork(PLAIN_TASK_ID, PROCESS_PROJECT_ID));

    when(processesStorage.getWorkById(WORK_ID)).thenReturn(storedWork(WORK_ID, PROCESS_PROJECT_ID));
    when(processesStorage.getWorkById(NON_PROCESS_TASK_ID)).thenReturn(storedWork(NON_PROCESS_TASK_ID, OTHER_PROJECT_ID));
    Work decidedWork = storedWork(DECIDED_WORK_ID, PROCESS_PROJECT_ID);
    decidedWork.setStatus("Validated");
    decidedWork.setCompleted(true);
    when(processesStorage.getWorkById(DECIDED_WORK_ID)).thenReturn(decidedWork);
    when(processesStorage.getWorkById(UNKNOWN_ID)).thenReturn(null);
  }

  @Test
  public void getWorkFlows() throws IllegalAccessException {

    ProcessesFilter processesFilter = new ProcessesFilter();
    processesFilter.setEnabled(true);
    processesFilter.setQuery("test");
    when(processesStorage.findWorkFlows(processesFilter, PARTICIPANT_ID, 0, 10)).thenReturn(enabledWorkFlowList);

    List<WorkFlow> enabledResult = processesService.getWorkFlows(processesFilter, 0, 10, PARTICIPANT_ID);
    assertEquals(enabledWorkFlowList, enabledResult);
    assertEquals(1, enabledResult.size());
    assertTrue(enabledResult.get(0).isEnabled());
  }

  /**
   * A user who isn't active lists no process. Mutation: drop the active user
   * check from getWorkFlows and this test fails.
   */
  @Test
  public void getWorkFlowsRefusesAnInactiveUser() {
    assertThrows(IllegalAccessException.class,
                 () -> processesService.getWorkFlows(new ProcessesFilter(), 0, 10, DISABLED_USER_ID));
    verify(processesStorage, never()).findWorkFlows(any(), anyLong(), anyInt(), anyInt());
  }

  @Test
  public void getWorks() throws Exception {

    WorkFilter workFilter = new WorkFilter();
    workFilter.setQuery("test");
    when(processesStorage.getWorks(0L, workFilter, 0, 10)).thenReturn(allWorkList);
    assertEquals(processesService.getWorks(0L, workFilter, 0, 10), allWorkList);
  }

  @Test
  public void getWorkFlowByProjectId() throws Exception {

    when(processesStorage.getWorkFlowByProjectId(0L)).thenReturn(enabledWorkFlow);
    assertEquals(processesService.getWorkFlowByProjectId(0L).getId(), 1L);
  }

  @Test
  public void getWorkFlow() throws IllegalAccessException {

    when(processesStorage.getWorkFlowById(1L, null)).thenReturn(enabledWorkFlow);
    assertEquals(processesService.getWorkFlow(1L, null).getId(), 1L);
  }

  @Test
  public void countWorkFlows() throws IllegalAccessException {

    ProcessesFilter processesFilter = new ProcessesFilter();
    processesFilter.setEnabled(true);
    processesFilter.setQuery("test");
    when(processesStorage.countWorkFlows(processesFilter)).thenReturn(enabledWorkFlowList.size());
    assertEquals(processesService.countWorkFlows(processesFilter, 0L), enabledWorkFlowList.size());
  }

  @Test
  public void updateWorkflow() throws ObjectNotFoundException, IllegalAccessException {
    WorkFlow workFlow = new WorkFlow();
    WorkFlow updatedWorkflow = new WorkFlow();
    updatedWorkflow.setId(1L);
    updatedWorkflow.setDescription("anything");
    updatedWorkflow.setAcl(new ProcessPermission(true, true, false, false));
    workFlow.setId(0L);
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesService.updateWorkFlow(null, 1l));
    assertEquals("Workflow Type is mandatory", exception1.getMessage());
    verify(processesStorage, times(0)).getWorkById(1L);

    Throwable exception2 = assertThrows(IllegalArgumentException.class, () -> this.processesService.updateWorkFlow(workFlow, 1l));
    assertEquals("workflow type id must not be equal to 0", exception2.getMessage());
    verify(processesStorage, times(0)).getWorkById(1L);

    workFlow.setId(1L);
    when(processesStorage.getWorkFlowById(workFlow.getId(), 1L)).thenReturn(null);
    Throwable exception3 = assertThrows(ObjectNotFoundException.class, () -> this.processesService.updateWorkFlow(workFlow, 1l));
    assertEquals("oldWorkFlow is not exist", exception3.getMessage());

    workFlow.setAcl(new ProcessPermission(true, true, false, false));
    when(processesStorage.getWorkFlowById(workFlow.getId(), 1L)).thenReturn(workFlow);
    Throwable exception4 = assertThrows(IllegalArgumentException.class, () -> this.processesService.updateWorkFlow(workFlow, 1l));
    assertEquals("there are no changes to save", exception4.getMessage());

    // A refused update leaves the translations as they are
    verify(processTranslationService, never()).keepDefaultLanguage(nullable(WorkFlow.class));

    when(processesStorage.getWorkFlowById(workFlow.getId(), 1L)).thenReturn(updatedWorkflow);
    this.processesService.updateWorkFlow(workFlow, 1l);
    verify(processesStorage, times(1)).saveWorkFlow(workFlow, 1L);
    // The saved process's default-language translations follow its columns
    verify(processTranslationService, times(1)).keepDefaultLanguage(nullable(WorkFlow.class));
  }

  /**
   * A user who can't edit the stored workflow, resolved with the user's own
   * memberships, is refused before anything is saved. Mutation: drop the
   * canEdit guard, or resolve the workflow with a null user id (which the
   * storage answers with no permission at all), and this test fails.
   */
  @Test
  public void updateWorkflowIsRefusedWhenUserCantEditIt() {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(WORKFLOW_ID);
    workFlow.setDescription("new description");
    WorkFlow storedWorkFlow = new WorkFlow();
    storedWorkFlow.setId(WORKFLOW_ID);
    storedWorkFlow.setAcl(new ProcessPermission(false, false, false, true));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, NON_MEMBER_ID)).thenReturn(storedWorkFlow);

    assertThrows(IllegalAccessException.class, () -> processesService.updateWorkFlow(workFlow, NON_MEMBER_ID));
    verify(processesStorage, never()).saveWorkFlow(any(), anyLong());
  }

  /**
   * An update that sends the request makers of a process whose stored ones
   * include a group the group store fails to read is refused before the first
   * write: no label is created and nothing is saved. An update that omits
   * them never reads the store and is saved. Mutation: drop the check, move
   * it after the writes, or run it on an update that omits the request
   * makers, and this test fails.
   *
   * @throws Exception never, the mocks throw only where stubbed
   */
  @Test
  public void anUpdateThatCantReadAStoredGroupWritesNothing() throws Exception {
    WorkFlow storedWorkFlow = new WorkFlow();
    storedWorkFlow.setId(WORKFLOW_ID);
    storedWorkFlow.setProjectId(PROCESS_PROJECT_ID);
    storedWorkFlow.setAcl(new ProcessPermission(true, true, false, false));
    storedWorkFlow.setManager(new HashSet<>(Collections.singletonList("/broken/group")));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(storedWorkFlow);
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(WORKFLOW_ID);
    workFlow.setDescription("new description");
    workFlow.setLabels(Collections.singletonList(new WorkFlowLabel(0L, "Urgent")));
    workFlow.setRequestsCreators(new ArrayList<>());

    try (MockedStatic<EntityMapper> entityMapper = mockStatic(EntityMapper.class)) {
      entityMapper.when(() -> EntityMapper.isDisplayableCreator("/broken/group")).thenThrow(new IllegalStateException("store down"));

      assertThrows(IllegalStateException.class, () -> processesService.updateWorkFlow(workFlow, PARTICIPANT_ID));
      verify(labelService, never()).createLabel(any());
      verify(processesStorage, never()).saveWorkFlow(any(), anyLong());

      WorkFlow withoutMakers = new WorkFlow();
      withoutMakers.setId(WORKFLOW_ID);
      withoutMakers.setDescription("another description");
      processesService.updateWorkFlow(withoutMakers, PARTICIPANT_ID);
      verify(processesStorage).saveWorkFlow(any(), anyLong());
    }
  }

  /**
   * The stored project and creation data of a process are kept on update: a
   * project id sent by the client would re-point the process, and re-assign the
   * managers of that other project. Mutation: drop any of the three resets and
   * this test fails.
   */
  @Test
  public void updateWorkflowKeepsTheStoredProjectAndCreation() throws Exception {
    java.util.Date createdDate = new java.util.Date(1000L);
    WorkFlow storedWorkFlow = new WorkFlow();
    storedWorkFlow.setId(WORKFLOW_ID);
    storedWorkFlow.setProjectId(PROCESS_PROJECT_ID);
    storedWorkFlow.setCreatorId(CREATOR_ID);
    storedWorkFlow.setCreatedDate(createdDate);
    storedWorkFlow.setAcl(new ProcessPermission(true, true, false, false));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(storedWorkFlow);
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(WORKFLOW_ID);
    workFlow.setDescription("new description");
    workFlow.setProjectId(OTHER_PROJECT_ID);
    workFlow.setCreatorId(PARTICIPANT_ID);
    workFlow.setCreatedDate(new java.util.Date(2000L));

    processesService.updateWorkFlow(workFlow, PARTICIPANT_ID);

    ArgumentCaptor<WorkFlow> saved = ArgumentCaptor.forClass(WorkFlow.class);
    verify(processesStorage).saveWorkFlow(saved.capture(), anyLong());
    assertEquals(PROCESS_PROJECT_ID, saved.getValue().getProjectId());
    assertEquals(CREATOR_ID, saved.getValue().getCreatorId());
    assertEquals(createdDate, saved.getValue().getCreatedDate());
  }

  /**
   * An update that sends no labels keeps the stored ones; labels sent replace
   * them, each read back from Task as a label of the process's project, and
   * an edit of the labels alone is a change; a label of another project is
   * refused before anything is saved. Mutation: let absent labels clear the
   * stored ones, save the client's labels unchecked, or leave the labels out
   * of the comparison, and this test fails.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void anUpdateKeepsOrReplacesTheLabelsOfItsProject() throws Exception {
    WorkFlow storedWorkFlow = new WorkFlow();
    storedWorkFlow.setId(WORKFLOW_ID);
    storedWorkFlow.setTitle("Leave request");
    storedWorkFlow.setProjectId(PROCESS_PROJECT_ID);
    storedWorkFlow.setLabels(List.of(new WorkFlowLabel(5L, "Holiday")));
    storedWorkFlow.setAcl(new ProcessPermission(true, true, false, false));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(storedWorkFlow);
    ProjectDto project = new ProjectDto();
    project.setId(PROCESS_PROJECT_ID);
    when(projectService.getProject(PROCESS_PROJECT_ID)).thenReturn(project);
    when(labelService.getLabel(6L)).thenReturn(taskLabel(6L, "Urgent", PROCESS_PROJECT_ID));
    when(labelService.getLabel(7L)).thenReturn(taskLabel(7L, "Elsewhere", OTHER_PROJECT_ID));

    WorkFlow renamed = new WorkFlow();
    renamed.setId(WORKFLOW_ID);
    renamed.setTitle("Leave requests");
    processesService.updateWorkFlow(renamed, PARTICIPANT_ID);
    WorkFlow relabelled = new WorkFlow();
    relabelled.setId(WORKFLOW_ID);
    relabelled.setTitle("Leave request");
    relabelled.setAcl(new ProcessPermission(true, true, false, false));
    relabelled.setLabels(List.of(new WorkFlowLabel(6L, "a name the client sent")));
    processesService.updateWorkFlow(relabelled, PARTICIPANT_ID);
    // The same labels as stored, and nothing else, is no change
    when(labelService.getLabel(5L)).thenReturn(taskLabel(5L, "Holiday", PROCESS_PROJECT_ID));
    WorkFlow unchanged = new WorkFlow();
    unchanged.setId(WORKFLOW_ID);
    unchanged.setTitle("Leave request");
    unchanged.setAcl(new ProcessPermission(true, true, false, false));
    unchanged.setLabels(List.of(new WorkFlowLabel(5L, "Holiday")));
    assertEquals("there are no changes to save",
                 assertThrows(IllegalArgumentException.class, () -> processesService.updateWorkFlow(unchanged, PARTICIPANT_ID)).getMessage());

    ArgumentCaptor<WorkFlow> saved = ArgumentCaptor.forClass(WorkFlow.class);
    verify(processesStorage, times(2)).saveWorkFlow(saved.capture(), anyLong());
    assertEquals(List.of(new WorkFlowLabel(5L, "Holiday")), saved.getAllValues().get(0).getLabels());
    assertEquals(List.of(new WorkFlowLabel(6L, "Urgent")), saved.getAllValues().get(1).getLabels());

    WorkFlow elsewhere = new WorkFlow();
    elsewhere.setId(WORKFLOW_ID);
    elsewhere.setTitle("Leave request");
    elsewhere.setLabels(List.of(new WorkFlowLabel(7L, "Elsewhere")));
    IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                                                    () -> processesService.updateWorkFlow(elsewhere, PARTICIPANT_ID));
    assertEquals("processes.label.notInProject", refusal.getMessage());
    verify(processesStorage, times(2)).saveWorkFlow(any(), anyLong());
  }

  /**
   * A new process always creates its own project: a project id sent by the
   * client would bind the process to an existing project, which deleting the
   * process then removes. Mutation: drop the reset and this test fails.
   */
  @Test
  public void createWorkflowNeverBindsAnExistingProject() throws Exception {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setProjectId(OTHER_PROJECT_ID);

    processesService.createWorkFlow(workFlow, PROCESSES_ADMIN_ID);

    ArgumentCaptor<WorkFlow> saved = ArgumentCaptor.forClass(WorkFlow.class);
    verify(processesStorage).saveWorkFlow(saved.capture(), anyLong());
    assertEquals(0L, saved.getValue().getProjectId());
  }

  /**
   * An illustration sent on update is always saved as the stored illustration
   * file, so that the storage never keeps, overwrites or serves a file the
   * client names; a process with no stored illustration gets a new file.
   * Mutation: drop the illustration id reset and this test fails.
   */
  @Test
  public void updateWorkflowKeepsTheStoredIllustrationFile() throws Exception {
    WorkFlow storedWorkFlow = new WorkFlow();
    storedWorkFlow.setId(WORKFLOW_ID);
    storedWorkFlow.setIllustrativeAttachment(new IllustrativeAttachment(55L));
    storedWorkFlow.setAcl(new ProcessPermission(true, true, false, false));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(storedWorkFlow);
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(WORKFLOW_ID);
    workFlow.setIllustrativeAttachment(new IllustrativeAttachment(99L, "image.png", "image/png", 10L, null));

    processesService.updateWorkFlow(workFlow, PARTICIPANT_ID);

    ArgumentCaptor<WorkFlow> saved = ArgumentCaptor.forClass(WorkFlow.class);
    verify(processesStorage).saveWorkFlow(saved.capture(), anyLong());
    assertEquals(Long.valueOf(55L), saved.getValue().getIllustrativeAttachment().getId());

    storedWorkFlow.setIllustrativeAttachment(new IllustrativeAttachment((Long) null));
    workFlow.setIllustrativeAttachment(new IllustrativeAttachment(99L, "image.png", "image/png", 10L, null));
    processesService.updateWorkFlow(workFlow, PARTICIPANT_ID);
    verify(processesStorage, times(2)).saveWorkFlow(saved.capture(), anyLong());
    assertNull(saved.getValue().getIllustrativeAttachment().getId());
  }

  /**
   * A process illustration is stored only as base64 data of an image other
   * than SVG, of at most the bounded size once decoded, on creation as on
   * update; a save that sends no image data keeps the stored one. Mutation:
   * drop the type check, let SVG through, drop the size bound or the decoding
   * check, or check a save with no image data, and this test fails.
   */
  @Test
  public void aProcessIllustrationIsABoundedImage() throws Exception {
    String smallBody = "data:image/png;base64," + Base64.getEncoder().encodeToString(new byte[10]);
    String largeBody = "data:image/png;base64,"
        + Base64.getEncoder().encodeToString(new byte[(int) ProcessesServiceImpl.MAX_ILLUSTRATION_SIZE + 1]);
    for (String type : new String[] { "text/html", "image/svg+xml", " Image/SVG+XML", null, "image/png,image/svg+xml",
        "image/png, text/html", "image/png;charset=utf-8", "image/", "image/tiff", "image/x-icon", "image/avif" }) {
      WorkFlow created = new WorkFlow();
      created.setIllustrativeAttachment(sentIllustration("image", smallBody, type));
      assertThrows(type, IllegalArgumentException.class, () -> processesService.createWorkFlow(created, PROCESSES_ADMIN_ID));
    }
    WorkFlow tooLarge = new WorkFlow();
    tooLarge.setIllustrativeAttachment(sentIllustration("image.png", largeBody, "image/png"));
    assertThrows(IllegalArgumentException.class, () -> processesService.createWorkFlow(tooLarge, PROCESSES_ADMIN_ID));
    WorkFlow tooLargeUnpadded = new WorkFlow();
    tooLargeUnpadded.setIllustrativeAttachment(sentIllustration("image.png",
                                                                "data:image/png;base64,"
                                                                    + Base64.getEncoder()
                                                                                      .withoutPadding()
                                                                                      .encodeToString(new byte[(int) ProcessesServiceImpl.MAX_ILLUSTRATION_SIZE
                                                                                          + 1]),
                                                                "image/png"));
    assertThrows(IllegalArgumentException.class, () -> processesService.createWorkFlow(tooLargeUnpadded, PROCESSES_ADMIN_ID));
    for (String data : new String[] { "AAAAA", "AA=", "AAAA AAAA", "AAAA\nAAAA" }) {
      WorkFlow malformed = new WorkFlow();
      malformed.setIllustrativeAttachment(sentIllustration("image.png", "data:image/png;base64," + data, "image/png"));
      assertThrows(data, IllegalArgumentException.class, () -> processesService.createWorkFlow(malformed, PROCESSES_ADMIN_ID));
    }

    WorkFlow storedWorkFlow = new WorkFlow();
    storedWorkFlow.setId(WORKFLOW_ID);
    storedWorkFlow.setAcl(new ProcessPermission(true, true, false, false));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(storedWorkFlow);
    WorkFlow updated = new WorkFlow();
    updated.setId(WORKFLOW_ID);
    updated.setIllustrativeAttachment(sentIllustration("image.svg", smallBody, "image/svg+xml"));
    assertThrows(IllegalArgumentException.class, () -> processesService.updateWorkFlow(updated, PARTICIPANT_ID));
    verify(processesStorage, never()).saveWorkFlow(any(), anyLong());

    // A body that holds no image data is refused as a whole, whatever its
    // type: only a null body keeps the stored illustration
    for (String noData : new String[] { "data:image/svg+xml,<svg/>", "data:image/png,AAAA", "", "AAAA", "data:image/svg+xml;base64,",
        "data:image/png;base64," }) {
      for (String type : new String[] { "image/svg+xml", "image/png" }) {
        WorkFlow noImageData = new WorkFlow();
        noImageData.setId(WORKFLOW_ID);
        noImageData.setIllustrativeAttachment(sentIllustration("image", noData, type));
        assertThrows(noData + " " + type, IllegalArgumentException.class, () -> processesService.updateWorkFlow(noImageData, PARTICIPANT_ID));
        WorkFlow newNoImageData = new WorkFlow();
        newNoImageData.setIllustrativeAttachment(sentIllustration("image", noData, type));
        assertThrows(noData + " " + type,
                     IllegalArgumentException.class,
                     () -> processesService.createWorkFlow(newNoImageData, PROCESSES_ADMIN_ID));
      }
    }
    verify(processesStorage, never()).saveWorkFlow(any(), anyLong());

    // A process edited with its stored illustration resends no image data,
    // whatever type is stored: it is saved and keeps that illustration
    WorkFlow kept = new WorkFlow();
    kept.setId(WORKFLOW_ID);
    kept.setTitle("edited");
    kept.setIllustrativeAttachment(sentIllustration("image.svg", null, "image/svg+xml"));
    processesService.updateWorkFlow(kept, PARTICIPANT_ID);
    verify(processesStorage).saveWorkFlow(kept, PARTICIPANT_ID);

    WorkFlow image = new WorkFlow();
    image.setIllustrativeAttachment(sentIllustration("image.png", smallBody, "image/png"));
    processesService.createWorkFlow(image, PROCESSES_ADMIN_ID);
    verify(processesStorage).saveWorkFlow(image, PROCESSES_ADMIN_ID);
    String maxBody = "data:image/webp;base64,"
        + Base64.getEncoder().withoutPadding().encodeToString(new byte[(int) ProcessesServiceImpl.MAX_ILLUSTRATION_SIZE]);
    WorkFlow largest = new WorkFlow();
    largest.setIllustrativeAttachment(sentIllustration("image.webp", maxBody, " IMAGE/WEBP "));
    processesService.createWorkFlow(largest, PROCESSES_ADMIN_ID);
    verify(processesStorage).saveWorkFlow(largest, PROCESSES_ADMIN_ID);
    assertEquals("image/webp", largest.getIllustrativeAttachment().getMimeType());
    String maxPaddedBody = "data:image/png;base64,"
        + Base64.getEncoder().encodeToString(new byte[(int) ProcessesServiceImpl.MAX_ILLUSTRATION_SIZE]);
    assertEquals(true, maxPaddedBody.endsWith("="));
    WorkFlow largestPadded = new WorkFlow();
    largestPadded.setIllustrativeAttachment(sentIllustration("image.png", maxPaddedBody, "image/png"));
    processesService.createWorkFlow(largestPadded, PROCESSES_ADMIN_ID);
    verify(processesStorage).saveWorkFlow(largestPadded, PROCESSES_ADMIN_ID);
  }

  private static IllustrativeAttachment sentIllustration(String fileName, String fileBody, String mimeType) {
    IllustrativeAttachment illustration = new IllustrativeAttachment();
    illustration.setFileName(fileName);
    illustration.setFileBody(fileBody);
    illustration.setMimeType(mimeType);
    return illustration;
  }

  /**
   * A new process never reuses an existing illustration file. Mutation: drop
   * the illustration id reset and this test fails.
   */
  @Test
  public void createWorkflowNeverReusesAnIllustrationFile() throws Exception {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setIllustrativeAttachment(new IllustrativeAttachment(99L, "image.png", "image/png", 10L, null));

    processesService.createWorkFlow(workFlow, PROCESSES_ADMIN_ID);

    ArgumentCaptor<WorkFlow> saved = ArgumentCaptor.forClass(WorkFlow.class);
    verify(processesStorage).saveWorkFlow(saved.capture(), anyLong());
    assertNull(saved.getValue().getIllustrativeAttachment().getId());
  }

  /**
   * An icon chosen on update unlinks the stored image, and a new image sent
   * replaces the icon: a process shows one of them, never both. Mutation: drop
   * either branch of the exclusion and its assertion fails.
   */
  @Test
  public void updateWorkflowShowsAnIconOrAnImageNeverBoth() throws Exception {
    WorkFlow storedWorkFlow = new WorkFlow();
    storedWorkFlow.setId(WORKFLOW_ID);
    storedWorkFlow.setIllustrativeAttachment(new IllustrativeAttachment(55L));
    storedWorkFlow.setAcl(new ProcessPermission(true, true, false, false));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(storedWorkFlow);
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(WORKFLOW_ID);
    workFlow.setImage(" fas fa-cog ");
    workFlow.setIllustrativeAttachment(new IllustrativeAttachment(55L, "image.png", "image/png", 10L, null));

    processesService.updateWorkFlow(workFlow, PARTICIPANT_ID);

    ArgumentCaptor<WorkFlow> saved = ArgumentCaptor.forClass(WorkFlow.class);
    verify(processesStorage).saveWorkFlow(saved.capture(), anyLong());
    assertEquals("fas fa-cog", saved.getValue().getImage());
    assertEquals(Long.valueOf(55L), saved.getValue().getIllustrativeAttachment().getId());
    assertNull(saved.getValue().getIllustrativeAttachment().getFileName());

    IllustrativeAttachment newImage = new IllustrativeAttachment(null, "image.png", "image/png", 10L, null);
    newImage.setFileBody("data:image/png;base64,AA==");
    workFlow.setImage("fas fa-cog");
    workFlow.setIllustrativeAttachment(newImage);
    processesService.updateWorkFlow(workFlow, PARTICIPANT_ID);
    verify(processesStorage, times(2)).saveWorkFlow(saved.capture(), anyLong());
    assertNull(saved.getValue().getImage());
    assertEquals("image.png", saved.getValue().getIllustrativeAttachment().getFileName());

    // With no stored image, an icon sends no illustration, so an unchanged
    // process stays unchanged
    storedWorkFlow.setIllustrativeAttachment(null);
    workFlow.setImage("fas fa-cog");
    workFlow.setIllustrativeAttachment(null);
    processesService.updateWorkFlow(workFlow, PARTICIPANT_ID);
    verify(processesStorage, times(3)).saveWorkFlow(saved.capture(), anyLong());
    assertNull(saved.getValue().getIllustrativeAttachment());
  }

  /**
   * A new process with an icon gets no image, and an icon value that is no icon
   * name is refused before any write. Mutation: drop the icon check and the
   * refusal assertion fails; send an illustration to remove when none is stored
   * and the no-image assertion fails.
   */
  @Test
  public void createWorkflowTakesOnlyAnIconName() throws Exception {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setImage("fas fa-cog");
    workFlow.setIllustrativeAttachment(new IllustrativeAttachment(99L, "image.png", "image/png", 10L, null));

    processesService.createWorkFlow(workFlow, PROCESSES_ADMIN_ID);

    ArgumentCaptor<WorkFlow> saved = ArgumentCaptor.forClass(WorkFlow.class);
    verify(processesStorage).saveWorkFlow(saved.capture(), anyLong());
    assertEquals("fas fa-cog", saved.getValue().getImage());
    assertNull(saved.getValue().getIllustrativeAttachment());

    WorkFlow invalid = new WorkFlow();
    invalid.setImage("fa-cog\" onmouseover=\"alert(1)");
    IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                                                    () -> processesService.createWorkFlow(invalid, PROCESSES_ADMIN_ID));
    assertEquals("processes.icon.invalid", refusal.getMessage());
    verify(processesStorage).saveWorkFlow(any(), anyLong());
  }

  /**
   * A user reads a process by its id only when they participate in it or may
   * add a request to it, and only as an active user; the platform's own read,
   * with no user, is not refused. Mutation: drop the visibility check, or the
   * active user check, and this test fails.
   */
  @Test
  public void getWorkFlowIsGuarded() throws Exception {
    WorkFlow hidden = new WorkFlow();
    hidden.setAcl(new ProcessPermission(false, false, false, false));
    WorkFlow participated = new WorkFlow();
    participated.setAcl(new ProcessPermission(true, false, false, false));
    WorkFlow requestable = new WorkFlow();
    requestable.setAcl(new ProcessPermission(false, false, false, true));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, NON_MEMBER_ID)).thenReturn(hidden);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(participated);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(requestable);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, null)).thenReturn(hidden);

    assertNull(processesService.getWorkFlow(WORKFLOW_ID, NON_MEMBER_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.getWorkFlow(WORKFLOW_ID, DISABLED_USER_ID));
    verify(processesStorage, never()).getWorkFlowById(WORKFLOW_ID, DISABLED_USER_ID);
    assertNull(processesService.getWorkFlow(UNKNOWN_ID, PARTICIPANT_ID));

    assertEquals(participated, processesService.getWorkFlow(WORKFLOW_ID, PARTICIPANT_ID));
    assertEquals(requestable, processesService.getWorkFlow(WORKFLOW_ID, CREATOR_ID));
    assertEquals(hidden, processesService.getWorkFlow(WORKFLOW_ID, null));
  }

  /**
   * The request statuses are read for an active user, with that user's
   * process lists. Mutation: drop the active user check, and this test fails.
   */
  @Test
  public void getAvailableWorkStatusesIsReadForTheUser() throws Exception {
    List<WorkStatus> statuses = List.of(new WorkStatus());
    when(processesStorage.getAvailableWorkStatuses(CREATOR_ID)).thenReturn(statuses);

    assertThrows(IllegalAccessException.class, () -> processesService.getAvailableWorkStatuses(DISABLED_USER_ID));
    verify(processesStorage, never()).getAvailableWorkStatuses(anyLong());
    assertEquals(statuses, processesService.getAvailableWorkStatuses(CREATOR_ID));
    verify(processesStorage, never()).getAvailableWorkStatuses();
  }

  /**
   * A process's request counts are given to the active users who see the
   * process in their lists (participators and request creators) and to whom
   * the process card shows them (canShowPending): the members of the space
   * owning the process's project, and the space super managers. Anyone else
   * is answered as if the process were missing. The count is the requests of
   * every process feeding the project, never its tasks. Mutation: drop the
   * visibility check, the active user check, the space check, either branch
   * of the space check or its missing-space guard, count the first process
   * only, or count the project's tasks, and this test fails.
   */
  @Test
  public void countWorksByWorkflowIsGuarded() throws Exception {
    WorkFlow stored = new WorkFlow();
    stored.setId(WORKFLOW_ID);
    when(processesStorage.getWorkFlowByProjectId(PROCESS_PROJECT_ID)).thenReturn(stored);
    WorkFlow hidden = new WorkFlow();
    hidden.setId(WORKFLOW_ID);
    hidden.setAcl(new ProcessPermission(false, false, false, false));
    WorkFlow participated = new WorkFlow();
    participated.setId(WORKFLOW_ID);
    participated.setAcl(new ProcessPermission(true, true, false, false));
    WorkFlow requestable = new WorkFlow();
    requestable.setId(WORKFLOW_ID);
    requestable.setAcl(new ProcessPermission(false, false, false, true));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, NON_MEMBER_ID)).thenReturn(hidden);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(participated);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(requestable);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PROJECT_MANAGER_ID)).thenReturn(requestable);
    List<Long> projectWorkFlowIds = List.of(WORKFLOW_ID, WORKFLOW_ID + 1);
    when(processesStorage.getWorkFlowIdsByProjectId(PROCESS_PROJECT_ID)).thenReturn(projectWorkFlowIds);
    when(processesStorage.countRequests(projectWorkFlowIds, false)).thenReturn(4L);
    Space processSpace = new Space();
    processSpace.setId("1");
    processSpace.setGroupId(PROCESS_SPACE_GROUP);
    when(spaceService.getSpaceByGroupId(PROCESS_SPACE_GROUP)).thenReturn(processSpace);
    when(spaceService.isMember(processSpace, "participant")).thenReturn(true);
    // "nonmember" is a member of the process's space, so only the visibility check refuses it
    when(spaceService.isMember(processSpace, "nonmember")).thenReturn(true);
    when(spaceService.isSuperManager("manager")).thenReturn(true);

    assertThrows(ObjectNotFoundException.class, () -> processesService.countWorksByWorkflow(OTHER_PROJECT_ID, false, CREATOR_ID));
    assertThrows("a space member who cannot see the process is refused",
                 ObjectNotFoundException.class,
                 () -> processesService.countWorksByWorkflow(PROCESS_PROJECT_ID, false, NON_MEMBER_ID));
    assertThrows(IllegalAccessException.class,
                 () -> processesService.countWorksByWorkflow(PROCESS_PROJECT_ID, false, DISABLED_USER_ID));
    verify(processesStorage, never()).countRequests(anyList(), nullable(Boolean.class));

    assertThrows("a request creator outside the process's space is refused",
                 ObjectNotFoundException.class,
                 () -> processesService.countWorksByWorkflow(PROCESS_PROJECT_ID, false, CREATOR_ID));
    verify(processesStorage, never()).countRequests(anyList(), nullable(Boolean.class));

    assertEquals("a member of the process's space gets the count",
                 4,
                 processesService.countWorksByWorkflow(PROCESS_PROJECT_ID, false, PARTICIPANT_ID));
    assertEquals("a space super manager gets the count",
                 4,
                 processesService.countWorksByWorkflow(PROCESS_PROJECT_ID, false, PROJECT_MANAGER_ID));

    when(spaceService.getSpaceByGroupId(PROCESS_SPACE_GROUP)).thenReturn(null);
    assertThrows("no count for a process whose project has no space, even for a space super manager",
                 ObjectNotFoundException.class,
                 () -> processesService.countWorksByWorkflow(PROCESS_PROJECT_ID, false, PROJECT_MANAGER_ID));
    verify(processesStorage, times(2)).countRequests(projectWorkFlowIds, false);
    verify(processesStorage, never()).countWorksByWorkflow(anyLong(), anyBoolean());
  }

  /**
   * A process illustration is served to the active users who see the process
   * in their lists (participators and request creators), never read with a
   * null user. Mutation: drop the canAccess/canAddRequest guard, either of its
   * two branches, or the active user check, and this test fails.
   */
  @Test
  public void getWorkFlowIllustrationIsGuarded() throws Exception {
    WorkFlow hidden = new WorkFlow();
    hidden.setIllustrativeAttachment(new IllustrativeAttachment(55L));
    hidden.setAcl(new ProcessPermission(false, false, false, false));
    WorkFlow participated = new WorkFlow();
    participated.setIllustrativeAttachment(new IllustrativeAttachment(55L));
    participated.setAcl(new ProcessPermission(true, true, false, false));
    WorkFlow requestable = new WorkFlow();
    requestable.setIllustrativeAttachment(new IllustrativeAttachment(55L));
    requestable.setAcl(new ProcessPermission(false, false, false, true));
    WorkFlow withoutIllustration = new WorkFlow();
    withoutIllustration.setIllustrativeAttachment(new IllustrativeAttachment((Long) null));
    withoutIllustration.setAcl(new ProcessPermission(true, true, false, false));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, NON_MEMBER_ID)).thenReturn(hidden);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(participated);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(requestable);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PROJECT_MANAGER_ID)).thenReturn(withoutIllustration);

    assertThrows(ObjectNotFoundException.class, () -> processesService.getWorkFlowIllustration(UNKNOWN_ID, CREATOR_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.getWorkFlowIllustration(WORKFLOW_ID, NON_MEMBER_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.getWorkFlowIllustration(WORKFLOW_ID, DISABLED_USER_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.getWorkFlowIllustration(WORKFLOW_ID, PROJECT_MANAGER_ID));
    verify(processesStorage, never()).getIllustrationImageById(any());

    processesService.getWorkFlowIllustration(WORKFLOW_ID, PARTICIPANT_ID);
    processesService.getWorkFlowIllustration(WORKFLOW_ID, CREATOR_ID);
    verify(processesStorage, times(2)).getIllustrationImageById(55L);
  }

  /**
   * Moving a process to another space hands its project, and the management of
   * its requests, to the target space's managers: an editor of the process who
   * isn't a processes administrator may move it only as a manager of both
   * spaces, while a platform administrator moves it as a processes one. A user
   * who passes that guard is then refused the move itself, since the process
   * keeps a task project other processes may feed; an update in the same
   * space saves. Mutation: drop the move guard, its current-space or
   * target-space check, the processes administrator branch, or the refusal of
   * a space change, and this test fails.
   */
  @Test
  public void updateWorkflowSpaceMoveIsGuarded() throws Exception {
    Space currentSpace = new Space();
    currentSpace.setId("1");
    currentSpace.setGroupId(PROCESS_SPACE_GROUP);
    Space targetSpace = new Space();
    targetSpace.setId("2");
    targetSpace.setGroupId("/spaces/sales");
    when(spaceService.getSpaceByGroupId(PROCESS_SPACE_GROUP)).thenReturn(currentSpace);
    when(spaceService.getSpaceById("2")).thenReturn(targetSpace);
    for (long userId : Arrays.asList(PARTICIPANT_ID, PROJECT_MANAGER_ID, OTHER_SPACE_ID, PROCESSES_ADMIN_ID, PLATFORM_ADMIN_ID)) {
      WorkFlow storedWorkFlow = new WorkFlow();
      storedWorkFlow.setId(WORKFLOW_ID);
      storedWorkFlow.setProjectId(PROCESS_PROJECT_ID);
      storedWorkFlow.setAcl(new ProcessPermission(true, true, false, false));
      when(processesStorage.getWorkFlowById(WORKFLOW_ID, userId)).thenReturn(storedWorkFlow);
    }
    when(spaceService.isManager(currentSpace, "manager")).thenReturn(true);
    when(spaceService.isManager(targetSpace, "otherspace")).thenReturn(true);

    // A space the editor can't see answers as a missing one, one they see is refused
    for (String spaceId : List.of("2", "99")) {
      assertEquals("processes.space.notFound",
                   assertThrows(IllegalArgumentException.class,
                                () -> processesService.updateWorkFlow(movedWorkFlow(spaceId), PARTICIPANT_ID)).getMessage());
    }
    when(spaceService.canViewSpace(eq(targetSpace), any())).thenReturn(true);
    assertThrows(IllegalAccessException.class, () -> processesService.updateWorkFlow(movedWorkFlow("2"), PARTICIPANT_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.updateWorkFlow(movedWorkFlow("2"), PROJECT_MANAGER_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.updateWorkFlow(movedWorkFlow("2"), OTHER_SPACE_ID));
    verify(processesStorage, never()).saveWorkFlow(any(), anyLong());

    when(spaceService.isManager(targetSpace, "manager")).thenReturn(true);
    for (long userId : Arrays.asList(PROCESSES_ADMIN_ID, PLATFORM_ADMIN_ID, PROJECT_MANAGER_ID)) {
      IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                                                      () -> processesService.updateWorkFlow(movedWorkFlow("2"), userId));
      assertEquals("processes.project.notEligible", refusal.getMessage());
    }
    verify(processesStorage, never()).saveWorkFlow(any(), anyLong());

    processesService.updateWorkFlow(movedWorkFlow("1"), PARTICIPANT_ID);
    verify(processesStorage, times(1)).saveWorkFlow(any(), anyLong());
  }

  @Test
  public void createWorkflow() throws IllegalAccessException {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(1L);
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesService.createWorkFlow(null, 1L));
    assertEquals("workFlow is mandatory", exception1.getMessage());
    verify(processesStorage, times(0)).saveWorkFlow(workFlow, 1L);

    Throwable exception2 = assertThrows(IllegalArgumentException.class, () -> this.processesService.createWorkFlow(workFlow, 1L));
    assertEquals("workFlow id must be equal to 0", exception2.getMessage());
    verify(processesStorage, times(0)).saveWorkFlow(workFlow, 1L);

    workFlow.setId(0L);
    processesService.createWorkFlow(workFlow, PROCESSES_ADMIN_ID);
    verify(processesStorage, times(1)).saveWorkFlow(workFlow, PROCESSES_ADMIN_ID);
  }

  /**
   * Only a processes administrator creates a workflow, as the UI's
   * isProcessesManager gate. Mutation: drop the guard and this test fails.
   */
  @Test
  public void createWorkflowIsRefusedWhenUserIsNotProcessesManager() {
    WorkFlow workFlow = new WorkFlow();
    assertThrows(IllegalAccessException.class, () -> processesService.createWorkFlow(workFlow, PROJECT_MANAGER_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.createWorkFlow(workFlow, UNKNOWN_ID));
    verify(processesStorage, never()).saveWorkFlow(any(), anyLong());
  }

  /**
   * A processes administrator and a platform administrator both create a
   * process. Mutation: accept the /platform/processes members only and the
   * platform administrator's creation fails.
   */
  @Test
  public void createWorkflowIsAllowedToProcessesAndPlatformAdministrators() throws Exception {
    processesService.createWorkFlow(new WorkFlow(), PROCESSES_ADMIN_ID);
    processesService.createWorkFlow(new WorkFlow(), PLATFORM_ADMIN_ID);
    verify(processesStorage, times(2)).saveWorkFlow(any(), anyLong());
  }

  /**
   * The processes administrators are the members of /platform/processes and the
   * platform administrators, never a space manager or member. Mutation: drop
   * either branch, or grant a space manager, and this test fails.
   */
  @Test
  public void isProcessesAdministrator() throws Exception {
    assertTrue(processesService.isProcessesAdministrator(PROCESSES_ADMIN_ID));
    assertTrue(processesService.isProcessesAdministrator(PLATFORM_ADMIN_ID));
    assertFalse(processesService.isProcessesAdministrator(PROJECT_MANAGER_ID));
    assertFalse(processesService.isProcessesAdministrator(PARTICIPANT_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.isProcessesAdministrator(DISABLED_USER_ID));
  }

  /**
   * A process update states its translations with the process: they are
   * written for the saved process once its rows are saved, social's translation
   * write ending the transaction it runs in; an update that states none writes none.
   * Mutants: the translations not written, written before the rows, or
   * written from the client's process instead of the saved one.
   *
   * @throws Exception never, the services are mocks
   */
  @Test
  public void updateWorkflowSavesItsTranslationsWithTheProcess() throws Exception {
    WorkFlow stored = new WorkFlow();
    stored.setId(1L);
    stored.setTitle("Leave");
    stored.setAcl(new ProcessPermission(true, true, false, false));
    when(processesStorage.getWorkFlowById(1L, 1L)).thenReturn(stored);
    WorkFlow saved = new WorkFlow();
    saved.setId(1L);
    WorkFlow update = new WorkFlow();
    update.setId(1L);
    update.setTitle("Leave");
    update.setTitleTranslations(Map.of("fr", "Congés"));
    Map<String, Map<String, String>> translations = Map.of("title", Map.of("fr", "Congés"));
    when(processesStorage.saveWorkFlow(update, 1L)).thenReturn(saved);

    processesService.updateWorkFlow(update, 1L);

    org.mockito.InOrder order = inOrder(processesStorage, processTranslationService);
    order.verify(processesStorage).saveWorkFlow(update, 1L);
    order.verify(processTranslationService).saveTranslations(saved, translations);
  }

  /**
   * An update that changes the process's translations only is a change: it is
   * saved with them, not refused as an update with no change.
   * Mutant: the translations left out of the comparison of two processes.
   *
   * @throws Exception never, the services are mocks
   */
  @Test
  public void updateWorkflowChangingOnlyTranslationsIsSaved() throws Exception {
    ProcessPermission acl = new ProcessPermission(true, true, false, false);
    WorkFlow stored = new WorkFlow();
    stored.setId(1L);
    stored.setTitle("Leave");
    stored.setAcl(acl);
    when(processesStorage.getWorkFlowById(1L, 1L)).thenReturn(stored);
    WorkFlow update = new WorkFlow();
    update.setId(1L);
    update.setTitle("Leave");
    update.setAcl(acl);
    update.setTitleTranslations(Map.of("fr", "Congés"));
    Map<String, Map<String, String>> translations = Map.of("title", Map.of("fr", "Congés"));

    processesService.updateWorkFlow(update, 1L);

    verify(processTranslationService).saveTranslations(nullable(WorkFlow.class), eq(translations));
  }

  /**
   * The rows' atomic save writes no translation: social's translation write
   * ends the container transaction it runs in, which then fails to commit.
   * Mutant: the translations written inside the rows' save body.
   *
   * @throws Exception never, the services are mocks
   */
  @Test
  public void theRowsAtomicSaveWritesNoTranslation() throws Exception {
    WorkFlow update = new WorkFlow();
    update.setId(1L);
    update.setTitleTranslations(Map.of("fr", "Congés"));

    processesService.writeWorkFlowRows(update, 1L);

    verify(processTranslationService, never()).saveTranslations(nullable(WorkFlow.class), any());
  }

  @Test
  public void deleteWorkflowByIdWithUser() throws Exception {
    WorkFlow deletable = new WorkFlow();
    deletable.setId(WORKFLOW_ID);
    deletable.setAcl(new ProcessPermission(true, true, true, true));
    WorkFlow notDeletable = new WorkFlow();
    notDeletable.setId(WORKFLOW_ID);
    notDeletable.setAcl(new ProcessPermission(true, true, false, true));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PROCESSES_ADMIN_ID)).thenReturn(deletable);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PROJECT_MANAGER_ID)).thenReturn(notDeletable);

    assertThrows(IllegalArgumentException.class, () -> processesService.deleteWorkflowById(null, PROCESSES_ADMIN_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.deleteWorkflowById(UNKNOWN_ID, PROCESSES_ADMIN_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.deleteWorkflowById(WORKFLOW_ID, PROJECT_MANAGER_ID));
    verify(processesStorage, never()).deleteWorkflowById(anyLong());
    // A refused delete keeps the process's translations
    verify(processTranslationService, never()).deleteTranslations(anyLong());

    processesService.deleteWorkflowById(WORKFLOW_ID, PROCESSES_ADMIN_ID);
    verify(processesStorage, times(1)).deleteWorkflowById(WORKFLOW_ID);
    // The translations go once the process is deleted
    org.mockito.InOrder order = inOrder(processesStorage, processTranslationService);
    order.verify(processesStorage).deleteWorkflowById(WORKFLOW_ID);
    order.verify(processTranslationService).deleteTranslations(WORKFLOW_ID);
  }

  @Test
  public void createWork() throws Exception {
    Work work = new Work();
    work.setId(1L);
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesService.createWork(null, 1L));
    assertEquals("work is mandatory", exception1.getMessage());
    verify(processesStorage, times(0)).saveWork(work, 1L);

    Throwable exception2 = assertThrows(IllegalArgumentException.class, () -> this.processesService.createWork(work, 1L));
    assertEquals("work id must be equal to 0", exception2.getMessage());
    verify(processesStorage, times(0)).saveWork(work, 1L);

    work.setId(0L);
    work.setWorkFlowId(WORKFLOW_ID);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(requestableWorkFlow(true, true));
    processesService.createWork(work, CREATOR_ID);
    verify(processesStorage, times(1)).saveWork(work, CREATOR_ID);
  }

  /**
   * The request's process is resolved from the stored project with the user's
   * memberships: a user without canAddRequest is refused, whatever the client
   * sent. Mutation: drop the canAddRequest guard and this test fails.
   */
  @Test
  public void createWorkIsRefusedWhenUserCantAddRequest() throws IllegalAccessException {
    Work work = new Work();
    work.setWorkFlowId(WORKFLOW_ID);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, NON_MEMBER_ID)).thenReturn(requestableWorkFlow(true, false));

    assertThrows(ObjectNotFoundException.class, () -> processesService.createWork(work, NON_MEMBER_ID));
    // One who sees the process and may not request it knows it exists
    WorkFlow seen = requestableWorkFlow(true, false);
    seen.setAcl(new ProcessPermission(true, false, false, false));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(seen);
    assertThrows(IllegalAccessException.class, () -> processesService.createWork(work, PARTICIPANT_ID));
    verify(processesStorage, never()).saveWork(any(), anyLong());
  }

  /**
   * A disabled process accepts no request, whatever the client says about it.
   * Mutation: drop the enabled check and this test fails.
   */
  @Test
  public void createWorkIsRefusedWhenStoredWorkflowIsDisabled() throws IllegalAccessException {
    Work work = new Work();
    work.setWorkFlowId(WORKFLOW_ID);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(requestableWorkFlow(false, true));

    assertThrows(IllegalArgumentException.class, () -> processesService.createWork(work, CREATOR_ID));
    verify(processesStorage, never()).saveWork(any(), anyLong());
  }

  /**
   * A request names its process: one that does not exist is not found, and no
   * process at all is refused with its message code, whatever project the
   * client names. Mutation: resolve the process from the project again and
   * this test fails.
   */
  @Test
  public void createWorkIsRefusedWithoutAnExistingProcess() throws IllegalAccessException {
    Work work = new Work();
    work.setWorkFlowId(UNKNOWN_ID);
    work.setProjectId(PROCESS_PROJECT_ID);

    assertThrows(ObjectNotFoundException.class, () -> processesService.createWork(work, CREATOR_ID));
    work.setWorkFlowId(0);
    IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                                                    () -> processesService.createWork(work, CREATOR_ID));
    assertEquals("processes.request.workflowRequired", refusal.getMessage());
    verify(processesStorage, never()).saveWork(any(), anyLong());
  }

  /**
   * A request goes to its process's stored project, never to the project the
   * client names, which may be a project several processes share. Mutation:
   * keep the client's project id and this test fails.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void createWorkGoesToTheProcessStoredProject() throws Exception {
    Work work = new Work();
    work.setWorkFlowId(WORKFLOW_ID);
    work.setProjectId(OTHER_PROJECT_ID);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(requestableWorkFlow(true, true));

    processesService.createWork(work, CREATOR_ID);

    ArgumentCaptor<Work> saved = ArgumentCaptor.forClass(Work.class);
    verify(processesStorage).saveWork(saved.capture(), eq(CREATOR_ID));
    assertEquals(PROCESS_PROJECT_ID, saved.getValue().getProjectId());
    assertEquals(WORKFLOW_ID, saved.getValue().getWorkFlowId());
  }

  /**
   * A request is named by the fixed rule from its stored process's title, the
   * creation date and the requester's full name, whatever title the client
   * sent: the REST path gives no agent title. The process title is its stored
   * one, in the default language, so every approver reads the same request
   * title whatever their language. Mutations: keep the client's title, or
   * name the request by a translated process title, and this test fails.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void createWorkNamesTheRequestByTheFixedRule() throws Exception {
    Work work = new Work();
    work.setWorkFlowId(WORKFLOW_ID);
    work.setTitle("A title from the client");
    WorkFlow workFlow = requestableWorkFlow(true, true);
    workFlow.setTitle("Leave request");
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(workFlow);
    withFullName(CREATOR_ID, "Jean Martin");

    String before = today();
    processesService.createWork(work, CREATOR_ID);
    String after = today();

    ArgumentCaptor<Work> saved = ArgumentCaptor.forClass(Work.class);
    verify(processesStorage).saveWork(saved.capture(), eq(CREATOR_ID));
    String title = saved.getValue().getTitle();
    assertTrue(title, title.equals("Leave request - " + before + " - Jean Martin")
        || title.equals("Leave request - " + after + " - Jean Martin"));
    verify(processTranslationService, never()).getTitle(any(), any());
  }

  /**
   * The AI agent's title goes after the fixed rule; a renamed process names
   * the next request with its new title. Mutation: put the agent title first,
   * or read the process title once, and this test fails.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void createWorkAddsTheAgentTitleAfterTheFixedRule() throws Exception {
    WorkFlow workFlow = requestableWorkFlow(true, true);
    workFlow.setTitle("Leave request");
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(workFlow);
    withFullName(CREATOR_ID, "Jean Martin");
    Work work = new Work();
    work.setWorkFlowId(WORKFLOW_ID);

    processesService.createWork(work, CREATOR_ID, "Summer\nholidays");
    WorkFlow renamed = requestableWorkFlow(true, true);
    renamed.setTitle("Holiday request");
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(renamed);
    Work next = new Work();
    next.setWorkFlowId(WORKFLOW_ID);
    processesService.createWork(next, CREATOR_ID, "  ");

    ArgumentCaptor<Work> saved = ArgumentCaptor.forClass(Work.class);
    verify(processesStorage, times(2)).saveWork(saved.capture(), eq(CREATOR_ID));
    assertTrue(saved.getAllValues().get(0).getTitle(),
               saved.getAllValues().get(0).getTitle().matches("Leave request - \\d{4}/\\d{2}/\\d{2} - Jean Martin - Summer holidays"));
    assertTrue(saved.getAllValues().get(1).getTitle(),
               saved.getAllValues().get(1).getTitle().matches("Holiday request - \\d{4}/\\d{2}/\\d{2} - Jean Martin"));
  }

  /**
   * Creating a request from a draft moves the draft's attachments and deletes
   * it: the draft must be the user's own. Mutation: drop the draft check and
   * this test fails.
   */
  @Test
  public void createWorkIsRefusedFromAnotherUserDraft() throws IllegalAccessException {
    Work work = new Work();
    work.setWorkFlowId(WORKFLOW_ID);
    work.setDraftId(DRAFT_ID);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, NON_MEMBER_ID)).thenReturn(requestableWorkFlow(true, true));
    when(processesStorage.getWorkDraftyId(DRAFT_ID)).thenReturn(storedDraft(CREATOR_ID));

    assertThrows(ObjectNotFoundException.class, () -> processesService.createWork(work, NON_MEMBER_ID));
    verify(processesStorage, never()).saveWork(any(), anyLong());
  }

  /**
   * A request created from a draft takes the attachments selected among the
   * draft's stored ones for the draft's process, and never the list the
   * client sent; it is named by the fixed rule, whatever title the client
   * sent. Mutation: hand the storage the client's list, select for another
   * process id, or name only a request made without a draft, and this test
   * fails.
   */
  @Test
  public void createWorkFromDraftTakesTheSelectedDraftAttachments() throws Exception {
    List<Attachment> sentAttachments = Collections.singletonList(attachment("foreign"));
    RequestFiles draftFiles = new RequestFiles(List.of(new RequestFile("drafted", "drafted", false, false)), Set.of("drafted"));
    Work work = new Work();
    work.setWorkFlowId(WORKFLOW_ID);
    work.setDraftId(DRAFT_ID);
    work.setAttachments(sentAttachments);
    work.setUploadedAttachmentIds(List.of("uploaded"));
    work.setTitle("A title from the draft");
    WorkFlow workFlow = requestableWorkFlow(true, true);
    workFlow.setTitle("Leave request");
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(workFlow);
    withFullName(CREATOR_ID, "Jean Martin");
    when(processesStorage.getWorkDraftyId(DRAFT_ID)).thenReturn(storedDraft(CREATOR_ID));
    when(processesAttachmentService.selectRequestAttachments(CREATOR_ID,
                                                             DRAFT_ID,
                                                             WORKFLOW_ID,
                                                             PROCESS_PROJECT_ID,
                                                             List.of("uploaded"))).thenReturn(draftFiles);

    processesService.createWork(work, CREATOR_ID);

    ArgumentCaptor<Work> saved = ArgumentCaptor.forClass(Work.class);
    verify(processesStorage).saveWork(saved.capture(), eq(CREATOR_ID));
    assertSame(draftFiles, saved.getValue().getRequestFiles());
    assertEquals(List.of(), saved.getValue().getAttachments());
    assertTrue(saved.getValue().getTitle(),
               saved.getValue().getTitle().matches("Leave request - \\d{4}/\\d{2}/\\d{2} - Jean Martin"));
  }

  /**
   * A request takes the attachments of a draft of its own process only: a
   * draft of another process is refused before anything is selected or
   * written. Mutation: drop the process check and this test fails.
   */
  @Test
  public void createWorkIsRefusedFromADraftOfAnotherProcess() throws Exception {
    Work work = new Work();
    work.setWorkFlowId(WORKFLOW_ID);
    work.setDraftId(DRAFT_ID);
    Work otherProcessDraft = storedDraft(CREATOR_ID);
    otherProcessDraft.getWorkFlow().setId(WORKFLOW_ID + 1);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(requestableWorkFlow(true, true));
    when(processesStorage.getWorkDraftyId(DRAFT_ID)).thenReturn(otherProcessDraft);

    IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                                                    () -> processesService.createWork(work, CREATOR_ID));
    assertEquals("processes.request.draftMismatch", refusal.getMessage());
    verify(processesAttachmentService, never()).selectRequestAttachments(anyLong(), anyLong(), anyLong(), anyLong(), any());
    verify(processesStorage, never()).saveWork(any(), anyLong());
  }

  /**
   * A selection refused for its user refuses the request before anything is
   * written. Mutation: drop the selection, or run it after the save, and this
   * test fails.
   */
  @Test
  public void createWorkIsRefusedWhenItsFilesSelectionIs() throws Exception {
    Work work = new Work();
    work.setWorkFlowId(WORKFLOW_ID);
    work.setDraftId(DRAFT_ID);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(requestableWorkFlow(true, true));
    when(processesStorage.getWorkDraftyId(DRAFT_ID)).thenReturn(storedDraft(CREATOR_ID));
    when(processesAttachmentService.selectRequestAttachments(anyLong(),
                                                             anyLong(),
                                                             anyLong(),
                                                             anyLong(),
                                                             any())).thenThrow(new IllegalAccessException("not the current user"));

    assertThrows(IllegalAccessException.class, () -> processesService.createWork(work, CREATOR_ID));
    verify(processesStorage, never()).saveWork(any(), anyLong());
  }

  /**
   * A new process links only the attachments selected for its creator, and
   * one the creator can't read refuses it before anything is written.
   * Mutation: hand the storage the client's list, or drop the selection, and
   * this test fails.
   */
  @Test
  public void createWorkflowLinksOnlyTheSelectedAttachments() throws Exception {
    Attachment[] sentAttachments = new Attachment[] { attachment("foreign"), attachment("uploaded") };
    Attachment[] selectedAttachments = new Attachment[] { attachment("uploaded") };
    WorkFlow workFlow = new WorkFlow();
    workFlow.setAttachments(sentAttachments);
    when(processesAttachmentService.selectProcessAttachments(PROCESSES_ADMIN_ID,
                                                             0,
                                                             0,
                                                             sentAttachments)).thenReturn(selectedAttachments);

    processesService.createWorkFlow(workFlow, PROCESSES_ADMIN_ID);

    ArgumentCaptor<WorkFlow> saved = ArgumentCaptor.forClass(WorkFlow.class);
    verify(processesStorage).saveWorkFlow(saved.capture(), eq(PROCESSES_ADMIN_ID));
    assertEquals(selectedAttachments, saved.getValue().getAttachments());

    WorkFlow refusedWorkFlow = new WorkFlow();
    refusedWorkFlow.setAttachments(new Attachment[] { attachment("secret") });
    when(processesAttachmentService.selectProcessAttachments(anyLong(),
                                                             anyLong(),
                                                             anyLong(),
                                                             eq(refusedWorkFlow.getAttachments())))
        .thenThrow(new IllegalAccessException("not readable"));
    assertThrows(IllegalAccessException.class, () -> processesService.createWorkFlow(refusedWorkFlow, PROCESSES_ADMIN_ID));
    verify(processesStorage, times(1)).saveWorkFlow(any(), anyLong());
  }

  /**
   * An updated process links only the attachments selected for its editor,
   * in the stored process project; one the editor can't read refuses the
   * update before anything is written. Mutation: hand the storage the
   * client's list, or drop the selection, and this test fails.
   */
  @Test
  public void updateWorkflowLinksOnlyTheSelectedAttachments() throws Exception {
    WorkFlow storedWorkFlow = new WorkFlow();
    storedWorkFlow.setId(WORKFLOW_ID);
    storedWorkFlow.setProjectId(PROCESS_PROJECT_ID);
    storedWorkFlow.setAcl(new ProcessPermission(true, true, false, false));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PROJECT_MANAGER_ID)).thenReturn(storedWorkFlow);
    Attachment[] sentAttachments = new Attachment[] { attachment("foreign"), attachment("uploaded") };
    Attachment[] selectedAttachments = new Attachment[] { attachment("uploaded") };
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(WORKFLOW_ID);
    workFlow.setProjectId(OTHER_PROJECT_ID);
    workFlow.setAttachments(sentAttachments);
    when(processesAttachmentService.selectProcessAttachments(PROJECT_MANAGER_ID,
                                                             WORKFLOW_ID,
                                                             PROCESS_PROJECT_ID,
                                                             sentAttachments)).thenReturn(selectedAttachments);

    processesService.updateWorkFlow(workFlow, PROJECT_MANAGER_ID);

    ArgumentCaptor<WorkFlow> saved = ArgumentCaptor.forClass(WorkFlow.class);
    verify(processesStorage).saveWorkFlow(saved.capture(), eq(PROJECT_MANAGER_ID));
    assertEquals(selectedAttachments, saved.getValue().getAttachments());

    WorkFlow refusedWorkFlow = new WorkFlow();
    refusedWorkFlow.setId(WORKFLOW_ID);
    refusedWorkFlow.setAttachments(new Attachment[] { attachment("secret") });
    when(processesAttachmentService.selectProcessAttachments(anyLong(),
                                                             anyLong(),
                                                             anyLong(),
                                                             eq(refusedWorkFlow.getAttachments())))
        .thenThrow(new IllegalAccessException("not readable"));
    assertThrows(IllegalAccessException.class, () -> processesService.updateWorkFlow(refusedWorkFlow, PROJECT_MANAGER_ID));
    verify(processesStorage, times(1)).saveWorkFlow(any(), anyLong());
  }

  @Test
  public void updateWork() throws ObjectNotFoundException, IllegalAccessException {
    Work work = new Work();
    work.setId(0L);
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesService.updateWork(null, 1L));
    assertEquals("Work is mandatory", exception1.getMessage());
    verify(processesStorage, times(0)).updateRequest(work, false);

    Throwable exception2 = assertThrows(IllegalArgumentException.class, () -> this.processesService.updateWork(work, 1L));
    assertEquals("work id must not be equal to 0", exception2.getMessage());
    verify(processesStorage, times(0)).updateRequest(work, false);

    work.setId(UNKNOWN_ID);
    assertThrows(ObjectNotFoundException.class, () -> this.processesService.updateWork(work, CREATOR_ID));
    verify(processesStorage, times(0)).updateRequest(work, false);

    Work sameWork = storedWork(WORK_ID, PROCESS_PROJECT_ID);
    Throwable exception4 = assertThrows(IllegalArgumentException.class,
                                        () -> this.processesService.updateWork(sameWork, PROJECT_MANAGER_ID));
    assertEquals("there are no changes to save", exception4.getMessage());
    verify(processesStorage, times(0)).updateRequest(sameWork, false);

    Work newWork = storedWork(WORK_ID, PROCESS_PROJECT_ID);
    newWork.setDescription("anything");
    processesService.updateWork(newWork, PROJECT_MANAGER_ID);
    verify(processesStorage, times(1)).updateRequest(newWork, false);
  }

  /**
   * The request's statuses are read from its project: a project id sent by the
   * client is replaced by the stored one. Mutation: drop the projectId reset
   * and this test fails.
   */
  @Test
  public void updateWorkKeepsTheStoredProject() throws Exception {
    Work work = storedWork(WORK_ID, OTHER_PROJECT_ID);
    work.setStatus("Validated");

    processesService.updateWork(work, PROJECT_MANAGER_ID);

    ArgumentCaptor<Work> saved = ArgumentCaptor.forClass(Work.class);
    verify(processesStorage).updateRequest(saved.capture(), anyBoolean());
    assertEquals(PROCESS_PROJECT_ID, saved.getValue().getProjectId());
  }

  /**
   * A change of a request's column and completion is a manager's: the process
   * managers and the administrators save it, the requester who doesn't manage
   * the process is refused like a stranger (EXO-94923). Mutation: let the
   * requester through and the creator's write is saved.
   */
  @Test
  public void updateWorkIsGuarded() {
    WorkWrite move = (workId, userId) -> {
      Work work = storedWork(workId, PROCESS_PROJECT_ID);
      work.setStatus("Any column");
      work.setCompleted(true);
      processesService.updateWork(work, userId);
    };
    assertThrows(ObjectNotFoundException.class, () -> move.run(UNKNOWN_ID, CREATOR_ID));
    assertThrows(ObjectNotFoundException.class, () -> move.run(NON_PROCESS_TASK_ID, PROCESSES_ADMIN_ID));
    for (long refusedUserId : Arrays.asList(CREATOR_ID, NON_MEMBER_ID, OTHER_SPACE_ID, PARTICIPANT_ID, DISABLED_USER_ID, UNKNOWN_ID)) {
      assertThrows("user " + refusedUserId + " must be refused", refusalOf(refusedUserId), () -> move.run(WORK_ID, refusedUserId));
    }
    verify(processesStorage, never()).updateRequest(any(), anyBoolean());
    for (long allowedUserId : Arrays.asList(PROJECT_MANAGER_ID, PROCESSES_ADMIN_ID, PLATFORM_ADMIN_ID)) {
      try {
        move.run(WORK_ID, allowedUserId);
      } catch (Exception e) {
        throw new AssertionError("user " + allowedUserId + " must be allowed", e);
      }
    }
    verify(processesStorage, times(3)).updateRequest(any(), anyBoolean());
  }

  /**
   * A requester who doesn't manage the project of their request changes
   * nothing of it through an update, its text included: the call is refused,
   * never answered with the change dropped. They cancel and archive through
   * their own calls. A manager may set any column. Mutation: read the request
   * with getManageableWork in updateWork and every refusal passes.
   */
  @Test
  public void updateWorkIsRefusedToTheRequesterWhateverTheyChange() throws Exception {
    Work validation = storedWork(WORK_ID, PROCESS_PROJECT_ID);
    validation.setStatus("Validated");
    validation.setCompleted(true);
    assertThrows(IllegalAccessException.class, () -> processesService.updateWork(validation, CREATOR_ID));
    Work cancelByColumn = storedWork(WORK_ID, PROCESS_PROJECT_ID);
    cancelByColumn.setStatus("Canceled");
    cancelByColumn.setCompleted(true);
    assertThrows(IllegalAccessException.class, () -> processesService.updateWork(cancelByColumn, CREATOR_ID));
    Work reopen = storedWork(DECIDED_WORK_ID, PROCESS_PROJECT_ID);
    reopen.setStatus("Validated");
    reopen.setCompleted(false);
    assertThrows(IllegalAccessException.class, () -> processesService.updateWork(reopen, CREATOR_ID));
    Work rewrite = storedWork(WORK_ID, PROCESS_PROJECT_ID);
    rewrite.setDescription("rewritten");
    assertThrows(IllegalAccessException.class, () -> processesService.updateWork(rewrite, CREATOR_ID));
    verify(processesStorage, never()).updateRequest(any(), anyBoolean());

    processesService.updateWork(validation, PROJECT_MANAGER_ID);
    verify(processesStorage).updateRequest(validation, false);
  }

  /**
   * Completing or reopening a request's task is a manager's decision: the
   * requester who doesn't manage the process is refused both, a manager does
   * either (EXO-94923). Mutation: let the requester through and the storage is
   * written.
   */
  @Test
  public void updateWorkCompletedIsAManagersDecision() throws Exception {
    assertThrows(IllegalAccessException.class, () -> processesService.updateWorkCompleted(DECIDED_WORK_ID, false, CREATOR_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.updateWorkCompleted(WORK_ID, true, CREATOR_ID));
    verify(processesStorage, never()).updateWorkCompleted(anyLong(), anyBoolean());

    processesService.updateWorkCompleted(WORK_ID, true, PROJECT_MANAGER_ID);
    processesService.updateWorkCompleted(DECIDED_WORK_ID, false, PROJECT_MANAGER_ID);
    verify(processesStorage).updateWorkCompleted(WORK_ID, true);
    verify(processesStorage).updateWorkCompleted(DECIDED_WORK_ID, false);
  }

  /**
   * The requester cancels their pending request: a pending move is applied
   * first, then the cancel is written, then it is broadcast, once; a request
   * already cancelled, before or meanwhile, is answered as it is with no
   * broadcast; a closed one is refused with its code, and a manager who isn't
   * the requester is refused (EXO-94923). Mutation: move the task inside or
   * after the write, broadcast before it or whatever it answers, or let a
   * manager cancel another's request, and this test fails.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void cancelWorkCancelsThePendingRequestOfItsRequesterOnly() throws Exception {
    when(processesStorage.cancelRequest(WORK_ID)).thenReturn(true, false);

    processesService.cancelWork(WORK_ID, CREATOR_ID);
    InOrder order = inOrder(processesStorage);
    order.verify(processesStorage).applyPendingMove(WORK_ID);
    order.verify(processesStorage).cancelRequest(WORK_ID);
    order.verify(processesStorage).broadcastRequestCanceled(WORK_ID);

    processesService.cancelWork(WORK_ID, CREATOR_ID);
    verify(processesStorage, times(2)).cancelRequest(WORK_ID);
    verify(processesStorage, times(1)).broadcastRequestCanceled(anyLong());

    assertEquals("processes.request.closed",
                 assertThrows(IllegalArgumentException.class,
                              () -> processesService.cancelWork(DECIDED_WORK_ID, CREATOR_ID)).getMessage());
    assertThrows(IllegalAccessException.class, () -> processesService.cancelWork(WORK_ID, PROJECT_MANAGER_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.cancelWork(UNKNOWN_ID, CREATOR_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.cancelWork(NON_PROCESS_TASK_ID, CREATOR_ID));

    Work canceled = storedWork(WORK_ID, PROCESS_PROJECT_ID);
    canceled.setCompleted(true);
    canceled.setCanceled(true);
    when(processesStorage.getWorkById(WORK_ID)).thenReturn(canceled);
    assertEquals(canceled, processesService.cancelWork(WORK_ID, CREATOR_ID));
    verify(processesStorage, times(2)).cancelRequest(anyLong());
  }

  /**
   * A cancel, a decision or an edit that waited too long for the request's lock
   * says the request is busy, however the engine words it, and sends nothing;
   * another failure is thrown as it is. Mutation: drop one of the three wraps
   * or one of the recognised causes, and this test fails.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void aChangeThatWaitedTooLongSaysTheRequestIsBusy() throws Exception {
    Work edit = storedWork(WORK_ID, PROCESS_PROJECT_ID);
    edit.setTitle("edited");
    for (RuntimeException timeout : List.of(new jakarta.persistence.LockTimeoutException(),
                                            new jakarta.persistence.PessimisticLockException(),
                                            new org.hibernate.exception.LockTimeoutException("timeout", new java.sql.SQLException(), null),
                                            new org.springframework.dao.PessimisticLockingFailureException("timeout"))) {
      RuntimeException wrapped = new IllegalStateException(timeout);
      org.mockito.Mockito.doThrow(wrapped).when(processesStorage).cancelRequest(WORK_ID);
      org.mockito.Mockito.doThrow(wrapped).when(processesStorage).updateWorkCompleted(WORK_ID, true);
      org.mockito.Mockito.doThrow(wrapped).when(processesStorage).updateRequest(any(), anyBoolean());
      assertThrows(RequestBusyException.class, () -> processesService.cancelWork(WORK_ID, CREATOR_ID));
      assertThrows(RequestBusyException.class, () -> processesService.updateWorkCompleted(WORK_ID, true, PROJECT_MANAGER_ID));
      assertThrows(RequestBusyException.class, () -> processesService.updateWork(edit, PROJECT_MANAGER_ID));
    }
    verify(processesStorage, never()).broadcastRequestCanceled(anyLong());
    org.mockito.Mockito.doThrow(new IllegalStateException("other")).when(processesStorage).cancelRequest(WORK_ID);
    assertEquals("other",
                 assertThrows(IllegalStateException.class, () -> processesService.cancelWork(WORK_ID, CREATOR_ID)).getMessage());
  }

  /**
   * The requester archives a finished request, decided or cancelled, and
   * restores an archived one: only the record's flag is written, never the
   * task; a pending request, another user's request, or an archive that
   * changes nothing writes nothing (EXO-94923). Mutation: archive through the
   * task's completion, archive a pending request, or let a manager archive
   * another's request, and this test fails.
   */
  @Test
  public void archiveWorkWritesOnlyTheRequestersFlag() throws Exception {
    processesService.archiveWork(DECIDED_WORK_ID, true, CREATOR_ID);
    verify(processesStorage).saveRequestState(DECIDED_WORK_ID, null, Boolean.TRUE, null);

    assertThrows(IllegalAccessException.class, () -> processesService.archiveWork(WORK_ID, true, CREATOR_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.archiveWork(DECIDED_WORK_ID, true, PROJECT_MANAGER_ID));
    processesService.archiveWork(DECIDED_WORK_ID, false, CREATOR_ID);

    Work archived = storedWork(DECIDED_WORK_ID, PROCESS_PROJECT_ID);
    archived.setCompleted(true);
    archived.setArchived(true);
    when(processesStorage.getWorkById(DECIDED_WORK_ID)).thenReturn(archived);
    processesService.archiveWork(DECIDED_WORK_ID, false, CREATOR_ID);
    verify(processesStorage).saveRequestState(DECIDED_WORK_ID, null, Boolean.FALSE, null);

    verify(processesStorage, times(2)).saveRequestState(anyLong(), any(), any(), any());
    verify(processesStorage, never()).updateWorkCompleted(anyLong(), anyBoolean());
    verify(processesStorage, never()).saveWork(any(), anyLong());
  }

  /**
   * A request whose task is reopened, in Tasks or in processes, is pending
   * again: its cancelled and archived flags are cleared. A task still
   * completed, a task that is no request, or a request with neither flag is
   * left (EXO-94923). Mutation: drop the clearing, or clear a completed
   * request's flags, and this test fails.
   */
  @Test
  public void aReopenedRequestIsPendingAgain() {
    Work reopened = storedWork(WORK_ID, PROCESS_PROJECT_ID);
    reopened.setCanceled(true);
    reopened.setArchived(true);
    when(processesStorage.getWorkById(WORK_ID)).thenReturn(reopened);
    processesService.requestTaskReopened(WORK_ID);
    verify(processesStorage).saveRequestState(WORK_ID, Boolean.FALSE, Boolean.FALSE, null);

    Work stillCompleted = storedWork(DECIDED_WORK_ID, PROCESS_PROJECT_ID);
    stillCompleted.setCompleted(true);
    stillCompleted.setCanceled(true);
    when(processesStorage.getWorkById(DECIDED_WORK_ID)).thenReturn(stillCompleted);
    processesService.requestTaskReopened(DECIDED_WORK_ID);
    Work plain = storedWork(PLAIN_TASK_ID, PROCESS_PROJECT_ID);
    plain.setCanceled(true);
    when(processesStorage.getWorkById(PLAIN_TASK_ID)).thenReturn(plain);
    processesService.requestTaskReopened(PLAIN_TASK_ID);
    processesService.requestTaskReopened(UNKNOWN_ID);
    verify(processesStorage, times(1)).saveRequestState(anyLong(), any(), any(), any());
  }

  /**
   * A task's completion hands the request to the storage, which clears a
   * leftover cancelled mark; a failure there is logged, never thrown into
   * Task's broadcast (EXO-94985). Mutation: drop the call, or let the
   * failure through, and this test fails.
   */
  @Test
  public void aCompletedRequestClearsALeftoverMark() {
    processesService.requestTaskCompleted(WORK_ID);
    verify(processesStorage).clearLeftoverCancel(WORK_ID);

    when(processesStorage.clearLeftoverCancel(DECIDED_WORK_ID)).thenThrow(new IllegalStateException("record write refused"));
    processesService.requestTaskCompleted(DECIDED_WORK_ID);
    verify(processesStorage).clearLeftoverCancel(DECIDED_WORK_ID);
  }

  @Test
  public void countWorksByWorkflow() throws Exception {
    Throwable exception1 = assertThrows(IllegalArgumentException.class,
                                        () -> this.processesService.countWorksByWorkflow(null, false));
    assertEquals("Project Id is mandatory", exception1.getMessage());
    verify(processesStorage, times(0)).countWorksByWorkflow(1L, false);

    Throwable exception2 =
                         assertThrows(IllegalArgumentException.class, () -> this.processesService.countWorksByWorkflow(1L, null));
    assertEquals("isCompleted should not be null", exception2.getMessage());
    verify(processesStorage, times(0)).countWorksByWorkflow(1L, false);

    processesService.countWorksByWorkflow(1L, false);
    verify(processesStorage, times(1)).countWorksByWorkflow(1L, false);
  }

  @Test
  public void deleteWorkById() {
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesService.deleteWorkById(null));
    assertEquals("Work Id is mandatory", exception1.getMessage());
    verify(processesStorage, times(0)).deleteWorkById(anyLong());
    processesService.deleteWorkById(1L);
    verify(processesStorage, times(1)).deleteWorkById(1L);
  }

  /**
   * Only a request of a process is deleted, and only by a manager of the
   * project its task is in or an administrator: its requester cancels or
   * archives it. Its record goes with its task, after it. Mutation: read the
   * request with getManageableWork, or drop the record's deletion, and this
   * test fails.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void deleteWorkByIdWithUserIsGuarded() throws Exception {
    assertThrows(IllegalArgumentException.class, () -> processesService.deleteWorkById(null, PROJECT_MANAGER_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.deleteWorkById(UNKNOWN_ID, PROJECT_MANAGER_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.deleteWorkById(NON_PROCESS_TASK_ID, PROCESSES_ADMIN_ID));
    for (long refusedUserId : Arrays.asList(CREATOR_ID, NON_MEMBER_ID, OTHER_SPACE_ID, PARTICIPANT_ID, DISABLED_USER_ID, UNKNOWN_ID)) {
      assertThrows("user " + refusedUserId + " must be refused",
                   refusalOf(refusedUserId),
                   () -> processesService.deleteWorkById(WORK_ID, refusedUserId));
    }
    verify(processesStorage, never()).deleteWorkById(anyLong());
    verify(processesStorage, never()).deleteRequestRecord(anyLong());
    for (long allowedUserId : Arrays.asList(PROJECT_MANAGER_ID, PROCESSES_ADMIN_ID, PLATFORM_ADMIN_ID)) {
      processesService.deleteWorkById(WORK_ID, allowedUserId);
    }
    verify(processesStorage, times(3)).deleteWorkById(WORK_ID);
    verify(processesStorage, times(3)).deleteRequestRecord(WORK_ID);
    InOrder order = inOrder(processesStorage);
    order.verify(processesStorage).deleteWorkById(WORK_ID);
    order.verify(processesStorage).deleteRequestRecord(WORK_ID);
  }

  /**
   * A request is decided under the rules of the project its task is in now: once
   * moved by hand to another project, that project's manager decides it and
   * the former one does not (D14). Mutation: read the process's project
   * instead of the task's and this test fails.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void aMovedRequestIsDecidedByTheManagersOfItsNewProject() throws Exception {
    mockOtherProject();
    when(processesStorage.getWorkById(WORK_ID)).thenReturn(storedWork(WORK_ID, OTHER_PROJECT_ID));

    assertThrows(ObjectNotFoundException.class, () -> processesService.updateWorkCompleted(WORK_ID, true, PROJECT_MANAGER_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.deleteWorkById(WORK_ID, PROJECT_MANAGER_ID));
    processesService.updateWorkCompleted(WORK_ID, true, OTHER_SPACE_ID);
    processesService.deleteWorkById(WORK_ID, OTHER_SPACE_ID);
    verify(processesStorage).updateWorkCompleted(WORK_ID, true);
    verify(processesStorage).deleteWorkById(WORK_ID);
  }

  /**
   * Each request of a page says whether the user decides it, by the project
   * its task is in, the page's projects being read in one call. Mutation: read
   * one project per request, or answer the same value for the whole page, and
   * this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void eachRequestOfAPageSaysWhetherTheUserDecidesIt() throws Exception {
    mockOtherProject();
    assertEquals(List.of(true, false, true), canDecideOfAPage(PROJECT_MANAGER_ID));
    assertEquals(List.of(false, true, false), canDecideOfAPage(OTHER_SPACE_ID));
    verify(projectService, times(2)).getProjects(Set.of(PROCESS_PROJECT_ID, OTHER_PROJECT_ID));
    verify(projectService, never()).getProject(anyLong());

    assertEquals(List.of(false, false, false), canDecideOfAPage(CREATOR_ID));
    assertEquals(List.of(false, false, false), canDecideOfAPage(PARTICIPANT_ID));
    assertEquals(List.of(false, false, false), canDecideOfAPage(DISABLED_USER_ID));
    assertEquals(List.of(true, true, true), canDecideOfAPage(PROCESSES_ADMIN_ID));
    assertEquals(List.of(true, true, true), canDecideOfAPage(PLATFORM_ADMIN_ID));
  }

  /**
   * The projects a user manages are those whose manager entries name one of
   * their memberships, and those naming them by id in a space they are a member
   * of, each once: never those they only participate in. Mutation: search the
   * participants too, drop either source or the space condition, or return a
   * project twice, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void theManagedProjectsAreThoseNamingTheUserOrTheirMembershipsAsManager() throws Exception {
    ProjectDto byMembership = new ProjectDto();
    byMembership.setId(PROCESS_PROJECT_ID);
    long foundTwiceId = 40L;
    ProjectDto foundTwice = new ProjectDto();
    foundTwice.setId(foundTwiceId);
    Set<String> managersOfTheirSpace = Set.of("manager", "manager:" + PROCESS_SPACE_GROUP);
    // The project 30 names the user by id in a space they are no member of
    when(projectService.getManagersOfProjectsNamingUser("manager", true)).thenReturn(Map.of(foundTwiceId,
                                                                                            managersOfTheirSpace,
                                                                                            OTHER_PROJECT_ID,
                                                                                            managersOfTheirSpace,
                                                                                            30L,
                                                                                            Set.of("manager",
                                                                                                   "manager:/spaces/left")));
    List<Set<String>> searched = new ArrayList<>();
    when(projectService.findProjects(any(ProjectQuery.class), anyInt(), anyInt())).thenAnswer(invocation -> {
      searched.add(searchedManagers(invocation.getArgument(0)));
      return List.of(byMembership, foundTwice);
    });

    List<Long> projectIds = pendingProjectIds(PROJECT_MANAGER_ID);

    assertEquals(3, projectIds.size());
    assertEquals(Set.of(PROCESS_PROJECT_ID, OTHER_PROJECT_ID, foundTwiceId), Set.copyOf(projectIds));
    assertEquals(List.of(Set.of("manager:" + PROCESS_SPACE_GROUP, "*:" + PROCESS_SPACE_GROUP)), searched);
    assertThrows(IllegalAccessException.class, () -> processesService.getPendingRequests(DISABLED_USER_ID, 100));
  }

  /**
   * The requests to decide are read for the user's own name and the projects
   * they manage (EXO-98464); a disabled user reads none. Mutation: pass another
   * name or no project, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void theRequestsToDecideAreReadForTheUserAndTheProjectsTheyManage() throws Exception {
    ProjectDto managed = new ProjectDto();
    managed.setId(PROCESS_PROJECT_ID);
    when(projectService.findProjects(any(ProjectQuery.class),
                                     anyInt(),
                                     anyInt())).thenAnswer(invocation -> searchedManagers(invocation.getArgument(0)).equals(Set.of("manager")) ? List.of()
                                                                                                                                              : List.of(managed));
    List<RequestToDecide> requests = List.of(new RequestToDecide(WORK_ID, WORKFLOW_ID, true));
    when(processesStorage.getRequestsToDecide("manager", List.of(PROCESS_PROJECT_ID))).thenReturn(requests);

    assertEquals(requests, processesService.getRequestsToDecide(PROJECT_MANAGER_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.getRequestsToDecide(DISABLED_USER_ID));
  }

  /**
   * A '*' membership is searched as the group's 'manager:' and 'member:' ones
   * too, as {@link ProjectDto#canEdit} counts it, and a user with no membership
   * is searched by id only. Mutation: drop the expansion, or search an empty
   * list, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void aMembershipOfAnyTypeManagesTheProjectsOfItsGroup() throws Exception {
    long anyTypeUserId = 70L;
    org.exoplatform.services.security.Identity anyType = mockUser(anyTypeUserId, "anytype", new MembershipEntry(PROCESS_SPACE_GROUP, "*"));
    assertTrue(projectService.getProject(PROCESS_PROJECT_ID).canEdit(anyType));
    List<Set<String>> searched = new ArrayList<>();
    when(projectService.findProjects(any(ProjectQuery.class), anyInt(), anyInt())).thenAnswer(invocation -> {
      searched.add(searchedManagers(invocation.getArgument(0)));
      return List.of();
    });

    processesService.getPendingRequests(anyTypeUserId, 100);
    assertTrue(searched.toString(),
               searched.contains(Set.of("*:" + PROCESS_SPACE_GROUP,
                                        "manager:" + PROCESS_SPACE_GROUP,
                                        "member:" + PROCESS_SPACE_GROUP)));

    searched.clear();
    assertEquals(List.of(), processesService.getPendingRequests(NON_MEMBER_ID, 100));
    assertEquals(List.of(), searched);
    verify(projectService).getManagersOfProjectsNamingUser("nonmember", true);
    // With no project to manage nothing is read, where no project list would read them all
    verify(processesStorage, never()).getPendingRequests(any(), anyInt());
  }

  /**
   * A request read alone, or answered by a completion, an edit, a cancel or an
   * archive, says whether the user decides it; a task no process created never
   * does, even to the manager of its project. Mutation: drop the flag from any
   * of these answers, or set it on a plain task, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void aRequestReadAloneSaysWhetherTheUserDecidesIt() throws Exception {
    mockOtherProject();
    when(processesStorage.getWorkById(anyLong(), eq(WORK_ID))).thenAnswer(invocation -> {
      Work request = storedWork(WORK_ID, PROCESS_PROJECT_ID);
      request.setWorkFlowId(WORKFLOW_ID);
      return request;
    });
    when(processesStorage.getWorkById(anyLong(), eq(PLAIN_TASK_ID))).thenAnswer(invocation -> storedWork(PLAIN_TASK_ID, PROCESS_PROJECT_ID));

    assertTrue(processesService.getWorkById(PROJECT_MANAGER_ID, WORK_ID).isCanDecide());
    assertFalse(processesService.getWorkById(CREATOR_ID, WORK_ID).isCanDecide());
    assertFalse(processesService.getWorkById(PROJECT_MANAGER_ID, PLAIN_TASK_ID).isCanDecide());

    when(processesStorage.updateWorkCompleted(WORK_ID, true)).thenReturn(storedWork(WORK_ID, PROCESS_PROJECT_ID));
    assertTrue(processesService.updateWorkCompleted(WORK_ID, true, PROJECT_MANAGER_ID).isCanDecide());

    // A manager who made the request themselves edits, cancels and archives it
    when(processesStorage.getWorkById(WORK_ID)).thenAnswer(invocation -> managersOwnRequest(false));
    when(processesStorage.updateRequest(any(), anyBoolean())).thenAnswer(invocation -> managersOwnRequest(false));
    when(processesStorage.saveRequestState(anyLong(), any(), any(), any())).thenAnswer(invocation -> managersOwnRequest(true));
    when(processesStorage.cancelRequest(anyLong())).thenReturn(true);
    Work edited = managersOwnRequest(false);
    edited.setDescription("edited");
    assertTrue(processesService.updateWork(edited, PROJECT_MANAGER_ID).isCanDecide());
    assertTrue(processesService.cancelWork(WORK_ID, PROJECT_MANAGER_ID).isCanDecide());
    when(processesStorage.getWorkById(WORK_ID)).thenAnswer(invocation -> managersOwnRequest(true));
    assertTrue(processesService.archiveWork(WORK_ID, true, PROJECT_MANAGER_ID).isCanDecide());
  }

  private Work managersOwnRequest(boolean completed) {
    Work request = storedWork(WORK_ID, PROCESS_PROJECT_ID);
    request.setCreatedBy("manager");
    request.setCompleted(completed);
    return request;
  }

  /**
   * A processes administrator decides every request: their pending requests are
   * read in any project. Mutation: restrict them to the projects they manage
   * and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void anAdministratorReadsThePendingRequestsOfAnyProject() throws Exception {
    Work request = storedWork(WORK_ID, PROCESS_PROJECT_ID);
    when(processesStorage.getPendingRequests(null, 100)).thenReturn(List.of(request));

    assertEquals(List.of(request), processesService.getPendingRequests(PROCESSES_ADMIN_ID, 100));
    assertEquals(List.of(request), processesService.getPendingRequests(PLATFORM_ADMIN_ID, 100));
    verify(projectService, never()).findProjects(any(ProjectQuery.class), anyInt(), anyInt());
    verify(projectService, never()).getManagersOfProjectsNamingUser(any(), anyBoolean());
  }

  @SuppressWarnings("unchecked")
  private List<Long> pendingProjectIds(long userId) throws Exception {
    processesService.getPendingRequests(userId, 100);
    ArgumentCaptor<List<Long>> projectIds = ArgumentCaptor.forClass(List.class);
    verify(processesStorage).getPendingRequests(projectIds.capture(), eq(100));
    return projectIds.getValue();
  }

  /**
   * Reads the manager entries a project query searches, and checks it searches
   * nothing else.
   *
   * @param query the query
   * @return the manager entries
   */
  private static Set<String> searchedManagers(ProjectQuery query) {
    Condition condition = query.getCondition();
    while (condition instanceof AggregateCondition aggregate) {
      assertEquals(1, aggregate.getConditions().size());
      condition = aggregate.getConditions().get(0);
    }
    SingleCondition<?> single = (SingleCondition<?>) condition;
    assertEquals(Conditions.MANAGER, single.getField());
    return ((java.util.Collection<?>) single.getValue()).stream().map(String::valueOf).collect(Collectors.toSet());
  }

  /**
   * The Forms add-on narrows its task queries to the requests of given
   * processes through this method: nothing in this repository calls it, so this
   * test keeps it. Mutation: remove it, or drop the process ids, and this test
   * fails.
   */
  @Test
  public void theRequestsOfGivenProcessesRestrictATaskQueryOfAnotherAddon() {
    jakarta.persistence.criteria.CriteriaBuilder cb = mock(jakarta.persistence.criteria.CriteriaBuilder.class);
    jakarta.persistence.criteria.CommonAbstractCriteria query = mock(jakarta.persistence.criteria.CommonAbstractCriteria.class);
    jakarta.persistence.criteria.Expression<Long> taskId = mock();
    jakarta.persistence.criteria.Predicate restriction = mock(jakarta.persistence.criteria.Predicate.class);
    when(processesStorage.requestOf(cb, query, taskId, List.of(7L, 8L))).thenReturn(restriction);

    assertEquals(restriction, processesService.requestOf(cb, query, taskId, List.of(7L, 8L)));
  }

  /**
   * « Archive all » is the user's own, and an active user's only. Mutation: drop
   * the check of the user and this test fails.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void archiveAllIsForAnActiveUser() throws Exception {
    when(processesStorage.archiveFinishedRequests(CREATOR_ID)).thenReturn(4);

    assertEquals(4, processesService.archiveFinishedWorks(CREATOR_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.archiveFinishedWorks(DISABLED_USER_ID));
    verify(processesStorage, never()).archiveFinishedRequests(DISABLED_USER_ID);
  }

  /**
   * The open requests are counted for the processes that show their count to
   * the user only, zero included, all at once. Mutation: count the others too,
   * or one by one, and this test fails.
   */
  @Test
  public void theOpenRequestsAreCountedForTheProcessesThatShowThem() {
    WorkFlow shown = new WorkFlow();
    shown.setId(1L);
    shown.setCanShowPending(true);
    WorkFlow empty = new WorkFlow();
    empty.setId(2L);
    empty.setCanShowPending(true);
    WorkFlow hidden = new WorkFlow();
    hidden.setId(3L);
    when(processesStorage.countOpenRequests(List.of(1L, 2L))).thenReturn(Map.of(1L, 5L));

    assertEquals(Map.of(1L, 5L, 2L, 0L), processesService.countOpenRequests(List.of(shown, empty, hidden)));
    assertEquals(Map.of(), processesService.countOpenRequests(List.of(hidden)));
    verify(processesStorage, times(1)).countOpenRequests(any());
  }

  private void mockOtherProject() throws Exception {
    ProjectDto processProject = projectService.getProject(PROCESS_PROJECT_ID);
    ProjectDto otherProject = new ProjectDto();
    otherProject.setId(OTHER_PROJECT_ID);
    otherProject.setManager(new HashSet<>(List.of(new MembershipEntry("/spaces/sales", "manager").toString())));
    otherProject.setParticipator(new HashSet<>());
    when(projectService.getProject(OTHER_PROJECT_ID)).thenReturn(otherProject);
    when(projectService.getProjects(any())).thenReturn(List.of(processProject, otherProject));
    clearInvocations(projectService);
  }

  private List<Boolean> canDecideOfAPage(long userId) throws Exception {
    WorkFilter filter = new WorkFilter();
    when(processesStorage.getWorks(userId, filter, 0, 10)).thenReturn(List.of(storedWork(WORK_ID, PROCESS_PROJECT_ID),
                                                                             storedWork(DECIDED_WORK_ID, OTHER_PROJECT_ID),
                                                                             storedWork(PLAIN_TASK_ID, PROCESS_PROJECT_ID)));
    return processesService.getWorks(userId, filter, 0, 10).stream().map(Work::isCanDecide).toList();
  }

  /**
   * Completing a request's task is refused to every user but its process's
   * managers and the administrators, its requester included (EXO-94923).
   * Mutation: let the requester through and the storage is written four times.
   */
  @Test
  public void updateWorkCompletedWithUserIsGuarded() throws Exception {
    assertThrows(IllegalArgumentException.class, () -> processesService.updateWorkCompleted(null, true, CREATOR_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.updateWorkCompleted(UNKNOWN_ID, true, CREATOR_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.updateWorkCompleted(NON_PROCESS_TASK_ID, true, PROCESSES_ADMIN_ID));
    for (long refusedUserId : Arrays.asList(CREATOR_ID, NON_MEMBER_ID, OTHER_SPACE_ID, PARTICIPANT_ID, DISABLED_USER_ID, UNKNOWN_ID)) {
      assertThrows("user " + refusedUserId + " must be refused",
                   refusalOf(refusedUserId),
                   () -> processesService.updateWorkCompleted(WORK_ID, true, refusedUserId));
    }
    verify(processesStorage, never()).updateWorkCompleted(anyLong(), anyBoolean());
    for (long allowedUserId : Arrays.asList(PROJECT_MANAGER_ID, PROCESSES_ADMIN_ID, PLATFORM_ADMIN_ID)) {
      processesService.updateWorkCompleted(WORK_ID, true, allowedUserId);
    }
    verify(processesStorage, times(3)).updateWorkCompleted(WORK_ID, true);
  }

  @Test
  public void createWorkDraft() throws Exception {
    Work work = new Work();
    work.setId(1L);
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesService.createWorkDraft(null, 1L));
    assertEquals("WorkDraft is mandatory", exception1.getMessage());
    Throwable exception2 = assertThrows(IllegalArgumentException.class, () -> this.processesService.createWorkDraft(work, 1L));
    assertEquals("WorkDraft id must be equal to 0", exception2.getMessage());
    work.setId(0L);
    Throwable exception3 = assertThrows(IllegalArgumentException.class, () -> this.processesService.createWorkDraft(work, 1L));
    assertEquals("WorkDraft workflow is mandatory", exception3.getMessage());

    WorkFlow sentWorkFlow = new WorkFlow();
    sentWorkFlow.setId(WORKFLOW_ID);
    sentWorkFlow.setProjectId(OTHER_PROJECT_ID);
    work.setWorkFlow(sentWorkFlow);
    WorkFlow storedWorkFlow = requestableWorkFlow(true, true);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, CREATOR_ID)).thenReturn(storedWorkFlow);
    processesService.createWorkDraft(work, CREATOR_ID);
    verify(processesStorage, times(1)).saveWorkDraft(work, CREATOR_ID);
    assertEquals(PROCESS_PROJECT_ID, work.getWorkFlow().getProjectId());
  }

  /**
   * A draft is the first step of a request: a user who can't add a request to
   * the process can't create one. Mutation: drop the canAddRequest guard and
   * this test fails.
   */
  @Test
  public void createWorkDraftIsRefusedWhenUserCantAddRequest() {
    Work work = new Work();
    WorkFlow sentWorkFlow = new WorkFlow();
    sentWorkFlow.setId(WORKFLOW_ID);
    work.setWorkFlow(sentWorkFlow);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, NON_MEMBER_ID)).thenReturn(requestableWorkFlow(true, false));

    assertThrows(ObjectNotFoundException.class, () -> processesService.createWorkDraft(work, NON_MEMBER_ID));
    // One who sees the process and may not request it knows it exists
    WorkFlow seen = requestableWorkFlow(true, false);
    seen.setAcl(new ProcessPermission(true, false, false, false));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PARTICIPANT_ID)).thenReturn(seen);
    assertThrows(IllegalAccessException.class, () -> processesService.createWorkDraft(work, PARTICIPANT_ID));
    sentWorkFlow.setId(UNKNOWN_ID);
    assertThrows(ObjectNotFoundException.class, () -> processesService.createWorkDraft(work, NON_MEMBER_ID));
    verify(processesStorage, never()).saveWorkDraft(any(), anyLong());
  }

  @Test
  public void updateWorkDraft() throws Exception {
    Work work = new Work();
    work.setId(0L);
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesService.updateWorkDraft(null, 1L));
    assertEquals("WorkDraft Type is mandatory", exception1.getMessage());
    Throwable exception2 = assertThrows(IllegalArgumentException.class, () -> this.processesService.updateWorkDraft(work, 1L));
    assertEquals("WorkDraft type id must not be equal to 0", exception2.getMessage());
    work.setId(DRAFT_ID);
    when(processesStorage.getWorkDraftyId(DRAFT_ID)).thenReturn(null);
    Throwable exception3 = assertThrows(ObjectNotFoundException.class,
                                        () -> this.processesService.updateWorkDraft(work, CREATOR_ID));
    assertEquals("oldWorkDraft is not exist", exception3.getMessage());

    when(processesStorage.getWorkDraftyId(DRAFT_ID)).thenReturn(storedDraft(CREATOR_ID));
    Work unchangedDraft = storedDraft(CREATOR_ID);
    Throwable exception4 = assertThrows(IllegalArgumentException.class,
                                        () -> this.processesService.updateWorkDraft(unchangedDraft, CREATOR_ID));
    assertEquals("there are no changes to save", exception4.getMessage());

    Work newWork = storedDraft(NON_MEMBER_ID);
    newWork.setDescription("test");
    newWork.setWorkFlow(new WorkFlow());
    processesService.updateWorkDraft(newWork, CREATOR_ID);
    verify(processesStorage, times(1)).saveWorkDraft(newWork, CREATOR_ID);
    assertEquals(CREATOR_ID, newWork.getCreatorId());
    assertEquals(WORKFLOW_ID, newWork.getWorkFlow().getId());
  }

  /**
   * Only the draft's creator can overwrite it. Mutation: drop the creator check
   * and this test fails.
   */
  @Test
  public void updateWorkDraftIsRefusedToAnotherUser() {
    when(processesStorage.getWorkDraftyId(DRAFT_ID)).thenReturn(storedDraft(CREATOR_ID));
    Work work = storedDraft(PARTICIPANT_ID);
    work.setDescription("overwritten");

    assertThrows(ObjectNotFoundException.class, () -> processesService.updateWorkDraft(work, PARTICIPANT_ID));
    verify(processesStorage, never()).saveWorkDraft(any(), anyLong());
  }

  @Test
  public void getWorkDrafts() {
    List<Work> workList = new ArrayList<>();
    WorkFilter workFilter = new WorkFilter();
    workFilter.setQuery("test");
    workList.add(new Work());
    when(processesStorage.findAllWorkDraftsByUser(workFilter, 0, 10, 1L)).thenReturn(workList);
    List<Work> list = processesService.getWorkDrafts(1L, workFilter, 0, 10);
    verify(processesStorage, times(1)).findAllWorkDraftsByUser(workFilter, 0, 10, 1L);
    assertEquals(list, workList);
  }

  @Test
  public void deleteWorkDraftById() {
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesService.deleteWorkDraftById(null));
    assertEquals("WorkDraft id is mandatory", exception1.getMessage());
    verify(processesStorage, times(0)).deleteWorkDraftById(1L);
    processesService.deleteWorkDraftById(1L);
    verify(processesStorage, times(1)).deleteWorkDraftById(1L);
  }

  /**
   * Only the draft's creator can delete it. Mutation: drop the creator check
   * and the refusal fails on the never-deleted verification.
   */
  @Test
  public void deleteWorkDraftByIdWithUserIsGuarded() throws Exception {
    when(processesStorage.getWorkDraftyId(DRAFT_ID)).thenReturn(storedDraft(CREATOR_ID));

    assertThrows(IllegalArgumentException.class, () -> processesService.deleteWorkDraftById(null, CREATOR_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.deleteWorkDraftById(UNKNOWN_ID, CREATOR_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.deleteWorkDraftById(DRAFT_ID, PARTICIPANT_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.deleteWorkDraftById(DRAFT_ID, PROCESSES_ADMIN_ID));
    verify(processesStorage, never()).deleteWorkDraftById(anyLong());

    processesService.deleteWorkDraftById(DRAFT_ID, CREATOR_ID);
    verify(processesStorage, times(1)).deleteWorkDraftById(DRAFT_ID);
  }

  @Test
  public void getWorkById() {
    Throwable exception1 = assertThrows(IllegalArgumentException.class, () -> this.processesService.getWorkById(1L, null));
    assertEquals("Work id is mandatory", exception1.getMessage());
    verify(processesStorage, times(0)).getWorkById(1L, 1L);
    processesService.getWorkById(1L, 1L);
    verify(processesStorage, times(1)).getWorkById(1L, 1L);
  }

  @Test
  public void updateWorkCompleted() {
    Throwable exception1 = assertThrows(IllegalArgumentException.class,
                                        () -> this.processesService.updateWorkCompleted(null, false));
    assertEquals("Work id is mandatory", exception1.getMessage());
    verify(processesStorage, times(0)).updateWorkCompleted(1L, false);
    processesService.updateWorkCompleted(1L, true);
    verify(processesStorage, times(1)).updateWorkCompleted(1L, true);
  }

  @Test
  public void getIllustrationImageById() throws ObjectNotFoundException, IOException, FileStorageException {
    Throwable exception1 =
                         assertThrows(IllegalArgumentException.class, () -> this.processesService.getIllustrationImageById(null));
    assertEquals("IllustrationId id is mandatory", exception1.getMessage());
    verify(processesStorage, times(0)).getIllustrationImageById(1L);
    processesService.getIllustrationImageById(1L);
    verify(processesStorage, times(1)).getIllustrationImageById(1L);
  }

  /**
   * A task created in Tasks, in the project a process feeds, is not one of its
   * requests: even its creator or a processes administrator can't complete or
   * delete it through processes. Mutation: read « is a request » from the
   * task's project again and this test fails.
   */
  @Test
  public void aPlainTaskOfAProcessProjectIsNotARequest() {
    assertThrows(ObjectNotFoundException.class, () -> processesService.updateWorkCompleted(PLAIN_TASK_ID, true, PROCESSES_ADMIN_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.deleteWorkById(PLAIN_TASK_ID, CREATOR_ID));
    verify(processesStorage, never()).updateWorkCompleted(anyLong(), anyBoolean());
    verify(processesStorage, never()).deleteWorkById(anyLong());
  }

  /**
   * The request counts of a process are given under the gate of the count by
   * project: to the active users who see the process and who are members of
   * the space owning its project, or space super managers; anyone else is
   * answered as if the process were missing. The count is the process's
   * requests in the asked state, or all of them when no state is asked: 2
   * open and 1 completed answer 2 for the card and 3 for the editor.
   * Mutation: drop the visibility check, the active user check or the space
   * check, or count another state, and this test fails.
   *
   * @throws Exception never, the mocks throw only where stubbed
   */
  @Test
  public void theRequestCountsOfAProcessAreGivenToWhoSeesItsPendingRequests() throws Exception {
    Space processSpace = new Space();
    processSpace.setId("1");
    processSpace.setGroupId(PROCESS_SPACE_GROUP);
    when(spaceService.getSpaceByGroupId(PROCESS_SPACE_GROUP)).thenReturn(processSpace);
    when(spaceService.isMember(processSpace, "participant")).thenReturn(true);
    // "nonmember" is a member of the process's space, so only the visibility check refuses it
    when(spaceService.isMember(processSpace, "nonmember")).thenReturn(true);
    when(spaceService.isSuperManager("manager")).thenReturn(true);
    when(processesStorage.countRequests(WORKFLOW_ID, false)).thenReturn(2L);
    when(processesStorage.countRequests(WORKFLOW_ID, true)).thenReturn(1L);
    when(processesStorage.countRequests(WORKFLOW_ID)).thenReturn(3L);
    Map<Long, ProcessPermission> acls = Map.of(NON_MEMBER_ID,
                                               new ProcessPermission(false, false, false, false),
                                               PARTICIPANT_ID,
                                               new ProcessPermission(true, true, false, false),
                                               CREATOR_ID,
                                               new ProcessPermission(false, false, false, true),
                                               PROJECT_MANAGER_ID,
                                               new ProcessPermission(false, false, false, true));
    acls.forEach((userId, acl) -> {
      WorkFlow read = new WorkFlow();
      read.setId(WORKFLOW_ID);
      read.setProjectId(PROCESS_PROJECT_ID);
      read.setAcl(acl);
      when(processesStorage.getWorkFlowById(WORKFLOW_ID, userId)).thenReturn(read);
    });

    assertEquals("a member of the process's space gets the count",
                 2L,
                 processesService.countRequests(WORKFLOW_ID, false, PARTICIPANT_ID));
    assertEquals("a space super manager gets the count", 1L, processesService.countRequests(WORKFLOW_ID, true, PROJECT_MANAGER_ID));
    assertEquals(3L, processesService.countRequests(WORKFLOW_ID, null, PROJECT_MANAGER_ID));
    assertThrows("a space member who cannot see the process is refused",
                 ObjectNotFoundException.class,
                 () -> processesService.countRequests(WORKFLOW_ID, false, NON_MEMBER_ID));
    assertThrows("a request creator outside the process's space is refused",
                 ObjectNotFoundException.class,
                 () -> processesService.countRequests(WORKFLOW_ID, false, CREATOR_ID));
    assertThrows(IllegalAccessException.class, () -> processesService.countRequests(WORKFLOW_ID, false, DISABLED_USER_ID));
    assertThrows(ObjectNotFoundException.class, () -> processesService.countRequests(UNKNOWN_ID, false, PARTICIPANT_ID));
    verify(processesStorage, times(2)).countRequests(anyLong(), anyBoolean());
    verify(processesStorage, times(1)).countRequests(WORKFLOW_ID);
  }

  private org.exoplatform.services.security.Identity mockUser(long identityId, String username, MembershipEntry... memberships) {
    when(identityManager.getIdentity(identityId)).thenReturn(socialIdentity(identityId, username, true));
    org.exoplatform.services.security.Identity aclIdentity = new org.exoplatform.services.security.Identity(username,
                                                                                                             Arrays.asList(memberships));
    when(userACL.getUserIdentity(username)).thenReturn(aclIdentity);
    return aclIdentity;
  }

  private Identity socialIdentity(long identityId, String username, boolean enabled) {
    Identity identity = new Identity(OrganizationIdentityProvider.NAME, username);
    identity.setId(String.valueOf(identityId));
    identity.setEnable(enabled);
    return identity;
  }

  /**
   * Gives a mocked user a profile with a full name.
   *
   * @param identityId the user's identity id
   * @param fullName the full name
   */
  private void withFullName(long identityId, String fullName) {
    Identity identity = identityManager.getIdentity(identityId);
    Profile profile = mock(Profile.class);
    when(profile.getFullName()).thenReturn(fullName);
    identity.setProfile(profile);
  }

  /**
   * Formats today, in the server's time zone, as a request title does.
   *
   * @return the date
   */
  private static String today() {
    return LocalDate.now(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
  }

  private Attachment attachment(String id) {
    Attachment attachment = new Attachment();
    attachment.setId(id);
    return attachment;
  }

  /**
   * The refusal of a change on a request, per user: its requester knows it
   * exists and an inactive user is refused before it is read, while anyone else
   * is answered as if it did not exist.
   *
   * @param userId the refused user
   * @return the expected exception
   */
  private static Class<? extends Exception> refusalOf(long userId) {
    return List.of(CREATOR_ID, DISABLED_USER_ID, UNKNOWN_ID).contains(userId) ? IllegalAccessException.class
                                                                             : ObjectNotFoundException.class;
  }

  private Work storedWork(long workId, long projectId) {
    return new Work(workId, "title", "description", "Request", false, "creator", null, null, null, null, false, null, projectId);
  }

  /**
   * Both space guards read the process's stored space, which wins over the
   * space of its project: a change is refused against it, and an editor who
   * saves in it moves nothing, so needs to manage no space. A process with no
   * stored space falls back to its project's space. Mutation: compare either
   * guard with the project's space only and this test fails.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void aSpaceChangeIsReadAgainstTheStoredSpaceFirst() throws Exception {
    Space projectSpace = new Space();
    projectSpace.setId("1");
    projectSpace.setGroupId(PROCESS_SPACE_GROUP);
    when(spaceService.getSpaceByGroupId(PROCESS_SPACE_GROUP)).thenReturn(projectSpace);
    WorkFlow storedWorkFlow = new WorkFlow();
    storedWorkFlow.setId(WORKFLOW_ID);
    storedWorkFlow.setProjectId(PROCESS_PROJECT_ID);
    storedWorkFlow.setSpaceId("5");
    storedWorkFlow.setAcl(new ProcessPermission(true, true, false, false));
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, PROCESSES_ADMIN_ID)).thenReturn(storedWorkFlow);
    when(processesStorage.getWorkFlowById(WORKFLOW_ID, OTHER_SPACE_ID)).thenReturn(storedWorkFlow);
    Space storedSpace = new Space();
    storedSpace.setId("5");
    storedSpace.setGroupId("/spaces/sales");
    when(spaceService.getSpaceById("5")).thenReturn(storedSpace);
    when(spaceService.getSpaceById("1")).thenReturn(projectSpace);

    IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                                                    () -> processesService.updateWorkFlow(movedWorkFlow("1"), PROCESSES_ADMIN_ID));
    assertEquals("processes.project.notEligible", refusal.getMessage());
    // A space that does not exist is named so, to an administrator too
    IllegalArgumentException unknownSpace = assertThrows(IllegalArgumentException.class,
                                                         () -> processesService.updateWorkFlow(movedWorkFlow("99"),
                                                                                               PROCESSES_ADMIN_ID));
    assertEquals("processes.space.notFound", unknownSpace.getMessage());
    processesService.updateWorkFlow(movedWorkFlow("5"), PROCESSES_ADMIN_ID);
    // An editor who manages neither space saves in the stored space: no move
    processesService.updateWorkFlow(movedWorkFlow("5"), OTHER_SPACE_ID);

    storedWorkFlow.setSpaceId("");
    processesService.updateWorkFlow(movedWorkFlow("1"), PROCESSES_ADMIN_ID);
    assertThrows(IllegalArgumentException.class, () -> processesService.updateWorkFlow(movedWorkFlow("5"), PROCESSES_ADMIN_ID));
    verify(processesStorage, times(3)).saveWorkFlow(any(), anyLong());
  }

  /**
   * A process whose space is not known any more, with no stored space and its
   * project deleted in Tasks, gets a space from a processes administrator only,
   * and only an existing one; an editor who doesn't administer processes is
   * refused, and nothing is saved. Mutation: let an unknown current space pass
   * as before and the editor's save goes through.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void aProcessWithoutAKnownSpaceGetsOneFromAProcessesAdministratorOnly() throws Exception {
    long deletedProjectId = 30L;
    when(projectService.getProject(deletedProjectId)).thenThrow(new org.exoplatform.task.exception.EntityNotFoundException(deletedProjectId,
                                                                                                                      ProjectDto.class));
    Space existingSpace = new Space();
    existingSpace.setId("2");
    existingSpace.setGroupId("/spaces/sales");
    when(spaceService.getSpaceById("2")).thenReturn(existingSpace);
    for (long userId : Arrays.asList(PROJECT_MANAGER_ID, PROCESSES_ADMIN_ID)) {
      WorkFlow storedWorkFlow = new WorkFlow();
      storedWorkFlow.setId(WORKFLOW_ID);
      storedWorkFlow.setProjectId(deletedProjectId);
      storedWorkFlow.setSpaceId("");
      storedWorkFlow.setAcl(new ProcessPermission(true, true, false, false));
      when(processesStorage.getWorkFlowById(WORKFLOW_ID, userId)).thenReturn(storedWorkFlow);
    }

    assertThrows(IllegalAccessException.class, () -> processesService.updateWorkFlow(movedWorkFlow("2"), PROJECT_MANAGER_ID));
    assertThrows(IllegalArgumentException.class, () -> processesService.updateWorkFlow(movedWorkFlow("99"), PROCESSES_ADMIN_ID));
    verify(processesStorage, never()).saveWorkFlow(any(), anyLong());

    processesService.updateWorkFlow(movedWorkFlow("2"), PROCESSES_ADMIN_ID);
    processesService.updateWorkFlow(movedWorkFlow(""), PROJECT_MANAGER_ID);
    verify(processesStorage, times(2)).saveWorkFlow(any(), anyLong());
  }

  private Work storedDraft(long creatorId) {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(WORKFLOW_ID);
    return new Work(DRAFT_ID, "draft", "description", creatorId, null, null, null, true, workFlow);
  }

  /**
   * Builds a Task label of a project.
   *
   * @param id its id
   * @param name its name
   * @param projectId its project id
   * @return the label
   */
  private static LabelDto taskLabel(long id, String name, long projectId) {
    ProjectDto project = new ProjectDto();
    project.setId(projectId);
    LabelDto label = new LabelDto();
    label.setId(id);
    label.setName(name);
    label.setProject(project);
    return label;
  }

  private WorkFlow movedWorkFlow(String spaceId) {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(WORKFLOW_ID);
    workFlow.setDescription("moved");
    workFlow.setSpaceId(spaceId);
    return workFlow;
  }

  private WorkFlow requestableWorkFlow(boolean enabled, boolean canAddRequest) {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(WORKFLOW_ID);
    workFlow.setProjectId(PROCESS_PROJECT_ID);
    workFlow.setEnabled(enabled);
    workFlow.setAcl(new ProcessPermission(false, false, false, canAddRequest));
    return workFlow;
  }
}
