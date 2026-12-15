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
package org.exoplatform.processes.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.persistence.Column;
import jakarta.persistence.Table;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

import org.exoplatform.processes.entity.WorkDraftCopyOriginEntity;

/**
 * Runs the processes changelog with Liquibase on an in-memory HSQLDB, as the
 * Kernel changelogs plugin runs it: Liquibase leaves the connection out of
 * auto-commit, the rows a test writes after an update stay visible on it.
 */
class DraftCopyOriginChangelogTest {

  /** The processes master changelog, the one the Kernel changelogs plugin runs */
  private static final String CHANGELOG       = "db/changelog/processes-rdbms.db.changelog-master.xml";

  private static final String TABLE           = "PROCESSES_DRAFT_COPY_ORIGINS";

  private static final String SEQUENCE        = "SEQ_PROCESSES_DRAFT_COPY_ORIGIN_ID";

  private static final String INDEX           = "IDX_PROCESSES_DRAFT_COPY_ORIGIN_01";

  private static final String FOREIGN_KEY     = "FK_PROCESSES_DRAFT_COPY_ORIGIN_01";

  /** The first changeset the draft copies' origins add */
  private static final String FIRST_CHANGESET = "1.0.0-exip-7.3.0.51-01";

  private Connection          connection;

  @BeforeEach
  void openDatabase() throws SQLException {
    connection = DriverManager.getConnection("jdbc:hsqldb:mem:processes-copy-origin-changelog-" + System.nanoTime(), "sa", "");
  }

  @AfterEach
  void dropDatabase() throws SQLException {
    try (Statement statement = connection.createStatement()) {
      statement.execute("SHUTDOWN");
    }
    connection.close();
  }

  /**
   * The whole changelog applies and creates the origins table, its draft index
   * and the sequence the entity's generator reads on HSQLDB.
   */
  @Test
  void theChangelogCreatesTheOriginsTable() throws Exception {
    update();
    assertTrue(tableExists(TABLE));
    assertTrue(indexExists(TABLE, INDEX));
    assertTrue(sequenceExists(SEQUENCE));
  }

  /**
   * Rolling back the added changesets removes what they created and nothing
   * before them, and the changelog applies again from there. The foreign key
   * is added after its index, so a rollback drops it before the index, which
   * MySQL keeps for the key; this HSQLDB run does not see that engine's
   * refusal (the MySQL run is in the PR).
   */
  @Test
  void theAddedChangesetsRollBackAndReapply() throws Exception {
    update();
    assertTrue(foreignKeyExists(TABLE, FOREIGN_KEY));
    liquibase().rollback(changesetsSince(FIRST_CHANGESET), new Contexts(), new LabelExpression());
    assertFalse(tableExists(TABLE));
    assertFalse(sequenceExists(SEQUENCE));
    assertTrue(tableExists("PROCESSES_WORK"));
    update();
    assertTrue(tableExists(TABLE));
    assertTrue(indexExists(TABLE, INDEX));
    assertTrue(sequenceExists(SEQUENCE));
  }

  /**
   * Every column the entity maps is one the changelog creates.
   */
  @Test
  void everyColumnTheEntityMapsExists() throws Exception {
    update();
    assertEquals(TABLE, WorkDraftCopyOriginEntity.class.getAnnotation(Table.class).name());
    int mapped = 0;
    for (java.lang.reflect.Field field : WorkDraftCopyOriginEntity.class.getDeclaredFields()) {
      Column column = field.getAnnotation(Column.class);
      if (column != null) {
        mapped++;
        assertTrue(columnExists(TABLE, column.name()), "column " + column.name() + " must exist");
      }
    }
    assertEquals(4, mapped);
  }

  /**
   * A draft's row deleted, its copies' origins go with it, whichever path
   * deletes it; another draft's stay. Mutation: drop the foreign key's
   * cascade and this test fails.
   */
  @Test
  void deletingADraftDeletesItsCopiesOrigins() throws Exception {
    update();
    execute("INSERT INTO PROCESSES_WORK_FLOW (WORK_FLOW_ID, TITLE, DESCRIPTION, SUMMARY) VALUES (1, 'process', 'd', 's')");
    execute("INSERT INTO PROCESSES_WORK (WORK_ID, DESCRIPTION, WORKFLOW_ID, IS_DRAFT) VALUES (1, 'draft', 1, TRUE)");
    execute("INSERT INTO PROCESSES_WORK (WORK_ID, DESCRIPTION, WORKFLOW_ID, IS_DRAFT) VALUES (2, 'other', 1, TRUE)");
    execute("INSERT INTO " + TABLE + " (COPY_ORIGIN_ID, DRAFT_ID, ATTACHMENT_ID, SPACE_ID) VALUES (1, 1, 'copy', 3)");
    execute("INSERT INTO " + TABLE + " (COPY_ORIGIN_ID, DRAFT_ID, ATTACHMENT_ID, SPACE_ID) VALUES (2, 2, 'other', 0)");

    execute("DELETE FROM PROCESSES_WORK WHERE WORK_ID = 1");

    assertEquals(0, count("SELECT COUNT(*) FROM " + TABLE + " WHERE DRAFT_ID = 1"));
    assertEquals(1, count("SELECT COUNT(*) FROM " + TABLE + " WHERE DRAFT_ID = 2"));
  }

  private int changesetsSince(String firstId) throws SQLException {
    return count("SELECT COUNT(*) FROM DATABASECHANGELOG WHERE ORDEREXECUTED >= "
        + "(SELECT ORDEREXECUTED FROM DATABASECHANGELOG WHERE ID = '" + firstId + "')");
  }

  private void update() throws Exception {
    liquibase().update(new Contexts(), new LabelExpression());
  }

  private Liquibase liquibase() throws Exception {
    Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
    return new Liquibase(CHANGELOG, new ClassLoaderResourceAccessor(), database);
  }

  private void execute(String sql) throws SQLException {
    try (Statement statement = connection.createStatement()) {
      statement.executeUpdate(sql);
    }
  }

  private int count(String sql) throws SQLException {
    try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
      rows.next();
      return rows.getInt(1);
    }
  }

  private boolean tableExists(String table) throws SQLException {
    try (ResultSet rows = connection.getMetaData().getTables(null, null, table, null)) {
      return rows.next();
    }
  }

  private boolean columnExists(String table, String column) throws SQLException {
    try (ResultSet rows = connection.getMetaData().getColumns(null, null, table, column)) {
      return rows.next();
    }
  }

  private boolean indexExists(String table, String index) throws SQLException {
    try (ResultSet rows = connection.getMetaData().getIndexInfo(null, null, table, false, false)) {
      while (rows.next()) {
        if (index.equals(rows.getString("INDEX_NAME"))) {
          return true;
        }
      }
      return false;
    }
  }

  private boolean foreignKeyExists(String table, String foreignKey) throws SQLException {
    try (ResultSet rows = connection.getMetaData().getImportedKeys(null, null, table)) {
      while (rows.next()) {
        if (foreignKey.equals(rows.getString("FK_NAME"))) {
          return true;
        }
      }
      return false;
    }
  }

  private boolean sequenceExists(String sequence) throws SQLException {
    return count("SELECT COUNT(*) FROM INFORMATION_SCHEMA.SEQUENCES WHERE SEQUENCE_NAME = '" + sequence + "'") > 0;
  }
}
