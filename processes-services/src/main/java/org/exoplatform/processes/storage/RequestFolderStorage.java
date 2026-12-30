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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.jcr.ItemExistsException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.query.Query;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;

import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.wcm.core.NodetypeConstant;

/**
 * Writes the request folders in the repository, each under the folder of its
 * task project: {@code <drive>/processes-requests/<project id>/<task id>}. The
 * project folder holds the access list; a request folder holds none, reads its
 * project folder's, and is owned by its requester. Each write is one save of
 * the platform's session, made from a fresh read, so that a work that stopped
 * is run again from where it is. It reads no project: the lists are given.
 */
public class RequestFolderStorage {

  /** The folder of a drive that holds the project folders */
  public static final String    REQUESTS_FOLDER          = "processes-requests";

  /** The name of the folder of the requests with no project */
  private static final String   NO_PROJECT_FOLDER        = "none";

  private static final String   DRAFTS_FOLDER            = "workdraft";

  private static final Log      LOG                      = ExoLogger.getLogger(RequestFolderStorage.class);

  private static final String   OWNER_PROPERTY           = "exo:owner";

  private static final String   VERSIONABLE              = "mix:versionable";

  private static final String   GROUP_ADMINISTRATORS     = "*:/platform/administrators";

  private static final String   GROUP_PROCESSES          = "*:/platform/processes";

  /** What a requester needs to take the ownership of the folder of their request */
  private static final String[] REQUESTER_PERMISSIONS    = { PermissionType.READ, PermissionType.ADD_NODE, PermissionType.SET_PROPERTY,
      PermissionType.REMOVE };

  private static final int      MAX_READS                = 5;

  private static final long     READ_DELAY_MS            = 200;

  private final RepositoryService repositoryService;

  private final Authenticator     authenticator;

  public RequestFolderStorage(RepositoryService repositoryService, Authenticator authenticator) {
    this.repositoryService = repositoryService;
    this.authenticator = authenticator;
  }

  /**
   * @return the entries a project folder has until its project's list is
   *         written: the platform's administrators and the processes group
   */
  public static Map<String, String[]> getFixedPermissions() {
    Map<String, String[]> permissions = new HashMap<>();
    permissions.put(GROUP_ADMINISTRATORS, PermissionType.ALL);
    permissions.put(GROUP_PROCESSES, PermissionType.ALL);
    return permissions;
  }

  /**
   * Finds the folder of a project in a drive, created with the fixed list when
   * missing. A node someone else made at its path, or at that of the folder
   * that holds it, is given back to the platform before it is used.
   *
   * @param drive the drive
   * @param projectId the project id, 0 for the requests with no project
   * @param knownFolderId the identifier recorded for that folder, used as it
   *          is, or null
   * @param permissions the project's own list, which a folder may already
   *          carry
   * @return the folder's identifier
   * @throws RepositoryException when it can neither be read nor created
   */
  public String getOrCreateProjectFolder(ProjectDrive drive,
                                         long projectId,
                                         String knownFolderId,
                                         Map<String, String[]> permissions) throws RepositoryException {
    String requestsPath = drive.rootPath() + "/" + REQUESTS_FOLDER;
    Session session = getSystemSession();
    try {
      ExtendedNode requests = getOrAddRequestsFolder(session, drive);
      String name = getProjectFolderName(projectId);
      ExtendedNode folder = getFolderAt(session, requestsPath, name);
      if (folder == null) {
        return addProjectFolder(session, requests, name);
      }
      if (!folder.getIdentifier().equals(knownFolderId)
          && !(isOwnedByPlatform(folder) && (hasOwnList(folder, getFixedPermissions()) || hasOwnList(folder, permissions)))) {
        giveBackToPlatform(session, folder);
      }
      return folder.getIdentifier();
    } finally {
      session.logout();
    }
  }

  /**
   * Tells whether the folder of a project is where Processes makes it: users can
   * move and rename it, and the folder that holds it.
   *
   * @param drive the drive it was made in
   * @param projectId the project id, 0 for the requests with no project
   * @param folderPath the folder's path
   */
  public static boolean isInPlace(ProjectDrive drive, long projectId, String folderPath) {
    return folderPath.equals(getProjectFolderPath(drive, projectId));
  }

