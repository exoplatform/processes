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
import jakarta.persistence.NamedQuery;
import jakarta.persistence.Table;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A task project that has held a request: the row every writer of the
 * project's folders locks, so that two of them never interleave.
 */
@Entity(name = "ProcessesProject")
@NamedQuery(name = "ProcessesProject.findById", query = "SELECT p FROM ProcessesProject p WHERE p.projectId = :projectId")
@Table(name = "PROCESSES_PROJECT")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProjectLockEntity implements Serializable {

  private static final long serialVersionUID = 3390812657741120984L;

  /** The id of the project, in the Task add-on */
  @Id
  @Column(name = "PROJECT_ID", nullable = false)
  private Long              projectId;

}
