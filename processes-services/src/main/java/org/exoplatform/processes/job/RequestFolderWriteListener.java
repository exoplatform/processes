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
package org.exoplatform.processes.job;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;

import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.observation.Event;
import javax.jcr.observation.EventIterator;
import javax.jcr.observation.EventListener;

import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;

import org.exoplatform.processes.service.RequestFolderService;
import org.exoplatform.processes.storage.RequestFolderStorage;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.IdentityConstants;

import jakarta.annotation.PostConstruct;

/**
 * Sees the access given to the files of the requests around the platform's
 * refusals, whatever the application or the protocol: an access list written on
 * a node below the project folders, and a node created, copied or moved there,
 * which may bring its own. It runs on the thread that saved, once the save is
 * committed: it reads the paths only, refuses nothing and never throws. The
 * platform's own writes, made by the system session, are left out.
 */
@Component
@DependsOn("processesRepairInsertExecutor")
public class RequestFolderWriteListener implements EventListener {

  private static final Log           LOG               = ExoLogger.getLogger(RequestFolderWriteListener.class);

  private static final String        PERMISSIONS       = "/exo:permissions";

  private static final String        PROJECT_CONTAINER = "/" + RequestFolderStorage.REQUESTS_FOLDER + "/";

  /** A move adds a node at its new path and removes it at the former one */
  private static final int           EVENTS            = Event.NODE_ADDED | Event.NODE_REMOVED | Event.PROPERTY_ADDED
                                                         | Event.PROPERTY_CHANGED;

  private final RequestFolderService requestFolderService;

  private final RepositoryService    repositoryService;

  public RequestFolderWriteListener(RequestFolderService requestFolderService, RepositoryService repositoryService) {
    this.requestFolderService = requestFolderService;
    this.repositoryService = repositoryService;
  }

  /**
   * Listens to the whole workspace: a type given here would be compared with
   * that of the parent of the node written.
   *
   * @throws RepositoryException when the workspace can't be observed
   */
  @PostConstruct
  public void start() throws RepositoryException {
    ManageableRepository repository = repositoryService.getCurrentRepository();
    Session session = repository.getSystemSession(repository.getConfiguration().getDefaultWorkspaceName());
    try {
      session.getWorkspace()
             .getObservationManager()
             .addEventListener(this, EVENTS, "/", true, null, null, false);
    } finally {
      session.logout();
    }
  }

  @Override
  public void onEvent(EventIterator events) {
    Set<String> paths = new LinkedHashSet<>();
    Set<String> movedFolders = new LinkedHashSet<>();
    while (events.hasNext()) {
      Event event = events.nextEvent();
      try {
        if (IdentityConstants.SYSTEM.equals(event.getUserID())) {
          continue;
        }
        if (event.getType() == Event.NODE_REMOVED) {
          if (isProjectFolderOrContainer(event.getPath())) {
            movedFolders.add(event.getPath());
          }
          continue;
        }
        String path = getWrittenNode(event);
        if (path != null) {
          paths.add(path);
        }
      } catch (RepositoryException | RuntimeException e) {
        LOG.warn("A write in the repository can't be read: the access it gives is not checked", e);
      }
    }
    if (!paths.isEmpty()) {
      notify(first -> requestFolderService.nodesWritten(paths), paths.iterator().next());
    }
    movedFolders.forEach(path -> notify(requestFolderService::folderMoved, path));
  }

  private static void notify(Consumer<String> notification, String path) {
    try {
      notification.accept(path);
    } catch (RuntimeException e) {
      LOG.warn("The access given at {} is not checked", path, e);
    }
  }

  private static boolean isProjectFolderOrContainer(String path) {
    int nameIndex = path.lastIndexOf('/');
    return path.endsWith("/" + RequestFolderStorage.REQUESTS_FOLDER)
           || path.startsWith(PROJECT_CONTAINER, nameIndex + 1 - PROJECT_CONTAINER.length())
              && RequestFolderStorage.getProjectId(path.substring(nameIndex + 1)) != null;
  }

  /**
   * @return the path of the node a user wrote, cut at the node right under the
   *         last folder named as a project's, since a single work puts back all
   *         that lies below it, or whole when a user may have renamed the folders
   *         that hold it; null for any other event
   */
  private static String getWrittenNode(Event event) throws RepositoryException {
    String path = event.getPath();
    if (event.getType() != Event.NODE_ADDED) {
      if (!path.endsWith(PERMISSIONS)) {
        return null;
      }
      path = path.substring(0, path.length() - PERMISSIONS.length());
    }
    int container = path.lastIndexOf(PROJECT_CONTAINER);
    if (container < 0) {
      return RequestFolderStorage.mayBeInProjectFolder(path) ? path : null;
    }
    int projectEnd = path.indexOf('/', container + PROJECT_CONTAINER.length());
    int childEnd = projectEnd < 0 ? -1 : path.indexOf('/', projectEnd + 1);
    return childEnd < 0 ? path : path.substring(0, childEnd);
  }

}
