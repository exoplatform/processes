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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;

import org.hibernate.jpa.HibernatePersistenceConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.processes.dao.ProjectSyncDAO;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.ProjectSyncEntity;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.entity.WorkFlowEntity;
import org.exoplatform.processes.storage.ProcessesStorageImpl;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dao.TaskQuery;
import org.exoplatform.task.dao.jpa.TaskDAOImpl;
import org.exoplatform.task.domain.ChangeLog;
import org.exoplatform.task.domain.Comment;
import org.exoplatform.task.domain.Label;
import org.exoplatform.task.domain.LabelTaskMapping;
import org.exoplatform.task.domain.Project;
import org.exoplatform.task.domain.Status;
import org.exoplatform.task.domain.Task;
import org.exoplatform.task.domain.UserSetting;
import org.exoplatform.task.dto.StatusDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.TaskService;

/**
 * Runs the two upgrades of the requests on a database, with Task's own entities
 * and DAO, and the transactions the woven annotations begin. A check constraint
 * makes the write of one row fail, as the database does.
 */
class ProcessesRequestUpgradeDatabaseTest {

  private Connection                        connection;

  private EntityManagerFactory              entityManagerFactory;

  private EntityManager                     entityManager;

  /** Held here: the container context keeps only a weak reference to it */
  private ExoContainer                      container;

  private EntityManagerService              entityManagerService;

  private MockedStatic<EntityManagerHolder> entityManagerHolder;

  private MockedStatic<RequestLifeCycle>    requestLifeCycle;

  private TaskService                       taskService;

  private SpaceService                      spaceService;

  /**
   * Creates the tables of the requests, the processes and the tasks.
   *
   * @throws Exception when the engine fails
   */
  @BeforeEach
  void openDatabase() throws Exception {
    String url = "jdbc:hsqldb:mem:processes-upgrade-" + System.nanoTime();
    connection = DriverManager.getConnection(url, "SA", "");
    HibernatePersistenceConfiguration configuration = new HibernatePersistenceConfiguration("processes-upgrade-test");
    List.of(RequestEntity.class,
            ProjectSyncEntity.class,
            WorkFlowEntity.class,
            Label.class,
            UserSetting.class,
            Status.class,
            LabelTaskMapping.class,
            ChangeLog.class,
            Task.class,
            Project.class,
            Comment.class)
        .forEach(configuration::managedClass);
    entityManagerFactory = configuration.property("jakarta.persistence.jdbc.url", url)
                                        .property("jakarta.persistence.jdbc.user", "SA")
                                        .property("jakarta.persistence.jdbc.password", "")
                                        .property("hibernate.hbm2ddl.auto", "create")
                                        .createEntityManagerFactory();
    entityManager = entityManagerFactory.createEntityManager();
    entityManagerHolder = mockStatic(EntityManagerHolder.class);
    entityManagerHolder.when(EntityManagerHolder::get).thenReturn(entityManager);
    entityManagerService = mock(EntityManagerService.class);
    when(entityManagerService.getEntityManager()).thenReturn(entityManager);
    when(entityManagerService.getEntityManagerFactory()).thenReturn(entityManagerFactory);
    container = mock(ExoContainer.class);
    when(container.getComponentInstanceOfType(EntityManagerService.class)).thenReturn(entityManagerService);
    ExoContainerContext.setCurrentContainer(container);
    requestLifeCycle = mockStatic(RequestLifeCycle.class);
    taskService = taskService();
    spaceService = mock(SpaceService.class);
    Space hr = new Space();
    hr.setId("8");
    when(spaceService.getSpaceByGroupId("/spaces/hr")).thenReturn(hr);
  }

  /**
   * Drops the database.
   *
   * @throws Exception when it cannot be shut down
   */
  @AfterEach
  void closeDatabase() throws Exception {
    requestLifeCycle.close();
    ExoContainerContext.setCurrentContainer(null);
    entityManagerHolder.close();
    entityManager.close();
    entityManagerFactory.close();
    try (Statement statement = connection.createStatement()) {
      statement.execute("SHUTDOWN");
    }
    connection.close();
  }

  /**
   * Every task of a process's project becomes a request of its creator, but the
   * one the database refuses and the one whose creator is unknown; the tasks of
   * another project are left. Run again, as after a node stopped before the
   * upgrade was recorded as done, it records what is missing only. Mutation: give up the page when its write fails, and this
   * test fails.
   *
   * @throws Exception when the engine fails
   */
  @Test
  void everyTaskOfTheProjectIsRecordedButTheOneTheDatabaseRefuses() throws Exception {
    Status column = column("To Do");
    long first = task(column, "mary", false);
    long refused = task(column, "mary", false);
    task(column, "ghost", false);
    long last = task(column, "mary", true);
    task(column("To Do"), "mary", false);
    process(column.getProject().getId());
    execute("ALTER TABLE PROCESSES_REQUEST ADD CONSTRAINT CK_REFUSED CHECK (TASK_ID <> " + refused + ")");

    requestUpgrade().processUpgrade("7.2", "7.3");

    assertEquals(List.of(first, last), recordedTasks());
    execute("ALTER TABLE PROCESSES_REQUEST DROP CONSTRAINT CK_REFUSED");
    requestUpgrade().processUpgrade("7.2", "7.3");
    assertEquals(List.of(first, refused, last), recordedTasks());
  }

