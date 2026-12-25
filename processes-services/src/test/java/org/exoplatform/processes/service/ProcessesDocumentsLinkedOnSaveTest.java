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
package org.exoplatform.processes.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import javax.jcr.Node;
import javax.jcr.Workspace;

import org.hibernate.jpa.HibernatePersistenceConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.exoplatform.commons.file.services.FileService;
import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.dao.WorkDraftDAO;
import org.exoplatform.processes.dao.WorkFlowDAO;
import org.exoplatform.processes.entity.WorkEntity;
import org.exoplatform.processes.entity.WorkFlowEntity;
import org.exoplatform.processes.model.CreatorIdentityEntity;
import org.exoplatform.processes.model.IdentityEntity;
import org.exoplatform.processes.model.ProfileEntity;
import org.exoplatform.processes.model.Work;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.plugin.WorkDraftAttachmentACLPlugin;
import org.exoplatform.processes.plugin.WorkflowAttachmentACLPlugin;
import org.exoplatform.processes.storage.ProcessesStorageImpl;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.Permission;
import org.exoplatform.services.attachments.plugin.AttachmentACLPlugin;
import org.exoplatform.services.attachments.service.AttachmentServiceImpl;
import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.services.attachments.utils.EntityBuilder;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.jcr.impl.core.NodeImpl;
import org.exoplatform.services.jcr.impl.core.nodetype.NodeTypeImpl;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.organization.GroupHandler;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.dto.StatusDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.StatusService;
import org.exoplatform.task.service.TaskService;

/**
 * The documents of a process stay linked when it is saved, as do those of its
 * request drafts and requests: the links the attachment storage keeps are
 * asserted after each save. The services and the two attach rules of processes
 * are the real ones, over an in-memory database. The document repository, which
 * grants every right, users, spaces and tasks, with the attach rule of tasks,
 * are simulated.
 */
public class ProcessesDocumentsLinkedOnSaveTest {

  private static final long                 ADMINISTRATOR = 1;

  private static final long                 MANAGER       = 2;

  private static final long                 REQUESTER     = 3;

  private static final String               HR_SPACE      = "10";

  private static final String               IT_SPACE      = "20";

  private final Map<Long, Identity>         users         = new HashMap<>();

  /** Entity type and id to the ids of the documents linked to the entity */
  private final Map<String, Set<String>>    links         = new HashMap<>();

  /** Document id to its path in the repository */
  private final Map<String, String>         documents     = new HashMap<>();

  private EntityManagerFactory              entityManagerFactory;

  private EntityManager                     entityManager;

  private MockedStatic<EntityManagerHolder> entityManagerHolder;

  private MockedStatic<ExoContainerContext> containerContext;

  private MockedStatic<CommonsUtils>        commonsUtils;

  private MockedStatic<Utils>               attachmentUtils;

  private MockedStatic<EntityBuilder>       entityBuilder;

  private ProcessesServiceImpl              processesService;

