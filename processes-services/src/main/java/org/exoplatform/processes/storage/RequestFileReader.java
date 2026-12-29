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

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.exoplatform.ecm.utils.permission.PermissionUtil;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.social.core.space.model.Space;

/**
 * Reads whether a user may take a file linked to an entity, from a fresh read
 * each time. It writes nothing.
 */
public class RequestFileReader {

  private static final String     QUARANTINE_PATH = "/" + Utils.QUARANTINE_FOLDER + "/";

  private final RepositoryService repositoryService;

  private final TrashService      trashService;

  public RequestFileReader(RepositoryService repositoryService, TrashService trashService) {
    this.repositoryService = repositoryService;
    this.trashService = trashService;
  }

  /**
   * Finds the file by its identifier: a shortcut isn't referenceable, and has no
   * UUID.
   *
   * @param fileId the file's identifier
   * @param user the name of the user, who must be the current one: a session
   *          reads as the current user
   * @return the file, never null
   * @throws RepositoryException when the file, or the recycle bin, can't be read
   */
  public LinkedFile read(String fileId, String user) throws RepositoryException {
    ConversationState state = ConversationState.getCurrent();
    if (state == null || !user.equals(state.getIdentity().getUserId())) {
      throw new IllegalStateException("The user " + user + " isn't the current user");
    }
    ManageableRepository repository = repositoryService.getCurrentRepository();
    String workspace = repository.getConfiguration().getDefaultWorkspaceName();
    Session systemSession = repository.getSystemSession(workspace);
    try {
      Node file = find(systemSession, fileId);
      if (file == null) {
        return new LinkedFile(null, null, true, false, false, false, null);
      }
      String targetId = file.isNodeType(NodetypeConstant.EXO_SYMLINK) ? file.getProperty(Utils.EXO_SYMLINK_UUID).getString()
                                                                      : null;
      Node content = targetId == null ? file : find(systemSession, targetId);
      boolean document = content == null || content.isNodeType(NodetypeConstant.NT_FILE);
      boolean available = isInPlace(file) && isInPlace(content);
      Session userSession = repository.login(workspace);
      try {
        Node readFile = find(userSession, fileId);
        boolean readable = readFile != null && (targetId == null || find(userSession, targetId) != null);
        return new LinkedFile(readable ? getTitle(content) : null,
                              targetId,
                              document,
                              available,
                              readable,
                              readFile != null && PermissionUtil.canRemoveNode(readFile),
                              available ? getSpace(content) : null);
      } finally {
        userSession.logout();
      }
    } finally {
      systemSession.logout();
    }
  }

  /**
   * @param fileId the file's identifier
   * @return true when the file exists, wherever it is and even when a shortcut
   *         leads nowhere
   * @throws RepositoryException when the repository can't be read
   */
  public boolean exists(String fileId) throws RepositoryException {
    ManageableRepository repository = repositoryService.getCurrentRepository();
    Session systemSession = repository.getSystemSession(repository.getConfiguration().getDefaultWorkspaceName());
    try {
      return find(systemSession, fileId) != null;
    } finally {
      systemSession.logout();
    }
  }

  /**
   * @param file a file, through the platform's session
   * @return the space whose drive holds it, or the one a shortcut leads to, or
   *         null
   * @throws RepositoryException when its place can't be read
   */
  public Space getSpace(Node file) throws RepositoryException {
    return DocumentSpaceGuard.getInstance().getDocumentSpace(file);
  }

  private boolean isInPlace(Node file) throws RepositoryException {
    if (file == null || file.getPath().startsWith(QUARANTINE_PATH)) {
      return false;
    }
    Node bin = trashService.getTrashHomeNode();
    if (bin == null) {
      throw new RepositoryException("The recycle bin can't be read");
    }
    return !file.getPath().startsWith(bin.getPath() + "/");
  }

  private static Node find(Session session, String fileId) throws RepositoryException {
    try {
      return ((ExtendedSession) session).getNodeByIdentifier(fileId);
    } catch (ItemNotFoundException | AccessDeniedException e) {
      return null;
    }
  }

  private static String getTitle(Node file) throws RepositoryException {
    return file.hasProperty(NodetypeConstant.EXO_TITLE) ? file.getProperty(NodetypeConstant.EXO_TITLE).getString() : file.getName();
  }

}
