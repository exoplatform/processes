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

import java.util.Collections;
import java.util.Set;

import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.attachments.service.AttachmentEntityTypePlugin;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

/**
 * Names the spaces a request draft lies in for the documents attached to it,
 * which the attachment service reads before it attaches a document of a space
 * keeping its documents inside: without this plugin, it refuses every such
 * document to a draft, the draft's own copies of its process's documents
 * included.
 */
public class WorkDraftAttachmentEntityTypePlugin extends AttachmentEntityTypePlugin {

  public static final String     WORK_DRAFT_ENTITY_TYPE = "workdraft";

  private static final Log       LOG                    = ExoLogger.getLogger(WorkDraftAttachmentEntityTypePlugin.class);

  private final ProcessesService processesService;

  public WorkDraftAttachmentEntityTypePlugin(ProcessesService processesService) {
    this.processesService = processesService;
  }

  @Override
  public String getEntityType() {
    return WORK_DRAFT_ENTITY_TYPE;
  }

  /**
   * {@inheritDoc} Read by {@link ProcessesService#getWorkDraftSpaceIds(long)};
   * none when they cannot be read, so that such a document is refused.
   */
  @Override
  public Set<Long> getEntitySpaceIds(long entityId) {
    try {
      return processesService.getWorkDraftSpaceIds(entityId);
    } catch (RuntimeException e) {
      LOG.warn("The spaces of request draft {} could not be read: a document its space keeps inside is not attached to it",
               entityId,
               e);
      return Collections.emptySet();
    }
  }

}
