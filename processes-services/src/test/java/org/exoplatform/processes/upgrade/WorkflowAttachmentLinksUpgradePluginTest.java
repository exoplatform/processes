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
package org.exoplatform.processes.upgrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import org.exoplatform.commons.upgrade.UpgradePluginExecutionContext;
import org.exoplatform.commons.utils.ListAccess;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.cms.documents.security.DocumentArrival;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.security.Identity;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;

/**
 * The one-time removal of the documents attached to a process that no editor
 * of the process reads without the platform administrators' entry (D-45):
 * the editors are the managers of the process's space, or the members of
 * /platform/processes for a process in no space; a link whose process,
 * document or read is missing is left; the links are paged by key while the
 * run removes some of them.
 */
class WorkflowAttachmentLinksUpgradePluginTest {

  private static final String             WORKSPACE        = "collaboration";

  private static final long               SPACE_PROCESS    = 1L;

  private static final long               NO_SPACE_PROCESS = 2L;

  private AttachmentService               attachmentService;

  private ProcessesService                processesService;

  private ProjectService                  projectService;

  private SpaceService                    spaceService;

  private UserHandler                     userHandler;

  private UserACL                         userACL;

  private DocumentArrival                 arrival;

  private ExtendedSession                 session;

  private SessionProvider                 sessionProvider;

  private Identity                        manager;

  private Identity                        processesMember;

  private Identity                        administrator;

  /** The links the attachment service stores, by id */
  private final Map<Long, AttachmentLink> links            = new HashMap<>();

  private final Map<String, Node>         nodes            = new HashMap<>();

  private WorkflowAttachmentLinksUpgradePlugin plugin;

  @BeforeEach
  void setUp() throws Exception {
    attachmentService = mock(AttachmentService.class);
    when(attachmentService.getAttachmentLinksByEntityType(anyString(), anyLong(), anyInt())).thenAnswer(invocation -> {
      String entityType = invocation.getArgument(0);
      long afterLinkId = invocation.getArgument(1);
      int limit = invocation.getArgument(2);
      return links.values()
                  .stream()
                  .filter(link -> link.entityType().equalsIgnoreCase(entityType) && link.id() > afterLinkId)
                  .sorted((first, second) -> Long.compare(first.id(), second.id()))
                  .limit(limit)
                  .collect(Collectors.toList());
    });
    doAnswer(invocation -> links.remove((Long) invocation.getArgument(0))).when(attachmentService).deleteAttachmentLink(anyLong());
    processesService = mock(ProcessesService.class);
    projectService = mock(ProjectService.class);
    spaceService = mock(SpaceService.class);
    OrganizationService organizationService = mock(OrganizationService.class);
    userHandler = mock(UserHandler.class);
    when(organizationService.getUserHandler()).thenReturn(userHandler);
    ListAccess<User> processesMembers = users("pat");
    when(userHandler.findUsersByGroupId("/platform/processes")).thenReturn(processesMembers);
    userACL = mock(UserACL.class);
    manager = new Identity("mary");
    processesMember = new Identity("pat");
    administrator = new Identity("root");
    when(userACL.getUserIdentity("mary")).thenReturn(manager);
    when(userACL.getUserIdentity("pat")).thenReturn(processesMember);
    when(userACL.getUserIdentity("root")).thenReturn(administrator);
    RepositoryService repositoryService = mock(RepositoryService.class);
    ManageableRepository repository = mock(ManageableRepository.class);
    RepositoryEntry configuration = mock(RepositoryEntry.class);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration()).thenReturn(configuration);
    when(configuration.getDefaultWorkspaceName()).thenReturn(WORKSPACE);
    session = mock(ExtendedSession.class);
    sessionProvider = mock(SessionProvider.class);
    when(sessionProvider.getSession(WORKSPACE, repository)).thenReturn(session);
    when(session.getNodeByIdentifier(anyString())).thenAnswer(invocation -> {
      Node node = nodes.get(invocation.<String> getArgument(0));
      if (node == null) {
        throw new ItemNotFoundException("gone");
      }
      return node;
    });
    arrival = mock(DocumentArrival.class);