  @BeforeEach
  public void setUp() throws Exception {
    IdentityManager identityManager = mock(IdentityManager.class);
    UserACL userAcl = mock(UserACL.class);
    user(identityManager, userAcl, ADMINISTRATOR, "admin", new MembershipEntry("/platform/processes", "member"));
    user(identityManager,
         userAcl,
         MANAGER,
         "manager",
         new MembershipEntry("/spaces/hr", "manager"),
         new MembershipEntry("/spaces/it", "manager"));
    user(identityManager, userAcl, REQUESTER, "requester", new MembershipEntry("/platform/users", "member"));
    SpaceService spaceService = mock(SpaceService.class);
    space(spaceService, HR_SPACE, "hr");
    space(spaceService, IT_SPACE, "it");

    Map<Long, ProjectDto> projects = new HashMap<>();
    ProjectService projectService = mock(ProjectService.class);
    when(projectService.createProject(any())).thenAnswer(invocation -> {
      ProjectDto project = invocation.getArgument(0);
      project.setId(100L);
      projects.put(project.getId(), project);
      return project;
    });
    when(projectService.getProject(anyLong())).thenAnswer(invocation -> projects.get(invocation.<Long> getArgument(0)));
    StatusService statusService = mock(StatusService.class);
    when(statusService.getDefaultStatus(anyLong())).thenAnswer(invocation -> {
      StatusDto status = new StatusDto();
      status.setProject(projects.get(invocation.<Long> getArgument(0)));
      return status;
    });
    TaskService taskService = mock(TaskService.class);
    when(taskService.createTask(any())).thenAnswer(invocation -> {
      TaskDto task = invocation.getArgument(0);
      task.setId(500L);
      return task;
    });

    ManageDriveService manageDriveService = mock(ManageDriveService.class);
    when(manageDriveService.getGroupDrive(anyString())).thenAnswer(invocation -> {
      DriveData drive = new DriveData();
      drive.setName(invocation.getArgument(0));
      drive.setHomePath("/Groups" + invocation.getArgument(0) + "/Documents");
      return drive;
    });
    AttachmentServiceImpl attachmentService = new AttachmentServiceImpl(attachmentStorage(),
                                                                        mock(RepositoryService.class),
                                                                        mock(SessionProviderService.class),
                                                                        mock(DocumentService.class),
                                                                        identityManager,
                                                                        manageDriveService,
                                                                        mock(NodeHierarchyCreator.class),
                                                                        mock(NodeFinder.class),
                                                                        mock(LinkManager.class));
    var processesAttachmentService = new ProcessesAttachmentServiceImpl(attachmentService,
                                                                        mock(RepositoryService.class),
                                                                        mock(SessionProviderService.class),
                                                                        manageDriveService,
                                                                        mock(NodeHierarchyCreator.class),
                                                                        mock(NodeFinder.class),
                                                                        projectService,
                                                                        identityManager,
                                                                        userAcl,
                                                                        spaceService);
    ProcessesStorageImpl processesStorage = new ProcessesStorageImpl(new WorkFlowDAO(),
                                                                     new WorkDraftDAO(),
                                                                     taskService,
                                                                     projectService,
                                                                     statusService,
                                                                     identityManager,
                                                                     spaceService,
                                                                     mock(ListenerService.class),
                                                                     processesAttachmentService,
                                                                     mock(FileService.class),
                                                                     userAcl);
    processesService = new ProcessesServiceImpl(processesStorage,
                                                projectService,
                                                identityManager,
                                                userAcl,
                                                spaceService,
                                                processesAttachmentService);
    attachmentService.addACLPlugin(new WorkflowAttachmentACLPlugin(processesService));
    attachmentService.addACLPlugin(new WorkDraftAttachmentACLPlugin(processesService));
    attachmentService.addACLPlugin(taskRule());

    entityManagerFactory = database();
    entityManager = entityManagerFactory.createEntityManager();
    entityManagerHolder = mockStatic(EntityManagerHolder.class);
    entityManagerHolder.when(EntityManagerHolder::get).thenReturn(entityManager);
    // Each write of a DAO takes its transaction from a service of the container
    EntityManagerService entityManagerService = mock(EntityManagerService.class);
    when(entityManagerService.getEntityManager()).thenReturn(entityManager);
    containerContext = mockStatic(ExoContainerContext.class);
    containerContext.when(() -> ExoContainerContext.getService(EntityManagerService.class)).thenReturn(entityManagerService);

    OrganizationService organizationService = mock(OrganizationService.class);
    when(organizationService.getGroupHandler()).thenReturn(mock(GroupHandler.class));
    commonsUtils = mockStatic(CommonsUtils.class);
    commonsUtils.when(() -> CommonsUtils.getService(ProjectService.class)).thenReturn(projectService);
    commonsUtils.when(() -> CommonsUtils.getService(SpaceService.class)).thenReturn(spaceService);
    commonsUtils.when(() -> CommonsUtils.getService(OrganizationService.class)).thenReturn(organizationService);

    ExtendedSession session = session();
    SessionProvider sessionProvider = mock(SessionProvider.class);
    when(sessionProvider.getSession(any(), any())).thenReturn(session);
    attachmentUtils = mockStatic(Utils.class);
    attachmentUtils.when(() -> Utils.getSession(any(), any())).thenReturn(session);
    attachmentUtils.when(() -> Utils.getSystemSession(any(), any())).thenReturn(session);
    attachmentUtils.when(() -> Utils.getCurrentWorkspace(any())).thenReturn("collaboration");
    attachmentUtils.when(() -> Utils.getUserSessionProvider(any(), any())).thenReturn(sessionProvider);
    attachmentUtils.when(() -> Utils.getParentFolderNode(any(), any(), any(), any(), anyString(), anyString()))
                   .thenAnswer(invocation -> folder("/Groups" + invocation.getArgument(4) + "/Documents/"
                       + invocation.getArgument(5)));
    entityBuilder = mockStatic(EntityBuilder.class);
    entityBuilder.when(() -> EntityBuilder.fromAttachmentNode(any(), any(), any(), any(), any(), anyString()))
                 .thenAnswer(invocation -> attachment(invocation.getArgument(5)));
  }

  @AfterEach
  public void tearDown() {
    ConversationState.setCurrent(null);
    entityBuilder.close();
    attachmentUtils.close();
    commonsUtils.close();
    containerContext.close();
    entityManagerHolder.close();
    entityManager.close();
    entityManagerFactory.close();
  }

