package org.exoplatform.processes.rest;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.jcr.ItemExistsException;
import jakarta.persistence.EntityNotFoundException;
import javax.annotation.security.RolesAllowed;
import javax.ws.rs.core.EntityTag;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Request;
import javax.ws.rs.core.Response;
import javax.ws.rs.ext.RuntimeDelegate;

import org.junit.AfterClass;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.processes.exception.RequestBusyException;
import org.exoplatform.processes.model.EligibleProjects;
import org.exoplatform.processes.model.IllustrativeAttachment;
import org.exoplatform.processes.model.ProcessesFilter;
import org.exoplatform.processes.model.Work;
import org.exoplatform.processes.model.WorkFilter;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.model.WorkFlowLabel;
import org.exoplatform.processes.model.WorkStatus;
import org.exoplatform.processes.rest.model.WorkEntity;
import org.exoplatform.processes.rest.model.WorkFlowEntity;
import org.exoplatform.processes.rest.util.EntityBuilder;
import org.exoplatform.processes.rest.util.RestUtils;
import org.exoplatform.processes.service.ProcessesAttachmentService;
import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.rest.model.AttachmentEntity;
import org.exoplatform.services.rest.impl.RuntimeDelegateImpl;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.social.core.manager.IdentityManager;

import io.meeds.social.space.security.exception.SpaceSecurityRefusedException;

@RunWith(MockitoJUnitRunner.Silent.class)
public class ProcessesRestTest {

  private static final MockedStatic<CommonsUtils>                                             COMMONS_UTILS             =
                                                                                                            mockStatic(CommonsUtils.class);

  private static final MockedStatic<RestUtils>                                                REST_UTILS                =
                                                                                                         mockStatic(RestUtils.class);

  private static final MockedStatic<EntityBuilder>                                            ENTITY_BUILDER            =
                                                                                                             mockStatic(EntityBuilder.class);

  private static final MockedStatic<org.exoplatform.services.attachments.utils.EntityBuilder> ATTACHMENT_ENTITY_BUILDER =
                                                                                                                        mockStatic(org.exoplatform.services.attachments.utils.EntityBuilder.class);

  private static final MockedStatic<ConversationState>                                        CONVERSATION_STATE        =
                                                                                                                 mockStatic(ConversationState.class);

  @Mock
  private IdentityManager                                                                     identityManager;

  @Mock
  private ProcessesService                                                                    processesService;

  @Mock
  private ProcessesAttachmentService                                                          processesAttachmentService;

  private ProcessesRest                                                                       processesRest;

  @Mock
  private Identity                                                                            identity;

  @AfterClass
  public static void afterRunBare() throws Exception { // NOSONAR
    COMMONS_UTILS.close();
    REST_UTILS.close();
    ENTITY_BUILDER.close();
    ATTACHMENT_ENTITY_BUILDER.close();
    CONVERSATION_STATE.close();
  }

  @Before
  public void setUp() {
    RuntimeDelegate.setInstance(new RuntimeDelegateImpl());
    this.processesRest = new ProcessesRest(processesService, identityManager, processesAttachmentService);

    ConversationState conversationState = mock(ConversationState.class);
    CONVERSATION_STATE.when(() -> ConversationState.getCurrent()).thenReturn(conversationState);
    CONVERSATION_STATE.when(() -> ConversationState.getCurrent().getIdentity()).thenReturn(identity);

  }

  /**
   * The list carries the open requests' count of each process that shows it,
   * read once for the page, when it is asked for only. Mutation: drop the
   * count, or read it unasked, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void theListCarriesTheOpenRequestsCountsWhenAsked() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    List<WorkFlow> workFlows = List.of(new WorkFlow(), new WorkFlow(), new WorkFlow());
    when(processesService.getWorkFlows(any(ProcessesFilter.class), anyInt(), anyInt(), anyLong())).thenReturn(workFlows);
    ENTITY_BUILDER.when(() -> EntityBuilder.toRestEntities(any(), any(), any())).thenAnswer(invocation -> {
      List<WorkFlowEntity> entities = new ArrayList<>();
      for (long id = 1; id <= 3; id++) {
        WorkFlowEntity entity = new WorkFlowEntity();
        entity.setId(id);
        entities.add(entity);
      }
      return entities;
    });
    when(processesService.countOpenRequests(workFlows)).thenReturn(Map.of(1L, 4L, 2L, 0L));
    when(processesService.countStoppedMoveRequests(workFlows)).thenReturn(Map.of(2L, 3L));

    Response counted = processesRest.getWorkFlows(1L, null, null, null, null, "requestsCount", 0, 10);
    List<Long> counts = new ArrayList<>();
    ((List<?>) counted.getEntity()).forEach(entity -> counts.add(((WorkFlowEntity) entity).getOpenRequestsCount()));
    assertEquals(Arrays.asList(4L, 0L, null), counts);
    List<Long> stoppedCounts = new ArrayList<>();
    ((List<?>) counted.getEntity()).forEach(entity -> stoppedCounts.add(((WorkFlowEntity) entity).getStoppedMoveRequestsCount()));
    assertEquals(Arrays.asList(null, 3L, null), stoppedCounts);

    Response plain = processesRest.getWorkFlows(1L, null, null, null, null, null, 0, 10);
    ((List<?>) plain.getEntity()).forEach(entity -> assertNull(((WorkFlowEntity) entity).getOpenRequestsCount()));
    verify(processesService, times(1)).countOpenRequests(any());
  }

  @Test
  public void getWorkFlows() throws Exception {
    List<WorkFlow> workFlows = new ArrayList<>();
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(1L);
    workFlow.setProjectId(1L);
    workFlows.add(workFlow);
    List<WorkFlowEntity> workFlowEntities = new ArrayList<>();
    ProcessesFilter processesFilter = new ProcessesFilter();
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response1 = processesRest.getWorkFlows(1L, null, null, null, null, null, 0, 10);
    assertEquals(response1.getStatus(), Response.Status.UNAUTHORIZED.getStatusCode());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(processesService.getWorkFlows(processesFilter, 0, 10, 1L)).thenReturn(workFlows);
    ENTITY_BUILDER.when(() -> EntityBuilder.toRestEntities(workFlows, null)).thenReturn(workFlowEntities);
    Response response2 = processesRest.getWorkFlows(1L, true, null, "test", null, null, 0, 10);
    assertEquals(response2.getStatus(), Response.Status.OK.getStatusCode());
    assertNeitherSharedNorStored(response2);
    when(processesService.getWorkFlows(any(ProcessesFilter.class), anyInt(), anyInt(), anyLong())).thenThrow(RuntimeException.class);
    Response response3 = processesRest.getWorkFlows(1L, null, null, null, null, null, 0, 10);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response3.getStatus());

  }

  /**
   * The category filter reaches the service, and each listed process comes
   * with the categories it is filed under, read in one go; one filed under
   * none gets an empty list. Mutations: drop the categoryId, or the
   * decoration, and this test fails.
   *
   * @throws Exception never
   */
  @Test
  public void listedProcessesComeWithTheirCategories() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(5L);
    List<WorkFlow> workFlows = List.of(workFlow);
    when(processesService.getWorkFlows(any(ProcessesFilter.class), eq(0), eq(10), eq(1L))).thenReturn(workFlows);
    WorkFlowEntity filed = new WorkFlowEntity();
    filed.setId(5L);
    WorkFlowEntity unfiled = new WorkFlowEntity();
    unfiled.setId(6L);
    ENTITY_BUILDER.when(() -> EntityBuilder.toRestEntities(eq(workFlows), any(), any())).thenReturn(new ArrayList<>(List.of(filed, unfiled)));
    when(processesService.getCategoryIds(List.of(5L, 6L))).thenReturn(java.util.Map.of(5L, List.of(31L)));

