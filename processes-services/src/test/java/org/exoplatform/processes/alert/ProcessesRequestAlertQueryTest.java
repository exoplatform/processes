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
package org.exoplatform.processes.alert;

import static org.junit.Assert.assertEquals;

import java.util.Date;
import java.util.List;

import org.hibernate.jpa.HibernatePersistenceConfiguration;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;

import org.exoplatform.processes.entity.RequestEntity;

/**
 * The restriction the sweep of EVA's alerts reads the waiting requests with
 * (EXO-97365), run on HSQLDB: the requests made in the range, the start
 * included and the end excluded, that their requester did not archive; a
 * plain task is none.
 */
public class ProcessesRequestAlertQueryTest {

  private static final long           DAY  = 86_400_000L;

  private static final Date           NOW  = new Date(1_800_000_000_000L);

  private static EntityManagerFactory entityManagerFactory;

  /**
   * Stands for the Task add-on's task: an id and a creation date.
   */
  @Entity(name = "AlertTestTask")
  @Table(name = "ALERT_TEST_TASK")
  public static class TestTaskEntity {

    @Id
    @Column(name = "ID")
    private Long id;

    @Column(name = "CREATED_TIME")
    private Date createdTime;

    /** Builds an empty task, for Hibernate. */
    public TestTaskEntity() {
    }

    /**
     * @param id the task id
     * @param createdTime when it was made
     */
    TestTaskEntity(long id, Date createdTime) {
      this.id = id;
      this.createdTime = createdTime;
    }
  }

  /**
   * Task 1 a request of 5 days ago, 2 one made at the end of the range, 3 one
   * of 20 days ago, 4 one of 5 days ago its requester archived, 5 a plain
   * task of 5 days ago, 6 a request made at the start of the range.
   */
  @BeforeClass
  public static void createRequests() {
    entityManagerFactory = new HibernatePersistenceConfiguration("processes-request-alert-test")
                                                                                                 .managedClass(RequestEntity.class)
                                                                                                 .managedClass(TestTaskEntity.class)
                                                                                                 .property("jakarta.persistence.jdbc.url",
                                                                                                           "jdbc:hsqldb:mem:processes-request-alert;shutdown=true")
                                                                                                 .property("jakarta.persistence.jdbc.user", "SA")
                                                                                                 .property("jakarta.persistence.jdbc.password", "")
                                                                                                 .property("hibernate.hbm2ddl.auto", "create-drop")
                                                                                                 .createEntityManagerFactory();
    EntityManager em = entityManagerFactory.createEntityManager();
    em.getTransaction().begin();
    em.persist(new TestTaskEntity(1, new Date(NOW.getTime() - 5 * DAY)));
    em.persist(new TestTaskEntity(2, new Date(NOW.getTime() - 2 * DAY)));
    em.persist(new TestTaskEntity(3, new Date(NOW.getTime() - 20 * DAY)));
    em.persist(new TestTaskEntity(4, new Date(NOW.getTime() - 5 * DAY)));
    em.persist(new TestTaskEntity(5, new Date(NOW.getTime() - 5 * DAY)));
    em.persist(new TestTaskEntity(6, new Date(NOW.getTime() - 14 * DAY)));
    em.persist(new RequestEntity(1L, 7L, 100L));
    em.persist(new RequestEntity(2L, 7L, 100L));
    em.persist(new RequestEntity(3L, 7L, 100L));
    RequestEntity archived = new RequestEntity(4L, 7L, 100L);
    archived.setArchived(Boolean.TRUE);
    em.persist(archived);
    em.persist(new RequestEntity(6L, 7L, 100L));
    em.getTransaction().commit();
    em.close();
  }

  @AfterClass
  public static void dropRequests() {
    entityManagerFactory.close();
  }

  /**
   * Mutants: the start or the end bound dropped or made inclusive the other
   * way, the archive or the request restriction dropped.
   */
  @Test
  public void keepsTheRequestsOfTheRangeTheirRequesterDidNotArchive() {
    EntityManager em = entityManagerFactory.createEntityManager();
    try {
      CriteriaBuilder cb = em.getCriteriaBuilder();
      CriteriaQuery<Long> query = cb.createQuery(Long.class);
      Root<TestTaskEntity> task = query.from(TestTaskEntity.class);
      query.select(task.<Long> get("id"))
           .where(ProcessesRequestAlertService.openRequestCreatedBetween(cb,
                                                                         query,
                                                                         task.<Date> get("createdTime"),
                                                                         task.<Long> get("id"),
                                                                         new Date(NOW.getTime() - 14 * DAY),
                                                                         new Date(NOW.getTime() - 2 * DAY)))
           .orderBy(cb.asc(task.get("id")));

      assertEquals(List.of(1L, 6L), em.createQuery(query).getResultList());
    } finally {
      em.close();
    }
  }

}
