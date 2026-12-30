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
package org.exoplatform.processes.entity;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.Table;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The folder that holds the request folders of a task project in a drive, and
 * their access list: one per drive that holds requests of the project.
 */
@Entity(name = "ProcessesProjectFolder")
@IdClass(ProjectFolderId.class)
@NamedQuery(name = "ProcessesProjectFolder.findByProjectId", query = "SELECT f FROM ProcessesProjectFolder f WHERE f.projectId = :projectId ORDER BY f.drive")
@NamedQuery(name = "ProcessesProjectFolder.findProjectIds", query = "SELECT DISTINCT f.projectId FROM ProcessesProjectFolder f WHERE f.projectId > 0 ORDER BY f.projectId DESC")
@NamedQuery(name = "ProcessesProjectFolder.findProjectIdsByDrive", query = "SELECT f.projectId FROM ProcessesProjectFolder f WHERE f.drive = :drive ORDER BY f.projectId")
@NamedQuery(name = "ProcessesProjectFolder.findByFolderIds", query = "SELECT f FROM ProcessesProjectFolder f WHERE f.folderId IN (:folderIds) ORDER BY f.projectId")
@NamedQuery(name = "ProcessesProjectFolder.replaceFolder", query = "UPDATE ProcessesProjectFolder f SET f.folderId = :folderId WHERE f.projectId = :projectId AND f.drive = :drive AND f.folderId = :formerFolderId")
@Table(name = "PROCESSES_PROJECT_FOLDER")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProjectFolderEntity implements Serializable {

  private static final long serialVersionUID = 1960247735808841352L;

  /** The id of the project, in the Task add-on */
  @Id
  @Column(name = "PROJECT_ID", nullable = false)
  private Long              projectId;

  /** The name of the drive */
  @Id
  @Column(name = "DRIVE", nullable = false)
  private String            drive;

  /** The identifier of the folder's node */
  @Column(name = "FOLDER_ID", nullable = false)
  private String            folderId;

  /** The workspace that holds the node */
  @Column(name = "WORKSPACE", nullable = false)
  private String            workspace;

}