    Response response = processesRest.getWorkFlows(1L, null, false, null, 20L, null, 0, 10);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    org.mockito.ArgumentCaptor<ProcessesFilter> filter = org.mockito.ArgumentCaptor.forClass(ProcessesFilter.class);
    verify(processesService).getWorkFlows(filter.capture(), eq(0), eq(10), eq(1L));
    assertEquals(Long.valueOf(20L), filter.getValue().getCategoryId());
    assertEquals(List.of(31L), filed.getCategoryIds());
    assertEquals(List.of(), unfiled.getCategoryIds());
  }

  /**
   * A listing the service refuses is answered with a 403. Mutation: drop the
   * IllegalAccessException mapping and this test fails on a 500.
   */
  @Test
  public void listingRefusedByTheServiceIsForbidden() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(processesService.getWorkFlows(any(ProcessesFilter.class),
                                       anyInt(),
                                       anyInt(),
                                       anyLong())).thenThrow(IllegalAccessException.class);

    assertEquals(Response.Status.FORBIDDEN.getStatusCode(),
                 processesRest.getWorkFlows(1L, null, null, null, null, null, 0, 10).getStatus());
  }

  /**
   * The lists are the current user's own: a userId naming another user is
   * refused, and the service is never asked for that user's data. Mutation:
   * go back to using the userId parameter as the acting user and this test
   * fails.
   */
  @Test
  public void listsAreRefusedForAnotherUser() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);

    assertEquals(Response.Status.FORBIDDEN.getStatusCode(),
                 processesRest.getWorkFlows(2L, null, null, null, null, null, 0, 10).getStatus());
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(),
                 processesRest.getWorks(2L, null, null, null, null, null, 0, 10).getStatus());
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.getWorkDrafts(2L, null, null, 0, 10).getStatus());
    verify(processesService, times(0)).getWorkFlows(any(), anyInt(), anyInt(), anyLong());
    verify(processesService, times(0)).getWorks(anyLong(), any(), anyInt(), anyInt());
    verify(processesService, times(0)).getWorkDrafts(anyLong(), any(), anyInt(), anyInt());

    assertEquals(Response.Status.OK.getStatusCode(), processesRest.getWorks(1L, null, null, null, null, null, 0, 10).getStatus());
    verify(processesService, times(1)).getWorks(eq(1L), any(), anyInt(), anyInt());
  }

  /**
   * A rejected parameter is a 400 carrying the service's message code, never a
   * 500. Mutation: drop the IllegalArgumentException catch of any of these
   * handlers and this test fails.
   */
  @Test
  public void invalidWritesAreBadRequests() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    WorkFlow workFlow = new WorkFlow();
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    ENTITY_BUILDER.when(() -> EntityBuilder.fromEntity(workFlowEntity)).thenReturn(workFlow);
    when(processesService.createWorkFlow(workFlow, 1L)).thenThrow(new IllegalArgumentException("workFlow id must be equal to 0"));
    when(processesService.updateWorkFlow(workFlow, 1L)).thenThrow(new IllegalArgumentException("there are no changes to save"));
    WorkEntity workEntity = new WorkEntity();
    Work work = new Work();
    ENTITY_BUILDER.when(() -> EntityBuilder.toWork(processesService, workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toNewWork(processesService, workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.fromEntity(workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toDraft(workEntity)).thenReturn(work);
    when(processesService.updateWork(work, 1L)).thenThrow(new IllegalArgumentException("there are no changes to save"));
    when(processesService.updateWorkDraft(work, 1L)).thenThrow(new IllegalArgumentException("there are no changes to save"));

    Response createWorkFlow = processesRest.createWorkFlow(workFlowEntity);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), createWorkFlow.getStatus());
    assertEquals("workFlow id must be equal to 0", createWorkFlow.getEntity());
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), processesRest.updateWorkFlow(workFlowEntity).getStatus());
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), processesRest.updateWork(workEntity).getStatus());
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), processesRest.updateWorkDraft(workEntity).getStatus());
  }

  /**
   * The permissions endpoint answers whether the Service counts the current
   * user as a processes administrator, which shows the process creation button
   * to a platform administrator as well. Mutation: answer from the
   * /platform/processes membership alone and the 'true' assertion fails.
   */
  @Test
  public void isProcessesManager() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response1 = processesRest.isProcessesManager();
    assertEquals(response1.getStatus(), Response.Status.UNAUTHORIZED.getStatusCode());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(processesService.isProcessesAdministrator(1L)).thenReturn(true);
    Response response2 = processesRest.isProcessesManager();
    assertEquals(response2.getStatus(), Response.Status.OK.getStatusCode());
    assertEquals("true", response2.getEntity());
    assertNeitherSharedNorStored(response2);
    when(processesService.isProcessesAdministrator(1L)).thenReturn(false);
    assertEquals("false", processesRest.isProcessesManager().getEntity());
    when(processesService.isProcessesAdministrator(1L)).thenThrow(IllegalAccessException.class);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.isProcessesManager().getStatus());
  }

  /**
   * A process is deleted by whoever its ACL lets delete it, a manager of its
   * managing space included: the endpoint is open to every user and the
   * Service checks. Mutation: restrict the endpoint to the processes role and
   * this test fails.
   */
  @Test
  public void deleteWorkflowIsOpenToUsers() throws Exception {
    RolesAllowed rolesAllowed = ProcessesRest.class.getMethod("deleteWorkflow", Long.class).getAnnotation(RolesAllowed.class);
    assertArrayEquals(new String[] { "users" }, rolesAllowed.value());
  }

  @Test
  public void deleteWorkflow() throws Exception {
    Response response = processesRest.deleteWorkflow(null);
    assertEquals(response.getStatus(), Response.Status.BAD_REQUEST.getStatusCode());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response1 = processesRest.deleteWorkflow(1l);
    assertEquals(response1.getStatus(), Response.Status.UNAUTHORIZED.getStatusCode());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    doThrow(new IllegalAccessException()).when(processesService).deleteWorkflowById(1l, 1L);
    Response response2 = processesRest.deleteWorkflow(1l);
    assertEquals(response2.getStatus(), Response.Status.FORBIDDEN.getStatusCode());
    doNothing().when(processesService).deleteWorkflowById(1l, 1L);
    Response response3 = processesRest.deleteWorkflow(1l);
    assertEquals(response3.getStatus(), Response.Status.OK.getStatusCode());
    doThrow(new ObjectNotFoundException("")).when(processesService).deleteWorkflowById(1l, 1L);
    Response response4 = processesRest.deleteWorkflow(1l);
    assertEquals(response4.getStatus(), Response.Status.NOT_FOUND.getStatusCode());
    doThrow(new RuntimeException()).when(processesService).deleteWorkflowById(1l, 1L);
    Response response5 = processesRest.deleteWorkflow(1l);
    assertEquals(response5.getStatus(), Response.Status.INTERNAL_SERVER_ERROR.getStatusCode());
    assertNeverCalled("deleteWorkflowById", 1);
  }

  @Test
  public void updateWorkflow() throws ObjectNotFoundException, IllegalAccessException {
    WorkFlow workFlow = mock(WorkFlow.class);
    WorkFlowEntity workFlowEntity = mock(WorkFlowEntity.class);
    Response response1 = processesRest.updateWorkFlow(null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response1.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response2 = processesRest.updateWorkFlow(workFlowEntity);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response2.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.fromEntity(workFlowEntity)).thenReturn(workFlow);
    when(processesService.updateWorkFlow(workFlow, 1l)).thenReturn(workFlow);
    Response response3 = processesRest.updateWorkFlow(workFlowEntity);
    assertEquals(Response.Status.OK.getStatusCode(), response3.getStatus());

    when(processesService.updateWorkFlow(workFlow, 1L)).thenThrow(ObjectNotFoundException.class);
    Response response4 = processesRest.updateWorkFlow(workFlowEntity);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response4.getStatus());
  }

  @Test
  public void shouldReturnForbiddenErrorWhenUpdateWorkflow() throws ObjectNotFoundException, IllegalAccessException {
    WorkFlow workFlow = new WorkFlow();
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    Date createdDate = new Date();
    Date modifiedDate = new Date();
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.fromEntity(workFlowEntity)).thenReturn(workFlow);
    when(processesService.updateWorkFlow(workFlow, 1L)).thenThrow(IllegalAccessException.class);
    Response response = processesRest.updateWorkFlow(workFlowEntity);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), response.getStatus());
    WorkFlowEntity workFlowEntity1 = new WorkFlowEntity();
    workFlowEntity1.setId(1L);
    workFlowEntity1.setTitle("workFlow");
    workFlowEntity1.setCreatorId(1);
    workFlowEntity1.setSummary("workFlow summary");
    workFlowEntity1.setModifierId(1);
    workFlowEntity1.setTitle("workFlow");
    workFlowEntity1.setTitle("workFlow");
    workFlowEntity1.setEnabled(true);
    workFlowEntity1.setDescription("test");
    workFlowEntity1.hashCode();
    workFlowEntity1.equals(workFlowEntity1);
    workFlowEntity1.toString();
    Response response1 = processesRest.updateWorkFlow(workFlowEntity1);
    WorkFlowEntity workFlowEntity2 = new WorkFlowEntity(1,
                                                        "title",
                                                        "description",
                                                        "summary",
                                                        "image",
                                                        "helpLink",
                                                        true,
                                                        1,
                                                        createdDate,
                                                        1,
                                                        modifiedDate,
                                                        1,
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        false,
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                         null,
                                                         null,
                                                       null);
  }

  @Test
  public void shouldReturnServerErrorWhenUpdateWorkflow() throws Exception {
    WorkFlow workFlow = mock(WorkFlow.class);
    WorkFlowEntity workFlowEntity = mock(WorkFlowEntity.class);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.fromEntity(workFlowEntity)).thenReturn(workFlow);
    when(processesService.updateWorkFlow(workFlow, 1L)).thenThrow(RuntimeException.class);
    Response response = processesRest.updateWorkFlow(workFlowEntity);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
  }

  @Test
  public void createWorkflow() throws IllegalAccessException {
    WorkFlow workFlow = mock(WorkFlow.class);
    WorkFlowEntity workFlowEntity = mock(WorkFlowEntity.class);
    Response response1 = processesRest.createWorkFlow(null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response1.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response2 = processesRest.createWorkFlow(workFlowEntity);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response2.getStatus());
    ENTITY_BUILDER.when(() -> EntityBuilder.fromEntity(workFlowEntity)).thenReturn(workFlow);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(processesService.createWorkFlow(workFlow, 1L)).thenReturn(workFlow);
    Response response3 = processesRest.createWorkFlow(workFlowEntity);
    assertEquals(Response.Status.OK.getStatusCode(), response3.getStatus());
    when(processesService.createWorkFlow(workFlow, 1L)).thenThrow(IllegalAccessException.class);
    Response response4 = processesRest.createWorkFlow(workFlowEntity);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), response4.getStatus());
  }

  @Test
  public void shouldReturnServerErrorWhenCreateWorkflow() throws Exception {
    WorkFlow workFlow = mock(WorkFlow.class);
    WorkFlowEntity workFlowEntity = mock(WorkFlowEntity.class);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.fromEntity(workFlowEntity)).thenReturn(workFlow);
    when(processesService.createWorkFlow(workFlow, 1L)).thenThrow(RuntimeException.class);
    Response response = processesRest.createWorkFlow(workFlowEntity);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
  }

  @Test
  public void getWorks() throws Exception {
    List<Work> works = new ArrayList<>();
    WorkFilter workFilter = new WorkFilter();
    workFilter.setStatus("ToDo");
    workFilter.setQuery("test");
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response1 = processesRest.getWorks(0L, "", null, false, "ToDo", "test", 0, 10);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response1.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(processesService.getWorks(1L, workFilter, 0, 10)).thenReturn(works);
    Response response2 = processesRest.getWorks(null, "", null, false, "ToDo", "test", 0, 10);
    assertEquals(Response.Status.OK.getStatusCode(), response2.getStatus());
    workFilter.setArchived(true);
    when(processesService.getWorks(1L, workFilter, 0, 10)).thenThrow(RuntimeException.class);
    Response response3 = processesRest.getWorks(1L, "", null, true, "ToDo", "test", 0, 10);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response3.getStatus());
  }

  /**
   * A request refused by a document its space keeps inside answers 403 with the
   * code its client shows, never the generic text. Mutation: drop the catch and
   * this test fails.
   */
  @Test
  public void aRequestADocumentRefusesAnswersItsCode() throws Exception {
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    workFlowEntity.setId(5L);
    WorkEntity workEntity = new WorkEntity();
    workEntity.setWorkFlow(workFlowEntity);
    Work work = mock(Work.class);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.toNewWork(processesService, workEntity)).thenReturn(work);
    when(processesService.createWork(work, 1L)).thenThrow(new SpaceSecurityRefusedException("documents.space.keptInside.copyMoveShortcut"));

    Response response = processesRest.createWork(workEntity);

    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), response.getStatus());
    assertEquals("documents.space.keptInside.copyMoveShortcut", response.getEntity());
  }

  @Test
  public void createWork() throws Exception {
    WorkEntity workEntity = new WorkEntity();
    Work work = mock(Work.class);
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    Response response1 = processesRest.createWork(null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response1.getStatus());
    workEntity.setProjectId(0L);
    workFlowEntity.setProjectId(0L);
    workEntity.setWorkFlow(workFlowEntity);
    workEntity.hashCode();
    workEntity.equals(workEntity);
    workEntity.toString();
    Response response2 = processesRest.createWork(workEntity);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response2.getStatus());
    assertEquals("processes.request.workflowRequired", response2.getEntity());
    workEntity.getWorkFlow().setId(5L);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    workEntity.setProjectId(1L);
    workEntity.getWorkFlow().setProjectId(1L);
    workEntity.setCompleted(true);
    Response response3 = processesRest.createWork(workEntity);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response3.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWork(processesService, workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toNewWork(processesService, workEntity)).thenReturn(work);
    when(processesService.createWork(work, 1L)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWorkEntity(processesService, work, "")).thenReturn(workEntity);
    Response response4 = processesRest.createWork(workEntity);
    assertEquals(Response.Status.OK.getStatusCode(), response4.getStatus());
    // The enabled flag sent by the client is no longer trusted: the service reads the stored one
    workEntity.getWorkFlow().setEnabled(false);
    Response response7 = processesRest.createWork(workEntity);
    assertEquals(Response.Status.OK.getStatusCode(), response7.getStatus());
    doThrow(new IllegalArgumentException("Workflow is disabled")).when(processesService).createWork(work, 1L);
    Response response6 = processesRest.createWork(workEntity);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response6.getStatus());
    doThrow(new ObjectNotFoundException("")).when(processesService).createWork(work, 1L);
    Response response8 = processesRest.createWork(workEntity);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response8.getStatus());
    doThrow(new IllegalAccessException()).when(processesService).createWork(work, 1L);
    Response response5 = processesRest.createWork(workEntity);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), response5.getStatus());
    // A title sent over REST never reaches the agent title: only the MCP tool
    // gives one (EXO-92568)
    verify(processesService, never()).createWork(any(), anyLong(), any());
  }

  @Test
  public void shouldReturnServerErrorWhenCreateWork() throws Exception {
    WorkEntity workEntity = new WorkEntity();
    Work work = mock(Work.class);
    WorkFlowEntity workFlowEntity = new WorkFlowEntity();
    workFlowEntity.setId(5L);
    workFlowEntity.setCanShowPending(true);
    workFlowEntity.setParentSpace(null);
    workEntity.setWorkFlow(workFlowEntity);
    workEntity.setProjectId(1L);
    workEntity.getWorkFlow().setProjectId(1L);
    workEntity.getWorkFlow().setEnabled(true);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWork(processesService, workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toNewWork(processesService, workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWorkEntity(processesService, work, "")).thenReturn(workEntity);
    when(processesService.createWork(work, 1L)).thenThrow(RuntimeException.class);
    Response response5 = processesRest.createWork(workEntity);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response5.getStatus());
  }

  @Test
  public void updateWork() throws ObjectNotFoundException, IllegalAccessException {
    WorkEntity workEntity = new WorkEntity();
    Work work = mock(Work.class);
    Response response1 = processesRest.updateWork(null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response1.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response3 = processesRest.updateWork(workEntity);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response3.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWork(processesService, workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toNewWork(processesService, workEntity)).thenReturn(work);
    when(processesService.updateWork(work, 1L)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWorkEntity(processesService, work, "")).thenReturn(workEntity);
    Response response4 = processesRest.updateWork(workEntity);
    assertEquals(Response.Status.OK.getStatusCode(), response4.getStatus());
    when(processesService.updateWork(work, 1L)).thenThrow(ObjectNotFoundException.class);
    Response response5 = processesRest.updateWork(workEntity);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response5.getStatus());

  }

  @Test
  public void shouldReturnForbiddenErrorWhenUpdateWork() throws Exception {
    WorkEntity workEntity = new WorkEntity();
    Work work = mock(Work.class);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWork(processesService, workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toNewWork(processesService, workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWorkEntity(processesService, work, "")).thenReturn(workEntity);
    when(processesService.updateWork(work, 1L)).thenThrow(IllegalAccessException.class);
    Response response6 = processesRest.updateWork(workEntity);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), response6.getStatus());
  }

  @Test
  public void shouldReturnServerErrorWhenUpdateWork() throws Exception {
    WorkEntity workEntity = new WorkEntity();
    Work work = mock(Work.class);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWork(processesService, workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toNewWork(processesService, workEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWorkEntity(processesService, work, "")).thenReturn(workEntity);
    when(processesService.updateWork(work, 1L)).thenThrow(RuntimeException.class);
    Response response6 = processesRest.updateWork(workEntity);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response6.getStatus());
  }

  /**
   * Every answer of the request count is private to its user and never stored
   * (Cache-Control: private, no-store), and a user who isn't active is refused
   * as forbidden. Mutation: answer 401 for an inactive user, or drop the cache
   * directive from any answer, and this test fails.
   *
   * @throws Exception never, the mocks throw only where stubbed
   */
  @Test
  @SuppressWarnings("removal")
  public void countWorksByWorkflow() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response = processesRest.countWorksByWorkflow(null, null);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    assertPerUserCacheControl(response);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    Response response1 = processesRest.countWorksByWorkflow(null, null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response1.getStatus());
    assertPerUserCacheControl(response1);
    when(processesService.countWorksByWorkflow(1L, false, 1L)).thenThrow(new ObjectNotFoundException("No process"));
    Response response2 = processesRest.countWorksByWorkflow(1L, false);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response2.getStatus());
    assertPerUserCacheControl(response2);
    when(processesService.countWorksByWorkflow(2L, false, 1L)).thenThrow(new IllegalAccessException("inactive"));
    Response inactive = processesRest.countWorksByWorkflow(2L, false);
    assertEquals("a user who isn't active is refused as forbidden",
                 Response.Status.FORBIDDEN.getStatusCode(),
                 inactive.getStatus());
    assertPerUserCacheControl(inactive);
    when(processesService.countWorksByWorkflow(3L, false, 1L)).thenReturn(2);
    Response response3 = processesRest.countWorksByWorkflow(3L, false);
    assertEquals(Response.Status.OK.getStatusCode(), response3.getStatus());
    assertEquals("2", response3.getEntity());
    assertPerUserCacheControl(response3);
    when(processesService.countWorksByWorkflow(4L, false, 1L)).thenThrow(RuntimeException.class);
    Response response4 = processesRest.countWorksByWorkflow(4L, false);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response4.getStatus());
    assertPerUserCacheControl(response4);
    verify(processesService, never()).countWorksByWorkflow(any(Long.class), any(Boolean.class));
  }

  private static void assertPerUserCacheControl(Response response) {
    Object cacheControl = response.getMetadata().getFirst("Cache-Control");
    assertTrue("answer " + response.getStatus() + " is private and never stored: " + cacheControl,
               cacheControl != null && String.valueOf(cacheControl).contains("private")
                   && String.valueOf(cacheControl).contains("no-store"));
  }

  /**
   * The request count of a process is answered as text, per user and never
   * stored, to whom the Service allows; a user who isn't active is refused
   * with 403, a process missing or not visible is 404, and 401 with no user;
   * every answer is private and never stored. Mutation: map a refusal to
   * another status, or drop the cache directive from any answer, and this
   * test fails.
   *
   * @throws Exception never, the mocks throw only where stubbed
   */
  @Test
  public void countRequests() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response unauthorized = processesRest.countRequests(7L, false);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), unauthorized.getStatus());
    assertPerUserCacheControl(unauthorized);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    Response badRequest = processesRest.countRequests(null, false);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), badRequest.getStatus());
    assertPerUserCacheControl(badRequest);

    when(processesService.countRequests(7L, true, 1L)).thenReturn(3L);
    Response counted = processesRest.countRequests(7L, true);
    assertEquals(Response.Status.OK.getStatusCode(), counted.getStatus());
    assertEquals("3", counted.getEntity());
    assertNeitherSharedNorStored(counted);

    // No state asked counts every request of the process
    when(processesService.countRequests(7L, null, 1L)).thenReturn(5L);
    assertEquals("5", processesRest.countRequests(7L, null).getEntity());

    when(processesService.countRequests(8L, false, 1L)).thenThrow(new IllegalAccessException("inactive"));
    Response inactive = processesRest.countRequests(8L, false);
    assertEquals("a user who isn't active is refused as forbidden",
                 Response.Status.FORBIDDEN.getStatusCode(),
                 inactive.getStatus());
    assertPerUserCacheControl(inactive);
    when(processesService.countRequests(9L, false, 1L)).thenThrow(new ObjectNotFoundException("gone"));
    Response notFound = processesRest.countRequests(9L, false);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), notFound.getStatus());
    assertPerUserCacheControl(notFound);
    when(processesService.countRequests(10L, false, 1L)).thenThrow(RuntimeException.class);
    Response failed = processesRest.countRequests(10L, false);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), failed.getStatus());
    assertPerUserCacheControl(failed);
  }

  @Test
  public void deleteWorkById() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response = processesRest.deleteWork(1L);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    Response response1 = processesRest.deleteWork(null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response1.getStatus());
    Response response2 = processesRest.deleteWork(1L);
    verify(processesService, times(1)).deleteWorkById(1L, 1L);
    assertNeverCalled("deleteWorkById", 1);
    assertEquals(Response.Status.OK.getStatusCode(), response2.getStatus());
    doThrow(new ObjectNotFoundException("")).when(processesService).deleteWorkById(1l, 1L);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), processesRest.deleteWork(1L).getStatus());
    doThrow(new IllegalAccessException()).when(processesService).deleteWorkById(1l, 1L);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.deleteWork(1L).getStatus());
    doThrow(new RuntimeException()).when(processesService).deleteWorkById(1l, 1L);
    Response response3 = processesRest.deleteWork(1L);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response3.getStatus());
  }

  @Test
  public void createWorkDraft() throws Exception {
    WorkEntity WorkEntity = new WorkEntity();
    Work work = mock(Work.class);
    ENTITY_BUILDER.when(() -> EntityBuilder.fromEntity(WorkEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toDraft(WorkEntity)).thenReturn(work);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response = processesRest.createWorkDraft(null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    Response response1 = processesRest.createWorkDraft(WorkEntity);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response1.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(processesService.createWorkDraft(work, 1L)).thenReturn(work);
    Response response2 = processesRest.createWorkDraft(WorkEntity);
    assertEquals(Response.Status.OK.getStatusCode(), response2.getStatus());
    doThrow(new ObjectNotFoundException("")).when(processesService).createWorkDraft(work, 1L);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), processesRest.createWorkDraft(WorkEntity).getStatus());
    doThrow(new IllegalAccessException()).when(processesService).createWorkDraft(work, 1L);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.createWorkDraft(WorkEntity).getStatus());
    doThrow(new IllegalArgumentException("WorkDraft workflow is mandatory")).when(processesService).createWorkDraft(work, 1L);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), processesRest.createWorkDraft(WorkEntity).getStatus());
    doThrow(new RuntimeException()).when(processesService).createWorkDraft(work, 1L);
    Response response3 = processesRest.createWorkDraft(WorkEntity);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response3.getStatus());
  }

  @Test
  public void getWorkDrafts() {
    List<Work> works = new ArrayList<>();
    WorkFilter workFilter = new WorkFilter();
    workFilter.setQuery("test");
    List<WorkEntity> WorkEntityList = new ArrayList<>();
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response = processesRest.getWorkDrafts(0L, "", "test", 0, 10);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(processesService.getWorkDrafts(1L, workFilter, 0, 10)).thenReturn(works);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWorkEntityList(works)).thenReturn(WorkEntityList);
    Response response1 = processesRest.getWorkDrafts(null, "", "test", 0, 10);
    assertEquals(Response.Status.OK.getStatusCode(), response1.getStatus());
    // The listing's filter carries the text query only
    verify(processesService).getWorkDrafts(1L, workFilter, 0, 10);
    doThrow(new RuntimeException()).when(processesService).getWorkDrafts(1L, workFilter, 0, 10);
    Response response2 = processesRest.getWorkDrafts(1L, "", "test", 0, 10);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response2.getStatus());
  }

  @Test
  public void updateWorkDraft() throws Exception {
    WorkEntity WorkEntity = new WorkEntity();
    Work work = mock(Work.class);
    ENTITY_BUILDER.when(() -> EntityBuilder.fromEntity(WorkEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toDraft(WorkEntity)).thenReturn(work);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response = processesRest.updateWorkDraft(null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    Response response1 = processesRest.updateWorkDraft(WorkEntity);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response1.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    ENTITY_BUILDER.when(() -> EntityBuilder.fromEntity(WorkEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toDraft(WorkEntity)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toEntity(work)).thenReturn(WorkEntity);
    when(processesService.updateWorkDraft(work, 1L)).thenReturn(work);
    Response response2 = processesRest.updateWorkDraft(WorkEntity);
    assertEquals(Response.Status.OK.getStatusCode(), response2.getStatus());
    doThrow(new ObjectNotFoundException("oldWorkDraft is not exist")).when(processesService).updateWorkDraft(work, 1L);
    Response response4 = processesRest.updateWorkDraft(WorkEntity);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response4.getStatus());
    doThrow(new IllegalAccessException()).when(processesService).updateWorkDraft(work, 1L);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.updateWorkDraft(WorkEntity).getStatus());
    doThrow(new RuntimeException()).when(processesService).updateWorkDraft(work, 1L);
    Response response3 = processesRest.updateWorkDraft(WorkEntity);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response3.getStatus());
  }

  @Test
  public void deleteWorkDraft() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response = processesRest.deleteWorkDraft(null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    Response response1 = processesRest.deleteWorkDraft(1L);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response1.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    Response response2 = processesRest.deleteWorkDraft(1L);
    verify(processesService, times(1)).deleteWorkDraftById(1L, 1L);
    assertNeverCalled("deleteWorkDraftById", 1);
    assertEquals(Response.Status.OK.getStatusCode(), response2.getStatus());
    doThrow(new ObjectNotFoundException("")).when(processesService).deleteWorkDraftById(1L, 1L);
    Response response3 = processesRest.deleteWorkDraft(1L);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response3.getStatus());
    doThrow(new IllegalAccessException()).when(processesService).deleteWorkDraftById(1L, 1L);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.deleteWorkDraft(1L).getStatus());
    doThrow(new RuntimeException()).when(processesService).deleteWorkDraftById(1L, 1L);
    Response response4 = processesRest.deleteWorkDraft(1L);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response4.getStatus());
  }

  @Test
  public void getWorkById() {
    Work work = mock(Work.class);
    WorkEntity workEntity = mock(WorkEntity.class);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response = processesRest.getWorkById(null, "");
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    Response response1 = processesRest.getWorkById(null, "");
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response1.getStatus());
    when(processesService.getWorkById(1L, 1L)).thenReturn(work);
    ENTITY_BUILDER.when(() -> EntityBuilder.toWorkEntity(processesService, work, "workFlow")).thenReturn(workEntity);
    Response response2 = processesRest.getWorkById(1L, "");
    assertEquals(Response.Status.OK.getStatusCode(), response2.getStatus());
    when(processesService.getWorkById(1L, 2L)).thenReturn(null);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), processesRest.getWorkById(2L, "").getStatus());
    doThrow(new EntityNotFoundException()).when(processesService).getWorkById(1L, 1L);
    Response response3 = processesRest.getWorkById(1L, "");
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response3.getStatus());
    doThrow(new RuntimeException()).when(processesService).getWorkById(1L, 1L);
    Response response4 = processesRest.getWorkById(1L, "");
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response4.getStatus());
  }

  @Test
  public void getWorkflowById() throws IllegalAccessException {
    WorkFlow workFlow = mock(WorkFlow.class);
    WorkFlowEntity workFlowEntity = mock(WorkFlowEntity.class);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response = processesRest.getWorkFlowById(null, "", true);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    Response response1 = processesRest.getWorkFlowById(null, "", true);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response1.getStatus());
    when(processesService.getWorkFlow(anyLong(), anyLong())).thenReturn(null);
    Response response2 = processesRest.getWorkFlowById(1L, "", true);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response2.getStatus());
    when(processesService.getWorkFlow(anyLong(), anyLong())).thenReturn(workFlow);
    ENTITY_BUILDER.when(() -> EntityBuilder.toEntity(workFlow, "")).thenReturn(workFlowEntity);
    Response response3 = processesRest.getWorkFlowById(1L, "", true);
    assertEquals(Response.Status.OK.getStatusCode(), response3.getStatus());
    assertNeitherSharedNorStored(response3);
    doThrow(new RuntimeException()).when(processesService).getWorkFlow(anyLong(), anyLong());
    Response response4 = processesRest.getWorkFlowById(1L, "", true);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response4.getStatus());
  }

  /**
   * A process's own forms are read for its editor only: a requester who may
   * not edit it reads the process with no form ids and no requester forms,
   * the editor-only read never called, and an editor reads both. Mutation:
   * drop the edit check and the requester's read gets the form ids; set the
   * requester forms outside it and the requester reads them.
   *
   * @throws Exception on an unexpected refusal
   */
  @Test
  public void aProcessFormsAreReadForItsEditorOnly() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(1L);
    org.exoplatform.processes.model.ProcessPermission acl = new org.exoplatform.processes.model.ProcessPermission();
    workFlow.setAcl(acl);
    workFlow.setRequesterFormIds(List.of(63L));
    when(processesService.getWorkFlow(1L, 1L)).thenReturn(workFlow);
    when(processesService.getProcessFormIds(1L, 1L)).thenReturn(List.of(38L));
    WorkFlowEntity requesterRead = new WorkFlowEntity();
    ENTITY_BUILDER.when(() -> EntityBuilder.toEntity(eq(workFlow), any(), any())).thenReturn(requesterRead);

    assertEquals(Response.Status.OK.getStatusCode(), processesRest.getWorkFlowById(1L, "", false).getStatus());
    assertEquals(null, requesterRead.getRequestFormIds());
    assertEquals(null, requesterRead.getRequesterFormIds());
    assertEquals(null, requesterRead.getStoppedMoveRequestsCount());
    verify(processesService, never()).getProcessFormIds(anyLong(), anyLong());

    acl.setCanEdit(true);
    WorkFlowEntity editorRead = new WorkFlowEntity();
    when(processesService.countStoppedMoveRequests(List.of(workFlow))).thenReturn(Map.of(1L, 2L));
    ENTITY_BUILDER.when(() -> EntityBuilder.toEntity(eq(workFlow), any(), any())).thenReturn(editorRead);

    assertEquals(Response.Status.OK.getStatusCode(), processesRest.getWorkFlowById(1L, "", false).getStatus());
    assertEquals(List.of(38L), editorRead.getRequestFormIds());
    assertEquals(List.of(63L), editorRead.getRequesterFormIds());
    assertEquals(Long.valueOf(2L), editorRead.getStoppedMoveRequestsCount());
  }

  /**
   * A workflow the user may not see is answered with a 403. Mutation: drop the
   * IllegalAccessException mapping and this test fails on a 500.
   */
  @Test
  public void workflowTheUserMayNotSeeIsForbidden() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(processesService.getWorkFlow(anyLong(), anyLong())).thenThrow(IllegalAccessException.class);

    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.getWorkFlowById(1L, "", true).getStatus());
  }

  @Test
  public void createNewFormDocument() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Attachment attachment = mock(Attachment.class);
    AttachmentEntity attachmentEntity = mock(AttachmentEntity.class);
    Response response = processesRest.createNewFormDocument(null, null, null, null, null, null);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    Response response1 = processesRest.createNewFormDocument(null, "any", "any", "any", null, null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response1.getStatus());
    Response response2 = processesRest.createNewFormDocument("any", null, "any", "any", null, null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response2.getStatus());
    Response response3 = processesRest.createNewFormDocument("any", "any", null, "any", null, null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response3.getStatus());
    Response response4 = processesRest.createNewFormDocument("any", "any", "any", null, null, null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response4.getStatus());
    ATTACHMENT_ENTITY_BUILDER.when(() -> org.exoplatform.services.attachments.utils.EntityBuilder.fromAttachment(identityManager,
                                                                                                                 attachment))
                             .thenReturn(attachmentEntity);
    Response response7 = processesRest.createNewFormDocument("any", "any", "any", "any", "workflow", 1L);
    assertEquals(Response.Status.OK.getStatusCode(), response7.getStatus());
    doThrow(new ItemExistsException()).when(processesAttachmentService)
                                      .createNewFormDocument(anyLong(),
                                                             anyString(),
                                                             anyString(),
                                                             anyString(),
                                                             anyString(),
                                                             anyString(),
                                                             anyLong());
    Response response5 = processesRest.createNewFormDocument("any", "any", "any", "any", "workflow", 1L);
    assertEquals(Response.Status.CONFLICT.getStatusCode(), response5.getStatus());
    doThrow(new RuntimeException()).when(processesAttachmentService)
                                   .createNewFormDocument(anyLong(),
                                                          anyString(),
                                                          anyString(),
                                                          anyString(),
                                                          anyString(),
                                                          anyString(),
                                                          anyLong());
    Response response6 = processesRest.createNewFormDocument("any", "any", "any", "any", "workflow", 1L);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response6.getStatus());
    doThrow(new IllegalAccessException()).when(processesAttachmentService)
                                         .createNewFormDocument(anyLong(),
                                                                anyString(),
                                                                anyString(),
                                                                anyString(),
                                                                anyString(),
                                                                anyString(),
                                                                anyLong());
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(),
                 processesRest.createNewFormDocument("any", "any", "any", "any", "workflow", 1L).getStatus());
    doThrow(new ObjectNotFoundException("")).when(processesAttachmentService)
                                            .createNewFormDocument(anyLong(),
                                                                   anyString(),
                                                                   anyString(),
                                                                   anyString(),
                                                                   anyString(),
                                                                   anyString(),
                                                                   anyLong());
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(),
                 processesRest.createNewFormDocument("any", "any", "any", "any", "workflow", 1L).getStatus());
  }

  @Test
  public void updateWorkCompleted() throws Exception {
    Map<String, Boolean> completed = new HashMap<>();
    completed.put("value", null);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response = processesRest.updateWorkCompleted(null, null);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    Response response1 = processesRest.updateWorkCompleted(null, null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response1.getStatus());
    Response response7 = processesRest.updateWorkCompleted(null, 1L);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response7.getStatus());
    Response response2 = processesRest.updateWorkCompleted(completed, null);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response2.getStatus());
    Response response3 = processesRest.updateWorkCompleted(completed, 1L);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response3.getStatus());
    completed.put("value", true);
    Response response5 = processesRest.updateWorkCompleted(completed, 1L);
    assertEquals(Response.Status.OK.getStatusCode(), response5.getStatus());
    verify(processesService, times(1)).updateWorkCompleted(1L, true, 1L);
    assertNeverCalled("updateWorkCompleted", 2);
    doThrow(new ObjectNotFoundException("")).when(processesService).updateWorkCompleted(1L, true, 1L);
    Response response4 = processesRest.updateWorkCompleted(completed, 1L);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response4.getStatus());
    doThrow(new IllegalAccessException()).when(processesService).updateWorkCompleted(1L, true, 1L);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.updateWorkCompleted(completed, 1L).getStatus());
    doThrow(new RuntimeException()).when(processesService).updateWorkCompleted(1L, true, 1L);
    Response response6 = processesRest.updateWorkCompleted(completed, 1L);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response6.getStatus());
  }

  /**
   * The lists filter on the requester's archive: the « archived » parameter
   * wins, the deprecated « completed » one is read only without it, and the
   * task's completion is never filtered from either (EXO-94923). Mutation:
   * read « completed » as the task's completion again, or let it win over
   * « archived », and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void theListsFilterOnTheRequestersArchive() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    org.mockito.ArgumentCaptor<WorkFilter> filter = org.mockito.ArgumentCaptor.forClass(WorkFilter.class);

    processesRest.getWorks(null, null, false, true, null, null, 0, 10);
    processesRest.getWorks(null, null, null, true, null, null, 0, 10);
    processesRest.countWorks(null, true, false, null);

    verify(processesService, times(2)).getWorks(eq(1L), filter.capture(), eq(0), eq(10));
    assertEquals(Boolean.FALSE, filter.getAllValues().get(0).getArchived());
    assertEquals(Boolean.TRUE, filter.getAllValues().get(1).getArchived());
    assertEquals(null, filter.getAllValues().get(0).getCompleted());
    assertEquals(null, filter.getAllValues().get(1).getCompleted());
    org.mockito.ArgumentCaptor<WorkFilter> counted = org.mockito.ArgumentCaptor.forClass(WorkFilter.class);
    verify(processesService).countWorks(eq(1L), counted.capture());
    assertEquals(Boolean.TRUE, counted.getValue().getArchived());
    assertEquals(null, counted.getValue().getCompleted());
  }

  /**
   * A cancel, a decision and an edit of a request closed meanwhile answer 400
   * and one held by another change answers 409, each with the code the client
   * shows a label for. Mutation: drop one of the catches and it answers 500.
   *
   * @throws Exception never, the mocks throw what is stubbed
   */
  @Test
  public void aClosedOrBusyRequestAnswersItsCode() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    WorkEntity edit = new WorkEntity();
    edit.setId(1L);
    for (Map.Entry<RuntimeException, Integer> refusal : Map.of(new IllegalArgumentException("processes.request.closed"),
                                                               400,
                                                               new RequestBusyException(null),
                                                               409)
                                                           .entrySet()) {
      doThrow(refusal.getKey()).when(processesService).cancelWork(1L, 1L);
      doThrow(refusal.getKey()).when(processesService).updateWorkCompleted(1L, true, 1L);
      doThrow(refusal.getKey()).when(processesService).updateWork(any(), anyLong());
      for (Response response : List.of(processesRest.cancelWork(1L),
                                       processesRest.updateWorkCompleted(Map.of("value", true), 1L),
                                       processesRest.updateWork(edit))) {
        assertEquals(refusal.getValue().intValue(), response.getStatus());
        assertEquals(refusal.getKey().getMessage(), response.getEntity());
      }
    }
  }

  /**
   * The requester's cancel and archive map the service's refusals to their
   * statuses, and an archive without its value is a bad request. Mutation:
   * map a refusal to another status, or call the service without a value, and
   * this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void theCancelAndTheArchiveMapTheirRefusals() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), processesRest.cancelWork(1L).getStatus());
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), processesRest.archiveWork(Map.of("value", true), 1L).getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);

    assertEquals(Response.Status.OK.getStatusCode(), processesRest.cancelWork(1L).getStatus());
    verify(processesService).cancelWork(1L, 1L);
    doThrow(new IllegalAccessException()).when(processesService).cancelWork(2L, 1L);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.cancelWork(2L).getStatus());
    doThrow(new ObjectNotFoundException("")).when(processesService).cancelWork(3L, 1L);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), processesRest.cancelWork(3L).getStatus());

    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), processesRest.archiveWork(new HashMap<>(), 1L).getStatus());
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), processesRest.archiveWork(null, 1L).getStatus());
    verify(processesService, never()).archiveWork(anyLong(), anyBoolean(), anyLong());
    assertEquals(Response.Status.OK.getStatusCode(), processesRest.archiveWork(Map.of("value", true), 1L).getStatus());
    verify(processesService).archiveWork(1L, true, 1L);
    doThrow(new IllegalAccessException()).when(processesService).archiveWork(2L, true, 1L);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.archiveWork(Map.of("value", true), 2L).getStatus());
    doThrow(new ObjectNotFoundException("")).when(processesService).archiveWork(3L, false, 1L);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), processesRest.archiveWork(Map.of("value", false), 3L).getStatus());
  }

  @Test
  public void getAvailableWorkStatuses() throws Exception {
    List<WorkStatus> statuses = new ArrayList<>();
    statuses.add(new WorkStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response response = processesRest.getAvailableWorkStatuses();
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    assertNeitherSharedNorStored(response);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(processesService.getAvailableWorkStatuses(1L)).thenReturn(statuses);
    Response response1 = processesRest.getAvailableWorkStatuses();
    assertEquals(Response.Status.OK.getStatusCode(), response1.getStatus());
    assertEquals(statuses, response1.getEntity());
    assertNeitherSharedNorStored(response1);
    verify(processesService, never()).getAvailableWorkStatuses();
    doThrow(new IllegalAccessException()).when(processesService).getAvailableWorkStatuses(1L);
    Response refused = processesRest.getAvailableWorkStatuses();
    assertEquals("a user who isn't active is refused as forbidden",
                 Response.Status.FORBIDDEN.getStatusCode(),
                 refused.getStatus());
    assertNeitherSharedNorStored(refused);
    doThrow(new RuntimeException("engine detail")).when(processesService).getAvailableWorkStatuses(1L);
    Response response2 = processesRest.getAvailableWorkStatuses();
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response2.getStatus());
    assertNeitherSharedNorStored(response2);
    assertEquals("Error retrieving the request statuses", response2.getEntity());
  }

  /**
   * An illustration stored with a type other than a safe image type is served
   * as bytes, never with that type. Mutation: serve the stored type, and this
   * test fails.
   */
  @Test
  public void anIllustrationIsServedAsAnImageOnly() throws Exception {
    Request request = mock(Request.class);
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(request.evaluatePreconditions(any(EntityTag.class))).thenReturn(null);
    for (String type : new String[] { "text/html", "image/svg+xml", "image/png,image/svg+xml" }) {
      doReturn(new IllustrativeAttachment(1L, "file", null, type, 10L, 1234577L)).when(processesService)
                                                                                 .getWorkFlowIllustration(1L, 1L);
      Response response = processesRest.getImageIllustration(request, 1L, 0);
      assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
      assertEquals(type, MediaType.APPLICATION_OCTET_STREAM, String.valueOf(response.getMetadata().getFirst("Content-Type")));
      assertEquals("nosniff", response.getMetadata().getFirst("X-Content-Type-Options"));
    }
  }

  @Test
  public void getImageIllustration() throws Exception {
    Request request = mock(Request.class);
    IllustrativeAttachment illustrativeAttachment =
                                                  new IllustrativeAttachment(1L, "file.png", null, "image/png", 12654L, 1234577L);
    Response response = processesRest.getImageIllustration(request, null, 0);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), processesRest.getImageIllustration(request, 1L, 0).getStatus());
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    doThrow(new ObjectNotFoundException("Workflow 1 not found")).when(processesService).getWorkFlowIllustration(1L, 1L);
    Response response1 = processesRest.getImageIllustration(request, 1L, 0);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response1.getStatus());
    doThrow(new IllegalAccessException()).when(processesService).getWorkFlowIllustration(1L, 1L);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.getImageIllustration(request, 1L, 0).getStatus());
    doReturn(illustrativeAttachment).when(processesService).getWorkFlowIllustration(1L, 1L);
    when(request.evaluatePreconditions(any(EntityTag.class))).thenReturn(null);
    Response response2 = processesRest.getImageIllustration(request, 1L, 0);
    assertEquals(Response.Status.OK.getStatusCode(), response2.getStatus());
    assertEquals("image/png", String.valueOf(response2.getMetadata().getFirst("Content-Type")));
    assertEquals("nosniff", response2.getMetadata().getFirst("X-Content-Type-Options"));
    assertTrue(cacheControl(response2).isPrivate());
    // Only a versioned URL may be kept: an unversioned one carries no max-age
    assertEquals(-1, cacheControl(response2).getMaxAge());
    Response response3 = processesRest.getImageIllustration(request, 1L, 133584);
    assertEquals(Response.Status.OK.getStatusCode(), response3.getStatus());
    // An illustration served after an ACL check is never stored by a shared cache
    assertTrue(cacheControl(response3).isPrivate());
    assertEquals(31536000, cacheControl(response3).getMaxAge());
    when(request.evaluatePreconditions(any(EntityTag.class))).thenReturn(Response.notModified());
    Response response4 = processesRest.getImageIllustration(request, 1L, 0);
    assertEquals(Response.Status.NOT_MODIFIED.getStatusCode(), response4.getStatus());
    assertTrue(cacheControl(response4).isPrivate());
    assertEquals(-1, cacheControl(response4).getMaxAge());
    when(request.evaluatePreconditions(any(EntityTag.class))).thenReturn(Response.notModified());
    Response versionedNotModified = processesRest.getImageIllustration(request, 1L, 133584);
    assertEquals(Response.Status.NOT_MODIFIED.getStatusCode(), versionedNotModified.getStatus());
    assertTrue(cacheControl(versionedNotModified).isPrivate());
    assertEquals(31536000, cacheControl(versionedNotModified).getMaxAge());
    doThrow(new RuntimeException()).when(processesService).getWorkFlowIllustration(1L, 1L);
    Response response5 = processesRest.getImageIllustration(request, 1L, 133584);
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response5.getStatus());
    verify(processesService, times(0)).getWorkFlow(anyLong(), any());
  }

  // An answer made for one user, with their rights, is neither shared by a
  // cache nor stored
  private static void assertNeitherSharedNorStored(Response response) {
    javax.ws.rs.core.CacheControl cacheControl = cacheControl(response);
    assertTrue(cacheControl.isPrivate());
    assertTrue(cacheControl.isNoStore());
  }

  private static javax.ws.rs.core.CacheControl cacheControl(Response response) {
    javax.ws.rs.core.CacheControl cacheControl = (javax.ws.rs.core.CacheControl) response.getMetadata().getFirst("Cache-Control");
    assertNotNull("the answer carries a Cache-Control header", cacheControl);
    return cacheControl;
  }

  /**
   * Asserts the REST layer never called the ACL-free signature of a service
   * method, recognised by its name and its argument count: the checked
   * signature takes the user identity id as one more argument.
   */
  private void assertNeverCalled(String methodName, int argumentCount) {
    assertTrue(methodName + " without the user identity must never be called",
               mockingDetails(processesService).getInvocations()
                                               .stream()
                                               .noneMatch(invocation -> invocation.getMethod().getName().equals(methodName)
                                                   && invocation.getArguments().length == argumentCount));
  }

  /**
   * The eligible projects of a space answer per user, never cached, and the
   * service's refusals answer their status: 404 for an unknown space, 403 for a
   * user who may not list them, 400 with the message code for a bad page, 401
   * without a user. Mutation: drop the cache control or map a refusal to 500
   * and this test fails.
   *
   * @throws Exception on an unexpected failure
   */
  @Test
  public void theProjectsOfASpaceAnswerPerUserAndMapTheRefusals() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), processesRest.getSpaceProjects("3", 0, 0).getStatus());

    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    EligibleProjects projects = new EligibleProjects(new ArrayList<>(), 0);
    when(processesService.listEligibleProjects("3", 0, 20, 1L)).thenReturn(projects);
    // The builder, mocked here, names the projects' processes in the user's language
    ENTITY_BUILDER.when(() -> EntityBuilder.translate(projects, null)).thenReturn(projects);
    Response ok = processesRest.getSpaceProjects("3", 0, 20);
    assertEquals(Response.Status.OK.getStatusCode(), ok.getStatus());
    assertEquals(projects, ok.getEntity());
    javax.ws.rs.core.CacheControl cacheControl = cacheControl(ok);
    assertTrue(cacheControl.isPrivate());
    assertTrue(cacheControl.isNoStore());

    when(processesService.listEligibleProjects("99", 0, 0, 1L)).thenThrow(new ObjectNotFoundException("space"));
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), processesRest.getSpaceProjects("99", 0, 0).getStatus());
    when(processesService.listEligibleProjects("4", 0, 0, 1L)).thenThrow(new IllegalAccessException("user"));
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.getSpaceProjects("4", 0, 0).getStatus());
    when(processesService.listEligibleProjects("3", -1, 0, 1L)).thenThrow(new IllegalArgumentException("processes.projects.invalidPage"));
    Response badPage = processesRest.getSpaceProjects("3", -1, 0);
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), badPage.getStatus());
    assertEquals("processes.projects.invalidPage", badPage.getEntity());
  }

  /**
   * The labels of a project answer per user, never cached, and the service's
   * refusals answer their status: 404 for an unknown space, 403 for a user who
   * may not list them, 400 with the code for a project the space's processes
   * may not feed, 401 without a user. Mutation: drop the cache control or map
   * a refusal to 500 and this test fails.
   *
   * @throws Exception on an unexpected failure
   */
  @Test
  public void theLabelsOfAProjectAnswerPerUserAndMapTheRefusals() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), processesRest.getProjectLabels(10L, "3").getStatus());

    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    List<WorkFlowLabel> labels = List.of(new WorkFlowLabel(101L, "Holiday"));
    when(processesService.listProjectLabels("3", 10L, 1L)).thenReturn(labels);
    Response ok = processesRest.getProjectLabels(10L, "3");
    assertEquals(Response.Status.OK.getStatusCode(), ok.getStatus());
    assertEquals(labels, ok.getEntity());
    javax.ws.rs.core.CacheControl cacheControl = cacheControl(ok);
    assertTrue(cacheControl.isPrivate());
    assertTrue(cacheControl.isNoStore());

    when(processesService.listProjectLabels("99", 10L, 1L)).thenThrow(new ObjectNotFoundException("space"));
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), processesRest.getProjectLabels(10L, "99").getStatus());
    when(processesService.listProjectLabels("4", 10L, 1L)).thenThrow(new IllegalAccessException("user"));
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.getProjectLabels(10L, "4").getStatus());
    when(processesService.listProjectLabels("3", 12L, 1L)).thenThrow(new IllegalArgumentException("processes.project.notEligible"));
    Response notEligible = processesRest.getProjectLabels(12L, "3");
    assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), notEligible.getStatus());
    assertEquals("processes.project.notEligible", notEligible.getEntity());
  }

  /**
   * The count of the current user's requests answers 401 without a user, 403
   * for another user's id, and otherwise the service's count for the session
   * user, with the asked completion and status, never shared nor stored by a
   * cache. Mutation: count for the {@code userId} parameter, drop a criterion
   * or the cache control, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void theRequestsCountIsTheSessionUsers() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), processesRest.countWorks(null, null, true, null).getStatus());

    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), processesRest.countWorks(2L, null, true, null).getStatus());
    verify(processesService, times(0)).countWorks(anyLong(), any());

    WorkFilter expected = new WorkFilter();
    expected.setArchived(true);
    expected.setStatus("Validated");
    when(processesService.countWorks(1L, expected)).thenReturn(42);
    Response response = processesRest.countWorks(null, null, true, "Validated");
    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertEquals("42", response.getEntity());
    assertNeitherSharedNorStored(response);
  }

  /**
   * « Archive all » answers 401 without a user, and otherwise archives as the
   * session user and answers how many were archived. Mutation: archive for
   * another user and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void archiveAllArchivesAsTheSessionUser() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), processesRest.archiveFinishedWorks().getStatus());
    verify(processesService, times(0)).archiveFinishedWorks(anyLong());

    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    when(processesService.archiveFinishedWorks(1L)).thenReturn(3);
    Response response = processesRest.archiveFinishedWorks();
    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertEquals("3", response.getEntity());

    when(processesService.archiveFinishedWorks(1L)).thenThrow(new RuntimeException("engine detail"));
    Response failed = processesRest.archiveFinishedWorks();
    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), failed.getStatus());
    assertEquals("The requests could not be archived", failed.getEntity());
  }

  /**
   * The list asks the comments count only when the {@code commentsCount}
   * expansion is asked. Mutation: always ask it, or never, and this test
   * fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  public void theListAsksTheCommentsCountOnlyWhenExpanded() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    org.mockito.ArgumentCaptor<WorkFilter> filter = org.mockito.ArgumentCaptor.forClass(WorkFilter.class);

    processesRest.getWorks(null, "workFlow, commentsCount", null, false, null, null, 0, 51);
    processesRest.getWorks(null, "workFlow", null, false, null, null, 0, 51);

    verify(processesService, times(2)).getWorks(eq(1L), filter.capture(), eq(0), eq(51));
    assertEquals(Boolean.TRUE, filter.getAllValues().get(0).getWithCommentsCount());
    assertEquals(null, filter.getAllValues().get(1).getWithCommentsCount());
  }

  /**
   * The REST mapping of the documents to fill in: each document the service
   * gives becomes its id, title, stored file name, type, size, update date
   * and whether the user may open the process's file, with no path and no
   * download link; a process the user may not use answers 404, a refusal of
   * its documents 403, a signed-out user 401, each private and not stored
   * (EXO-94918). The read of a document the user may not open is pinned in
   * ProcessesAttachmentServiceImplTest. Mutation: answer the path instead of
   * the stored name, map a refusal to another status, drop the access flag
   * or the cache control, and this test fails.
   *
   * @throws Exception never, the mocks throw what the test asks
   */
  @Test
  public void theDocumentsToFillAnswerTheirStoredNameAndNoPath() throws Exception {
    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(0L);
    Response signedOut = processesRest.getDocumentsToFill(9L);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), signedOut.getStatus());
    assertTrue(cacheControl(signedOut).isNoStore());

    REST_UTILS.when(() -> RestUtils.getCurrentUserIdentityId(identityManager)).thenReturn(1L);
    org.exoplatform.services.attachments.model.Attachment pdf = new org.exoplatform.services.attachments.model.Attachment();
    pdf.setId("node-1");
    pdf.setTitle("Form.pdf");
    pdf.setPath("/Groups/spaces/hr/Documents/Processes/9/form.pdf");
    pdf.setMimetype("application/pdf");
    pdf.setSize(878L);
    pdf.setUpdated("2026-11-22T18:06:00");
    pdf.setDownloadUrl("/rest/jcr/repository/collaboration/Groups/spaces/hr/form.pdf");
    pdf.setAcl(new org.exoplatform.services.attachments.model.Permission());
    when(processesService.getDocumentsToFill(9L, 1L)).thenReturn(List.of(pdf));

    Response response = processesRest.getDocumentsToFill(9L);
    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertTrue(cacheControl(response).isPrivate());
    assertTrue(cacheControl(response).isNoStore());
    @SuppressWarnings("unchecked")
    List<org.exoplatform.processes.rest.model.DocumentToFillEntity> documents =
        (List<org.exoplatform.processes.rest.model.DocumentToFillEntity>) response.getEntity();
    assertEquals(List.of(new org.exoplatform.processes.rest.model.DocumentToFillEntity("node-1",
                                                                                     "Form.pdf",
                                                                                     "form.pdf",
                                                                                     "application/pdf",
                                                                                     878L,
                                                                                     "2026-11-22T18:06:00",
                                                                                     false)),
                 documents);

    when(processesService.getDocumentsToFill(10L, 1L)).thenThrow(new org.exoplatform.commons.exception.ObjectNotFoundException("no"));
    Response refused = processesRest.getDocumentsToFill(10L);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), refused.getStatus());
    assertTrue(cacheControl(refused).isPrivate());
    assertTrue(cacheControl(refused).isNoStore());

    when(processesService.getDocumentsToFill(11L, 1L)).thenThrow(new IllegalAccessException("no"));
    Response forbidden = processesRest.getDocumentsToFill(11L);
    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), forbidden.getStatus());
    assertTrue(cacheControl(forbidden).isNoStore());
  }
}
