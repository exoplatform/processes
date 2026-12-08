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
package org.exoplatform.processes.notification.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import org.exoplatform.commons.api.notification.NotificationContext;
import org.exoplatform.commons.api.notification.model.MessageInfo;
import org.exoplatform.commons.api.notification.model.NotificationInfo;
import org.exoplatform.commons.api.notification.model.PluginKey;
import org.exoplatform.commons.api.notification.plugin.NotificationPluginUtils;
import org.exoplatform.commons.api.notification.service.template.TemplateContext;
import org.exoplatform.commons.notification.template.TemplateUtils;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.processes.notification.plugin.CancelRequestPlugin;
import org.exoplatform.processes.notification.plugin.CreateRequestPlugin;
import org.exoplatform.processes.notification.plugin.RequestCommentPlugin;
import org.exoplatform.processes.notification.utils.NotificationArguments;
import org.exoplatform.processes.notification.utils.NotificationUtils;
import org.exoplatform.social.core.identity.model.Profile;

/**
 * The push of the request notifications renders its context through one
 * builder: the context names the user the notification is addressed to, so that
 * the content links of the rich text a template renders are resolved for that
 * user.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PushTemplateProviderTest {

  /**
   * The key the content transformer of social reads the recipient from. It is
   * spelled out here on purpose: the test pins the contract between the two
   * modules, not this module's own constant.
   */
  private static final String                   RECIPIENT_KEY = "RECIPIENT";

  private static final String                   RECEIVER      = "receiver";

  private static final String                   REQUESTER     = "requester";

  private static final String                   LANGUAGE      = "fr";

  @Mock
  private InitParams                            initParams;

  @Mock
  private Profile                               profile;

  @Mock
  private NotificationContext                   notificationContext;

  private MockedStatic<TemplateUtils>           templateUtils;

  private MockedStatic<NotificationPluginUtils> notificationPluginUtils;

  private MockedStatic<NotificationUtils>       notificationUtils;

  private final AtomicReference<TemplateContext> renderedContext = new AtomicReference<>();

  private PushTemplateProvider                  pushTemplateProvider;

  @BeforeEach
  void setUp() {
    ValueParam channelParam = new ValueParam();
    channelParam.setName("channel-id");
    channelParam.setValue("PUSH_CHANNEL");
    when(initParams.getValueParam("channel-id")).thenReturn(channelParam);

    templateUtils = mockStatic(TemplateUtils.class);
    templateUtils.when(() -> TemplateUtils.processGroovy(any())).thenAnswer(invocation -> {
      renderedContext.set(invocation.getArgument(0));
      return "body";
    });

    notificationPluginUtils = mockStatic(NotificationPluginUtils.class);
    notificationPluginUtils.when(() -> NotificationPluginUtils.getLanguage(anyString())).thenReturn(LANGUAGE);

    notificationUtils = mockStatic(NotificationUtils.class);
    notificationUtils.when(() -> NotificationUtils.getUserProfile(anyString())).thenReturn(profile);

    when(profile.getFullName()).thenReturn("Requester Name");

    pushTemplateProvider = new PushTemplateProvider(initParams);
  }

  @AfterEach
  void tearDown() {
    templateUtils.close();
    notificationPluginUtils.close();
    notificationUtils.close();
  }

  /**
   * The context the template is processed with names the receiver of the
   * notification, never the requester, and still carries the plugin, the
   * receiver's language and the channel.
   */
  @ParameterizedTest
  @ValueSource(strings = { CreateRequestPlugin.ID, CancelRequestPlugin.ID, RequestCommentPlugin.ID })
  void shouldNameTheRecipientOnTheTemplateContext(String pluginId) {
    when(notificationContext.getNotificationInfo()).thenReturn(notificationOf(pluginId));

    MessageInfo messageInfo = pushTemplateProvider.getTemplateBuilder().get(PluginKey.key(pluginId)).buildMessage(notificationContext);

    assertNotNull(messageInfo);
    assertEquals("body", messageInfo.getBody());
    TemplateContext templateContext = renderedContext.get();
    assertNotNull(templateContext, "the push body was not rendered");
    assertEquals(RECEIVER, templateContext.get(RECIPIENT_KEY), "The template context must name the receiver of the notification");
    assertEquals(pluginId, templateContext.getPluginId());
    assertEquals(LANGUAGE, templateContext.getLanguage());
    assertEquals("PUSH_CHANNEL", templateContext.getChannelKey().getId());
  }

  private NotificationInfo notificationOf(String pluginId) {
    NotificationInfo notification = new NotificationInfo();
    notification.key(pluginId);
    notification.setTo(RECEIVER);
    notification.setFrom(REQUESTER);
    notification.with(NotificationArguments.REQUEST_CREATOR.getKey(), REQUESTER);
    notification.with(NotificationArguments.REQUEST_COMMENT_AUTHOR.getKey(), REQUESTER);
    notification.with(NotificationArguments.REQUEST_PROCESS.getKey(), "process");
    notification.with(NotificationArguments.REQUEST_TITLE.getKey(), "request");
    return notification;
  }

}
