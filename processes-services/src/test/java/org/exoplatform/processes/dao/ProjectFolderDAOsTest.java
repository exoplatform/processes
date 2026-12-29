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
package org.exoplatform.processes.dao;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockStatic;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.hibernate.jpa.HibernatePersistenceConfiguration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.processes.constant.ProjectSyncKind;
import org.exoplatform.processes.entity.ProjectFolderEntity;
import org.exoplatform.processes.entity.ProjectLockEntity;
import org.exoplatform.processes.entity.ProjectSyncEntity;
import org.exoplatform.processes.entity.RequestEntity;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceException;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/**
 * Runs the claims of the recorded works, the project lock and the folder
 * records through Hibernate over the schema the changelog creates, on HSQLDB.
 */
public class ProjectFolderDAOsTest {

  private static final String               CHANGELOG        = "db/changelog/processes-rdbms.db.changelog-master.xml";

  private static final String               USER             = "SA";

  private static final String               PASSWORD         = "";

  private final ProjectSyncDAO              projectSyncDAO   = new ProjectSyncDAO();

  private final ProjectLockDAO              projectLockDAO   = new ProjectLockDAO();

  private final ProjectFolderDAO            projectFolderDAO = new ProjectFolderDAO();

  private final RequestDAO                  requestDAO       = new RequestDAO();

  private String                            url;

  private Connection                        connection;

  private EntityManagerFactory              entityManagerFactory;

  private EntityManager                     entityManager;

  private MockedStatic<EntityManagerHolder> entityManagerHolder;

  @Before
  public void openDatabase() throws Exception {
    url = "jdbc:hsqldb:mem:project-folders-" + System.nanoTime();
    connection = DriverManager.getConnection(url, USER, PASSWORD);
    new Liquibase(CHANGELOG,
                  new ClassLoaderResourceAccessor(),
                  DatabaseFactory.getInstance()
                                 .findCorrectDatabaseImplementation(new JdbcConnection(connection))).update(new Contexts(),
                                                                                                            new LabelExpression());
    entityManagerFactory = new HibernatePersistenceConfiguration("project-folders-test").managedClass(ProjectSyncEntity.class)
                                                                                        .managedClass(ProjectLockEntity.class)
                                                                                        .managedClass(ProjectFolderEntity.class)
                                                                                        .managedClass(RequestEntity.class)
                                                                                        .property("jakarta.persistence.jdbc.url", url)
                                                                                        .property("jakarta.persistence.jdbc.user", USER)
                                                                                        .property("jakarta.persistence.jdbc.password",
                                                                                                  PASSWORD)
                                                                                        .property("hibernate.hbm2ddl.auto", "none")
                                                                                        .createEntityManagerFactory();
    entityManager = entityManagerFactory.createEntityManager();
    entityManagerHolder = mockStatic(EntityManagerHolder.class);
    entityManagerHolder.when(EntityManagerHolder::get).thenReturn(entityManager);
  }

  @After
  public void closeDatabase() throws Exception {
    entityManagerHolder.close();
    if (entityManager.getTransaction().isActive()) {
      entityManager.getTransaction().rollback();
    }
    entityManager.close();
    entityManagerFactory.close();
    connection.close();
  }

  /**
   * A work is claimed by one token at a time, until its lease expires; only
   * the token that holds it renews it, gives it back or deletes it, and a
   * failure alone is counted. Mutation: drop the lease or the token condition
   * of a query, or count a release, and this test fails.
   */
  @Test
  public void aWorkIsHeldByOneTokenAtATime() {
    ProjectSyncEntity work = new ProjectSyncEntity(ProjectSyncKind.JOIN);
    work.setSpaceGroupId("/spaces/hr");
    work.setUserId("mary");
    long id = create(work).getId();

    begin();
    assertTrue(projectSyncDAO.claim(id, "a", 1000, 2000));
    assertFalse("held until its lease expires", projectSyncDAO.claim(id, "b", 2000, 3000));
    assertTrue(projectSyncDAO.renew(id, "a", 2000, 2500));
    assertFalse("only its holder renews it", projectSyncDAO.renew(id, "b", 2000, 9000));
    assertFalse("an expired claim isn't renewed", projectSyncDAO.renew(id, "a", 2501, 9000));
    assertTrue("another node takes an expired one", projectSyncDAO.claim(id, "b", 2501, 4000));
    assertFalse(projectSyncDAO.release(id, "a"));
    assertFalse(projectSyncDAO.releaseFailed(id, "a"));
    assertFalse(projectSyncDAO.deleteClaimed(id, "a"));
    assertTrue(projectSyncDAO.releaseFailed(id, "b"));
    assertTrue("given back, it is free at once", projectSyncDAO.claim(id, "c", 2502, 4000));
    assertTrue(projectSyncDAO.release(id, "c"));
    commit();

    ProjectSyncEntity stored = projectSyncDAO.find(id);
    assertEquals(ProjectSyncKind.JOIN, stored.getKind());
    assertEquals("/spaces/hr", stored.getSpaceGroupId());
    assertEquals("mary", stored.getUserId());
    assertEquals(1, stored.getAttempts());
    assertNull(stored.getOwner());
    assertNull(stored.getLeaseUntil());

    begin();
    assertTrue(projectSyncDAO.claim(id, "d", 5000, 6000));
    assertTrue(projectSyncDAO.deleteClaimed(id, "d"));
    commit();
    entityManager.clear();
    assertNull(projectSyncDAO.find(id));
  }

