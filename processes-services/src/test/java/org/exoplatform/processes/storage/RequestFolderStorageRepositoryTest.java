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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.AccessControlException;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import org.exoplatform.processes.service.JcrAclContainer;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.core.nodetype.ExtendedNodeTypeManager;
import org.exoplatform.services.jcr.impl.core.UserSessions;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;

/**
 * Who reads the folder of a request and its files, on a real repository with
 * its access control, every right being read through a session of the user's
 * own. The repository has no workspace cache: the stored lists are read.
 */
public class RequestFolderStorageRepositoryTest {

  private static final String         WORKSPACE  = "collaboration";

  private static final Identity       REQUESTER  = new Identity("requester");

  private static final Identity       MEMBER     = new Identity("member", List.of(new MembershipEntry("/spaces/hr", "member")));

  private static final Identity       OTHER      = new Identity("other", List.of(new MembershipEntry("/spaces/sales", "member")));

  private static final AtomicLong     IDS        = new AtomicLong(100);

  private static final String         HIDDENABLE = """
      <nodeTypes xmlns:nt="http://www.jcp.org/jcr/nt/1.0" xmlns:mix="http://www.jcp.org/jcr/mix/1.0"
                 xmlns:jcr="http://www.jcp.org/jcr/1.0">
        <nodeType name="exo:hiddenable" isMixin="true" hasOrderableChildNodes="false" primaryItemName=""/>
      </nodeTypes>
      """;

  private static RepositoryService    repositoryService;

  private static ManageableRepository repository;

  private RequestFolderStorage        storage;

  private ProjectDrive                drive;

  private long                        projectId;

  private long                        taskId;