  @Test
  public void documentsStayLinkedWhenAProcessItsDraftAndItsRequestAreSaved() throws Exception {
    connect(ADMINISTRATOR);
    upload("a");
    WorkFlow created = processesService.createWorkFlow(process(0, HR_SPACE, "v1", "a"), ADMINISTRATOR);
    long processId = created.getId();
    assertEquals(Set.of("a"), linked("WORKFLOW", processId));

    connect(MANAGER);
    upload("b");
    processesService.updateWorkFlow(process(processId, HR_SPACE, "v2", "a", "b"), MANAGER);
    assertEquals(Set.of("a", "b"), linked("WORKFLOW", processId));

    // The same process moved to another space
    upload("c");
    processesService.updateWorkFlow(process(processId, IT_SPACE, "v3", "a", "b", "c"), MANAGER);
    assertEquals(Set.of("a", "b", "c"), linked("WORKFLOW", processId));

    // A requester who isn't a member of the space: the draft gets copies
    connect(REQUESTER);
    Work newDraft = request("Draft");
    WorkFlow process = new WorkFlow();
    process.setId(processId);
    newDraft.setWorkFlow(process);
    long draftId = processesService.createWorkDraft(newDraft, REQUESTER).getId();
    assertEquals(Set.of("a-copy", "b-copy", "c-copy"), linked("WORKDRAFT", draftId));

    Work sent = request("Request");
    sent.setProjectId(created.getProjectId());
    sent.setDraftId(draftId);
    long taskId = processesService.createWork(sent, REQUESTER).getId();
    assertEquals(Set.of("a-copy", "b-copy", "c-copy"), linked("TASK", taskId));
    assertEquals(Set.of(), linked("WORKDRAFT", draftId));
  }

  private static EntityManagerFactory database() {
    return new HibernatePersistenceConfiguration("processes-documents-test")
        .managedClass(WorkFlowEntity.class)
        .managedClass(WorkEntity.class)
        .property("jakarta.persistence.jdbc.url", "jdbc:hsqldb:mem:processes-documents;shutdown=true")
        .property("jakarta.persistence.jdbc.user", "SA")
        .property("jakarta.persistence.jdbc.password", "")
        .property("hibernate.hbm2ddl.auto", "create-drop")
        .createEntityManagerFactory();
  }

  private Set<String> linked(String entityType, long entityId) {
    return links.getOrDefault(entityType + "/" + entityId, Set.of());
  }

  private void connect(long userId) {
    ConversationState.setCurrent(new ConversationState(users.get(userId)));
  }

  private void upload(String documentId) {
    documents.put(documentId, "/Users/" + ConversationState.getCurrent().getIdentity().getUserId() + "/Private/" + documentId);
  }

  private void user(IdentityManager identityManager,
                    UserACL userAcl,
                    long id,
                    String name,
                    MembershipEntry... memberships) {
    Identity aclIdentity = new Identity(name, Arrays.asList(memberships));
    users.put(id, aclIdentity);
    when(userAcl.getUserIdentity(name)).thenReturn(aclIdentity);

    var identity = new org.exoplatform.social.core.identity.model.Identity(String.valueOf(id));
    identity.setProviderId("organization");
    identity.setRemoteId(name);
    Profile profile = new Profile(identity);
    profile.setProperty(Profile.FULL_NAME, name);
    identity.setProfile(profile);
    when(identityManager.getIdentity(id)).thenReturn(identity);
    when(identityManager.getIdentity(String.valueOf(id))).thenReturn(identity);
    when(identityManager.getOrCreateIdentity("organization", name)).thenReturn(identity);
  }

  private static void space(SpaceService spaceService, String id, String name) {
    Space space = new Space();
    space.setId(Long.parseLong(id));
    space.setGroupId("/spaces/" + name);
    when(spaceService.getSpaceById(id)).thenReturn(space);
    when(spaceService.getSpaceByGroupId("/spaces/" + name)).thenReturn(space);
    when(spaceService.isManager(space, "manager")).thenReturn(true);
  }

  private static WorkFlow process(long id, String spaceId, String title, String... documentIds) {
    WorkFlow process = new WorkFlow();
    process.setId(id);
    process.setTitle(title);
    process.setDescription("Description");
    process.setSpaceId(spaceId);
    process.setEnabled(true);
    process.setRequestsCreators(List.of(new CreatorIdentityEntity(new IdentityEntity("",
                                                                                     "requester",
                                                                                     "organization",
                                                                                     new ProfileEntity(null, "requester")))));
    process.setAttachments(Arrays.stream(documentIds)
                                 .map(ProcessesDocumentsLinkedOnSaveTest::attachment)
                                 .toArray(Attachment[]::new));
    return process;
  }

