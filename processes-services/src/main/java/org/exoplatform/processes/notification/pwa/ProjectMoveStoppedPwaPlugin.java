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
package org.exoplatform.processes.notification.pwa;

import org.exoplatform.commons.api.notification.model.NotificationInfo;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.processes.notification.plugin.ProjectMoveStoppedPlugin;
import org.exoplatform.processes.notification.utils.NotificationArguments;
import org.exoplatform.processes.notification.utils.NotificationUtils;
import org.exoplatform.services.resources.LocaleConfig;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.social.core.manager.IdentityManager;

import io.meeds.pwa.model.PwaNotificationMessage;
import io.meeds.pwa.plugin.PwaNotificationPlugin;

/**
 * The mobile push message of a stopped move.
 */
public class ProjectMoveStoppedPwaPlugin implements PwaNotificationPlugin {

  private static final String         TITLE_LABEL_KEY = "pwa.notification.ProjectMoveStoppedPwaPlugin.title";

  private final ResourceBundleService resourceBundleService;

  private final IdentityManager       identityManager;

  /**
   * @param resourceBundleService reads the message's label
   * @param identityManager the identity manager
   */
  public ProjectMoveStoppedPwaPlugin(ResourceBundleService resourceBundleService, IdentityManager identityManager) {
    this.resourceBundleService = resourceBundleService;
    this.identityManager = identityManager;
  }

  @Override
  public IdentityManager getIdentityManager() {
    return identityManager;
  }

  @Override
  public String getId() {
    return ProjectMoveStoppedPlugin.ID;
  }

  /**
   * Builds the message, the process named in the recipient's language.
   *
   * @param notification the notification
   * @param localeConfig the recipient's language
   * @return the message, whose link opens the process
   */
  @Override
  public PwaNotificationMessage process(NotificationInfo notification, LocaleConfig localeConfig) {
    PwaNotificationMessage message = new PwaNotificationMessage();
    message.setTitle(resourceBundleService.getSharedString(TITLE_LABEL_KEY, localeConfig.getLocale())
                                          .replace("{0}", NotificationUtils.getProcessTitle(notification, localeConfig.getLocale())));
    message.setUrl(notification.getValueOwnerParameter(NotificationArguments.PROCESS_URL.getKey())
                               .replace(CommonsUtils.getCurrentDomain(), ""));
    return message;
  }
}