  /**
   * Puts the folder of a project back in its place. What took its place is
   * renamed. The caller holds the project's lock: two writers would rename the
   * folder the other has just put back.
   *
   * @param drive the drive it was made in
   * @param projectId the project id, 0 for the requests with no project
   * @param folderId the folder's identifier, which may no longer exist
   * @throws RepositoryException when it can't be moved
   */
  public void putProjectFolderBack(ProjectDrive drive, long projectId, String folderId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      String path = getNode(session, folderId).getPath();
      if (isInPlace(drive, projectId, path) || findNode(session, drive.rootPath()) == null) {
        return;
      }
      getOrAddRequestsFolder(session, drive);
      String name = getProjectFolderName(projectId);
      ExtendedNode other = getFolderAt(session, drive.rootPath() + "/" + REQUESTS_FOLDER, name);
      if (other != null) {
        renameAside(session, other, name);
      }
      session.getWorkspace().move(path, getProjectFolderPath(drive, projectId));
      LOG.warn("The folder of the project {} was moved to {}: it is put back", projectId, path);
    } catch (ItemNotFoundException e) {
      LOG.debug("The project folder {} no longer exists", folderId);
    } finally {
      session.logout();
    }
  }

  /**
   * @param folderId the identifier of a project folder
   * @return true when it still carries the list it was created with
   */
  public boolean hasFixedPermissions(String folderId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      return hasOwnList(getNode(session, folderId), getFixedPermissions());
    } finally {
      session.logout();
    }
  }

  /**
   * Writes the list of a project folder whole, and removes its owner if it has
   * one.
   *
   * @param folderId the folder's identifier
   * @param permissions the entries
   * @return false when the folder no longer exists
   */
  public boolean writeProjectFolderPermissions(String folderId, Map<String, String[]> permissions) throws RepositoryException {
    Session session = getSystemSession();
    try {
      ExtendedNode folder = getNode(session, folderId);
      writeOwnList(session, folder, permissions);
      removeMixin(session, folder, NodetypeConstant.EXO_OWNEABLE);
      return true;
    } catch (ItemNotFoundException e) {
      LOG.debug("The project folder {} no longer exists", folderId);
      return false;
    } finally {
      session.logout();
    }
  }

  /**
   * Writes the access list of a draft's folder. The platform stays its owner:
   * without one, the folder would take its nearest ancestor's.
   *
   * @param folderId the folder's identifier
   * @param permissions the entries
   */
  public void writeDraftFolderPermissions(String folderId, Map<String, String[]> permissions) throws RepositoryException {
    Session session = getSystemSession();
    try {
      ExtendedNode folder = getNode(session, folderId);
      writeOwnList(session, folder, permissions);
      if (!isOwnedByPlatform(folder)) {
        removeMixin(session, folder, NodetypeConstant.EXO_OWNEABLE);
      }
    } finally {
      session.logout();
    }
  }

  /**
   * Finds or adds the folder of a request in its project's folder. A new one
   * grants its requester only, until {@link #finishRequestFolder}. A node that
   * can't be the request's folder is renamed, never deleted. The folder
   * recorded is used wherever it is, as long as it exists.
   *
   * @param projectFolderId the identifier of the project's folder
   * @param taskId the request's task id
   * @param requester the requester's user name
   * @param knownFolderId the identifier recorded for the request's folder, or
   *          null when none is
   * @return the folder's identifier
   */
  public String getOrCreateRequestFolder(String projectFolderId,
                                         long taskId,
                                         String requester,
                                         String knownFolderId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      if (knownFolderId != null && exists(session, knownFolderId)) {
        return knownFolderId;
      }
      ExtendedNode projectFolder = getNode(session, projectFolderId);
      String name = String.valueOf(taskId);
      if (projectFolder.hasNode(name)) {
        ExtendedNode found = (ExtendedNode) projectFolder.getNode(name);
        if (knownFolderId == null && isFolderOf(found, requester)) {
          return found.getIdentifier();
        }
        renameAside(session, found, name);
      }
      ExtendedNode folder = (ExtendedNode) projectFolder.addNode(name, NodetypeConstant.NT_FOLDER);
      folder.addMixin(NodetypeConstant.EXO_HIDDENABLE);
      folder.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
      folder.setPermissions(Map.of(requester, REQUESTER_PERMISSIONS));
      session.save();
      return folder.getIdentifier();
    } finally {
      session.logout();
    }
  }

  /**
   * Makes the requester the owner of the folder of their request and lets it
   * read its project folder's list. The steps already made are skipped, so it
   * finishes a creation that stopped.
   *
   * @param folderId the request folder's identifier
   * @param requester the requester's user name
   */
  public void finishRequestFolder(String folderId, String requester) throws RepositoryException {
    Session session = getSystemSession();
    try {
      ExtendedNode folder = getNode(session, folderId);
      if (isOwnedByPlatform(folder)) {
        writeOwnList(session, folder, Map.of(requester, REQUESTER_PERMISSIONS));
        removeMixin(session, folder, NodetypeConstant.EXO_OWNEABLE);
        takeOwnership(folderId, requester);
      }
    } finally {
      session.logout();
    }
    removeMixin(folderId, NodetypeConstant.EXO_PRIVILEGEABLE, "/");
  }

  /**
   * Moves the folder of a request into another project's folder, whose list it
   * then reads.
   *
   * @param folderId the request folder's identifier
   * @param projectFolderId the identifier of the target project's folder
   * @param taskId the request's task id
   * @return false when it is already there
   */
  public boolean moveRequestFolder(String folderId, String projectFolderId, long taskId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      ExtendedNode folder = getNode(session, folderId);
      ExtendedNode projectFolder = getNode(session, projectFolderId);
      if (((ExtendedNode) folder.getParent()).getIdentifier().equals(projectFolderId)) {
        return false;
      }
      String name = String.valueOf(taskId);
      if (projectFolder.hasNode(name)) {
        renameAside(session, (ExtendedNode) projectFolder.getNode(name), name);
      }
      session.getWorkspace().move(folder.getPath(), projectFolder.getPath() + "/" + name);
      return true;
    } finally {
      session.logout();
    }
  }

  /**
   * Moves or copies a file into the folder of a request, under the first name
   * free there, hidden as its folder is, and lets it read the folder's list.
   *
   * @param fileId the file's identifier
   * @param folderId the request folder's identifier
   * @param copy true to copy it, its original left untouched
   * @return the identifier of the file in the folder
   */
  public String placeFile(String fileId, String folderId, boolean copy) throws RepositoryException {
    String placedId = copy ? copyFile(fileId, folderId, null) : moveFile(fileId, folderId);
    putBackOnInheritance(placedId);
    return placedId;
  }

  /**
   * Moves a file into a folder, under the first name free there, hidden as its
   * folder is. Its own access list and owner stay.
   *
   * @param fileId the file's identifier
   * @param folderId the folder's identifier
   * @return the file's identifier
   */
  public String moveFile(String fileId, String folderId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      ExtendedNode file = getNode(session, fileId);
      if (((ExtendedNode) file.getParent()).getIdentifier().equals(folderId)) {
        return fileId;
      }
      String path = file.getPath();
      ExtendedNode moved = placeUnderFreeName(session,
                                              folderId,
                                              file.getName(),
                                              target -> session.getWorkspace().move(path, target));
      hide(moved);
      session.save();
      return moved.getIdentifier();
    } finally {
      session.logout();
    }
  }

  /**
   * Copies a file into a folder, under the first name free there, hidden as its
   * folder is. A copy that can't be finished is removed.
   *
   * @param fileId the file's identifier
   * @param folderId the folder's identifier
   * @param titleSuffix what the copy's title ends with, before its extension,
   *          or null to keep the original's title
   * @return the copy's identifier
   */
  public String copyFile(String fileId, String folderId, String titleSuffix) throws RepositoryException {
    Session session = getSystemSession();
    try {
      ExtendedNode file = getNode(session, fileId);
      String path = file.getPath();
      ExtendedNode copy = placeUnderFreeName(session,
                                             folderId,
                                             file.getName(),
                                             target -> session.getWorkspace().copy(path, target));
      String copyId = copy.getIdentifier();
      try {
        hide(copy);
        if (titleSuffix != null) {
          renameCopy(copy, file.getName(), titleSuffix);
        }
        session.save();
      } catch (RepositoryException e) {
        removeFile(copyId);
        throw e;
      }
      return copyId;
    } finally {
      session.logout();
    }
  }

  /**
   * Removes a copy this storage made.
   *
   * @param fileId the copy's identifier
   */
  public void removeFile(String fileId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      getNode(session, fileId).remove();
      session.save();
    } catch (ItemNotFoundException e) {
      LOG.debug("The file {} no longer exists", fileId);
    } finally {
      session.logout();
    }
  }

  /**
   * Removes the list and the owner that a node below a request folder, and each
   * node below it, holds of its own: the list first, so that what remains after
   * a stop is never the share. A node moved out meanwhile keeps its own.
   *
   * @param nodeId the node's identifier
   */
  public void putBackOnInheritance(String nodeId) throws RepositoryException {
    String path = getPath(nodeId);
    if (path != null) {
      putBackOnInheritance(nodeId, path.substring(0, path.lastIndexOf('/') + 1));
    }
  }

  /**
   * Does the same for each node below a request folder, the folder left as it
   * is.
   *
   * @param nodeId the folder's identifier
   */
  public void putChildrenBackOnInheritance(String nodeId) throws RepositoryException {
    String path = getPath(nodeId);
    if (path != null) {
      putChildrenBackOnInheritance(nodeId, path + "/");
    }
  }

  /**
   * Puts back the nodes that were renamed to free the path of a request's
   * folder. Their owner goes first: at that level, what remains after a stop is
   * found again by its list only.
   *
   * @param projectFolderId the identifier of the project's folder
   * @param taskId the request's task id
   */
  public void putNodesAsideBackOnInheritance(String projectFolderId, long taskId) throws RepositoryException {
    for (String nodeId : getNodesAside(projectFolderId, taskId)) {
      putBranchBackOnInheritance(nodeId, projectFolderId);
    }
  }

  /**
   * Puts back a node right under the folder of a project that is no request's
   * folder, then each node below it.
   *
   * @param nodeId the node's identifier
   * @param projectFolderId the identifier of the project's folder
   */
  public void putBranchBackOnInheritance(String nodeId, String projectFolderId) throws RepositoryException {
    putChildBackOnInheritance(nodeId, projectFolderId);
    putChildrenBackOnInheritance(nodeId, getPath(projectFolderId) + "/");
  }

  /**
   * Removes the lists and the owners that the nodes below the request folders
   * of a project hold of their own: a list gives the node to whom the project
   * doesn't, and a node belongs to whoever added it, who holds every right on
   * it. The lists go first, so that what remains after a stop is never the
   * share. The request folders, one level up, keep their requesters.
   *
   * @param projectFolderId the identifier of the project's folder
   */
  public void removeOwnAccessBelowRequestFolders(String projectFolderId) throws RepositoryException {
    String projectPath = getPath(projectFolderId);
    if (projectPath == null) {
      return;
    }
    for (String mixin : List.of(NodetypeConstant.EXO_PRIVILEGEABLE, NodetypeConstant.EXO_OWNEABLE)) {
      for (String nodeId : findNodes(mixin, projectPath + "/%/%")) {
        removeMixin(nodeId, mixin, projectPath + "/");
      }
    }
  }

  /**
   * Finds the nodes right under the folder of a project that hold an access
   * list of their own, its request folders among them.
   *
   * @param projectFolderId the identifier of the project's folder
   * @return their identifiers, none when the folder no longer exists
   */
  public List<String> getChildrenWithOwnList(String projectFolderId) throws RepositoryException {
    List<String> nodeIds = new ArrayList<>();
    Session session = getSystemSession();
    try {
      NodeIterator children = getNode(session, projectFolderId).getNodes();
      while (children.hasNext()) {
        ExtendedNode child = (ExtendedNode) children.nextNode();
        if (child.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
          nodeIds.add(child.getIdentifier());
        }
      }
      return nodeIds;
    } catch (ItemNotFoundException e) {
      return List.of();
    } finally {
      session.logout();
    }
  }

  /**
   * Removes the list a node right under the folder of a project holds of its
   * own, whose owner stays.
   *
   * @param nodeId the node's identifier
   * @param projectFolderId the identifier of the project's folder
   */
  public void removeOwnList(String nodeId, String projectFolderId) throws RepositoryException {
    removeMixin(nodeId, NodetypeConstant.EXO_PRIVILEGEABLE, getPath(projectFolderId) + "/");
  }

  /**
   * Puts back a node right under the folder of a project that is no request's
   * folder. Its owner goes first: at that level, what remains after a stop is
   * found again by its list only.
   *
   * @param nodeId the node's identifier
   * @param projectFolderId the identifier of the project's folder
   */
  public void putChildBackOnInheritance(String nodeId, String projectFolderId) throws RepositoryException {
    String projectPath = getPath(projectFolderId) + "/";
    removeMixin(nodeId, NodetypeConstant.EXO_OWNEABLE, projectPath);
    removeMixin(nodeId, NodetypeConstant.EXO_PRIVILEGEABLE, projectPath);
  }

  /**
   * Tells, from its names only, whether a path may go through the folder of a
   * project. A user can rename that folder or the one that holds it: until it is
   * put back, the ids in the other names tell it. A project's folder that is
   * itself renamed isn't told by its own path: its list is written again when
   * it is put back.
   *
   * @param path the path of a node
   * @return false when it goes through none
   */
  public static boolean mayBeInProjectFolder(String path) {
    return !getProjectFolderEnds(path).isEmpty();
  }

  /**
   * Finds the nodes a path goes through that may be a project's folder, without
   * telling whether they are one. One that is no longer there is left out, but
   * where Processes makes them: any other folder may have a number for a name.
   *
   * @param workspace the workspace of the path
   * @param path the path of a node, which may no longer be there
   * @return their identifiers, none for a path that lies in no such folder
   * @throws PathNotFoundException when one that lies where Processes makes them
   *           is no longer there
   */
  public List<String> getPossibleProjectFolders(String workspace, String path) throws RepositoryException {
    List<Integer> ends = getProjectFolderEnds(path);
    if (ends.isEmpty() || !getWorkspace().equals(workspace)) {
      return List.of();
    }
    List<String> nodeIds = new ArrayList<>();
    Session session = getSystemSession();
    try {
      for (int end : ends) {
        String nodePath = path.substring(0, end);
        ExtendedNode node = isInRequestsFolder(nodePath) ? (ExtendedNode) session.getItem(nodePath) : findNode(session, nodePath);
        if (node != null) {
          nodeIds.add(node.getIdentifier());
        }
      }
      return nodeIds;
    } finally {
      session.logout();
    }
  }

  /**
   * Finds the folders that paths go through and that may be a project's, each
   * read once, without telling whether they are one.
   *
   * @param paths nodes' paths in the workspace of the drives
   * @return the identifier of each one that is still there, by its path
   */
  public Map<String, String> getPossibleProjectFolders(Collection<String> paths) throws RepositoryException {
    Map<String, String> folderIds = new HashMap<>();
    Session session = getSystemSession();
    try {
      for (String folderPath : getPossibleProjectFolderPaths(paths)) {
        ExtendedNode folder = findNode(session, folderPath);
        if (folder != null) {
          folderIds.put(folderPath, folder.getIdentifier());
        }
      }
      return folderIds;
    } finally {
      session.logout();
    }
  }

  /**
   * @param paths nodes' paths
   * @return the path of each folder they go through that may be a project's, or
   *         a request's, from its names only
   */
  public static Set<String> getPossibleProjectFolderPaths(Collection<String> paths) {
    Set<String> folderPaths = new LinkedHashSet<>();
    for (String path : paths) {
      getProjectFolderEnds(path).forEach(end -> folderPaths.add(path.substring(0, end)));
    }
    return folderPaths;
  }

  /**
   * @param path a node's path
   * @param projectFolderPaths the paths of folders of projects
   * @return the path of the first of them that it goes through, with the node
   *         right under it, or null when it goes through none
   */
  public static String getNodeOfProject(String path, Set<String> projectFolderPaths) {
    return getProjectFolderEnds(path).stream()
                                     .filter(end -> projectFolderPaths.contains(path.substring(0, end)))
                                     .findFirst()
                                     .map(end -> end == path.length() ? path : path.substring(0, getNameEnd(path, end)))
                                     .orElse(null);
  }

  /**
   * Reads what a path goes through at each folder that may be a project's,
   * without telling whether it is one.
   *
   * @param path a node's path in the workspace of the drives
   * @return what is still there, from the root down
   */
  public List<ProjectNode> getProjectNodes(String path) throws RepositoryException {
    List<ProjectNode> nodes = new ArrayList<>();
    Session session = getSystemSession();
    try {
      for (int end : getProjectFolderEnds(path)) {
        String nodePath = path.substring(0, end == path.length() ? end : getNameEnd(path, end));
        ExtendedNode child = findNode(session, nodePath);
        if (child == null) {
          break;
        }
        String folderId = ((ExtendedNode) session.getItem(path.substring(0, end))).getIdentifier();
        if (end == path.length()) {
          nodes.add(new ProjectNode(folderId, null, null, false, null));
        } else {
          nodes.add(new ProjectNode(folderId,
                                    child.getIdentifier(),
                                    child.getName(),
                                    child.isNodeType(NodetypeConstant.NT_FOLDER),
                                    isOwnedByPlatform(child) ? null : child.getProperty(OWNER_PROPERTY).getString()));
        }
      }
      return nodes;
    } finally {
      session.logout();
    }
  }

  /**
   * @return where the path of each node that may be a project's folder ends: it
   *         lies in a folder named as the one that holds them, is named as they
   *         are, or holds a node named as a request's folder
   */
  private static List<Integer> getProjectFolderEnds(String path) {
    List<Integer> ends = new ArrayList<>();
    for (int start = path.indexOf('/'); start >= 0 && start < path.length() - 1; start = path.indexOf('/', start + 1)) {
      int end = getNameEnd(path, start);
      String name = path.substring(start + 1, end);
      boolean holdsId = end < path.length() && isId(path.substring(end + 1, getNameEnd(path, end)));
      if (isId(name) || NO_PROJECT_FOLDER.equals(name) || holdsId || isInRequestsFolder(path.substring(0, end))) {
        ends.add(end);
      }
    }
    return ends;
  }

  private static int getNameEnd(String path, int start) {
    int end = path.indexOf('/', start + 1);
    return end < 0 ? path.length() : end;
  }

  /** Several nodes of one name in a drive's root have an index after it */
  private static boolean isId(String name) {
    int index = name.indexOf('[');
    return NumberUtils.isDigits(index < 0 ? name : name.substring(0, index));
  }

  /**
   * @param folderName the name of a node
   * @return the id of the project or of the task whose folder has that very name,
   *         0 when it is no such name, as a number with a leading 0 is not
   */
  public static long getId(String folderName) {
    long id = NumberUtils.toLong(folderName);
    return id > 0 && String.valueOf(id).equals(folderName) ? id : 0;
  }

  private static boolean isInRequestsFolder(String path) {
    return path.substring(0, path.lastIndexOf('/')).endsWith("/" + REQUESTS_FOLDER);
  }

  private static String getProjectFolderPath(ProjectDrive drive, long projectId) {
    return drive.rootPath() + "/" + REQUESTS_FOLDER + "/" + getProjectFolderName(projectId);
  }

  /**
   * @param folderName the name of a node
   * @return the id of the project whose folder has that name, 0 for the folder of
   *         the requests with no project, or null when it is no such name
   */
  public static Long getProjectId(String folderName) {
    if (NO_PROJECT_FOLDER.equals(folderName)) {
      return 0L;
    }
    long projectId = getId(folderName);
    return projectId > 0 ? projectId : null;
  }

  private static String getProjectFolderName(long projectId) {
    return projectId > 0 ? String.valueOf(projectId) : NO_PROJECT_FOLDER;
  }

  private List<String> findNodes(String nodeType, String pathPattern) throws RepositoryException {
    return findNodesBy(nodeType, "jcr:path LIKE '" + pathPattern.replace("'", "''") + "'");
  }

  private List<String> findNodesBy(String nodeType, String condition) throws RepositoryException {
    List<String> nodeIds = new ArrayList<>();
    Session session = getSystemSession();
    try {
      String statement = "SELECT * FROM " + nodeType + " WHERE " + condition;
      NodeIterator nodes = session.getWorkspace().getQueryManager().createQuery(statement, Query.SQL).execute().getNodes();
      while (nodes.hasNext()) {
        nodeIds.add(((ExtendedNode) nodes.nextNode()).getIdentifier());
      }
      return nodeIds;
    } finally {
      session.logout();
    }
  }

  private void putBackOnInheritance(String nodeId, String parentPath) throws RepositoryException {
    removeMixin(nodeId, NodetypeConstant.EXO_PRIVILEGEABLE, parentPath);
    removeMixin(nodeId, NodetypeConstant.EXO_OWNEABLE, parentPath);
    putChildrenBackOnInheritance(nodeId, parentPath);
  }

  private void putChildrenBackOnInheritance(String nodeId, String parentPath) throws RepositoryException {
    Set<String> childIds = new HashSet<>();
    Session session = getSystemSession();
    try {
      NodeIterator children = getNode(session, nodeId).getNodes();
      while (children.hasNext()) {
        childIds.add(((ExtendedNode) children.nextNode()).getIdentifier());
      }
    } catch (ItemNotFoundException e) {
      LOG.debug("The node {} no longer exists", nodeId);
    } finally {
      session.logout();
    }
    for (String childId : childIds) {
      putBackOnInheritance(childId, parentPath);
    }
  }

  /**
   * @param fileId a file's identifier
   * @param draftId a request draft's id
   * @return the path of the folder that holds the drafts' folder the file lies
   *         in, null when the file lies elsewhere or no longer exists
   */
  public String getDraftFolderRoot(String fileId, long draftId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      Node folder = getNode(session, fileId).getParent();
      if (folder.getDepth() < 2 || !folder.getName().equals(String.valueOf(draftId))
          || !folder.getParent().getName().equals(DRAFTS_FOLDER)) {
        return null;
      }
      return folder.getParent().getParent().getPath();
    } catch (ItemNotFoundException e) {
      return null;
    } finally {
      session.logout();
    }
  }

  /**
   * Finds the folder of a draft's files, made when missing. A node that is no
   * folder is renamed first.
   *
   * @param rootPath the path of the drive's root
   * @param draftId the draft's id
   * @return the folder's identifier
   */
  public String getOrCreateDraftFolder(String rootPath, long draftId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      ExtendedNode drafts = getOrAddHiddenFolder(session, rootPath, DRAFTS_FOLDER);
      if (!isOwnedByPlatform(drafts)) {
        // A node with no owner takes its nearest ancestor's
        removeMixin(session, drafts, NodetypeConstant.EXO_OWNEABLE);
      }
      return getOrAddHiddenFolder(session, drafts.getPath(), String.valueOf(draftId)).getIdentifier();
    } finally {
      session.logout();
    }
  }

  /**
   * Removes a draft's folder once it holds nothing.
   *
   * @param rootPath the path of the root of the drive that holds it
   * @param draftId the draft's id
   */
  public void removeEmptyDraftFolder(String rootPath, long draftId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      String path = rootPath + "/" + DRAFTS_FOLDER + "/" + draftId;
      ExtendedNode folder = findNode(session, path);
      if (folder != null && !folder.hasNodes()) {
        folder.remove();
        session.save();
      }
    } finally {
      session.logout();
    }
  }

  /**
   * @param nodeId a node's identifier
   * @return its path, null when it no longer exists
   */
  public String getPath(String nodeId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      return getNode(session, nodeId).getPath();
    } catch (ItemNotFoundException e) {
      return null;
    } finally {
      session.logout();
    }
  }

  /**
   * @param nodeId a node's identifier
   * @return the identifier of the node that holds it
   */
  public String getParentId(String nodeId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      return ((ExtendedNode) getNode(session, nodeId).getParent()).getIdentifier();
    } finally {
      session.logout();
    }
  }

  /**
   * Finds the folder of a request that has none recorded, by its name; one a
   * member made for themselves isn't it.
   *
   * @param projectFolderId the identifier of the project's folder
   * @param taskId the request's task id
   * @param requester the requester's user name
   * @return the folder's identifier, or null
   */
  public String findRequestFolder(String projectFolderId, long taskId, String requester) throws RepositoryException {
    Session session = getSystemSession();
    try {
      ExtendedNode projectFolder = getNode(session, projectFolderId);
      if (!projectFolder.hasNode(String.valueOf(taskId))) {
        return null;
      }
      ExtendedNode folder = (ExtendedNode) projectFolder.getNode(String.valueOf(taskId));
      return isFolderOf(folder, requester) ? folder.getIdentifier() : null;
    } catch (ItemNotFoundException e) {
      return null;
    } finally {
      session.logout();
    }
  }

  /**
   * Finds the folder of a request made before the project folders. The folder
   * that holds it is not Processes' only: one a member made is left out.
   *
   * @param legacyFolder the path such a folder has
   * @return its identifier, or null
   */
  public String findLegacyFolder(String legacyFolder) throws RepositoryException {
    Session session = getSystemSession();
    try {
      ExtendedNode folder = findNode(session, legacyFolder);
      return folder != null && folder.isNodeType(NodetypeConstant.NT_FOLDER) && isOwnedByPlatform(folder) ? folder.getIdentifier() : null;
    } finally {
      session.logout();
    }
  }

  /**
   * Lists a node and the folders below it: the requests' and the projects'
   * folders may be among them.
   *
   * @param nodeId the node's identifier
   * @return the identifiers, none when the node no longer exists
   */
  public List<String> getFoldersFrom(String nodeId) throws RepositoryException {
    List<String> nodeIds = new ArrayList<>();
    Session session = getSystemSession();
    try {
      addFolders(getNode(session, nodeId), nodeIds);
      return nodeIds;
    } catch (ItemNotFoundException e) {
      return List.of();
    } finally {
      session.logout();
    }
  }

  /**
   * Lists a request's folder, the folders and the files below it: what a
   * document can be shared by.
   *
   * @param folderId the folder's identifier
   * @return the identifiers, none when the folder no longer exists
   */
  public List<String> getDocumentsFrom(String folderId) throws RepositoryException {
    List<String> nodeIds = new ArrayList<>();
    Session session = getSystemSession();
    try {
      addDocuments(getNode(session, folderId), nodeIds);
      return nodeIds;
    } catch (ItemNotFoundException e) {
      return List.of();
    } finally {
      session.logout();
    }
  }

  /**
   * @param targetId the identifier of a file or of a folder
   * @return the identifiers of the shortcuts that lead to it, in any drive
   */
  public List<String> findShortcuts(String targetId) throws RepositoryException {
    return findNodesBy(NodetypeConstant.EXO_SYMLINK, "exo:uuid = '" + targetId + "'");
  }

  /**
   * Removes a shortcut, what it leads to being left untouched. One already gone
   * is not an error.
   *
   * @param shortcutId the shortcut's identifier
   */
  public void removeShortcut(String shortcutId) throws RepositoryException {
    Session session = getSystemSession();
    try {
      getNode(session, shortcutId).remove();
      session.save();
    } catch (ItemNotFoundException e) {
      LOG.debug("The shortcut {} no longer exists", shortcutId);
    } finally {
      session.logout();
    }
  }

  /**
   * @param nodeId a node's identifier
   * @return the identifiers of the nodes that hold it, none when it no longer
   *         exists
   */
  public List<String> getAncestors(String nodeId) throws RepositoryException {
    List<String> nodeIds = new ArrayList<>();
    Session session = getSystemSession();
    try {
      Node ancestor = getNode(session, nodeId);
      while (ancestor.getDepth() > 0) {
        ancestor = ancestor.getParent();
        nodeIds.add(((ExtendedNode) ancestor).getIdentifier());
      }
      return nodeIds;
    } catch (ItemNotFoundException e) {
      return List.of();
    } finally {
      session.logout();
    }
  }

  private void addDocuments(Node node, List<String> nodeIds) throws RepositoryException {
    nodeIds.add(((ExtendedNode) node).getIdentifier());
    NodeIterator children = node.getNodes();
    while (children.hasNext()) {
      Node child = children.nextNode();
      if (!child.isNodeType(NodetypeConstant.NT_RESOURCE)) {
        addDocuments(child, nodeIds);
      }
    }
  }

  private void addFolders(Node node, List<String> nodeIds) throws RepositoryException {
    nodeIds.add(((ExtendedNode) node).getIdentifier());
    NodeIterator children = node.getNodes();
    while (children.hasNext()) {
      Node child = children.nextNode();
      if (child.isNodeType(NodetypeConstant.NT_FOLDER) || child.isNodeType(NodetypeConstant.NT_UNSTRUCTURED)) {
        addFolders(child, nodeIds);
      }
    }
  }

  /**
   * Lists the nodes that were renamed to free the path of a request's folder.
   *
   * @param projectFolderId the identifier of the project's folder
   * @param taskId the request's task id
   * @return their identifiers
   */
  public List<String> getNodesAside(String projectFolderId, long taskId) throws RepositoryException {
    List<String> nodeIds = new ArrayList<>();
    Session session = getSystemSession();
    try {
      NodeIterator nodes = getNode(session, projectFolderId).getNodes(taskId + "-*");
      while (nodes.hasNext()) {
        nodeIds.add(((ExtendedNode) nodes.nextNode()).getIdentifier());
      }
      return nodeIds;
    } finally {
      session.logout();
    }
  }

  /**
   * Moves or copies to the first free name, tried again when another writer
   * takes it meanwhile.
   */
  private ExtendedNode placeUnderFreeName(Session session,
                                          String folderId,
                                          String name,
                                          RepositoryWrite write) throws RepositoryException {
    for (int attempt = 1;; attempt++) {
      ExtendedNode folder = getNode(session, folderId);
      String path = folder.getPath() + "/" + getFreeName(folder, name);
      try {
        write.writeTo(path);
        return (ExtendedNode) session.getItem(path);
      } catch (ItemExistsException e) {
        if (attempt == MAX_READS) {
          throw e;
        }
        session.refresh(false);
      }
    }
  }

  private void hide(Node node) throws RepositoryException {
    if (node.canAddMixin(NodetypeConstant.EXO_HIDDENABLE)) {
      node.addMixin(NodetypeConstant.EXO_HIDDENABLE);
    }
  }

  private ExtendedNode getOrAddHiddenFolder(Session session, String parentPath, String name) throws RepositoryException {
    ExtendedNode folder = getFolderAt(session, parentPath, name);
    if (folder != null) {
      return folder;
    }
    try {
      folder = (ExtendedNode) ((Node) session.getItem(parentPath)).addNode(name, NodetypeConstant.NT_FOLDER);
      hide(folder);
      session.save();
      return folder;
    } catch (RepositoryException e) {
      session.refresh(false);
      return waitForFolder(session, parentPath, name, e);
    }
  }

  private void renameCopy(Node copy, String name, String suffix) throws RepositoryException {
    int extensionIndex = name.lastIndexOf('.');
    String title = extensionIndex < 0 ? name + suffix : name.substring(0, extensionIndex) + suffix + name.substring(extensionIndex);
    for (String property : new String[] { NodetypeConstant.EXO_TITLE, NodetypeConstant.EXO_NAME }) {
      if (copy.hasProperty(property)) {
        copy.setProperty(property, title);
      }
    }
  }

  private ExtendedNode getOrAddRequestsFolder(Session session, ProjectDrive drive) throws RepositoryException {
    ExtendedNode requests = getFolderAt(session, drive.rootPath(), REQUESTS_FOLDER);
    if (requests == null) {
      addRequestsFolder(session, drive.rootPath());
      return getFolderAt(session, drive.rootPath(), REQUESTS_FOLDER);
    }
    if (!isOwnedByPlatform(requests)) {
      giveBackToPlatform(session, requests);
    }
    return requests;
  }

  private void addRequestsFolder(Session session, String rootPath) throws RepositoryException {
    Node root = (Node) session.getItem(rootPath);
    ExtendedNode added = (ExtendedNode) root.addNode(REQUESTS_FOLDER, NodetypeConstant.NT_FOLDER);
    added.addMixin(NodetypeConstant.EXO_HIDDENABLE);
    try {
      session.save();
    } catch (RepositoryException e) {
      session.refresh(false);
      waitForFolder(session, rootPath, REQUESTS_FOLDER, e);
      return;
    }
    // A drive's root allows two children of one name: the second one leaves
    if (added.getIndex() > 1) {
      added.remove();
      session.save();
    } else {
      removeMixin(session, added, NodetypeConstant.EXO_OWNEABLE);
    }
  }

  private String addProjectFolder(Session session, ExtendedNode requests, String name) throws RepositoryException {
    String requestsPath = requests.getPath();
    ExtendedNode folder;
    try {
      folder = (ExtendedNode) requests.addNode(name, NodetypeConstant.NT_FOLDER);
      folder.addMixin(NodetypeConstant.EXO_HIDDENABLE);
      folder.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
      folder.setPermissions(getFixedPermissions());
      session.save();
    } catch (RepositoryException e) {
      session.refresh(false);
      return waitForFolder(session, requestsPath, name, e).getIdentifier();
    }
    removeMixin(session, folder, NodetypeConstant.EXO_OWNEABLE);
    return folder.getIdentifier();
  }

  /**
   * Reads the folder another writer has just added: its save publishes it to
   * the workspace's cache after its database commit only. How a database refuses
   * the second writer varies, up to an error that doesn't tell why.
   *
   * @param refusal thrown when no other writer has added the folder
   */
  private ExtendedNode waitForFolder(Session session,
                                     String parentPath,
                                     String name,
                                     RepositoryException refusal) throws RepositoryException {
    for (int read = 1; read <= MAX_READS; read++) {
      ExtendedNode folder = getFolderAt(session, parentPath, name);
      if (folder != null) {
        LOG.debug("The folder {}/{} was made by another writer", parentPath, name, refusal);
        return folder;
      }
      try {
        Thread.sleep(READ_DELAY_MS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        break;
      }
      session.refresh(false);
    }
    throw refusal;
  }

  /**
   * @return the folder at that path, or null when there is none; a node that is
   *         no folder is renamed first
   */
  private ExtendedNode getFolderAt(Session session, String parentPath, String name) throws RepositoryException {
    Node parent = (Node) session.getItem(parentPath);
    if (!parent.hasNode(name)) {
      return null;
    }
    ExtendedNode node = (ExtendedNode) parent.getNode(name);
    if (!node.isNodeType(NodetypeConstant.NT_FOLDER)) {
      renameAside(session, node, name);
      return null;
    }
    return node;
  }

  /**
   * Frees the name of a node, which stays in its folder under the first free
   * {@code <name>-<its identifier>} name.
   */
  private void renameAside(Session session, ExtendedNode node, String name) throws RepositoryException {
    Node parent = node.getParent();
    String aside = name + "-" + node.getIdentifier();
    String freeName = aside;
    for (int i = 1; parent.hasNode(freeName); i++) {
      freeName = aside + "-" + i;
    }
    String path = node.getPath();
    session.getWorkspace().move(path, parent.getPath() + "/" + freeName);
    session.refresh(false);
    LOG.warn("The node {} was not made by the processes: renamed to {}", path, freeName);
  }

  private String getFreeName(Node folder, String name) throws RepositoryException {
    int extensionIndex = name.lastIndexOf('.');
    String base = extensionIndex > 0 ? name.substring(0, extensionIndex) : name;
    String extension = extensionIndex > 0 ? name.substring(extensionIndex) : "";
    String freeName = name;
    for (int i = 1; folder.hasNode(freeName); i++) {
      freeName = base + " (" + i + ")" + extension;
    }
    return freeName;
  }

  private void giveBackToPlatform(Session session, ExtendedNode folder) throws RepositoryException {
    LOG.warn("The folder {} was not made by the processes: its owner is removed and its access list written again", folder.getPath());
    removeMixin(session, folder, NodetypeConstant.EXO_OWNEABLE);
    writeOwnList(session, folder, getFixedPermissions());
  }

  private void takeOwnership(String folderId, String requester) throws RepositoryException {
    ConversationState callerState = ConversationState.getCurrent();
    try {
      ConversationState.setCurrent(new ConversationState(authenticator.createIdentity(requester)));
      Session session = getRepository().login(getWorkspace());
      try {
        getNode(session, folderId).addMixin(NodetypeConstant.EXO_OWNEABLE);
        session.save();
      } finally {
        session.logout();
      }
    } catch (RepositoryException e) {
      throw e;
    } catch (Exception e) {
      throw new RepositoryException("The identity of " + requester + " can't be read", e);
    } finally {
      ConversationState.setCurrent(callerState);
    }
  }

  private void writeOwnList(Session session, ExtendedNode node, Map<String, String[]> permissions) throws RepositoryException {
    if (hasOwnList(node, permissions)) {
      return;
    }
    if (!node.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
      node.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
    }
    node.setPermissions(permissions);
    session.save();
  }

  private void removeMixin(String nodeId, String mixin, String parentPath) throws RepositoryException {
    Session session = getSystemSession();
    try {
      ExtendedNode node = getNode(session, nodeId);
      if (node.getPath().startsWith(parentPath)) {
        removeMixin(session, node, mixin);
      }
    } catch (ItemNotFoundException e) {
      LOG.debug("The node {} no longer exists", nodeId);
    } finally {
      session.logout();
    }
  }

  /**
   * Removes a mixin in a save of its own; a document kept checked in is checked
   * out for it, then checked in again.
   */
  private void removeMixin(Session session, ExtendedNode node, String mixin) throws RepositoryException {
    if (Arrays.stream(node.getMixinNodeTypes()).noneMatch(type -> type.getName().equals(mixin))) {
      return;
    }
    Node checkedIn = node.isCheckedOut() ? null : getVersionableAncestor(node);
    if (checkedIn != null) {
      checkedIn.checkout();
    }
    try {
      node.removeMixin(mixin);
      session.save();
    } finally {
      if (checkedIn != null) {
        session.refresh(false);
        checkedIn.checkin();
      }
    }
  }

  private Node getVersionableAncestor(Node node) throws RepositoryException {
    Node ancestor = node;
    while (!ancestor.isNodeType(VERSIONABLE)) {
      ancestor = ancestor.getParent();
    }
    return ancestor;
  }

  /**
   * @return false for a folder another member made, who owns it
   */
  private boolean isFolderOf(ExtendedNode node, String requester) throws RepositoryException {
    return node.isNodeType(NodetypeConstant.NT_FOLDER)
        && (isOwnedByPlatform(node) || requester.equals(node.getProperty(OWNER_PROPERTY).getString()));
  }

  private boolean isOwnedByPlatform(ExtendedNode node) throws RepositoryException {
    return !node.hasProperty(OWNER_PROPERTY)
        || StringUtils.equals(IdentityConstants.SYSTEM, node.getProperty(OWNER_PROPERTY).getString());
  }

  private boolean hasOwnList(ExtendedNode node, Map<String, String[]> permissions) throws RepositoryException {
    if (!node.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
      return false;
    }
    Map<String, Set<String>> ownList = new HashMap<>();
    for (AccessControlEntry entry : node.getACL().getPermissionEntries()) {
      ownList.computeIfAbsent(entry.getIdentity(), key -> new HashSet<>()).add(entry.getPermission());
    }
    Map<String, Set<String>> expected = new HashMap<>();
    permissions.forEach((identity, rights) -> expected.put(identity, Set.of(rights)));
    return ownList.equals(expected);
  }

  private boolean exists(Session session, String nodeId) throws RepositoryException {
    try {
      return getNode(session, nodeId) != null;
    } catch (ItemNotFoundException e) {
      return false;
    }
  }

  private ExtendedNode getNode(Session session, String nodeId) throws RepositoryException {
    return (ExtendedNode) ((ExtendedSession) session).getNodeByIdentifier(nodeId);
  }

  /**
   * Session#itemExists answers false for a read that fails too: a node that
   * isn't there is told here from one that can't be read.
   *
   * @return the node, or null when there is none at that path
   */
  private static ExtendedNode findNode(Session session, String path) throws RepositoryException {
    try {
      return (ExtendedNode) session.getItem(path);
    } catch (PathNotFoundException e) {
      LOG.debug("There is no node at {}", path, e);
      return null;
    }
  }

  private Session getSystemSession() throws RepositoryException {
    return getRepository().getSystemSession(getWorkspace());
  }

  private String getWorkspace() throws RepositoryException {
    return getRepository().getConfiguration().getDefaultWorkspaceName();
  }

  private ManageableRepository getRepository() throws RepositoryException {
    return repositoryService.getCurrentRepository();
  }

}
