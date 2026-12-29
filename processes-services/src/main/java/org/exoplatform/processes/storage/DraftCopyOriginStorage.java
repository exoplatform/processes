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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.exoplatform.processes.dao.WorkDraftCopyOriginDAO;
import org.exoplatform.social.core.space.model.Space;

/**
 * Keeps the space of the document that each file of a draft's folder was copied
 * from. The records of a draft are deleted with it.
 */
public class DraftCopyOriginStorage {

  /** The file is a copy of a document of no space, or no copy: the sending that moved it decided it */
  private static final long            NO_SPACE = 0;

  private final WorkDraftCopyOriginDAO workDraftCopyOriginDAO;

  public DraftCopyOriginStorage(WorkDraftCopyOriginDAO workDraftCopyOriginDAO) {
    this.workDraftCopyOriginDAO = workDraftCopyOriginDAO;
  }

  /**
   * @param draftId the draft's id
   * @return the id of the space each recorded file was copied from, 0 for none,
   *         by the file's identifier
   */
  public Map<String, Long> getOrigins(long draftId) {
    Map<String, Long> origins = new HashMap<>();
    workDraftCopyOriginDAO.findByDraftIds(List.of(draftId))
                          .forEach(origin -> origins.put(origin.getAttachmentId(), origin.getSpaceId()));
    return origins;
  }

  /**
   * @param origins the origins of a draft's files
   * @param fileId the file's identifier
   * @param targetId the identifier of the file a shortcut leads to, or null
   * @return the id of the space recorded for the file, or else for the one it
   *         leads to, 0 for none
   */
  public static long getSpaceId(Map<String, Long> origins, String fileId, String targetId) {
    long spaceId = origins.getOrDefault(fileId, NO_SPACE);
    return spaceId == NO_SPACE && targetId != null ? origins.getOrDefault(targetId, NO_SPACE) : spaceId;
  }

  /**
   * Records a file's origin, committed at once.
   *
   * @param draftId the draft's id
   * @param fileId the file's identifier
   * @param space the space of the document it was copied from, null for none and
   *          for a moved file that is no copy
   */
  public void save(long draftId, String fileId, Space space) {
    workDraftCopyOriginDAO.record(draftId, fileId, space == null ? NO_SPACE : space.getSpaceId());
  }

  /**
   * @param draftId the draft's id
   * @param fileId the identifier of a file whose record goes
   */
  public void remove(long draftId, String fileId) {
    workDraftCopyOriginDAO.remove(draftId, fileId);
  }

}
