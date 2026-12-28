package org.exoplatform.processes.Utils;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.processes.model.CreatorIdentityEntity;
import org.exoplatform.processes.model.IdentityEntity;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.exception.EntityNotFoundException;
import org.exoplatform.task.service.ProjectService;

public class ProcessesUtils {

  public static final String PROCESSES_GROUP         = "/platform/processes";

  /**
   * The membership type of a space's administrators: in a process's managing
   * space, they are the process managers
   */
  public static final String MANAGER_MEMBERSHIP_TYPE = "manager";

  /**
   * The membership type of a space's members
   */
  public static final String MEMBER_MEMBERSHIP_TYPE  = "member";

  private static final Log   LOG                     = ExoLogger.getLogger(ProcessesUtils.class);

  /**
   * Checks whether a user administers every process: a member of
   * /platform/processes or a platform administrator creates, edits and deletes
   * any process, and manages any request
   *
   * @param userACL the platform ACL service
   * @param aclIdentity the user's security identity
   * @return true when the user administers every process
   */
  public static boolean isProcessesAdministrator(UserACL userACL, org.exoplatform.services.security.Identity aclIdentity) {
    return aclIdentity != null && (aclIdentity.isMemberOf(PROCESSES_GROUP) || userACL.isAdministrator(aclIdentity));
  }

  public static String getUserNameByIdentityId(IdentityManager identityManager, long identityId) {
    Identity identity = identityManager.getIdentity(String.valueOf(identityId));
    return identity != null ? identity.getRemoteId() : "";
  }

  public static Space getProjectParentSpace(Long projectId) {
    return getProjectParentSpace(CommonsUtils.getService(ProjectService.class),
                                 CommonsUtils.getService(SpaceService.class),
                                 projectId);
  }

  /**
   * @param projectService the project service
   * @param spaceService the space service
   * @param projectId the project of a process
   * @return the space of the project, when its managers name one: a space its
   *         participants name too, else one its participants name, else one its
   *         managers name, the first by group id of those still existing, a
   *         user named by id naming none; null for a project outside any space
   */
  public static Space getProjectParentSpace(ProjectService projectService, SpaceService spaceService, Long projectId) {
    try {
      ProjectDto projectDto = projectService.getProject(projectId);
      SortedSet<String> managersGroupIds = getSpaceGroupIds(projectDto.getManager());
      if (!managersGroupIds.isEmpty()) {
        SortedSet<String> participatorsGroupIds = getSpaceGroupIds(projectDto.getParticipator());
        return Stream.of(participatorsGroupIds.stream().filter(managersGroupIds::contains),
                         participatorsGroupIds.stream(),
                         managersGroupIds.stream())
                     .flatMap(Function.identity())
                     .map(spaceService::getSpaceByGroupId)
                     .filter(Objects::nonNull)
                     .findFirst()
                     .orElse(null);
      }
    } catch (EntityNotFoundException e) {
      LOG.error("Project Not found", e);
    }
    return null;
  }

  private static SortedSet<String> getSpaceGroupIds(Set<String> permissions) {
    return permissions == null ? new TreeSet<>()
                               : permissions.stream()
                                            .map(permission -> permission.substring(permission.indexOf(":") + 1))
                                            .filter(groupId -> groupId.startsWith("/spaces/"))
                                            .collect(Collectors.toCollection(TreeSet::new));
  }

  /**
   * Converts a process's requester list, who can submit requests, into the
   * entries the process stores and grants the right to submit a request
   * with: a space as its group, which any membership of it grants, a space
   * that no longer exists being left out, any other identity as its remote id
   *
   * @param spaceService the space service
   * @param requestsCreators the requester list of the process, null for none
   * @return the requester entries the process stores
   */
  public static Set<String> getRequesterEntries(SpaceService spaceService, List<CreatorIdentityEntity> requestsCreators) {
    Set<String> requesterEntries = new HashSet<>();
    if (requestsCreators == null) {
      return requesterEntries;
    }
    for (CreatorIdentityEntity creatorIdentityEntity : requestsCreators) {
      IdentityEntity creatorIdentity = creatorIdentityEntity.getIdentity();
      if ("space".equals(creatorIdentity.getProviderId())) {
        Space space = spaceService.getSpaceByPrettyName(creatorIdentity.getRemoteId());
        if (space != null) {
          requesterEntries.add(space.getGroupId());
        }
      } else {
        requesterEntries.add(creatorIdentity.getRemoteId());
      }
    }
    return requesterEntries;
  }

  /**
   * Reads the requester entries as a process grants them the right to submit
   * a request ({@code EntityMapper#isGranted}): a group, which any membership
   * of it grants, a membership, or a user name. An empty entry grants no one.
   *
   * @param spaceService the space service
   * @param space the process's space
   * @param requesterEntries the requester entries the process stores, or will
   *          store, null for none
   * @return true when every entry grants that right to members of the space
   *         only: the space's group, under any membership type, or the user
   *         name of one of its members
   */
  public static boolean isGrantedToMembersOnly(SpaceService spaceService, Space space, Set<String> requesterEntries) {
    if (requesterEntries == null) {
      return true;
    }
    for (String entry : requesterEntries) {
      if (StringUtils.isBlank(entry)) {
        continue;
      }
      MembershipEntry membershipEntry = entry.startsWith("/") ? new MembershipEntry(entry) : MembershipEntry.parse(entry);
      boolean membersOnly = membershipEntry == null ? spaceService.isMember(space, entry)
                                                    : space.getGroupId().equals(membershipEntry.getGroup());
      if (!membersOnly) {
        return false;
      }
    }
    return true;
  }

  public static <S, D> void broadcast(ListenerService listenerService, String eventName, S source, D data) {
    try {
      listenerService.broadcast(eventName, source, data);
    } catch (Exception e) {
      LOG.error("Error while broadcasting event: {}", eventName, e);
    }
  }
}
