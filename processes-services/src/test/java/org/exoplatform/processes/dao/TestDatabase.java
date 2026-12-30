/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package org.exoplatform.processes.dao;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;

import org.hibernate.jpa.HibernatePersistenceConfiguration;

import jakarta.persistence.EntityManagerFactory;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/**
 * The database a test runs on, with the schema the changelog creates: HSQLDB in
 * memory or, since HSQLDB locks a whole table where the others lock a row, the
 * PostgreSQL or MySQL one named on the command line, whose processes tables are
 * emptied:
 *
 * <pre>
 * mvn test -pl processes-services -am -Dsurefire.failIfNoSpecifiedTests=false \
 *   -Dtest='ProjectFolderDAOsTest,RequestFolderServiceRepositoryTest' \
 *   -Dprocesses.it.url=jdbc:postgresql://localhost:5432/processes -Dprocesses.it.user=postgres \
 *   -Dprocesses.it.password=secret -Dmaven.test.additionalClasspath=/path/to/postgresql.jar
 * </pre>
 */
public final class TestDatabase implements AutoCloseable {

  private static final String       CHANGELOG = "db/changelog/processes-rdbms.db.changelog-master.xml";

  private static final String       REAL_URL  = System.getProperty("processes.it.url", "");

  private static final List<String> TABLES    = List.of("PROCESSES_DRAFT_COPY_ORIGINS",
                                                        "PROCESSES_WORK",
                                                        "PROCESSES_PROJECT_SYNC",
                                                        "PROCESSES_PROJECT_FOLDER",
                                                        "PROCESSES_PROJECT",
                                                        "PROCESSES_REQUEST",
                                                        "PROCESSES_WORK_FLOW");

  private final String              url;

  private final String              user;

  private final String              password;

  private final Connection          connection;

  /**
   * @param memoryUrl the URL of the HSQLDB database used when no other is named
   * @throws Exception when the schema can't be created
   */
  public TestDatabase(String memoryUrl) throws Exception {
    url = isReal() ? REAL_URL : memoryUrl;
    user = isReal() ? System.getProperty("processes.it.user", "") : "SA";
    password = isReal() ? System.getProperty("processes.it.password", "") : "";
    connection = DriverManager.getConnection(url, user, password);
    new Liquibase(CHANGELOG,
                  new ClassLoaderResourceAccessor(),
                  DatabaseFactory.getInstance()
                                 .findCorrectDatabaseImplementation(new JdbcConnection(connection))).update(new Contexts(),
                                                                                                            new LabelExpression());
    if (isReal()) {
      try (Statement statement = connection.createStatement()) {
        for (String table : TABLES) {
          statement.executeUpdate("DELETE FROM " + table);
        }
      }
      connection.commit();
    }
  }

  /** @return true when the database locks rows, not HSQLDB */
  public static boolean isReal() {
    return !REAL_URL.isBlank();
  }

  /** @return the connection that made the schema, with no auto-commit */
  public Connection getConnection() {
    return connection;
  }

  /**
   * @param name the persistence unit's name
   * @param entities its entities
   * @return the entity managers of the database
   */
  public EntityManagerFactory createEntityManagerFactory(String name, Class<?>... entities) {
    HibernatePersistenceConfiguration configuration = new HibernatePersistenceConfiguration(name);
    for (Class<?> entity : entities) {
      configuration.managedClass(entity);
    }
    return configuration.property("jakarta.persistence.jdbc.url", url)
                        .property("jakarta.persistence.jdbc.user", user)
                        .property("jakarta.persistence.jdbc.password", password)
                        .property("hibernate.hbm2ddl.auto", "none")
                        .createEntityManagerFactory();
  }

  @Override
  public void close() throws Exception {
    connection.close();
  }

}
