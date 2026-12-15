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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.jpa.HibernatePersistenceConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.processes.entity.WorkDraftCopyOriginEntity;

class WorkDraftCopyOriginDAOTest {

  private static EntityManagerFactory       entityManagerFactory;

  private EntityManager                     entityManager;

  private MockedStatic<EntityManagerHolder> entityManagerHolder;

  private final WorkDraftCopyOriginDAO      workDraftCopyOriginDAO = new WorkDraftCopyOriginDAO();

  @BeforeAll
  static void recordOrigins() {
    entityManagerFactory = new HibernatePersistenceConfiguration("processes-draft-copy-origin-dao-test").managedClass(WorkDraftCopyOriginEntity.class)
                                                                                                       .property("jakarta.persistence.jdbc.url",
                                                                                                                 "jdbc:hsqldb:mem:processes-draft-copy-origin-dao;shutdown=true")
                                                                                                       .property("jakarta.persistence.jdbc.user",
                                                                                                                 "SA")
                                                                                                       .property("jakarta.persistence.jdbc.password",
                                                                                                                 "")
                                                                                                       .property("hibernate.hbm2ddl.auto",
                                                                                                                 "create-drop")
                                                                                                       .createEntityManagerFactory();
    EntityManager em = entityManagerFactory.createEntityManager();
    em.getTransaction().begin();
    em.persist(new WorkDraftCopyOriginEntity(null, 7L, "hrCopy", 3L));
    em.persist(new WorkDraftCopyOriginEntity(null, 7L, "personalCopy", 0L));
    em.persist(new WorkDraftCopyOriginEntity(null, 8L, "otherDraftCopy", 3L));
    em.getTransaction().commit();
    em.close();
  }

  @AfterAll
  static void dropOrigins() {
    entityManagerFactory.close();
  }

  @BeforeEach
  void openEntityManager() {
    entityManager = entityManagerFactory.createEntityManager();
    entityManagerHolder = mockStatic(EntityManagerHolder.class);
    entityManagerHolder.when(EntityManagerHolder::get).thenReturn(entityManager);
  }

  @AfterEach
  void closeEntityManager() {
    entityManagerHolder.close();
    entityManager.close();
  }

  /**
   * The origins of the drafts asked for are found, each with its draft, its
   * copy and its space, and no other draft's; no draft asked finds none
   * without a query. Mutation: drop the draft criterion, or query an empty
   * list, and this test fails.
   */
  @Test
  void theOriginsOfTheDraftsAskedForAreFound() {
    assertEquals(Set.of("7:hrCopy:3", "7:personalCopy:0"), origins(List.of(7L)));
    assertEquals(Set.of("7:hrCopy:3", "7:personalCopy:0", "8:otherDraftCopy:3"), origins(List.of(7L, 8L)));
    assertTrue(origins(List.of(9L)).isEmpty());
    assertTrue(workDraftCopyOriginDAO.findByDraftIds(List.of()).isEmpty());
  }

  private Set<String> origins(List<Long> draftIds) {
    return workDraftCopyOriginDAO.findByDraftIds(draftIds)
                                 .stream()
                                 .map(origin -> origin.getDraftId() + ":" + origin.getAttachmentId() + ":" + origin.getSpaceId())
                                 .collect(Collectors.toSet());
  }
}