  /**
   * The works to take are the free ones and those whose lease has expired, by
   * id, a page at a time after the previous one; one recorded already claimed
   * waits for its lease. Mutation: drop the lease condition, the keyset or the
   * limit, and this test fails.
   */
  @Test
  public void theWorksToTakeAreFreeOrExpired() {
    ProjectSyncEntity claimed = new ProjectSyncEntity(ProjectSyncKind.REPAIR);
    claimed.setOwner("a");
    claimed.setLeaseUntil(2000L);
    long first = create(new ProjectSyncEntity(ProjectSyncKind.PROJECT)).getId();
    long held = create(claimed).getId();
    long third = create(new ProjectSyncEntity(ProjectSyncKind.TASK)).getId();
    long fourth = create(new ProjectSyncEntity(ProjectSyncKind.LEAVE)).getId();

    assertEquals(List.of(first, third), projectSyncDAO.findClaimable(2000, 0, 2));
    assertEquals(List.of(fourth), projectSyncDAO.findClaimable(2000, third, 2));
    assertEquals(List.of(first, held, third, fourth), projectSyncDAO.findClaimable(2001, 0, 10));
  }

  /**
   * A second writer of a project waits for the first one's transaction.
   * HSQLDB locks the whole table: that another project's writer doesn't wait
   * is not covered here. Mutation: read the row without its lock and this test
   * fails.
   */
  @Test
  public void aProjectIsLockedUntilTheEndOfTheTransaction() throws Exception {
    begin();
    projectLockDAO.create(new ProjectLockEntity(10L));
    commit();
    assertFalse("a project without its row can't be locked", inTransaction(() -> projectLockDAO.lock(12)));

    begin();
    assertTrue(projectLockDAO.lock(10));
    CompletableFuture<Boolean> second = lockElsewhere(10);
    assertThrows(TimeoutException.class, () -> second.get(1, TimeUnit.SECONDS));
    commit();
    assertTrue(second.get(5, TimeUnit.SECONDS));
  }

  /**
   * A project has one folder per drive, and only its own are read. Mutation:
   * drop the project condition, or the drive from the key, and this test
   * fails.
   */
  @Test
  public void aProjectHasOneFolderPerDrive() {
    begin();
    projectFolderDAO.create(new ProjectFolderEntity(10L, ".spaces.sales", "node-2", "collaboration"));
    projectFolderDAO.create(new ProjectFolderEntity(10L, ".spaces.hr", "node-1", "collaboration"));
    projectFolderDAO.create(new ProjectFolderEntity(11L, ".spaces.hr", "node-3", "collaboration"));
    commit();
    entityManager.clear();

    assertEquals(List.of("node-1", "node-2"),
                 projectFolderDAO.findByProjectId(10).stream().map(ProjectFolderEntity::getFolderId).toList());

    entityManager.clear();
    ProjectFolderEntity duplicate = new ProjectFolderEntity(10L, ".spaces.hr", "node-4", "collaboration");
    assertThrows(PersistenceException.class, () -> {
      begin();
      projectFolderDAO.create(duplicate);
      commit();
    });
  }

