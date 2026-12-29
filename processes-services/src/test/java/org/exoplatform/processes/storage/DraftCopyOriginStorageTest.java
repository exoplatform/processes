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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mockStatic;

import java.sql.Connection;
import java.sql.Statement;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.processes.dao.TestDatabase;
import org.exoplatform.processes.dao.WorkDraftCopyOriginDAO;
import org.exoplatform.processes.entity.WorkDraftCopyOriginEntity;
import org.exoplatform.social.core.space.model.Space;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceException;

/**
 * Runs the records of the drafts' copies through Hibernate over the schema the
 * changelog creates, on HSQLDB or the engine {@link TestDatabase} names.
 */
public class DraftCopyOriginStorageTest {

  private final DraftCopyOriginStorage      storage = new DraftCopyOriginStorage(new WorkDraftCopyOriginDAO());

  private TestDatabase                      database;

  private EntityManagerFactory              entityManagerFactory;

  private EntityManager                     entityManager;

  private MockedStatic<EntityManagerHolder> entityManagerHolder;

  @Before
  public void openDatabase() throws Exception {
    database = new TestDatabase("jdbc:hsqldb:mem:draft-copy-origins-" + System.nanoTime() + ";hsqldb.tx=mvcc");
    execute("INSERT INTO PROCESSES_WORK_FLOW (WORK_FLOW_ID, TITLE, DESCRIPTION, SUMMARY) VALUES (1, 't', 'd', 's')",
            "INSERT INTO PROCESSES_WORK (WORK_ID, DESCRIPTION, WORKFLOW_ID, IS_DRAFT) VALUES (5, 'd', 1, TRUE)",
            "INSERT INTO PROCESSES_WORK (WORK_ID, DESCRIPTION, WORKFLOW_ID, IS_DRAFT) VALUES (6, 'd', 1, TRUE)");
    entityManagerFactory = database.createEntityManagerFactory("draft-copy-origins-test", WorkDraftCopyOriginEntity.class);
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
    database.close();
  }

  /**
   * Each draft has its own records, one a file: a second save of a file replaces
   * its space, and its removal leaves the others. Mutation: insert a second
   * record, or drop the draft or the file from a query, and this test fails.
   */
  @Test
  public void aFileHasOneOriginInItsDraft() {
    storage.save(5, "copy", space(3));
    storage.save(5, "moved", null);
    storage.save(6, "copy", space(4));
    assertEquals(Map.of("copy", 3L, "moved", 0L), storage.getOrigins(5));

    storage.save(5, "copy", space(7));
    entityManager.clear();
    assertEquals(Map.of("copy", 7L, "moved", 0L), storage.getOrigins(5));
    assertEquals(3, new WorkDraftCopyOriginDAO().count().intValue());

    storage.remove(5, "copy");
    entityManager.clear();
    assertEquals(Map.of("moved", 0L), storage.getOrigins(5));
    assertEquals(Map.of("copy", 4L), storage.getOrigins(6));
  }

  /**
   * A record stays when the caller's transaction is rolled back: the file it
   * names is already in the draft's folder. Mutation: write in the caller's
   * transaction and this test fails.
   */
  @Test
  public void aRecordIsCommittedAtOnce() {
    entityManager.getTransaction().begin();
    storage.save(5, "copy", space(3));
    entityManager.getTransaction().rollback();

    assertEquals(Map.of("copy", 3L), storage.getOrigins(5));
  }

  /**
   * The records go with their draft, and one of no draft is refused: the caller
   * must know that nothing was recorded. Mutation: drop the foreign key or its
   * cascade and this test fails.
   */
  @Test
  public void theRecordsGoWithTheirDraft() throws Exception {
    storage.save(5, "copy", space(3));
    storage.save(6, "copy", space(4));

    execute("DELETE FROM PROCESSES_WORK WHERE WORK_ID = 5");

    entityManager.clear();
    assertEquals(Map.of(), storage.getOrigins(5));
    assertEquals(Map.of("copy", 4L), storage.getOrigins(6));
    Space space = space(3);
    assertThrows(PersistenceException.class, () -> storage.save(5, "copy", space));
  }

  private void execute(String... statements) throws Exception {
    Connection connection = database.getConnection();
    try (Statement statement = connection.createStatement()) {
      for (String sql : statements) {
        statement.executeUpdate(sql);
      }
    }
    connection.commit();
  }

  private static Space space(long id) {
    Space space = new Space();
    space.setId(String.valueOf(id));
    return space;
  }

}