    InitParams params = new InitParams();
    ValueParam groupId = new ValueParam();
    groupId.setName("product.group.id");
    groupId.setValue("org.exoplatform.processes");
    params.addParameter(groupId);
    ValueParam executeOnce = new ValueParam();
    executeOnce.setName("plugin.upgrade.execute.once");
    executeOnce.setValue("true");
    params.addParameter(executeOnce);
    plugin = spy(new WorkflowAttachmentLinksUpgradePlugin(params,
                                                          attachmentService,
                                                          processesService,
                                                          projectService,
                                                          spaceService,
                                                          organizationService,
                                                          userACL,
                                                          repositoryService));
    doReturn(arrival).when(plugin).getDocumentArrival();
    doReturn(sessionProvider).when(plugin).createSystemProvider();

    process(SPACE_PROCESS, 11L, project(11L, Set.of("manager:/spaces/hr"), Set.of("member:/spaces/hr")));
    Space space = new Space();
    space.setGroupId("/spaces/hr");
    space.setManagers(new String[] { "mary" });
    when(spaceService.getSpaceByGroupId("/spaces/hr")).thenReturn(space);
    process(NO_SPACE_PROCESS, 12L, project(12L, Set.of("john"), Set.of("john")));
  }

  /**
   * In a space, a link is kept when a manager of the space reads its node
   * without the administrators' entry, the node the session returned by its
   * id, a shortcut's link node; a link read only through that entry, or only
   * by a member of /platform/processes who is no manager, is removed, the
   * document left untouched. Mutants: the keep rule inverted; the processes
   * administrators counted as editors of a process in a space.
   */
  @Test
  void aProcessInASpaceKeepsWhatAManagerReads() throws Exception {
    Node managerRead = link(10L, SPACE_PROCESS, "managerRead", manager);
    link(20L, SPACE_PROCESS, "administratorsRead");
    link(30L, SPACE_PROCESS, "processesMemberRead", processesMember);

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(Set.of(10L), links.keySet());
    assertCounts(1, 2, 0);
    verify(arrival).readsWithoutAdministrators(managerRead, manager);
    verify(attachmentService).deleteAttachmentLink(20L);
    verify(attachmentService).deleteAttachmentLink(30L);
    verify(userHandler, never()).findUsersByGroupId(anyString());
    verify(sessionProvider).close();
  }

  /**
   * A process in no space keeps a link a member of /platform/processes reads,
   * and removes one only a platform administrator outside that group reads.
   * Mutant: the members of /platform/processes not counted for a process in
   * no space.
   */
  @Test
  void aProcessInNoSpaceKeepsWhatAProcessesMemberReads() throws Exception {
    link(10L, NO_SPACE_PROCESS, "groupRead", processesMember);
    link(20L, NO_SPACE_PROCESS, "administratorRead", administrator);

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(Set.of(10L), links.keySet());
    assertCounts(1, 1, 0);
    verify(userACL, never()).getUserIdentity("root");
  }

  /**
   * A process whose project no longer exists, whose space no longer exists,
   * or whose project names no participator is read as one in no space: the
   * members of /platform/processes are the editors it has left. Mutant: such a
   * process's links left unchecked, or removed whoever reads them.
   */
  @Test
  void aProcessWhoseProjectOrSpaceIsGoneIsReadAsOneInNoSpace() throws Exception {
    process(3L, 13L, null);
    when(projectService.getProject(13L)).thenThrow(new EntityNotFoundException(13L, ProjectDto.class));
    process(4L, 14L, project(14L, Set.of("manager:/spaces/gone"), Set.of("member:/spaces/gone")));
    process(5L, 15L, project(15L, Set.of("manager:/spaces/hr"), Collections.emptySet()));
    long linkId = 0;
    for (long processId : new long[] { 3L, 4L, 5L }) {
      link(linkId += 10, processId, "groupRead" + processId, processesMember);
      link(linkId += 10, processId, "unread" + processId);
    }

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(Set.of(10L, 30L, 50L), links.keySet());
    assertCounts(3, 3, 0);
  }

  /**
   * A link is left as it is when its process no longer exists, when its
   * document no longer exists, when its read fails, a repository failure or
   * an unchecked one, or when its process's space cannot be read; the run goes
   * on with the next link. Mutants: any of these removed instead of left; an
   * unchecked read failure no longer caught, failing the whole run.
   */
  @Test
  void aLinkWhoseProcessDocumentOrReadIsMissingIsLeft() throws Exception {
    when(processesService.getWorkFlow(6L, null)).thenReturn(null);
    link(10L, 6L, "processGone");
    links.put(20L, new AttachmentLink(20L, "documentGone", SPACE_PROCESS, "WORKFLOW"));
    Node broken = link(30L, SPACE_PROCESS, "brokenRead");
    when(arrival.readsWithoutAdministrators(broken, manager)).thenThrow(new RepositoryException("unreadable list"));
    Node uncheckedFailure = link(35L, SPACE_PROCESS, "uncheckedFailure");
    when(arrival.readsWithoutAdministrators(uncheckedFailure, manager)).thenThrow(new IllegalStateException("access manager down"));
    process(7L, 17L, project(17L, Set.of("manager:/spaces/broken"), Set.of("member:/spaces/broken")));
    when(spaceService.getSpaceByGroupId("/spaces/broken")).thenThrow(new IllegalStateException("space store down"));
    link(40L, 7L, "brokenSpace");
    link(50L, SPACE_PROCESS, "administratorsRead");

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(Set.of(10L, 20L, 30L, 35L, 40L), links.keySet());
    assertCounts(0, 1, 5);
    verify(attachmentService, times(1)).deleteAttachmentLink(anyLong());
  }

  /**
   * More than a page of links, with removals among them, is paged by key
   * without one link skipped or checked twice. Mutants: one page read only;
   * the next page started after the first id of a page instead of its last.
   */
  @Test
  void theLinksArePagedByKeyWithoutOneSkipped() throws Exception {
    List<Node> keptNodes = new ArrayList<>();
    List<Node> removedNodes = new ArrayList<>();
    int count = 2 * WorkflowAttachmentLinksUpgradePlugin.PAGE_SIZE + 50;
    for (int i = 1; i <= count; i++) {
      if (i % 2 == 0) {
        keptNodes.add(link(7L * i, SPACE_PROCESS, "kept" + i, manager));
      } else {
        removedNodes.add(link(7L * i, SPACE_PROCESS, "removed" + i));
      }
    }

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(keptNodes.size(), links.size());
    assertCounts(keptNodes.size(), removedNodes.size(), 0);
    for (Node node : keptNodes) {
      verify(arrival, times(1)).readsWithoutAdministrators(node, manager);
    }
    for (Node node : removedNodes) {
      verify(arrival, times(1)).readsWithoutAdministrators(node, manager);
    }
  }

  /**
   * A removal that fails fails the run, so that commons does not count it and
   * runs the plugin again at the next startup: the links after it stay
   * unchecked until then. The session is closed and the run's state released
   * all the same. Mutant: the removal's failure caught, the link counted as
   * left.
   */
  @Test
  void aFailingRemovalFailsTheRun() throws Exception {
    link(10L, SPACE_PROCESS, "managerRead", manager);
    link(20L, SPACE_PROCESS, "failingRemoval");
    link(30L, SPACE_PROCESS, "administratorsRead");
    doAnswer(invocation -> {
      long linkId = invocation.getArgument(0);
      if (linkId == 20L) {
        throw new IllegalStateException("database down");
      }
      return links.remove(linkId);
    }).when(attachmentService).deleteAttachmentLink(anyLong());

    assertThrows(IllegalStateException.class, () -> plugin.processUpgrade("7.2.0", "7.3.0"));

    assertEquals(Set.of(10L, 20L, 30L), links.keySet());
    verify(sessionProvider).close();
    assertRunStateReleased();
  }

  /**
   * A page read that fails fails the run, so that commons does not count it
   * and runs the plugin again at the next startup. The session is closed and
   * the run's state released all the same. Mutant: the page read's failure
   * caught, the run ending as if no link were left.
   */
  @Test
  void aFailingPageReadFailsTheRun() throws Exception {
    for (int i = 1; i <= WorkflowAttachmentLinksUpgradePlugin.PAGE_SIZE + 10; i++) {
      link(i, SPACE_PROCESS, "managerRead" + i, manager);
    }
    when(attachmentService.getAttachmentLinksByEntityType(anyString(),
                                                          eq((long) WorkflowAttachmentLinksUpgradePlugin.PAGE_SIZE),
                                                          anyInt())).thenThrow(new IllegalStateException("database down"));

    assertThrows(IllegalStateException.class, () -> plugin.processUpgrade("7.2.0", "7.3.0"));

    verify(sessionProvider).close();
    assertRunStateReleased();
  }

  /**
   * A second run removes nothing the first one kept. The editors of a
   * process, the members of /platform/processes and each identity are read
   * once for a run, and released when it ends: the plugin outlives its run.
   * Mutants: the editors read again for each link; the run's identities kept
   * after it, cleared only when the next run starts.
   */
  @Test
  void aSecondRunRemovesNothingMoreAndReadsEditorsOncePerRun() throws Exception {
    process(3L, 13L, null);
    when(projectService.getProject(13L)).thenThrow(new EntityNotFoundException(13L, ProjectDto.class));
    link(10L, SPACE_PROCESS, "managerRead", manager);
    link(20L, SPACE_PROCESS, "administratorsRead");
    link(30L, SPACE_PROCESS, "managerRead2", manager);
    link(40L, NO_SPACE_PROCESS, "groupRead", processesMember);
    link(50L, 3L, "groupRead3", processesMember);

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(Set.of(10L, 30L, 40L, 50L), links.keySet());
    assertCounts(4, 1, 0);
    verify(processesService, times(1)).getWorkFlow(SPACE_PROCESS, null);
    verify(userHandler, times(1)).findUsersByGroupId("/platform/processes");
    verify(userACL, times(1)).getUserIdentity("pat");
    assertRunStateReleased();

    plugin.processUpgrade("7.2.0", "7.3.0");

    assertEquals(Set.of(10L, 30L, 40L, 50L), links.keySet());
    assertCounts(4, 0, 0);
    verify(attachmentService, times(1)).deleteAttachmentLink(anyLong());
    verify(processesService, times(2)).getWorkFlow(SPACE_PROCESS, null);
    verify(userHandler, times(2)).findUsersByGroupId("/platform/processes");
    verify(userACL, times(2)).getUserIdentity("pat");
  }

  /**
   * The plugin runs again at each startup until a run completes, though the
   * processes product group declares no version and both versions commons
   * compares are "0": its own gate would never run it again after a failed
   * run. Once a run completed, it does not run again. Mutants: commons' gate
   * kept; the execution count ignored.
   */
  @Test
  void aFailedRunRunsAgainUntilARunCompletes() {
    assertTrue(plugin.isExecuteOnlyOnce());
    assertTrue(plugin.shouldProceedToUpgrade("0", "0", null));
    assertTrue(plugin.shouldProceedToUpgrade("0", "0", new UpgradePluginExecutionContext("0", 0)));
    assertFalse(plugin.shouldProceedToUpgrade("0", "0", new UpgradePluginExecutionContext("0", 1)));
  }

  /**
   * Commons runs the plugin once, synchronously, for the processes product
   * group. Mutant: the registration dropped, or made asynchronous or
   * repeated.
   */
  @Test
  void theConfigurationRegistersThePluginOnceAndSynchronously() throws Exception {
    Document configuration;
    try (InputStream stream = getClass().getClassLoader().getResourceAsStream("conf/portal/configuration.xml")) {
      configuration = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream);
    }
    String plugin = "//*[local-name()='external-component-plugins']"
        + "[*[local-name()='target-component']='org.exoplatform.commons.upgrade.UpgradeProductService']"
        + "/*[local-name()='component-plugin']"
        + "[*[local-name()='set-method']='addUpgradePlugin']"
        + "[*[local-name()='type']='" + WorkflowAttachmentLinksUpgradePlugin.class.getName() + "']";
    NodeList plugins = (NodeList) XPathFactory.newInstance().newXPath().evaluate(plugin, configuration, XPathConstants.NODESET);
    assertEquals(1, plugins.getLength());
    assertEquals("org.exoplatform.processes", param(configuration, plugin, "product.group.id"));
    assertEquals("true", param(configuration, plugin, "plugin.upgrade.execute.once"));
    assertEquals("false", param(configuration, plugin, "plugin.upgrade.async.execution"));
  }

  /**
   * Asserts the summary the run logs, the administrator's only account of the
   * removal. Mutants: kept and removed swapped, where they are counted or in
   * the line; a link left uncounted.
   */
  private void assertCounts(int kept, int removed, int left) {
    assertEquals("Process attachments upgrade: " + kept + " links kept, " + removed + " removed, " + left + " left unchecked",
                 plugin.getSummary());
  }

  /**
   * Asserts the plugin keeps nothing of its run once it ended: no editor, no
   * identity, no member list.
   */
  private void assertRunStateReleased() throws Exception {
    for (String name : new String[] { "processEditors", "identities" }) {
      Field field = WorkflowAttachmentLinksUpgradePlugin.class.getDeclaredField(name);
      field.setAccessible(true);
      assertTrue(((Map<?, ?>) field.get(plugin)).isEmpty(), name);
    }
    Field members = WorkflowAttachmentLinksUpgradePlugin.class.getDeclaredField("processesGroupMembers");
    members.setAccessible(true);
    assertNull(members.get(plugin), "processesGroupMembers");
  }

  private static String param(Document configuration, String plugin, String name) throws Exception {
    return XPathFactory.newInstance()
                       .newXPath()
                       .evaluate(plugin + "//*[local-name()='value-param'][*[local-name()='name']='" + name + "']"
                           + "/*[local-name()='value']", configuration)
                       .trim();
  }

  /**
   * Stores a link of a process to a document whose node the given editors
   * read without the platform administrators' entry, and no one else.
   *
   * @return the document's node, as the session returns it by its id
   */
  private Node link(long linkId, long processId, String documentId, Identity... readers) throws Exception {
    links.put(linkId, new AttachmentLink(linkId, documentId, processId, "WORKFLOW"));
    Node node = mock(Node.class);
    nodes.put(documentId, node);
    for (Identity reader : readers) {
      when(arrival.readsWithoutAdministrators(node, reader)).thenReturn(true);
    }
    return node;
  }

  private void process(long processId, long projectId, ProjectDto project) throws Exception {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setId(processId);
    workFlow.setProjectId(projectId);
    when(processesService.getWorkFlow(processId, null)).thenReturn(workFlow);
    if (project != null) {
      when(projectService.getProject(projectId)).thenReturn(project);
    }
  }

  private static ProjectDto project(long projectId, Set<String> managers, Set<String> participators) {
    ProjectDto project = new ProjectDto();
    project.setId(projectId);
    project.setManager(new HashSet<>(managers));
    project.setParticipator(new HashSet<>(participators));
    return project;
  }

  @SuppressWarnings("unchecked")
  private static ListAccess<User> users(String... userNames) throws Exception {
    ListAccess<User> list = mock(ListAccess.class);
    User[] users = new User[userNames.length];
    for (int i = 0; i < userNames.length; i++) {
      users[i] = mock(User.class);
      when(users[i].getUserName()).thenReturn(userNames[i]);
    }
    when(list.getSize()).thenReturn(users.length);
    when(list.load(0, users.length)).thenReturn(users);
    return list;
  }

}
