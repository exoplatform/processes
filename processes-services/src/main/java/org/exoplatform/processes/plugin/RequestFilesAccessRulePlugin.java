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
package org.exoplatform.processes.plugin;

import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.processes.service.RequestFolderService;
import org.exoplatform.processes.storage.RequestFolderStorage;
import org.exoplatform.services.cms.documents.security.DocumentAccessRulePlugin;

/**
 * The files of a request are shared with the members of its project only: its
 * project's folder gives them their access, and nothing else does.
 */
public class RequestFilesAccessRulePlugin extends DocumentAccessRulePlugin {

  /** The code of the refusal, which is the key of its label in Documents */
  public static final String  REFUSAL_CODE = "documents.request.projectMembersOnly";

  private static final String FOLDER_NAME  = "/" + RequestFolderStorage.REQUESTS_FOLDER + "/";

  /**
   * {@inheritDoc} The path is told first, so that no other document costs a
   * read.
   */
  @Override
  public String getRefusalCode(String workspace, String path) throws Exception {
    return path.contains(FOLDER_NAME) && getRequestFolderService().isInProjectFolder(workspace, path) ? REFUSAL_CODE : null;
  }

  /** Read at its first use: the documents' service is built before Processes' */
  RequestFolderService getRequestFolderService() {
    return CommonsUtils.getService(RequestFolderService.class);
  }

}
