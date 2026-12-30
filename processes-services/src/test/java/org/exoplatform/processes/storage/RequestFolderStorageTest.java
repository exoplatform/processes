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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.security.Authenticator;

/**
 * What is told of a path when the repository can't be read, for which
 * Session#itemExists answers as for a missing node.
 */
class RequestFolderStorageTest {

  private static final String        WORKSPACE         = "collaboration";

  private final RepositoryService    repositoryService = mock(RepositoryService.class);

  private final Session              session           = mock(Session.class);

  private final RequestFolderStorage storage           = new RequestFolderStorage(repositoryService, mock(Authenticator.class));

  @BeforeEach
  void setUp() throws Exception {
    ManageableRepository repository = mock(ManageableRepository.class, RETURNS_DEEP_STUBS);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration().getDefaultWorkspaceName()).thenReturn(WORKSPACE);
    when(repository.getSystemSession(WORKSPACE)).thenReturn(session);
    when(session.getItem(anyString())).thenThrow(new RepositoryException("down"));
  }

  /**
   * The rule fails closed: a file below a renamed folder isn't told as no
   * request's. Mutation: ask whether the node exists first and this test fails.
   */
  @Test
  void aReadThatFailsIsNotAMissingFolder() {
    assertThrows(RepositoryException.class,
                 () -> storage.getPossibleProjectFolders(WORKSPACE, "/d/renamed/1/2/a.docx"));
  }

  /**
   * The folder of an old request that can't be read is looked for again: read as
   * missing, the request would keep none, and what was shared of it. Mutation:
   * ask whether the node exists first and this test fails.
   */
  @Test
  void anOldFolderThatFailsIsNotMissing() {
    assertThrows(RepositoryException.class, () -> storage.findLegacyFolder("/d/task/2"));
    assertThrows(RepositoryException.class, () -> storage.removeEmptyDraftFolder("/d", 2));
  }

  /** A folder deleted since is left out, but where Processes makes them. */
  @Test
  void aMissingFolderIsLeftOut() throws Exception {
    doThrow(new PathNotFoundException("deleted")).when(session).getItem(anyString());

    assertEquals(List.of(), storage.getPossibleProjectFolders(WORKSPACE, "/d/2026/a.docx"));
    assertThrows(PathNotFoundException.class,
                 () -> storage.getPossibleProjectFolders(WORKSPACE, "/d/processes-requests/1/2/a.docx"));
  }

  /** Mutation: ask whether the node exists first and this test fails. */
  @Test
  void aWriteThatCantBeReadIsNotElsewhere() {
    assertThrows(RepositoryException.class, () -> storage.getProjectNodes("/d/renamed/1/2/a.docx"));
    assertThrows(RepositoryException.class, () -> storage.getPossibleProjectFolders(List.of("/d/renamed/1/2/a.docx")));
  }

}
