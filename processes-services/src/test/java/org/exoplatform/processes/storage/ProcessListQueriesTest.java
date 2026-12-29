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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.hibernate.jpa.HibernatePersistenceConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import org.exoplatform.processes.service.RequestFolderService;
import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.model.EligibleProject;
import org.exoplatform.processes.model.EligibleProjects;
import org.exoplatform.processes.model.ProcessReference;
import org.exoplatform.processes.service.ProcessesServiceImpl;
import org.exoplatform.task.dao.ProjectQuery;
import org.exoplatform.task.dao.jpa.ProjectDAOImpl;
import org.exoplatform.task.domain.ChangeLog;
import org.exoplatform.task.domain.Comment;
import org.exoplatform.task.domain.Label;
import org.exoplatform.task.domain.LabelTaskMapping;
import org.exoplatform.task.domain.Project;
import org.exoplatform.task.domain.Status;
import org.exoplatform.task.domain.Task;
import org.exoplatform.task.domain.UserSetting;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.service.ProjectService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

/**
 * Runs the queries of the lists that read Task's tables with Task's own
 * entities and project DAO, on a database: Task's services answer an empty list
 * when a query fails, so a mock would hide a wrong one.
 */
class ProcessListQueriesTest {

  private static final String               GROUP   = "/spaces/hr";

  private static final String               MANAGER = "manager:" + GROUP;

  private static final String               MEMBER  = "member:" + GROUP;

  private static final long                 USER    = 5L;

  private EntityManagerFactory              entityManagerFactory;

  private EntityManager                     entityManager;

  private MockedStatic<EntityManagerHolder> entityManagerHolder;

  private final RequestDAO                  requestDAO = new RequestDAO();

  @BeforeEach
  void openDatabase() {
    entityManagerFactory = new HibernatePersistenceConfiguration("process-lists-test").managedClass(RequestEntity.class)
                                                                                      .managedClass(Label.class)
                                                                                      .managedClass(UserSetting.class)
                                                                                      .managedClass(Status.class)
                                                                                      .managedClass(LabelTaskMapping.class)
                                                                                      .managedClass(ChangeLog.class)
                                                                                      .managedClass(Task.class)
                                                                                      .managedClass(Project.class)
                                                                                      .managedClass(Comment.class)
                                                                                      .property("jakarta.persistence.jdbc.url",
                                                                                                "jdbc:hsqldb:mem:process-lists-"
                                                                                                    + System.nanoTime())
                                                                                      .property("jakarta.persistence.jdbc.user", "SA")
                                                                                      .property("jakarta.persistence.jdbc.password", "")
                                                                                      .property("hibernate.hbm2ddl.auto", "create-drop")
                                                                                      .createEntityManagerFactory();
    entityManager = entityManagerFactory.createEntityManager();
    entityManagerHolder = mockStatic(EntityManagerHolder.class);
    entityManagerHolder.when(EntityManagerHolder::get).thenReturn(entityManager);
    entityManager.getTransaction().begin();
  }

  @AfterEach
  void closeDatabase() {
    entityManager.getTransaction().rollback();
    entityManagerHolder.close();
    entityManager.close();
    entityManagerFactory.close();
  }

  /**
   * The projects the query lists are those the save accepts, by the same rule,
   * paged by the query, by name then by id, each with its processes, and counted
   * for all pages. Mutation: drop one of the three conditions, the order or the
   * page, and this test fails.
   */
  @Test
  void theProjectsAttachedToASpaceArePagedByTheQuery() {
    Map<Long, Project> stored = new LinkedHashMap<>();
    for (Project project : List.of(project("B", Set.of(MANAGER, "john"), Set.of(MEMBER, "mary")),
                                   project("A", Set.of(MANAGER), Set.of(MEMBER)),
                                   project("A", Set.of(MANAGER), Set.of()),
                                   project("participant only", Set.of("john"), Set.of(MANAGER, MEMBER)),
                                   project("other manager", Set.of(MANAGER, "manager:/spaces/it"), Set.of(MEMBER)),
                                   project("other participant", Set.of(MANAGER), Set.of(MEMBER, "/platform/users")),
                                   project("longer group", Set.of("manager:/spaces/hr_team"), Set.of()))) {
      entityManager.persist(project);
      stored.put(project.getId(), project);
    }
    entityManager.flush();
    List<Long> accepted = stored.values()
                                .stream()
                                .filter(project -> ProcessesServiceImpl.isAttachedToSpace(toDto(project), GROUP))
                                .sorted(java.util.Comparator.comparing(Project::getName).thenComparing(Project::getId))
                                .map(Project::getId)
                                .toList();
    assertEquals(3, accepted.size());
    ProcessReference expense = new ProcessReference(7L, "Expense report");
    WorkFlowDAO workFlowDAO = mock(WorkFlowDAO.class);
    List<Object[]> rows = new ArrayList<>();
    rows.add(new Object[] { accepted.get(1), 7L, "Expense report" });
    when(workFlowDAO.findProcessesOfProjects(any(), anyLong())).thenReturn(rows);
    ProcessesStorageImpl storage = storage(workFlowDAO);

    EligibleProjects all = storage.findProjectsAttachedToSpace(GROUP, 3L, 0, 0);
    assertEquals(accepted, ids(all));
    assertEquals(3, all.getSize());
    assertEquals(List.of(expense), all.getProjects().get(1).getWorkflows());
    assertEquals(List.of(), all.getProjects().get(0).getWorkflows());

    EligibleProjects second = storage.findProjectsAttachedToSpace(GROUP, 3L, 1, 1);
    assertEquals(accepted.subList(1, 2), ids(second));
    assertEquals(3, second.getSize());
    assertEquals(accepted.subList(1, 3), ids(storage.findProjectsAttachedToSpace(GROUP, 3L, 1, 0)));
    assertEquals(List.of(), ids(storage.findProjectsAttachedToSpace(GROUP, 3L, 5, 1)));
  }