  /**
   * A request's folder is written on its record alone, whatever a record
   * already read holds, and a save of that record doesn't write it back.
   * Mutation: make the column updatable, or drop the task condition, and this
   * test fails.
   */
  @Test
  public void aRequestsFolderIsWrittenAlone() throws Exception {
    try (var statement = connection.createStatement()) {
      statement.executeUpdate("INSERT INTO PROCESSES_WORK_FLOW (WORK_FLOW_ID, TITLE, DESCRIPTION, SUMMARY, PROJECT_ID) VALUES (1, 't', 'd', 's', 10)");
      connection.commit();
    }
    begin();
    requestDAO.create(new RequestEntity(100L, 1L, 5L, false, false));
    RequestEntity withoutFolder = new RequestEntity(101L, 1L, 5L, false, false);
    withoutFolder.setFolderId(RequestEntity.NO_FOLDER);
    requestDAO.create(withoutFolder);
    commit();
    assertNull(requestDAO.findFolderId(100));
    assertEquals(RequestEntity.NO_FOLDER, requestDAO.findFolderId(101));
    assertNull(requestDAO.findFolderId(102));

    begin();
    RequestEntity record = requestDAO.find(100L);
    record.setCanceled(true);
    record.setFolderId("stale");
    assertTrue(requestDAO.recordFolderId(100, "node-1", null));
    commit();
    assertFalse("another folder is recorded", requestDAO.recordFolderId(100, "node-2", null));
    assertFalse(requestDAO.recordFolderId(100, "node-2", "a former node"));

    assertEquals("node-1", requestDAO.findFolderId(100));
    assertEquals(RequestEntity.NO_FOLDER, requestDAO.findFolderId(101));
    entityManager.clear();
    assertTrue(requestDAO.find(100L).isCanceledRequest());
  }

  /**
   * Two first writers of a project, or of its folder, end with one row, the
   * second one's caller being able to go on; a folder is replaced only while
   * its record still names the former one. Mutation: let the duplicate key
   * escape, or drop the former folder from the update, and this test fails.
   */
  @Test
  public void twoFirstWritersLeaveOneRow() {
    begin();
    CompletableFuture.allOf(createElsewhere(20), createElsewhere(20), createElsewhere(20)).join();
    projectLockDAO.createIfMissing(20);
    assertTrue(projectLockDAO.lock(20));

    ProjectFolderEntity folder = new ProjectFolderEntity(20L, ".spaces.hr", "node-1", "collaboration");
    assertTrue(projectFolderDAO.record(folder, null));
    assertFalse(projectFolderDAO.record(new ProjectFolderEntity(20L, ".spaces.hr", "node-2", "collaboration"), null));
    assertEquals("node-1", projectFolderDAO.findCommitted(20, ".spaces.hr").getFolderId());
    assertFalse(projectFolderDAO.record(new ProjectFolderEntity(20L, ".spaces.hr", "node-3", "collaboration"), "node-2"));
    assertTrue(projectFolderDAO.record(new ProjectFolderEntity(20L, ".spaces.hr", "node-3", "collaboration"), "node-1"));
    assertEquals("node-3", projectFolderDAO.findCommitted(20, ".spaces.hr").getFolderId());
    commit();
  }

  private CompletableFuture<Void> createElsewhere(long projectId) {
    return CompletableFuture.runAsync(() -> {
      EntityManager other = entityManagerFactory.createEntityManager();
      try (MockedStatic<EntityManagerHolder> holder = mockStatic(EntityManagerHolder.class)) {
        holder.when(EntityManagerHolder::get).thenReturn(other);
        new ProjectLockDAO().createIfMissing(projectId);
      } finally {
        other.close();
      }
    });
  }

  private ProjectSyncEntity create(ProjectSyncEntity work) {
    begin();
    projectSyncDAO.create(work);
    commit();
    assertNotNull(work.getId());
    entityManager.clear();
    return work;
  }

  private CompletableFuture<Boolean> lockElsewhere(long projectId) {
    return CompletableFuture.supplyAsync(() -> {
      EntityManager other = entityManagerFactory.createEntityManager();
      // A static mock is seen by the thread that made it only
      try (MockedStatic<EntityManagerHolder> holder = mockStatic(EntityManagerHolder.class)) {
        holder.when(EntityManagerHolder::get).thenReturn(other);
        other.getTransaction().begin();
        boolean locked = new ProjectLockDAO().lock(projectId);
        other.getTransaction().commit();
        return locked;
      } finally {
        other.close();
      }
    });
  }

  private boolean inTransaction(java.util.function.BooleanSupplier action) {
    begin();
    boolean result = action.getAsBoolean();
    commit();
    return result;
  }

  private void begin() {
    entityManager.getTransaction().begin();
  }

  private void commit() {
    entityManager.getTransaction().commit();
  }

}
