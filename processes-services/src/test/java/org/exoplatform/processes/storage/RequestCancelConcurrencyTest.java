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
package org.exoplatform.processes.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.hibernate.jpa.HibernatePersistenceConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.service.TaskService;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/**
 * A cancel and a decision of one request at the same instant, on a database:
 * each runs in its own transaction and persistence context, as two requests of
 * two users do. The transactions are the test's, the annotation of the storage
 * being pinned by {@link ProcessesStorageRequestStateTest}.
 */
class RequestCancelConcurrencyTest {

  private static final long    TASK_ID = 40L;

  private EntityManagerFactory entityManagerFactory;

  /**
   * Stands for the Task add-on's task, in the same database.
   */
  @Entity(name = "RequestCancelTestTask")
  @Table(name = "REQUEST_CANCEL_TEST_TASK")
  public static class TestTask {

    @Id
    @Column(name = "ID")
    private Long    id;

    @Column(name = "COMPLETED")
    private boolean completed;
  }

  /**
   * Builds the schema from the changelog, with the test's own task table.
   *
   * @throws Exception when Liquibase or the engine fails
   */
  @BeforeEach
  void openDatabase() throws Exception {
    String url = "jdbc:hsqldb:mem:request-cancel-" + System.nanoTime();
    try (Connection connection = DriverManager.getConnection(url, "SA", ""); Statement statement = connection.createStatement()) {
      new Liquibase("db/changelog/processes-rdbms.db.changelog-master.xml",
                    new ClassLoaderResourceAccessor(),
                    DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection)))
                                                                                                                    .update(new Contexts(),
                                                                                                                            new LabelExpression());
      statement.execute("CREATE TABLE REQUEST_CANCEL_TEST_TASK (ID BIGINT PRIMARY KEY, COMPLETED BOOLEAN)");
      statement.execute("INSERT INTO PROCESSES_WORK_FLOW (WORK_FLOW_ID, TITLE, DESCRIPTION, SUMMARY, ENABLED, CREATOR_ID, MODIFIER_ID, CREATED_DATE, MODIFIED_DATE, PROJECT_ID) VALUES (3, 'Leave', 'd', 's', TRUE, 5, 5, CURRENT_DATE, CURRENT_DATE, 10)");
      connection.commit();
      entityManagerFactory = new HibernatePersistenceConfiguration("request-cancel-test").managedClass(RequestEntity.class)
                                                                                        .managedClass(TestTask.class)
                                                                                        .property("jakarta.persistence.jdbc.url", url)
                                                                                        .property("jakarta.persistence.jdbc.user", "SA")
                                                                                        .property("jakarta.persistence.jdbc.password",
                                                                                                  "")
                                                                                        .property("hibernate.hbm2ddl.auto", "none")
                                                                                        .createEntityManagerFactory();
    }
  }

  @AfterEach
  void closeDatabase() {
    entityManagerFactory.close();
  }

  /**
   * One wins, the other is refused as closed, and the request reads as the
   * winner left it, whatever their order. Mutation: read the record without
   * its lock, or keep what the persistence context held before the lock, and
   * both win.
   *
   * @throws Exception when a thread fails otherwise
   */
  @Test
  void ofACancelAndADecisionAtTheSameInstantOneWins() throws Exception {
    ExecutorService threads = Executors.newFixedThreadPool(2);
    try {
      for (int round = 0; round < 20; round++) {
        createRequest();
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch read = new CountDownLatch(2);
        Future<Boolean> cancel = threads.submit(() -> inTransaction(start, read, storage -> storage.cancelRequest(TASK_ID)));
        Future<Boolean> decision = threads.submit(() -> inTransaction(start,
                                                                     read,
                                                                     storage -> storage.updateWorkCompleted(TASK_ID, true) != null));
        assertTrue(read.await(20, TimeUnit.SECONDS));
        start.countDown();
        boolean canceled = cancel.get(60, TimeUnit.SECONDS);
        boolean decided = decision.get(60, TimeUnit.SECONDS);

        assertTrue(canceled ^ decided, "cancel " + canceled + ", decision " + decided);
        assertState(true, canceled ? Boolean.TRUE : null);
      }
    } finally {
      threads.shutdownNow();
    }
  }

  /**
   * A cancel whose completion fails leaves neither the completion nor the mark.
   * Mutation: commit the mark apart from the completion and this test fails.
   *
   * @throws Exception never, but the stubbed failure
   */
  @Test
  void aCancelWhoseCompletionFailsLeavesNothing() throws Exception {
    createRequest();
    EntityManager entityManager = entityManagerFactory.createEntityManager();
    try (MockedStatic<EntityManagerHolder> holder = mockStatic(EntityManagerHolder.class)) {
      holder.when(EntityManagerHolder::get).thenReturn(entityManager);
      TaskService taskService = taskService(entityManager);
      doAnswer(invocation -> {
        entityManager.find(TestTask.class, TASK_ID).completed = true;
        entityManager.flush();
        throw new IllegalStateException("stopped midway");
      }).when(taskService).updateTask(any());
      entityManager.getTransaction().begin();
      ProcessesStorageImpl storage = storage(taskService);
      assertThrows(IllegalStateException.class, () -> storage.cancelRequest(TASK_ID));
      entityManager.getTransaction().rollback();
    } finally {
      entityManager.close();
    }
    assertState(false, null);
  }

  private interface Change {
    boolean apply(ProcessesStorageImpl storage) throws Exception;
  }

  /**
   * Reads the request, as the rights' check does, waits for the other thread to
   * have read it, then runs the change in a transaction.
   */
  private boolean inTransaction(CountDownLatch start, CountDownLatch read, Change change) throws Exception {
    EntityManager entityManager = entityManagerFactory.createEntityManager();
    try (MockedStatic<EntityManagerHolder> holder = mockStatic(EntityManagerHolder.class)) {
      holder.when(EntityManagerHolder::get).thenReturn(entityManager);
      ProcessesStorageImpl storage = storage(taskService(entityManager));
      entityManager.find(RequestEntity.class, TASK_ID);
      assertFalse(entityManager.find(TestTask.class, TASK_ID).completed);
      read.countDown();
      start.await();
      entityManager.getTransaction().begin();
      try {
        boolean changed = change.apply(storage);
        entityManager.getTransaction().commit();
        return changed;
      } catch (IllegalArgumentException e) {
        entityManager.getTransaction().rollback();
        assertEquals("processes.request.closed", e.getMessage());
        return false;
      }
    } finally {
      entityManager.close();
    }
  }

  private ProcessesStorageImpl storage(TaskService taskService) {
    return new ProcessesStorageImpl(null, null, new RequestDAO(), taskService, null, null, null, null, null, null, null, null, null, null, null);
  }

  private TaskService taskService(EntityManager entityManager) throws Exception {
    TaskService taskService = mock(TaskService.class);
    when(taskService.getTask(anyLong())).thenAnswer(invocation -> {
      TestTask stored = entityManager.find(TestTask.class, invocation.getArgument(0));
      TaskDto task = new TaskDto();
      task.setId(stored.id);
      task.setCompleted(stored.completed);
      return task;
    });
    when(taskService.updateTask(any())).thenAnswer(invocation -> {
      TaskDto task = invocation.getArgument(0);
      entityManager.find(TestTask.class, task.getId()).completed = task.isCompleted();
      entityManager.flush();
      return task;
    });
    return taskService;
  }

  private void createRequest() {
    entityManagerFactory.runInTransaction(entityManager -> {
      entityManager.createQuery("DELETE FROM ProcessesRequest").executeUpdate();
      entityManager.createQuery("DELETE FROM RequestCancelTestTask").executeUpdate();
      TestTask task = new TestTask();
      task.id = TASK_ID;
      entityManager.persist(task);
      entityManager.persist(new RequestEntity(TASK_ID, 3L, 1L));
    });
  }

  private void assertState(boolean completed, Boolean canceled) {
    entityManagerFactory.runInTransaction(entityManager -> {
      assertEquals(completed, entityManager.find(TestTask.class, TASK_ID).completed);
      Boolean stored = entityManager.find(RequestEntity.class, TASK_ID).getCanceled();
      if (canceled == null) {
        assertNull(stored);
      } else {
        assertEquals(canceled, stored);
      }
    });
  }

}