  private static Work request(String title) {
    Work request = new Work();
    request.setTitle(title);
    request.setDescription("Description");
    return request;
  }

  private static Attachment attachment(String documentId) {
    Attachment attachment = new Attachment();
    attachment.setId(documentId);
    attachment.setAcl(new Permission(true, true, true, true));
    return attachment;
  }

  private AttachmentStorage attachmentStorage() throws Exception {
    AttachmentStorage storage = mock(AttachmentStorage.class);
    doAnswer(invocation -> {
      String key = invocation.getArgument(1).toString().toUpperCase() + "/" + invocation.getArgument(0);
      links.computeIfAbsent(key, k -> new TreeSet<>()).add(invocation.getArgument(2));
      return null;
    }).when(storage).linkAttachmentToEntity(anyLong(), anyString(), anyString());
    doAnswer(invocation -> {
      linked(invocation.getArgument(1).toString().toUpperCase(), invocation.getArgument(0)).remove(invocation.getArgument(2));
      return null;
    }).when(storage).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
    when(storage.getAttachmentsByEntity(anyLong(), anyString())).thenAnswer(invocation -> {
      String entityType = invocation.getArgument(1).toString().toUpperCase();
      return linked(entityType, invocation.getArgument(0)).stream()
                                                          .map(ProcessesDocumentsLinkedOnSaveTest::attachment)
                                                          .collect(Collectors.toList());
    });
    when(storage.getAttachmentItemByEntity(anyLong(), anyString(), anyString()))
        .thenAnswer(invocation -> attachment(invocation.getArgument(2)));
    return storage;
  }

  private ExtendedSession session() throws Exception {
    ExtendedSession session = mock(ExtendedSession.class);
    when(session.getNodeByIdentifier(anyString())).thenAnswer(invocation -> document(invocation.getArgument(0)));
    when(session.getNodeByUUID(anyString())).thenAnswer(invocation -> document(invocation.getArgument(0)));
    when(session.getItem(anyString())).thenAnswer(invocation -> documents.keySet()
                                                                        .stream()
                                                                        .filter(id -> documents.get(id)
                                                                                               .equals(invocation.getArgument(0)))
                                                                        .findFirst()
                                                                        .map(this::document)
                                                                        .orElseGet(() -> folder(invocation.getArgument(0))));
    Workspace workspace = mock(Workspace.class);
    when(session.getWorkspace()).thenReturn(workspace);
    doAnswer(invocation -> {
      documents.replaceAll((id, path) -> path.equals(invocation.getArgument(0)) ? invocation.getArgument(1) : path);
      return null;
    }).when(workspace).move(anyString(), anyString());
    doAnswer(invocation -> {
      documents.keySet()
               .stream()
               .filter(id -> documents.get(id).equals(invocation.getArgument(0)))
               .findFirst()
               .ifPresent(id -> documents.put(id + "-copy", invocation.getArgument(1)));
      return null;
    }).when(workspace).copy(anyString(), anyString());
    return session;
  }

  private Node document(String id) {
    try {
      NodeImpl node = mock(NodeImpl.class);
      when(node.getPath()).thenAnswer(invocation -> documents.get(id));
      when(node.getName()).thenAnswer(invocation -> documents.get(id).substring(documents.get(id).lastIndexOf('/') + 1));
      when(node.getUUID()).thenReturn(id);
      when(node.getParent()).thenAnswer(invocation -> {
        String path = documents.get(id);
        return folder(path.substring(0, path.lastIndexOf('/')));
      });
      return node;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static NodeImpl folder(String path) {
    try {
      NodeImpl folder = mock(NodeImpl.class);
      when(folder.getPath()).thenReturn(path);
      when(folder.canAddMixin(anyString())).thenReturn(true);
      when(folder.hasNodes()).thenReturn(true);
      doAnswer(invocation -> mock(NodeTypeImpl.class)).when(folder).getPrimaryNodeType();
      when(folder.addNode(anyString(), anyString())).thenAnswer(invocation -> folder(path + "/" + invocation.getArgument(0)));
      return folder;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * ecms gives the attach rule of tasks, in a module this one doesn't depend on
   */
  private static AttachmentACLPlugin taskRule() {
    return new AttachmentACLPlugin() {
      @Override
      public String getEntityType() {
        return "task";
      }

      @Override
      public boolean canView(long identityId, String entityType, String entityId) {
        return true;
      }

      @Override
      public boolean canEdit(long identityId, String entityType, String entityId) {
        return true;
      }

      @Override
      public boolean canDetach(long identityId, String entityType, String entityId) {
        return true;
      }
    };
  }

}