  /**
   * A process whose space the database refuses keeps none, and the next one,
   * whose participants are read after the failure, gets its own. Mutation: keep
   * using the processes read before the failure and this test fails.
   *
   * @throws Exception when the engine fails
   */
  @Test
  void aRefusedSpaceLeavesTheNextProcessItsOwn() throws Exception {
    long refused = process(null);
    long next = process(null);
    execute("UPDATE PROCESSES_WORK_FLOW SET TITLE = 'refused' WHERE WORK_FLOW_ID = " + refused);
    execute("ALTER TABLE PROCESSES_WORK_FLOW ADD CONSTRAINT CK_REFUSED CHECK (TITLE <> 'refused' OR SPACE_ID IS NULL)");

    requestUpgrade().processUpgrade("7.2", "7.3");

    entityManager.clear();
    assertNull(entityManager.find(WorkFlowEntity.class, refused).getSpaceId());
    assertEquals(8L, entityManager.find(WorkFlowEntity.class, next).getSpaceId());
  }

  /**
   * The open tasks of the decided and cancelled requests are completed, by no
   * update of Task, with their marks. One whose completion the database refuses
   * keeps its record with no state, as its task is, and the others of its page
   * are written; a rerun finishes it as the open request it still is. Mutation:
   * write the marks in a transaction of their own, or complete the tasks
   * through Task's update, and this test fails.
   *
   * @throws Exception when the engine fails
   */
  @Test
  void theMarksOfARequestAndItsTasksCompletionAreWrittenTogether() throws Exception {
    Status validated = column("Validated");
    long first = request(task(validated, "mary", false));
    long refused = request(task(validated, "mary", false));
    long archived = request(task(validated, "mary", true));
    long canceled = request(task(column("Canceled"), "mary", false));
    long pending = request(task(column("To Do"), "mary", false));
    execute("UPDATE TASK_TASKS SET TITLE = 'refused' WHERE TASK_ID = " + refused);
    execute("ALTER TABLE TASK_TASKS ADD CONSTRAINT CK_REFUSED CHECK (TITLE <> 'refused' OR COMPLETED = FALSE)");

    stateUpgrade().processUpgrade("7.2", "7.3");

    assertState(first, false, false, true);
    assertState(refused, null, null, false);
    assertState(archived, false, true, true);
    assertState(canceled, true, false, true);
    assertState(pending, false, false, false);
    execute("ALTER TABLE TASK_TASKS DROP CONSTRAINT CK_REFUSED");
    stateUpgrade().processUpgrade("7.2", "7.3");
    assertState(refused, false, false, true);
    assertState(first, false, false, true);
    verify(taskService, never()).updateTask(any());
  }

  /**
   * A record whose state is known is left as it is, its task too, and refuses
   * the write of its page; the others are then written alone. Mutation: drop
   * either condition of the update, or complete the tasks whatever it wrote,
   * and this test fails.
   */
  @Test
  void aKnownStateIsNeverOverwritten() {
    Status column = column("To Do");
    long archived = request(task(column, "mary", false));
    long canceled = request(task(column, "mary", false));
    long unknown = request(task(column, "mary", false));
    inTransaction(() -> {
      entityManager.find(RequestEntity.class, archived).setArchived(true);
      entityManager.find(RequestEntity.class, canceled).setCanceled(true);
    });

    ProcessesStorageImpl storage = storage();
    for (List<Long> page : List.of(List.of(archived, unknown), List.of(canceled, unknown), List.of(archived), List.of(canceled))) {
      assertThrows(IllegalStateException.class, () -> storage.fillRequestStates(page, false, false, true));
      assertState(unknown, null, null, false);
    }
    storage.fillRequestStates(List.of(unknown), false, false, true);

    assertState(archived, null, true, false);
    assertState(canceled, true, null, false);
    assertState(unknown, false, false, true);
  }

  private void assertState(long taskId, Boolean canceled, Boolean archived, boolean completed) {
    entityManager.clear();
    RequestEntity request = entityManager.find(RequestEntity.class, taskId);
    assertEquals(canceled, request.getCanceled());
    assertEquals(archived, request.getArchived());
    assertEquals(completed, entityManager.find(Task.class, taskId).isCompleted());
  }

