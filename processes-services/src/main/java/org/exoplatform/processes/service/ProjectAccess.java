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

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;

import org.exoplatform.processes.storage.RequestFolderStorage;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.Identity;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.task.dto.ProjectDto;

/**
 * Builds the access list of the files of a task project's requests.
 */
class ProjectAccess {

  private static final Log    LOG = ExoLogger.getLogger(ProjectAccess.class);

  private final Authenticator authenticator;

  private final boolean       failing;

  /**
   * @param authenticator reads the memberships of the users
   * @param failing true to fail when they can't be read, for a caller that
   *          tries again; false to give such a user no right
   */
  ProjectAccess(Authenticator authenticator, boolean failing) {
    this.authenticator = authenticator;
    this.failing = failing;
  }

  /**
   * Grants every right to the platform's administrators, the processes group,
   * the project's managers and the redactors of its space, or its members when
   * it has none, and the read to the project's participants. A user named by id
   * whose rights the project withdraws, having left its space, gets no entry.
   *
   * @param project the project, or null for none
   * @param space the project's space, or null when it has none
   * @return the entries, that the caller may complete
   */
  Map<String, String[]> getPermissions(ProjectDto project, Space space) {
    Map<String, String[]> permissions = RequestFolderStorage.getFixedPermissions();
    if (project != null) {
      Set<String> withdrawnUsers = getWithdrawnUsers(project);
      project.getParticipator()
             .stream()
             .filter(participator -> !withdrawnUsers.contains(participator))
             .forEach(participator -> permissions.put(participator, new String[] { PermissionType.READ }));
      project.getManager()
             .stream()
             .filter(manager -> !withdrawnUsers.contains(manager))
             .forEach(manager -> permissions.put(manager, PermissionType.ALL));
    }
    if (space != null) {
      // The space's own group, never the project's first participant, which
      // may be a user or absent in a project several processes share
      boolean hasRedactors = space.getRedactors() != null && space.getRedactors().length > 0;
      permissions.put((hasRedactors ? "redactor:" : "*:") + space.getGroupId(), PermissionType.ALL);
    }
    return permissions;
  }

  /**
   * @return the users the project names by id whose rights it withdraws, by
   *         its own rule ({@link ProjectDto#isMemberOfProjectSpaces}), none
   *         when its managers name no space
   */
  Set<String> getWithdrawnUsers(ProjectDto project) {
    return Stream.concat(project.getParticipator().stream(), project.getManager().stream())
                 .filter(ProjectAccess::isUser)
                 .filter(user -> !project.isMemberOfProjectSpaces(getDirectoryIdentity(user)))
                 .collect(Collectors.toSet());
  }

  static boolean isUser(String entry) {
    return StringUtils.isNotBlank(entry) && !entry.contains(":") && !entry.startsWith("/");
  }

  /**
   * @return the user's identity read from the directory, never from the
   *         identities kept for the connected users, which may still hold a
   *         membership the user has lost; null when it can't be read, unless
   *         that fails
   */
  private Identity getDirectoryIdentity(String username) {
    try {
      return authenticator.createIdentity(username);
    } catch (Exception e) {
      if (failing) {
        throw new IllegalStateException("The memberships of the user " + username + " can't be read", e);
      }
      LOG.warn("Can't read the memberships of the user {}", username, e);
      return null;
    }
  }

}
