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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.apache.commons.collections.CollectionUtils;

import org.exoplatform.commons.upgrade.UpgradePluginExecutionContext;
import org.exoplatform.commons.upgrade.UpgradeProductPlugin;
import org.exoplatform.commons.utils.ListAccess;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.Utils.ProcessesUtils;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.cms.documents.security.DocumentArrival;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.security.Identity;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;

/**
 * Brings the documents attached to processes before the link counted no
 * *:/platform/administrators entry to that rule, once (D-45): a document stays
 * attached to a process only when one of the process's editors reads it
 * without that entry, as {@link DocumentArrival#readsWithoutAdministrators}
 * reads it, the node a link names, a shortcut's link node. The editors of a
 * process in a space are that space's managers; those of a process in no
 * space, or whose project or space no longer exists, or whose project names
 * no participator, are the members of /platform/processes, a platform
 * administrator outside that group not counted. Every other link is removed,
 * the document left untouched, and a line names the process and the
 * document. Drafts and requests holding a copy of the document are left as
 * they are.
 * <p>
 * A link whose document no longer exists, whose read fails, or whose process
 * no longer exists is left as it is and logged, and so are the links of a
 * process whose space or editors cannot be read; the run goes on. The links
 * are paged by key, since the run removes links it pages over. A page read or
 * a removal that fails throws, so the run is not counted and the plugin runs
 * again at the next startup, until a run completes: a second run on the same
 * data removes nothing the first one kept.
 */
public class WorkflowAttachmentLinksUpgradePlugin extends UpgradeProductPlugin {

  /** How many links one page reads. */
  static final int                     PAGE_SIZE            = 200;

  private static final Log             LOG                  = ExoLogger.getLogger(WorkflowAttachmentLinksUpgradePlugin.class);

  private static final String          WORKFLOW_ENTITY_TYPE = "workflow";

  private final AttachmentService      attachmentService;

  private final ProcessesService       processesService;

  private final ProjectService         projectService;

  private final SpaceService           spaceService;

  private final OrganizationService    organizationService;

  private final UserACL                userACL;

  private final RepositoryService      repositoryService;

  /**
   * The editors of each process the run met, by process id; null for a
   * process whose links are left as they are
   */
  private final Map<Long, List<Identity>> processEditors       = new HashMap<>();

  /** The identities the run built, by user name; null for a user who has none */
  private final Map<String, Identity>  identities           = new HashMap<>();

  /** The members of /platform/processes, listed once for the run */
  private List<String>                 processesGroupMembers;

  private int                          kept;

  private int                          removed;

  private int                          left;

  /**
   * @param initParams the plugin's parameters
   * @param attachmentService the attachment links
   * @param processesService the processes
   * @param projectService the Task add-on's projects, which name a process's
   *          space
   * @param spaceService the spaces
   * @param organizationService the members of /platform/processes
   * @param userACL the users' identities
   * @param repositoryService the repository the documents lie in
   */
  public WorkflowAttachmentLinksUpgradePlugin(InitParams initParams,
                                              AttachmentService attachmentService,
                                              ProcessesService processesService,
                                              ProjectService projectService,
                                              SpaceService spaceService,
                                              OrganizationService organizationService,
                                              UserACL userACL,
                                              RepositoryService repositoryService) {
    super(initParams);
    this.attachmentService = attachmentService;
    this.processesService = processesService;
    this.projectService = projectService;
    this.spaceService = spaceService;
    this.organizationService = organizationService;
    this.userACL = userACL;
    this.repositoryService = repositoryService;
  }

  /**
   * Checks every link of a document to a process, page by page in the order
   * of the links' ids, and removes those no editor of the process reads
   * without the platform administrators' entry.
   *
   * @param oldVersion the version upgraded from
   * @param newVersion the version upgraded to
   */
  @Override
  public void processUpgrade(String oldVersion, String newVersion) {
    long start = System.currentTimeMillis();
    kept = 0;
    removed = 0;
    left = 0;
    DocumentArrival arrival = getDocumentArrival();
    SessionProvider sessionProvider = createSystemProvider();
    try {
      ManageableRepository repository = repositoryService.getCurrentRepository();
      Session session = sessionProvider.getSession(repository.getConfiguration().getDefaultWorkspaceName(), repository);
      long afterLinkId = 0;
      List<AttachmentLink> page;
      do {
        page = attachmentService.getAttachmentLinksByEntityType(WORKFLOW_ENTITY_TYPE, afterLinkId, PAGE_SIZE);
        for (AttachmentLink link : page) {
          checkLink((ExtendedSession) session, arrival, link);
          afterLinkId = link.id();
        }
      } while (page.size() == PAGE_SIZE);
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't open a system session to check the documents attached to processes", e);
    } finally {
      sessionProvider.close();
      // The plugin outlives its run: the identities it built are not kept
      processEditors.clear();
      identities.clear();
      processesGroupMembers = null;
    }
    LOG.info("{}, in {} ms", getSummary(), System.currentTimeMillis() - start);
  }

