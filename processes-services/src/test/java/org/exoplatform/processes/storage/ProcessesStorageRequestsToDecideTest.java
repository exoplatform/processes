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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.hibernate.jpa.HibernatePersistenceConfiguration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.processes.dao.RequestDAO;
import org.exoplatform.processes.entity.RequestEntity;
import org.exoplatform.processes.model.RequestToDecide;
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
import org.exoplatform.task.service.TaskService;

/**
 * The requests that wait for a user's decision (EXO-98464), read by the Task
 * add-on's own query and entities over an in-memory HSQLDB database. The
 * production databases' dialects are not covered here.
 */
public class ProcessesStorageRequestsToDecideTest {

  private static final long                 PROCESS = 7L;

  private EntityManagerFactory              entityManagerFactory;

  private EntityManager                     entityManager;

  private MockedStatic<EntityManagerHolder> entityManagerHolder;

  private ProcessesStorageImpl              processesStorage;

  private Status                            managedColumn;

  private Status                            otherColumn;

  /** Creates two projects, a column in each, and the storage over them. */
  @Before
  public void setUp() {
    entityManagerFactory = new HibernatePersistenceConfiguration("processes-requests-to-decide-test")
        .managedClass(RequestEntity.class)
        .managedClass(ChangeLog.class)
        .managedClass(Comment.class)
        .managedClass(Label.class)
        .managedClass(LabelTaskMapping.class)
        .managedClass(Project.class)
        .managedClass(Status.class)
        .managedClass(Task.class)
        .managedClass(UserSetting.class)
        .property("jakarta.persistence.jdbc.url", "jdbc:hsqldb:mem:processes-requests-to-decide;shutdown=true")
        .property("jakarta.persistence.jdbc.user", "SA")
        .property("jakarta.persistence.jdbc.password", "")
        .property("hibernate.hbm2ddl.auto", "create-drop")
        .createEntityManagerFactory();
    entityManager = entityManagerFactory.createEntityManager();
    entityManagerHolder = mockStatic(EntityManagerHolder.class);
    entityManagerHolder.when(EntityManagerHolder::get).thenReturn(entityManager);
    TaskDAOImpl taskDAO = new TaskDAOImpl();
    TaskService taskService = mock(TaskService.class);
    when(taskService.selectTaskField(any(TaskQuery.class), anyString())).thenAnswer(invocation -> taskDAO.selectTaskField(invocation.getArgument(0),
                                                                                                                         invocation.getArgument(1)));
    processesStorage = new ProcessesStorageImpl(null,
                                                null,
                                                new RequestDAO(),
                                                taskService,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null,
                                                null);
    entityManager.getTransaction().begin();
    managedColumn = column("Managed");
    otherColumn = column("Other");
  }

  /** Closes the database. */
  @After
  public void tearDown() {
    entityManager.getTransaction().rollback();
    entityManagerHolder.close();
    entityManager.close();
    entityManagerFactory.close();
  }

  /**
   * The requests given to the user wait for them in any project, as assignee
   * or coworker, then those given to nobody in the projects they manage, the
   * most recent first. A request given to someone else, even in a managed
   * project, one given to nobody elsewhere, a closed one and a plain task are
   * left out. Mutants: the coworkers not counted on either side, the projects
   * applied to the given requests, or not to the others, the open or the
   * request restriction dropped, or the order reversed.
   */
  @Test
  public void readsTheRequestsGivenToTheUserAndThoseGivenToNobodyInTheirProjects() {
    long givenElsewhere = request(otherColumn, "john", Set.of(), false);
    long coworked = request(otherColumn, "mary", Set.of("john"), false);
    long givenManaged = request(managedColumn, "john", Set.of(), false);
    long unassigned = request(managedColumn, null, Set.of(), false);
    long blankAssignee = request(managedColumn, "", Set.of(), false);
    request(managedColumn, "mary", Set.of(), false);
    request(managedColumn, null, Set.of("mary"), false);
    request(otherColumn, null, Set.of(), false);
    request(managedColumn, "john", Set.of(), true);
    request(managedColumn, null, Set.of(), true);
    task(managedColumn, "john", Set.of(), false);
    task(managedColumn, null, Set.of(), false);
    entityManager.flush();

    assertEquals(List.of(new RequestToDecide(givenManaged, PROCESS, true),
                         new RequestToDecide(coworked, PROCESS, true),
                         new RequestToDecide(givenElsewhere, PROCESS, true),
                         new RequestToDecide(blankAssignee, PROCESS, false),
                         new RequestToDecide(unassigned, PROCESS, false)),
                 processesStorage.getRequestsToDecide("john", List.of(managedColumn.getProject().getId())));
  }

  /**
   * A user who manages no project still gets the requests given to them, and
   * none of those given to nobody. Mutant: the unassigned requests read with
   * no project restriction.
   */
  @Test
  public void aUserWhoManagesNoProjectGetsOnlyTheRequestsGivenToThem() {
    long given = request(otherColumn, "john", Set.of(), false);
    request(otherColumn, null, Set.of(), false);
    entityManager.flush();

    assertEquals(List.of(new RequestToDecide(given, PROCESS, true)), processesStorage.getRequestsToDecide("john", List.of()));
  }

  /**
   * @param name the project's name
   * @return the project's only column
   */
  private Status column(String name) {
    Project project = new Project();
    project.setName(name);
    entityManager.persist(project);
    Status status = new Status();
    status.setName("To Do");
    status.setRank(1);
    status.setProject(project);
    entityManager.persist(status);
    return status;
  }

  /**
   * @param column the task's column
   * @param assignee its assignee, or null
   * @param coworkers its coworkers
   * @param completed whether it is closed
   * @return the id of a request's task
   */
  private long request(Status column, String assignee, Set<String> coworkers, boolean completed) {
    long taskId = task(column, assignee, coworkers, completed);
    entityManager.persist(new RequestEntity(taskId, PROCESS, 100L));
    return taskId;
  }

  /**
   * @param column the task's column
   * @param assignee its assignee, or null
   * @param coworkers its coworkers
   * @param completed whether it is closed
   * @return the id of a plain task
   */
  private long task(Status column, String assignee, Set<String> coworkers, boolean completed) {
    Task task = new Task();
    task.setTitle("Task");
    task.setStatus(column);
    task.setAssignee(assignee);
    task.setCoworker(new HashSet<>(coworkers));
    task.setCompleted(completed);
    entityManager.persist(task);
    return task.getId();
  }

}
