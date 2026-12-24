package org.exoplatform.processes.Utils;

import java.util.regex.Pattern;

import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.IdentityConstants;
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

  /**
   * The longest icon name a process stores in its image field
   */
  public static final int     PROCESS_ICON_MAX_LENGTH = 100;

  private static final Log   LOG                     = ExoLogger.getLogger(ProcessesUtils.class);

  /**
   * The shape of an icon name the icon picker gives, such as « fas fa-cog »
   */
  private static final Pattern PROCESS_ICON_PATTERN   = Pattern.compile("^fa[a-z0-9 -]+$");

  /**
   * Checks whether a value stored in a process's image field is an icon name.
   * Any other value, such as one an API client stored before the field held
   * icons, is no icon.
   *
   * @param value the stored value
   * @return true when the value is an icon name of at most
   *         {@link #PROCESS_ICON_MAX_LENGTH} characters
   */
  public static boolean isProcessIcon(String value) {
    return value != null && value.length() <= PROCESS_ICON_MAX_LENGTH && PROCESS_ICON_PATTERN.matcher(value).matches();
  }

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
   * Reads the space of a task project: the space whose manager membership its
   * managers hold, which Tasks writes for a project created in a space. A
   * project shared by several processes may hold users, or no participant at
   * all, so the space is never read from its first participant.
   *
   * @param projectService the Task add-on's project service
   * @param spaceService the space service
   * @param projectId the project id
   * @return the space, or null when the project does not exist or is attached
   *         to no space
   */
  public static Space getProjectParentSpace(ProjectService projectService, SpaceService spaceService, Long projectId) {
    try {
      ProjectDto projectDto = projectService.getProject(projectId);
      if (projectDto == null || projectDto.getManager() == null) {
        return null;
      }
      String spaceManagerPrefix = MANAGER_MEMBERSHIP_TYPE + ":/spaces/";
      return projectDto.getManager()
                       .stream()
                       .filter(manager -> manager != null && manager.startsWith(spaceManagerPrefix))
                       .map(manager -> spaceService.getSpaceByGroupId(manager.substring(manager.indexOf(":") + 1)))
                       .filter(java.util.Objects::nonNull)
                       .findFirst()
                       .orElse(null);
    } catch (EntityNotFoundException e) {
      LOG.error("Project Not found", e);
    }
    return null;
  }

  /**
   * Reads an integer setting, replaced by its default, with a WARN, when it is
   * not a number or out of its range.
   *
   * @param property the property's name, for the log
   * @param value the value read, blank when the property is not set
   * @param defaultValue the default
   * @param min the lowest value accepted
   * @param max the highest value accepted
   * @return the value, or the default
   */
  public static long readSetting(String property, String value, long defaultValue, long min, long max) {
    if (value == null || value.isBlank()) {
      return defaultValue;
    }
    try {
      long number = Long.parseLong(value.trim());
      if (number >= min && number <= max) {
        return number;
      }
    } catch (NumberFormatException e) {
      LOG.debug("The property {} is not a number", property, e);
    }
    LOG.warn("The property {}={} is not an integer from {} to {}, its default {} is used", property, value, min, max, defaultValue);
    return defaultValue;
  }

  /**
   * Runs a work as the system: the services it calls read the system as the
   * current user. The conversation of the thread is put back afterwards.
   *
   * @param work the work to run
   */
  public static void runAsSystem(Runnable work) {
    ConversationState formerState = ConversationState.getCurrent();
    ConversationState.setCurrent(new ConversationState(new org.exoplatform.services.security.Identity(IdentityConstants.SYSTEM)));
    try {
      work.run();
    } finally {
      ConversationState.setCurrent(formerState);
    }
  }

  public static <S, D> void broadcast(ListenerService listenerService, String eventName, S source, D data) {
    try {
      listenerService.broadcast(eventName, source, data);
    } catch (Exception e) {
      LOG.error("Error while broadcasting event: {}", eventName, e);
    }
  }
}