  private List<Long> recordedTasks() {
    entityManager.clear();
    List<RequestEntity> requests = entityManager.createQuery("SELECT r FROM ProcessesRequest r ORDER BY r.taskId", RequestEntity.class)
                                                .getResultList();
    assertTrue(requests.stream().allMatch(request -> request.getCreatorId() == 31L));
    return requests.stream().map(RequestEntity::getTaskId).toList();
  }

  private Status column(String name) {
    Project project = new Project("HR", "", new java.util.HashSet<>(), new java.util.HashSet<>(), new java.util.HashSet<>());
    Status status = new Status();
    status.setName(name);
    status.setProject(project);
    inTransaction(() -> {
      entityManager.persist(project);
      entityManager.persist(status);
    });
    return status;
  }

  private long task(Status column, String createdBy, boolean completed) {
    Task task = new Task();
    task.setTitle("request");
    task.setCreatedBy(createdBy);
    task.setCompleted(completed);
    inTransaction(() -> {
      task.setStatus(entityManager.find(Status.class, column.getId()));
      entityManager.persist(task);
    });
    return task.getId();
  }

  private long request(long taskId) {
    inTransaction(() -> entityManager.persist(new RequestEntity(taskId, 1L, 31L)));
    return taskId;
  }

  private long process(Long projectId) {
    WorkFlowEntity workFlow = new WorkFlowEntity();
    workFlow.setTitle("Leave");
    workFlow.setDescription("d");
    workFlow.setSummary("s");
    workFlow.setCreatedDate(new java.util.Date());
    workFlow.setModifiedDate(new java.util.Date());
    workFlow.setProjectId(projectId);
    workFlow.getParticipator().add("manager:/spaces/hr");
    inTransaction(() -> entityManager.persist(workFlow));
    return workFlow.getId();
  }

  private void inTransaction(Runnable work) {
    entityManager.getTransaction().begin();
    work.run();
    entityManager.getTransaction().commit();
    entityManager.clear();
  }

  private void execute(String sql) throws Exception {
    try (Statement statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }

  private ProcessesRequestUpgradePlugin requestUpgrade() {
    IdentityManager identityManager = mock(IdentityManager.class);
    Identity mary = new Identity("organization", "mary");
    mary.setId("31");
    when(identityManager.getOrCreateUserIdentity("mary")).thenReturn(mary);
    return new ProcessesRequestUpgradePlugin(initParams(),
                                             new WorkFlowDAO(),
                                             new RequestDAO(),
                                             new ProjectSyncDAO(),
                                             taskService,
                                             mock(ProjectService.class),
                                             identityManager,
                                             spaceService,
                                             entityManagerService);
  }

  private ProcessesRequestStateUpgradePlugin stateUpgrade() {
    return new ProcessesRequestStateUpgradePlugin(initParams(), new RequestDAO(), taskService, storage(), entityManagerService);
  }

  private ProcessesStorageImpl storage() {
    return new ProcessesStorageImpl(null, null, new RequestDAO(), taskService, null, null, null, null, null, null, null, null, null, null, null);
  }

  /**
   * Answers Task's service with Task's own DAO, in the caller's transaction.
   */
  private TaskService taskService() throws Exception {
    TaskDAOImpl taskDAO = new TaskDAOImpl();
    TaskService service = mock(TaskService.class);
    when(service.findTasks(any(TaskQuery.class), anyInt(), anyInt())).thenAnswer(invocation -> {
      Task[] page = taskDAO.findTasks((TaskQuery) invocation.getArgument(0)).load(invocation.getArgument(1), invocation.getArgument(2));
      return Arrays.stream(page).map(ProcessesRequestUpgradeDatabaseTest::toDto).toList();
    });
    when(service.getTask(anyLong())).thenAnswer(invocation -> {
      Task task = entityManager.find(Task.class, invocation.getArgument(0));
      if (task == null) {
        throw new EntityNotFoundException(invocation.getArgument(0), TaskDto.class);
      }
      return toDto(task);
    });
    doAnswer(invocation -> {
      taskDAO.markCompleted(invocation.getArgument(0));
      return null;
    }).when(service).markCompletedSilently(anyList());
    return service;
  }

  private static TaskDto toDto(Task task) {
    TaskDto dto = new TaskDto();
    dto.setId(task.getId());
    dto.setCreatedBy(task.getCreatedBy());
    dto.setCompleted(task.isCompleted());
    StatusDto status = new StatusDto();
    status.setName(task.getStatus().getName());
    dto.setStatus(status);
    return dto;
  }

  private static InitParams initParams() {
    InitParams params = new InitParams();
    ValueParam groupId = new ValueParam();
    groupId.setName("product.group.id");
    groupId.setValue("org.exoplatform.processes");
    params.addParameter(groupId);
    return params;
  }
}
