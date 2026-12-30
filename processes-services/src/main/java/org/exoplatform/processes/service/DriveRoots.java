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

import org.exoplatform.processes.storage.ProjectDrive;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.social.core.space.spi.SpaceService;

/**
 * Tells the root of a drive from a folder that only has the look of one.
 */
class DriveRoots {

  private static final Log         LOG                = ExoLogger.getLogger(DriveRoots.class);

  private static final String      GROUP_ID_PARAMETER = "${groupId}";

  private static final String      PRIVATE_FOLDER     = "/Private";

  private static final String      PUBLIC_FOLDER      = "/Public";

  private final ManageDriveService manageDriveService;

  private final SpaceService       spaceService;

  DriveRoots(ManageDriveService manageDriveService, SpaceService spaceService) {
    this.manageDriveService = manageDriveService;
    this.spaceService = spaceService;
  }

  /**
   * Looks from the outermost folder: a member's folder inside a drive may have
   * the look of a user's one.
   *
   * @param path the path of a node
   * @return the drive of an existing space that holds it, or the Public folder of
   *         the user whose Public or Private folder does, or null when none does
   */
  ProjectDrive findDrive(String path) throws Exception {
    for (int end = path.indexOf('/', 1); end > 0; end = path.indexOf('/', end + 1)) {
      String root = path.substring(0, end);
      if (isSpaceDrive(root)) {
        return new ProjectDrive(manageDriveService.getGroupDrive(getDriveGroupId(root)).getName(), root);
      }
      if (root.endsWith(PUBLIC_FOLDER) || root.endsWith(PRIVATE_FOLDER)) {
        String user = getFolderUser(root);
        DriveData drive = manageDriveService.getUserDrive(user);
        ProjectDrive publicDrive = drive == null ? null : getPublicDrive(user, drive);
        if (publicDrive != null && (publicDrive.rootPath().equals(root) || drive.getHomePath().equals(root))) {
          return publicDrive;
        }
      }
    }
    return null;
  }

  /**
   * @param name the name of a project's drive, as {@link ProjectDrive} has it,
   *          its space or its user still existing
   * @return the drive, or null when the platform has none of that name
   */
  ProjectDrive getDrive(String name) throws Exception {
    int userIndex = name.lastIndexOf('/') + 1;
    if (userIndex > 0) {
      String user = name.substring(userIndex);
      DriveData drive = manageDriveService.getUserDrive(user);
      return drive == null ? null : getPublicDrive(user, drive);
    }
    DriveData drive = manageDriveService.getDriveByName(name);
    return drive == null ? null : new ProjectDrive(name, drive.getHomePath());
  }

  static ProjectDrive getPublicDrive(String user, DriveData drive) {
    // A personal drive has one name for every user
    return new ProjectDrive(drive.getName() + "/" + user, drive.getHomePath().replace(PRIVATE_FOLDER, PUBLIC_FOLDER));
  }

  /**
   * @return true when the path is the root of the drive of an existing space
   */
  boolean isSpaceDrive(String path) {
    String groupId = getDriveGroupId(path);
    return groupId != null && spaceService.getSpaceByGroupId(groupId) != null;
  }

  /**
   * @return true when the path is a user's Public folder
   */
  boolean isPublicFolder(String path) {
    if (!path.endsWith(PUBLIC_FOLDER)) {
      return false;
    }
    String user = getFolderUser(path);
    try {
      DriveData drive = manageDriveService.getUserDrive(user);
      return drive != null && getPublicDrive(user, drive).rootPath().equals(path);
    } catch (Exception e) {
      LOG.warn("Can't get the drive of the user {}", user, e);
      return false;
    }
  }

  private static String getFolderUser(String path) {
    String userPath = path.substring(0, path.lastIndexOf('/'));
    return userPath.substring(userPath.lastIndexOf('/') + 1);
  }

  /**
   * @return the group of the drive whose home path the group drive template
   *         gives this path, null when the template gives it no group
   */
  private String getDriveGroupId(String path) {
    DriveData template = manageDriveService.getGroupDriveTemplate();
    String templatePath = template == null ? null : template.getHomePath();
    int index = templatePath == null ? -1 : templatePath.indexOf(GROUP_ID_PARAMETER);
    if (index < 0) {
      return null;
    }
    String prefix = templatePath.substring(0, index);
    String suffix = templatePath.substring(index + GROUP_ID_PARAMETER.length());
    if (path.length() <= prefix.length() + suffix.length() || !path.startsWith(prefix) || !path.endsWith(suffix)) {
      return null;
    }
    return path.substring(prefix.length(), path.length() - suffix.length());
  }

}