  /**
   * « Archive all » archives the finished requests of the user that are not
   * archived yet, whatever their column, decided and cancelled ones alike, and
   * counts those only; the pending ones, those of another user and one whose
   * task is gone are left. Mutation: drop the user, the completion or the
   * archived condition, and this test fails.
   */
  @Test
  void archiveAllTakesTheFinishedRequestsOfTheUserOnly() {
    long decided = request(USER, 1L, true, null, null);
    long canceled = request(USER, 1L, true, true, false);
    long archivedBefore = request(USER, 1L, true, false, true);
    long pending = request(USER, 1L, false, null, null);
    long others = request(6L, 1L, true, null, null);
    entityManager.persist(new RequestEntity(9999L, 1L, USER));
    entityManager.find(RequestEntity.class, decided);

    assertEquals(2, requestDAO.archiveFinished(USER));

    assertTrue(entityManager.find(RequestEntity.class, decided).isArchivedRequest());
    assertTrue(entityManager.find(RequestEntity.class, canceled).isArchivedRequest());
    assertTrue(entityManager.find(RequestEntity.class, canceled).isCanceledRequest());
    assertTrue(entityManager.find(RequestEntity.class, archivedBefore).isArchivedRequest());
    assertNull(entityManager.find(RequestEntity.class, pending).getArchived());
    assertNull(entityManager.find(RequestEntity.class, others).getArchived());
    assertFalse(entityManager.find(RequestEntity.class, 9999L).isArchivedRequest());
    assertEquals(0, requestDAO.archiveFinished(USER));
  }

  /**
   * The open requests of the processes of a page are counted in one read, per
   * process; a process with none is absent. Mutation: count the completed ones,
   * drop the processes' condition or the grouping, and this test fails.
   */
  @Test
  void theOpenRequestsOfAPageAreCountedByProcess() {
    request(USER, 1L, false, null, null);
    request(6L, 1L, false, null, null);
    request(USER, 1L, true, null, null);
    request(USER, 2L, false, null, null);
    request(USER, 3L, true, null, null);
    request(USER, 4L, false, null, null);

    assertEquals(Map.of(1L, 2L, 2L, 1L), requestDAO.countOpenByWorkFlowIds(List.of(1L, 2L, 3L)));
    assertEquals(Map.of(), requestDAO.countOpenByWorkFlowIds(List.of()));
  }

  private long request(long creatorId, long workFlowId, boolean completed, Boolean canceled, Boolean archived) {
    Task task = new Task();
    task.setTitle("request");
    task.setCompleted(completed);
    entityManager.persist(task);
    entityManager.persist(new RequestEntity(task.getId(), workFlowId, creatorId, canceled, archived));
    entityManager.flush();
    return task.getId();
  }

  private static Project project(String name, Set<String> managers, Set<String> participants) {
    return new Project(name, "", new HashSet<>(), new HashSet<>(managers), new HashSet<>(participants));
  }

  private static ProjectDto toDto(Project project) {
    ProjectDto dto = new ProjectDto();
    dto.setId(project.getId());
    dto.setName(project.getName());
    dto.setManager(project.getManager());
    dto.setParticipator(project.getParticipator());
    return dto;
  }

  private static List<Long> ids(EligibleProjects projects) {
    return projects.getProjects().stream().map(EligibleProject::getId).toList();
  }

  private static ProcessesStorageImpl storage(WorkFlowDAO workFlowDAO) {
    ProjectDAOImpl projectDAO = new ProjectDAOImpl();
    ProjectService projectService = mock(ProjectService.class);
    when(projectService.findProjects(any(ProjectQuery.class), anyInt(), anyInt())).thenAnswer(invocation -> {
      Project[] page = projectDAO.findProjects((ProjectQuery) invocation.getArgument(0))
                                 .load(invocation.getArgument(1), invocation.getArgument(2));
      return Arrays.stream(page).map(ProcessListQueriesTest::toDto).toList();
    });
    when(projectService.countProjects(any(ProjectQuery.class))).thenAnswer(invocation -> projectDAO.findProjects((ProjectQuery) invocation.getArgument(0))
                                                                                                   .getSize());
    return new ProcessesStorageImpl(workFlowDAO,
                                    null,
                                    new RequestDAO(),
                                    null,
                                    projectService,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    org.mockito.Mockito.mock(RequestFolderService.class));
  }

}
