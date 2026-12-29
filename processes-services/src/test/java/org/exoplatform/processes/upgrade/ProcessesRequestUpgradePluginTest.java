/*
 * Copyright (C) 2026 eXo Platform SAS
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
package org.exoplatform.processes.upgrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.exoplatform.commons.persistence.impl.EntityManagerService;

import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.processes.constant.ProjectSyncKind;
import org.exoplatform.processes.dao.ProjectSyncDAO;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.ProjectSyncEntity;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.entity.WorkFlowEntity;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dao.TaskQuery;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.TaskService;

@ExtendWith(MockitoExtension.class)
class ProcessesRequestUpgradePluginTest {

  @Mock
  private WorkFlowDAO                   workFlowDAO;

  @Mock
  private RequestDAO                    requestDAO;

  @Mock
  private TaskService                   taskService;

  @Mock
  private ProjectService                projectService;

  @Mock
  private ProjectSyncDAO                projectSyncDAO;

  @Mock
  private IdentityManager               identityManager;

  @Mock
  private SpaceService                  spaceService;

  @Mock
  private EntityManagerService          entityManagerService;

  @Mock
  private EntityManager                 entityManager;

  private ProcessesRequestUpgradePlugin plugin;

  @BeforeEach
  void setUp() {
    InitParams params = new InitParams();
    ValueParam groupId = new ValueParam();
    groupId.setName("product.group.id");
    groupId.setValue("org.exoplatform.processes");
    params.addParameter(groupId);
    plugin = new ProcessesRequestUpgradePlugin(params,
                                               workFlowDAO,
                                               requestDAO,
                                               projectSyncDAO,
                                               taskService,
                                               projectService,
                                               identityManager,
                                               spaceService,
                                               entityManagerService);
    lenient().when(identityManager.getOrCreateUserIdentity("mary")).thenReturn(identity("31"));
    lenient().when(entityManagerService.getEntityManager()).thenReturn(entityManager);
  }

  /**
   * The tasks of a project fed by one process are recorded as its requests,
   * with their creator's identity, every page read; a task already recorded is
   * left as it is, and a task whose creator has no identity is skipped. The
   * tasks of a project two processes feed are not recorded. Mutation: drop the
   * shared-project check, the already-recorded check or the next page, and
   * this test fails. Each page is written in one transaction and the entity
   * manager cleared after it. Mutation: write record by record, or drop the
   * clear, and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  @SuppressWarnings("unchecked")
  void theTasksOfAProjectFedByOneProcessAreRecordedAsItsRequests() throws Exception {
    when(workFlowDAO.findAll()).thenReturn(List.of(process(1L, 10L, 5L), process(2L, 20L, 5L), process(3L, 20L, 5L)));
    // Project 10: a full page, then a page of three tasks
    List<TaskDto> firstPage = LongStream.rangeClosed(1, ProcessesRequestUpgradePlugin.PAGE_SIZE)
                                        .mapToObj(id -> task(id, "mary"))
                                        .collect(Collectors.toCollection(ArrayList::new));
    firstPage.set(0, task(1L, "ghost"));
    List<TaskDto> secondPage = List.of(task(501L, "mary"), task(502L, "mary"), task(503L, "mary"));
    when(taskService.findTasks(any(TaskQuery.class), eq(0), eq(ProcessesRequestUpgradePlugin.PAGE_SIZE))).thenReturn(firstPage,
                                                                                                                    secondPage);
    when(requestDAO.findWorkFlowIdsByTaskIds(any())).thenAnswer(invocation -> {
      List<Long> ids = invocation.getArgument(0);
      return ids.contains(502L) ? Map.of(502L, 1L) : Map.of();
    });

    plugin.processUpgrade("7.2.0", "7.3.0");

    ArgumentCaptor<List<RequestEntity>> pages = ArgumentCaptor.forClass(List.class);
    verify(requestDAO, times(2)).createAll(pages.capture());
    verify(requestDAO, never()).create(any(RequestEntity.class));
    List<RequestEntity> created = pages.getAllValues().stream().flatMap(List::stream).toList();
    assertEquals(ProcessesRequestUpgradePlugin.PAGE_SIZE - 1 + 2, created.size());
    Set<Long> recordedTasks = created.stream().map(RequestEntity::getTaskId).collect(Collectors.toSet());
    assertTrue(recordedTasks.contains(503L), "the second page is read");
    assertFalse(recordedTasks.contains(502L), "an existing record is not rewritten");
    assertFalse(recordedTasks.contains(1L), "a creator with no identity is skipped");
    verify(entityManager, times(2)).clear();
    ArgumentCaptor<ProjectSyncEntity> works = ArgumentCaptor.forClass(ProjectSyncEntity.class);
    verify(projectSyncDAO).create(works.capture());
    assertEquals(ProjectSyncKind.RESTRUCTURE, works.getValue().getKind());
    assertEquals(10L, works.getValue().getProjectId());
    created.forEach(request -> {
      assertEquals("LEGACY:10", request.getFolderId());
      assertEquals(Long.valueOf(1L), request.getWorkFlowId());
      assertEquals(Long.valueOf(31L), request.getCreatorId());
    });
    verify(taskService, times(2)).findTasks(any(TaskQuery.class), anyInt(), anyInt());
  }

  /**
   * A task that can't be recorded, or whose creator can't be read, is left, and
   * every other one is recorded: the upgrade ends normally. Mutation: throw the
   * failure of either, or give up the page when its write fails, and this test
   * fails.
   *
   * @throws Exception never, the mocks throw only where stubbed
   */
  @Test
  void aTaskThatFailsStopsNoOther() throws Exception {
    when(workFlowDAO.findAll()).thenReturn(List.of(process(1L, 10L, 5L)));
    when(taskService.findTasks(any(TaskQuery.class), anyInt(), anyInt())).thenReturn(List.of(task(6L, "broken"),
                                                                                             task(7L, "mary"),
                                                                                             task(8L, "mary"),
                                                                                             task(9L, "mary"),
                                                                                             task(10L, "odd")));
    when(identityManager.getOrCreateUserIdentity("odd")).thenReturn(identity("odd"));
    when(identityManager.getOrCreateUserIdentity("broken")).thenThrow(new IllegalStateException("directory"));
    when(requestDAO.findWorkFlowIdsByTaskIds(any())).thenReturn(Map.of());
    doThrow(new IllegalStateException("page")).when(requestDAO).createAll(any());
    List<Long> recorded = new ArrayList<>();
    when(requestDAO.create(any(RequestEntity.class))).thenAnswer(invocation -> {
      RequestEntity request = invocation.getArgument(0);
      if (request.getTaskId() == 8L) {
        throw new IllegalStateException("row");
      }
      recorded.add(request.getTaskId());
      return request;
    });

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(List.of(7L, 9L), recorded);
    // After the two creators, the page and the row that failed, then at the end of the page
    verify(entityManager, times(5)).clear();
  }

  /**
   * A project whose tasks can't be read stops neither the next ones nor the
   * upgrade, which ends normally and never runs again, so that a task added
   * later by a user is not taken for a request. Mutation: throw the failure and
   * this test fails.
   *
   * @throws Exception never, the mocks throw only where stubbed
   */
  @Test
  void aProjectThatCannotBeReadStopsNoOther() throws Exception {
    when(workFlowDAO.findAll()).thenReturn(List.of(process(1L, 10L, 5L), process(2L, 20L, 5L)));
    when(taskService.findTasks(any(TaskQuery.class), anyInt(), anyInt())).thenThrow(new IllegalStateException("database down"))
                                                                         .thenThrow(new IllegalStateException("database down"))
                                                                         .thenReturn(List.of(task(7L, "mary")));
    when(requestDAO.findWorkFlowIdsByTaskIds(any())).thenReturn(Map.of());

    plugin.processUpgrade("7.2.0", "7.3.0");

    verify(requestDAO).createAll(List.of(legacyRequest(7L, 20L, 2L, 31L)));
  }

  /**
   * A page that can't be read is read a second time, its tasks and their
   * records alike, and the project goes on. Mutation: read either once only, and
   * this test fails.
   *
   * @throws Exception never, the mocks throw only where stubbed
   */
  @Test
  void aPageReadThatFailsOnceIsReadAgain() throws Exception {
    when(workFlowDAO.findAll()).thenReturn(List.of(process(1L, 10L, 5L)));
    when(taskService.findTasks(any(TaskQuery.class), anyInt(), anyInt())).thenThrow(new IllegalStateException("connection lost"))
                                                                         .thenReturn(List.of(task(7L, "mary")));
    when(requestDAO.findWorkFlowIdsByTaskIds(any())).thenThrow(new IllegalStateException("connection lost")).thenReturn(Map.of());

    plugin.processUpgrade("7.2.0", "7.3.0");

    verify(requestDAO).createAll(List.of(legacyRequest(7L, 10L, 1L, 31L)));
  }

  /**
   * A process whose space can't be written does not stop the next ones, each
   * read again after the failure. Mutation: throw the failure, and this test
   * fails.
   */
  @Test
  void aProcessWhoseSpaceFailsStopsNoOther() {
    Space hr = new Space();
    hr.setId("8");
    when(spaceService.getSpaceByGroupId("/spaces/hr")).thenReturn(hr);
    WorkFlowEntity first = process(1L, 0L, null);
    WorkFlowEntity second = process(2L, 0L, null);
    List.of(first, second).forEach(workFlow -> workFlow.setParticipator(new HashSet<>(List.of("manager:/spaces/hr"))));
    processes(first, second);
    doThrow(new IllegalStateException("row")).when(workFlowDAO).update(first);

    plugin.processUpgrade("7.2.0", "7.3.0");

    verify(workFlowDAO).update(second);
    verify(entityManager).clear();
  }

  /**
   * The upgrade runs as the system. Mutation: run it without the system's
   * identity and this test fails.
   */
  @Test
  void theUpgradeRunsAsTheSystem() {
    List<String> users = new ArrayList<>();
    when(workFlowDAO.findAll()).thenAnswer(invocation -> {
      users.add(ConversationState.getCurrent().getIdentity().getUserId());
      return List.of();
    });

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(List.of(IdentityConstants.SYSTEM), users);
    assertNull(ConversationState.getCurrent());
  }

  /**
   * A process with no space takes the space its participants name, else the
   * one of its project; one that has a space keeps it; one with neither keeps
   * none. Mutation: overwrite a stored space, or drop the participants' space,
   * and this test fails.
   */
  @Test
  void aProcessWithNoSpaceTakesTheSpaceItsParticipantsName() {
    Space hr = new Space();
    hr.setId("8");
    when(spaceService.getSpaceByGroupId("/spaces/hr")).thenReturn(hr);
    WorkFlowEntity legacy = process(1L, 0L, null);
    legacy.setParticipator(new HashSet<>(List.of("manager:/spaces/hr", "member:/spaces/hr")));
    WorkFlowEntity withSpace = process(2L, 0L, 5L);
    withSpace.setParticipator(new HashSet<>(List.of("manager:/spaces/hr")));
    WorkFlowEntity orphan = process(3L, 0L, null);
    orphan.setParticipator(new HashSet<>(List.of("manager:/spaces/gone")));
    processes(legacy, withSpace, orphan);

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(Long.valueOf(8L), legacy.getSpaceId());
    assertEquals(Long.valueOf(5L), withSpace.getSpaceId());
    assertNull(orphan.getSpaceId());
    verify(workFlowDAO).update(legacy);
    verify(workFlowDAO, never()).update(withSpace);
    verify(workFlowDAO, never()).update(orphan);
    verify(requestDAO, never()).createAll(any());
    verify(identityManager, never()).getOrCreateUserIdentity(any());
  }

  /**
   * A process whose participants name no space takes the space its project is
   * attached to, and none when the project also holds another group's
   * membership. Mutation: take the project's first space without the
   * attachment rule and this test fails.
   *
   * @throws Exception never, the mocks throw nothing
   */
  @Test
  void aProcessTakesTheSpaceItsProjectIsAttachedTo() throws Exception {
    Space hr = new Space();
    hr.setId("8");
    hr.setGroupId("/spaces/hr");
    when(spaceService.getSpaceByGroupId("/spaces/hr")).thenReturn(hr);
    when(projectService.getProject(30L)).thenReturn(project(30L, Set.of("manager:/spaces/hr", "john"), Set.of("member:/spaces/hr")));
    when(projectService.getProject(31L)).thenReturn(project(31L,
                                                            Set.of("manager:/spaces/hr"),
                                                            Set.of("member:/spaces/hr", "member:/spaces/sales")));
    WorkFlowEntity attached = process(1L, 30L, null);
    WorkFlowEntity shared = process(2L, 31L, null);
    processes(attached, shared);
    when(taskService.findTasks(any(TaskQuery.class), anyInt(), anyInt())).thenReturn(List.of());

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(Long.valueOf(8L), attached.getSpaceId());
    assertNull(shared.getSpaceId());
  }

  private void processes(WorkFlowEntity... workFlows) {
    when(workFlowDAO.findAll()).thenReturn(List.of(workFlows));
    for (WorkFlowEntity workFlow : workFlows) {
      lenient().when(workFlowDAO.find(workFlow.getId())).thenReturn(workFlow);
    }
  }

  private static ProjectDto project(long id, Set<String> managers, Set<String> participators) {
    ProjectDto project = new ProjectDto();
    project.setId(id);
    project.setManager(managers);
    project.setParticipator(participators);
    return project;
  }

  private static WorkFlowEntity process(long id, long projectId, Long spaceId) {
    WorkFlowEntity workFlow = new WorkFlowEntity();
    workFlow.setId(id);
    workFlow.setProjectId(projectId);
    workFlow.setSpaceId(spaceId);
    return workFlow;
  }

  private static TaskDto task(long id, String createdBy) {
    TaskDto task = new TaskDto();
    task.setId(id);
    task.setCreatedBy(createdBy);
    return task;
  }

  private static Identity identity(String id) {
    Identity identity = new Identity("organization", "mary");
    identity.setId(id);
    return identity;
  }

  private static RequestEntity legacyRequest(long taskId, long projectId, long workFlowId, long creatorId) {
    RequestEntity request = new RequestEntity(taskId, workFlowId, creatorId);
    request.setFolderId(RequestEntity.getLegacyFolder(projectId));
    return request;
  }

}