  /**
   * Runs until a run completes: commons' own gate would never run the plugin
   * again after a failed run, since the processes product group declares no
   * version and both versions it compares are then "0". Commons records a
   * fresh install started with commons.upgrade.proceedIfFirstRun=false the
   * same way, ("0", 0), so such an install runs the plugin at its second
   * startup, over the links stored since under the link check. It removes
   * such a link when no editor it counts reads the document, though the
   * link's user passed that check: for instance a link a processes
   * administrator who manages no space of a process in a space made.
   *
   * @param newVersion the version upgraded to
   * @param previousGroupVersion the version upgraded from
   * @param previousUpgradePluginExecution the plugin's last execution, null
   *          when it never ran
   * @return true until a run of the plugin has completed, when it runs only
   *         once
   */
  @Override
  public boolean shouldProceedToUpgrade(String newVersion,
                                        String previousGroupVersion,
                                        UpgradePluginExecutionContext previousUpgradePluginExecution) {
    int executionCount = previousUpgradePluginExecution == null ? 0 : previousUpgradePluginExecution.getExecutionCount();
    return !isExecuteOnlyOnce() || executionCount == 0;
  }

  /**
   * Keeps a link one of its process's editors reads without the platform
   * administrators' entry, removes it otherwise, and leaves it when its
   * process, its document or the read is missing.
   */
  private void checkLink(ExtendedSession session, DocumentArrival arrival, AttachmentLink link) {
    long processId = link.entityId();
    if (!processEditors.containsKey(processId)) {
      processEditors.put(processId, readEditors(processId));
    }
    List<Identity> editors = processEditors.get(processId);
    if (editors == null) {
      left++;
      return;
    }
    String documentId = link.attachmentId();
    boolean readByAnEditor;
    try {
      // A shortcut is read as its own link node, the node the process holds
      Node node = session.getNodeByIdentifier(documentId);
      readByAnEditor = isReadByAnEditor(arrival, node, editors);
    } catch (ItemNotFoundException e) {
      LOG.info("Document {} attached to process {} no longer exists: its link is left as it is", documentId, processId);
      left++;
      return;
    } catch (RepositoryException | RuntimeException e) {
      LOG.warn("Can't read document {} attached to process {}: its link is left as it is", documentId, processId, e);
      left++;
      return;
    }
    if (readByAnEditor) {
      kept++;
    } else {
      attachmentService.deleteAttachmentLink(link.id());
      removed++;
      LOG.info("Document {} removed from process {}: no editor of the process reads it without the platform administrators' entry",
               documentId,
               processId);
    }
  }

  private boolean isReadByAnEditor(DocumentArrival arrival, Node node, List<Identity> editors) throws RepositoryException {
    for (Identity editor : editors) {
      if (arrival.readsWithoutAdministrators(node, editor)) {
        return true;
      }
    }
    return false;
  }

  /**
   * @return the identities of the process's editors, null when the process no
   *         longer exists, or its space or its editors cannot be read
   */
  private List<Identity> readEditors(long processId) {
    try {
      WorkFlow workFlow = processesService.getWorkFlow(processId, null);
      if (workFlow == null) {
        LOG.info("Process {} no longer exists: the links of its documents are left as they are", processId);
        return null; // NOSONAR the process's links are left
      }
      List<Identity> editors = new ArrayList<>();
      for (String editorName : getEditorNames(workFlow)) {
        Identity editor = getIdentity(editorName);
        if (editor != null) {
          editors.add(editor);
        }
      }
      return editors;
    } catch (Exception e) {
      LOG.warn("Can't read the editors of process {}: the links of its documents are left as they are", processId, e);
      return null; // NOSONAR the process's links are left
    }
  }

  /**
   * @return the managers of the process's space, or for a process in no space
   *         the members of /platform/processes
   */
  private List<String> getEditorNames(WorkFlow workFlow) throws Exception {
    Space space = getProcessSpace(workFlow);
    if (space != null) {
      return space.getManagers() == null ? Collections.emptyList() : Arrays.asList(space.getManagers());
    }
    if (processesGroupMembers == null) {
      ListAccess<User> members = organizationService.getUserHandler().findUsersByGroupId(ProcessesUtils.PROCESSES_GROUP);
      processesGroupMembers = Arrays.stream(members.load(0, members.getSize())).map(User::getUserName).toList();
    }
    return processesGroupMembers;
  }

  /**
   * @return the space of the process's project, null for a process in no
   *         space, whose project or space no longer exists, or whose project
   *         names no participator
   */
  private Space getProcessSpace(WorkFlow workFlow) {
    if (workFlow.getProjectId() <= 0) {
      return null;
    }
    ProjectDto project;
    try {
      project = projectService.getProject(workFlow.getProjectId());
    } catch (EntityNotFoundException e) {
      LOG.info("The project of process {} no longer exists: the process is read as one in no space", workFlow.getId());
      return null;
    }
    return CollectionUtils.isEmpty(project.getParticipator()) ? null
                                                              : ProcessesUtils.getProjectParentSpace(projectService,
                                                                                                     spaceService,
                                                                                                     workFlow.getProjectId());
  }

  /**
   * @return what the last run did, as its summary line logs it: the links it
   *         kept, removed and left unchecked
   */
  String getSummary() {
    return "Process attachments upgrade: " + kept + " links kept, " + removed + " removed, " + left + " left unchecked";
  }

  private Identity getIdentity(String userName) {
    if (!identities.containsKey(userName)) {
      identities.put(userName, userACL.getUserIdentity(userName));
    }
    return identities.get(userName);
  }

  protected DocumentArrival getDocumentArrival() {
    return DocumentArrival.getInstance();
  }

  protected SessionProvider createSystemProvider() {
    return SessionProvider.createSystemProvider();
  }

}
