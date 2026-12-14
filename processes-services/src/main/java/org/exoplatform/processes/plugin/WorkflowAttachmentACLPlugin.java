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
package org.exoplatform.processes.plugin;

import org.exoplatform.processes.model.ProcessPermission;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.attachments.plugin.AttachmentACLPlugin;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

/**
 * Who may attach documents to a process, view them and detach them, for the
 * attachment service's entity type {@code workflow}: attaching and detaching
 * take the right to edit the process, viewing the right to see it, as one
 * who takes part in it (a member of its space) or may add requests to it, as
 * {@link ProcessesService#getWorkFlow(long, Long)} computes them for the
 * user. A process that does not exist, one the user may not see, or an id
 * that is not a number grants nothing. Linking a process's document thus
 * proves an editor whose read of it the link also checks, which a request's
 * copy of it relies on (D-42). That read counts no *:/platform/administrators
 * entry (D-45): a platform administrator attaches a document to a process only
 * when they read it as a member or through a share, like any other editor.
 */
public class WorkflowAttachmentACLPlugin extends AttachmentACLPlugin {

  public static final String     WORKFLOW_ENTITY_TYPE = "workflow";

  private static final Log       LOG                  = ExoLogger.getLogger(WorkflowAttachmentACLPlugin.class);

  private final ProcessesService processesService;

  public WorkflowAttachmentACLPlugin(ProcessesService processesService) {
    this.processesService = processesService;
  }

  @Override
  public String getEntityType() {
    return WORKFLOW_ENTITY_TYPE;
  }

  @Override
  public boolean canView(long identityId, String entityType, String entityId) {
    ProcessPermission permission = getPermission(identityId, entityId);
    return permission != null && (permission.isCanAccess() || permission.isCanAddRequest());
  }

  @Override
  public boolean canEdit(long identityId, String entityType, String entityId) {
    ProcessPermission permission = getPermission(identityId, entityId);
    return permission != null && permission.isCanEdit();
  }

  @Override
  public boolean canDetach(long identityId, String entityType, String entityId) {
    return canEdit(identityId, entityType, entityId);
  }

  /**
   * @return true: a document is linked to a process only when its user reads
   *         it without the platform administrators' entry
   */
  @Override
  public boolean readsWithoutAdministrators() {
    return true;
  }

  /**
   * @return the user's permission on the process, null when it does not
   *         exist, the user may not see it, or its id is not a number
   */
  private ProcessPermission getPermission(long identityId, String entityId) {
    long workflowId;
    try {
      workflowId = Long.parseLong(entityId);
    } catch (NumberFormatException e) {
      LOG.debug("Process id {} is not a number: no right on its attachments", entityId);
      return null;
    }
    try {
      WorkFlow workFlow = processesService.getWorkFlow(workflowId, identityId);
      return workFlow == null ? null : workFlow.getAcl();
    } catch (IllegalAccessException e) {
      LOG.debug("User {} may not see process {}: no right on its attachments", identityId, workflowId);
      return null;
    }
  }

}
