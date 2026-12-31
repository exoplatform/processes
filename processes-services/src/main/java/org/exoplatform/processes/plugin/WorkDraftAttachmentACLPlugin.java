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

import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.attachments.plugin.AttachmentACLPlugin;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

/**
 * Who may attach documents to a request draft, view them and detach them, for
 * the attachment service's entity type {@code workdraft}: the draft's creator
 * only, as {@link ProcessesService#isWorkDraftCreator(long, long)} computes it.
 * A draft that does not exist, or an id that is not a number, grants nothing.
 */
public class WorkDraftAttachmentACLPlugin extends AttachmentACLPlugin {

  public static final String     WORK_DRAFT_ENTITY_TYPE = "workdraft";

  private static final Log       LOG                    = ExoLogger.getLogger(WorkDraftAttachmentACLPlugin.class);

  private final ProcessesService processesService;

  public WorkDraftAttachmentACLPlugin(ProcessesService processesService) {
    this.processesService = processesService;
  }

  @Override
  public String getEntityType() {
    return WORK_DRAFT_ENTITY_TYPE;
  }

  @Override
  public boolean canView(long identityId, String entityType, String entityId) {
    return isCreator(identityId, entityId);
  }

  @Override
  public boolean canEdit(long identityId, String entityType, String entityId) {
    return isCreator(identityId, entityId);
  }

  @Override
  public boolean canDetach(long identityId, String entityType, String entityId) {
    return isCreator(identityId, entityId);
  }

  private boolean isCreator(long identityId, String entityId) {
    try {
      return processesService.isWorkDraftCreator(Long.parseLong(entityId), identityId);
    } catch (NumberFormatException e) {
      LOG.debug("Request draft id {} is not a number: no right on its attachments", entityId);
      return false;
    }
  }

}