  @BeforeClass
  public static void startRepository() throws Exception {
    repositoryService = JcrAclContainer.startWithoutCache().getComponentInstanceOfType(RepositoryService.class);
    repository = repositoryService.getDefaultRepository();
    repositoryService.setCurrentRepositoryName(repository.getConfiguration().getName());
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      ((ExtendedNodeTypeManager) session.getWorkspace()
                                        .getNodeTypeManager()).registerNodeTypes(new ByteArrayInputStream(HIDDENABLE.getBytes(StandardCharsets.UTF_8)),
                                                                                 ExtendedNodeTypeManager.IGNORE_IF_EXISTS,
                                                                                 "text/xml");
    } finally {
      session.logout();
    }
  }

  @Before
  public void setUp() throws Exception {
    projectId = IDS.incrementAndGet();
    taskId = IDS.incrementAndGet();
    drive = new ProjectDrive("hr", "/drive" + projectId);
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      // The members of a space hold every right on its drive
      ExtendedNode root = (ExtendedNode) session.getRootNode().addNode("drive" + projectId, "nt:unstructured");
      root.addMixin("exo:privilegeable");
      root.setPermissions(Map.of("*:/spaces/hr", PermissionType.ALL, "*:/spaces/sales", PermissionType.ALL));
      session.save();
    } finally {
      session.logout();
    }
    Authenticator authenticator = mock(Authenticator.class);
    when(authenticator.createIdentity(anyString())).thenAnswer(call -> new Identity(call.<String> getArgument(0)));
    storage = new RequestFolderStorage(repositoryService, authenticator);
  }

  /**
   * A new project folder grants none of the drive's members until the project's
   * list is written, then those the list names, in the request folders too; the
   * requester, on no list, keeps every right on their own folder only. Mutation:
   * leave a request folder its own list, or its owner the platform, and this
   * test fails.
   */
  @Test
  public void aRequestFolderFollowsItsProjectAndBelongsToItsRequester() throws Exception {
    String projectFolder = projectFolder(projectId);
    String folder = requestFolder(projectFolder, taskId);

    assertEquals(drive.rootPath() + "/processes-requests/" + projectId + "/" + taskId, pathOf(folder));
    assertTrue(storage.hasFixedPermissions(projectFolder));
    assertFalse(holds(MEMBER, folder, PermissionType.READ));
    assertTrue(holds(REQUESTER, folder, PermissionType.REMOVE));
    assertFalse(holds(REQUESTER, projectFolder, PermissionType.READ));

    assertTrue(storage.writeProjectFolderPermissions(projectFolder, granting("*:/spaces/hr")));
    assertFalse(storage.hasFixedPermissions(projectFolder));
    assertTrue(holds(MEMBER, folder, PermissionType.READ));
    assertFalse(holds(OTHER, folder, PermissionType.READ));

    assertTrue(storage.writeProjectFolderPermissions(projectFolder, granting("*:/spaces/sales")));
    assertFalse("a member the project no longer names", holds(MEMBER, folder, PermissionType.READ));
    assertTrue(holds(OTHER, folder, PermissionType.READ));
    assertTrue(holds(REQUESTER, folder, PermissionType.REMOVE));
  }

  /**
   * Both folders are found again rather than made twice, by two writers at once
   * too, and a finished folder is left as it is. Mutation: let the second
   * writer's refusal escape and this test fails.
   */
  @Test
  public void theFoldersAreMadeOnce() throws Exception {
    CompletableFuture<String> first = CompletableFuture.supplyAsync(() -> unchecked(() -> projectFolder(projectId)));
    CompletableFuture<String> second = CompletableFuture.supplyAsync(() -> unchecked(() -> projectFolder(projectId)));
    String projectFolder = first.get(30, TimeUnit.SECONDS);
    assertEquals(projectFolder, second.get(30, TimeUnit.SECONDS));

    String folder = requestFolder(projectFolder, taskId);
    assertEquals(folder, requestFolder(projectFolder, taskId));
    assertTrue(holds(REQUESTER, folder, PermissionType.REMOVE));
  }

  /**
   * A database may refuse the second of two writers by a conflict between their
   * transactions, not as a folder that exists already, which the repository
   * gives as an error with no type of its own: the first one's folder is taken,
   * for each folder several writers may make. Mutation: let that refusal escape
   * for any of them and this test fails.
   */
  @Test
  public void aFolderRefusedByAConflictIsTheOneOfTheOtherWriter() throws Exception {
    assertConflictTakesTheOther(writer -> writer.getOrCreateProjectFolder(drive, projectId, null, granting("*:/spaces/hr")));
    assertConflictTakesTheOther(writer -> writer.getOrCreateProjectFolder(drive, projectId + 1000, null, granting("*:/spaces/hr")));
    assertConflictTakesTheOther(writer -> writer.getOrCreateDraftFolder(drive.rootPath(), taskId));
    assertConflictTakesTheOther(writer -> writer.getOrCreateDraftFolder(drive.rootPath(), taskId + 1000));
  }

  /**
   * A refusal with no other writer isn't hidden: the work is run again. Mutation:
   * throw nothing, or another error, and this test fails.
   */
  @Test
  public void aRefusalWithNoOtherWriterIsThrown() throws Exception {
    RepositoryException refusal = new RepositoryException("Error of item add");
    RequestFolderStorage refused = refusedOnce(new AtomicBoolean(), refusal, unused -> null);

    assertSame(refusal, assertThrows(RepositoryException.class, () -> refused.getOrCreateDraftFolder(drive.rootPath(), taskId)));
  }

  private void assertConflictTakesTheOther(FolderWriter writer) throws Exception {
    AtomicBoolean conflicted = new AtomicBoolean();
    RequestFolderStorage refused = refusedOnce(conflicted, new RepositoryException("Error of item add"), writer);

    String folderId = writer.write(refused);

    assertTrue(conflicted.get());
    assertEquals(writer.write(storage), folderId);
  }

  /**
   * @return a storage whose first save is refused, once the other writer has made
   *         its folder
   */
  private RequestFolderStorage refusedOnce(AtomicBoolean conflicted,
                                           RepositoryException refusal,
                                           FolderWriter writer) throws Exception {
    ManageableRepository conflicting = mock(ManageableRepository.class, delegatesTo(repository));
    doAnswer(opening -> {
      Session session = repository.getSystemSession(WORKSPACE);
      ExtendedSession refused = mock(ExtendedSession.class, delegatesTo(session));
      doAnswer(save -> {
        if (conflicted.compareAndSet(false, true)) {
          session.refresh(false);
          writer.write(storage);
          throw refusal;
        }
        session.save();
        return null;
      }).when(refused).save();
      return refused;
    }).when(conflicting).getSystemSession(WORKSPACE);
    RepositoryService conflictingService = mock(RepositoryService.class, delegatesTo(repositoryService));
    doReturn(conflicting).when(conflictingService).getCurrentRepository();

    return new RequestFolderStorage(conflictingService, mock(Authenticator.class));
  }

  /**
   * A creation that stopped after its first step is finished by the next run.
   * Mutation: finish only the folders that have no list and this test fails.
   */
  @Test
  public void aStoppedCreationIsFinished() throws Exception {
    String projectFolder = projectFolder(projectId);
    storage.writeProjectFolderPermissions(projectFolder, granting("*:/spaces/hr"));
    String folder = storage.getOrCreateRequestFolder(projectFolder, taskId, REQUESTER.getUserId(), null);
    assertFalse(holds(MEMBER, folder, PermissionType.READ));

    storage.finishRequestFolder(folder, REQUESTER.getUserId());

    assertTrue(holds(MEMBER, folder, PermissionType.READ));
    assertTrue(holds(REQUESTER, folder, PermissionType.REMOVE));
  }

  /**
   * A member of the space who made the project's folder first gets no right
   * from it. Mutation: use the folder found as it is and this test fails.
   */
  @Test
  public void aFolderAMemberMadeFirstIsGivenBackToThePlatform() throws Exception {
    Session session = UserSessions.of(repository, WORKSPACE, OTHER);
    try {
      Node requests = ((Node) session.getItem(drive.rootPath())).addNode("processes-requests", "nt:folder");
      requests.addMixin("exo:owneable");
      requests.addNode(String.valueOf(projectId), "nt:folder").addMixin("exo:owneable");
      session.save();
    } finally {
      session.logout();
    }

    String projectFolder = projectFolder(projectId);

    assertTrue(storage.hasFixedPermissions(projectFolder));
    assertFalse(holds(OTHER, projectFolder, PermissionType.READ));
    assertFalse(holds(OTHER, projectFolder, PermissionType.REMOVE));
  }

  /**
   * A folder that is not the one recorded for the request, or a node that is no
   * folder, leaves its name to the request's folder and is kept. Mutation:
   * delete it, or take it for the request's, and this test fails.
   */
  @Test
  public void aNodeInTheWayIsRenamedAndKept() throws Exception {
    String projectFolder = projectFolder(projectId);
    String inTheWay = requestFolder(projectFolder, taskId);

    String folder = storage.getOrCreateRequestFolder(projectFolder, taskId, REQUESTER.getUserId(), "a former identifier");

    assertNotEquals(inTheWay, folder);
    assertEquals(pathOf(projectFolder) + "/" + taskId, pathOf(folder));
    assertEquals(pathOf(projectFolder) + "/" + taskId + "-" + inTheWay, pathOf(inTheWay));
  }

  /**
   * A moved folder reads its new project's list, its requester keeping it, and
   * moving it again moves nothing. Mutation: copy the former list with the
   * folder and this test fails.
   */
  @Test
  public void aMovedFolderFollowsItsNewProject() throws Exception {
    String former = projectFolder(projectId);
    String target = projectFolder(IDS.incrementAndGet());
    storage.writeProjectFolderPermissions(former, granting("*:/spaces/hr"));
    storage.writeProjectFolderPermissions(target, granting("*:/spaces/sales"));
    String folder = requestFolder(former, taskId);
    String file = storage.placeFile(file("form.docx"), folder, false);
    assertTrue(holds(MEMBER, file, PermissionType.READ));

    assertTrue(storage.moveRequestFolder(folder, target, taskId));
    assertFalse(storage.moveRequestFolder(folder, target, taskId));

    assertEquals(pathOf(target) + "/" + taskId, pathOf(folder));
    assertFalse(holds(MEMBER, file, PermissionType.READ));
    assertTrue(holds(OTHER, file, PermissionType.READ));
    assertTrue(holds(REQUESTER, file, PermissionType.REMOVE));
  }

  /**
   * A file moved or copied into the folder loses its own list and owner, its
   * content's too, and takes a free name; a copy leaves its original as it was.
   * Mutation: skip the content, the owner, or the free name, and this test
   * fails.
   */
  @Test
  public void aPlacedFileReadsItsFoldersList() throws Exception {
    String projectFolder = projectFolder(projectId);
    storage.writeProjectFolderPermissions(projectFolder, granting("*:/spaces/hr"));
    String folder = requestFolder(projectFolder, taskId);
    String original = file("form.docx");
    String originalPath = pathOf(original);
    assertTrue(holds(OTHER, original, PermissionType.READ));

    String copy = storage.placeFile(original, folder, true);
    String moved = storage.placeFile(original, folder, false);
    assertEquals(moved, storage.placeFile(moved, folder, false));

    assertEquals(pathOf(folder) + "/form.docx", pathOf(copy));
    assertEquals(original, moved);
    assertNotEquals(originalPath, pathOf(moved));
    assertEquals(pathOf(folder) + "/form (1).docx", pathOf(moved));
    for (String file : List.of(copy, moved)) {
      for (String path : List.of(pathOf(file), pathOf(file) + "/jcr:content")) {
        assertFalse(path, holdsAt(OTHER, path, PermissionType.READ));
        assertTrue(path, holdsAt(MEMBER, path, PermissionType.READ));
        assertTrue(path, holdsAt(REQUESTER, path, PermissionType.REMOVE));
      }
    }
  }

  private String projectFolder(long id) throws Exception {
    return storage.getOrCreateProjectFolder(drive, id, null, granting("*:/spaces/hr"));
  }

  private String requestFolder(String projectFolder, long id) throws Exception {
    String folder = storage.getOrCreateRequestFolder(projectFolder, id, REQUESTER.getUserId(), null);
    storage.finishRequestFolder(folder, REQUESTER.getUserId());
    return folder;
  }

  private Map<String, String[]> granting(String group) {
    Map<String, String[]> permissions = new HashMap<>(RequestFolderStorage.getFixedPermissions());
    permissions.put(group, new String[] { PermissionType.READ });
    return permissions;
  }

  /**
   * Adds a file of the user "other", who owns it and its content, on their own
   * lists.
   */
  private String file(String name) throws Exception {
    Session session = UserSessions.of(repository, WORKSPACE, OTHER);
    try {
      ExtendedNode file = (ExtendedNode) ((Node) session.getItem(drive.rootPath())).addNode(name, "nt:file");
      Node content = file.addNode("jcr:content", "nt:resource");
      content.setProperty("jcr:data", new ByteArrayInputStream("text".getBytes(StandardCharsets.UTF_8)));
      content.setProperty("jcr:mimeType", "text/plain");
      content.setProperty("jcr:lastModified", Calendar.getInstance());
      for (Node node : List.of(file, content)) {
        node.addMixin("exo:owneable");
        node.addMixin("exo:privilegeable");
        ((ExtendedNode) node).setPermissions(Map.of("other", PermissionType.ALL));
      }
      session.save();
      return file.getIdentifier();
    } finally {
      session.logout();
    }
  }

  private String pathOf(String id) throws Exception {
    Session session = repository.getSystemSession(WORKSPACE);
    try {
      return ((ExtendedSession) session).getNodeByIdentifier(id).getPath();
    } finally {
      session.logout();
    }
  }

  private boolean holds(Identity user, String id, String permission) throws Exception {
    return holdsAt(user, pathOf(id), permission);
  }

  private boolean holdsAt(Identity user, String path, String permission) throws Exception {
    Session session = UserSessions.of(repository, WORKSPACE, user);
    try {
      session.checkPermission(path, permission);
      return true;
    } catch (AccessControlException e) {
      return false;
    } finally {
      session.logout();
    }
  }

  private static <T> T unchecked(java.util.concurrent.Callable<T> action) {
    try {
      return action.call();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

}
