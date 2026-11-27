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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import org.exoplatform.commons.api.notification.NotificationContext;
import org.exoplatform.commons.api.notification.model.MessageInfo;
import org.exoplatform.commons.api.notification.model.NotificationInfo;
import org.exoplatform.commons.api.notification.model.PluginKey;
import org.exoplatform.commons.api.notification.service.template.TemplateContext;
import org.exoplatform.commons.api.notification.plugin.NotificationPluginUtils;
import org.exoplatform.commons.notification.template.TemplateUtils;
import org.exoplatform.commons.utils.TimeConvertUtils;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.processes.notification.plugin.CancelRequestPlugin;
import org.exoplatform.processes.notification.plugin.CreateRequestPlugin;
import org.exoplatform.processes.notification.plugin.RequestCommentPlugin;
import org.exoplatform.processes.notification.utils.NotificationArguments;
import org.exoplatform.processes.notification.utils.NotificationUtils;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.notification.LinkProviderUtils;

/**
 * The shared footer (war:/notification/templates/mail/NotificationFooter.gtmpl)
 * reads $COMPANY_LINK and the plugin templates read $FOOTER_LINK: every builder
 * of the provider must bind both, or the rendering fails with a
 * MissingPropertyException (EXO-77511).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MailTemplateProviderTest {

  private static final String              BASE_URL    = "https://company.example.com";

  private static final String              FOOTER_URL  = "https://company.example.com/settings";

  private static final String              RECEIVER    = "receiver";

  private static final String              REQUESTER   = "requester";

  /**
   * The key the content transformer of social reads the recipient from. It is
   * spelled out here on purpose: the test pins the contract between the two
   * modules, not this module's own constant.
   */
  private static final String              RECIPIENT_KEY = "RECIPIENT";

  @Mock
  private InitParams                       initParams;

  @Mock
  private IdentityManager                  identityManager;

  @Mock
  private Identity                         receiverIdentity;

  @Mock
  private Profile                          profile;

  @Mock
  private NotificationContext              notificationContext;

  private MockedStatic<TemplateUtils>      templateUtils;

  private MockedStatic<NotificationPluginUtils> notificationPluginUtils;

  private MockedStatic<NotificationUtils>  notificationUtils;

  private MockedStatic<LinkProviderUtils>  linkProviderUtils;

  private MockedStatic<TimeConvertUtils>   timeConvertUtils;

  private final AtomicReference<TemplateContext> renderedContext = new AtomicReference<>();

  private MailTemplateProvider             mailTemplateProvider;

  @BeforeEach
  void setUp() {
    ValueParam channelParam = new ValueParam();
    channelParam.setName("channel-id");
    channelParam.setValue("MAIL_CHANNEL");
    when(initParams.getValueParam("channel-id")).thenReturn(channelParam);

    templateUtils = mockStatic(TemplateUtils.class);
    templateUtils.when(() -> TemplateUtils.processSubject(any())).thenReturn("subject");
    templateUtils.when(() -> TemplateUtils.processGroovy(any())).thenAnswer(invocation -> {
      renderedContext.set(invocation.getArgument(0));
      return "body";
    });

    notificationPluginUtils = mockStatic(NotificationPluginUtils.class);
    notificationPluginUtils.when(() -> NotificationPluginUtils.getLanguage(anyString())).thenReturn("en");

    notificationUtils = mockStatic(NotificationUtils.class);
    notificationUtils.when(() -> NotificationUtils.getUserProfile(anyString())).thenReturn(profile);
    notificationUtils.when(() -> NotificationUtils.formatMention(any())).thenReturn("comment");
    notificationUtils.when(() -> NotificationUtils.getProcessTitle(any(NotificationInfo.class), anyString())).thenReturn("Translated process");

    linkProviderUtils = mockStatic(LinkProviderUtils.class);
    linkProviderUtils.when(LinkProviderUtils::getBaseUrl).thenReturn(BASE_URL);
    linkProviderUtils.when(() -> LinkProviderUtils.getUserAvatarUrl(any())).thenReturn("/avatar");
    linkProviderUtils.when(() -> LinkProviderUtils.getRedirectUrl("notification_settings", RECEIVER)).thenReturn(FOOTER_URL);

    timeConvertUtils = mockStatic(TimeConvertUtils.class);

    when(profile.getFullName()).thenReturn("Requester Name");
    when(profile.getUrl()).thenReturn("/profile/requester");
    when(profile.getProperty(Profile.FIRST_NAME)).thenReturn("Receiver");
    when(receiverIdentity.getProfile()).thenReturn(profile);
    when(receiverIdentity.getRemoteId()).thenReturn(RECEIVER);
    when(identityManager.getOrCreateIdentity(OrganizationIdentityProvider.NAME, RECEIVER)).thenReturn(receiverIdentity);

    mailTemplateProvider = new MailTemplateProvider(initParams, identityManager);
  }

  @AfterEach
  void tearDown() {
    templateUtils.close();
    notificationPluginUtils.close();
    notificationUtils.close();
    linkProviderUtils.close();
    timeConvertUtils.close();
  }

  @ParameterizedTest
  @ValueSource(strings = { CreateRequestPlugin.ID, CancelRequestPlugin.ID, RequestCommentPlugin.ID })
  void shouldBindTheFooterLinksOfTheSharedFooter(String pluginId) {
    NotificationInfo notification = notificationOf(pluginId);
    when(notificationContext.getNotificationInfo()).thenReturn(notification);

    MessageInfo messageInfo = mailTemplateProvider.getTemplateBuilder().get(PluginKey.key(pluginId)).buildMessage(notificationContext);

    assertNotNull(messageInfo);
    ArgumentCaptor<Exception> exceptions = ArgumentCaptor.forClass(Exception.class);
    verify(notificationContext, atLeastOnce()).setException(exceptions.capture());
    exceptions.getAllValues().forEach(e -> assertNull(e, () -> "the mail rendering failed: " + e));
    TemplateContext templateContext = renderedContext.get();
    assertNotNull(templateContext, "the mail body was not rendered");
    assertEquals(BASE_URL, templateContext.get("COMPANY_LINK"));
    assertEquals(FOOTER_URL, templateContext.get("FOOTER_LINK"));
    if (!CancelRequestPlugin.ID.equals(pluginId)) {
      assertEquals("Translated process", templateContext.get("PROCESS_TITLE"));
    }
  }

  /**
   * A request's mail and a comment's mail are still sent when the process
   * title can't be read: the title is left empty, never passed to the HTML
   * encoder, which refuses a null text (EXO-94567).
   * Mutant: the title encoded without the null guard.
   *
   * @param pluginId the notification plugin whose mail is built
   */
  @ParameterizedTest
  @ValueSource(strings = { CreateRequestPlugin.ID, RequestCommentPlugin.ID })
  void aMailIsSentWithAnEmptyTitleWhenNoneCanBeRead(String pluginId) {
    notificationUtils.when(() -> NotificationUtils.getProcessTitle(any(NotificationInfo.class), anyString())).thenReturn(null);
    NotificationInfo notification = new NotificationInfo();
    notification.key(pluginId);
    notification.setTo(RECEIVER);
    notification.setLastModifiedDate(System.currentTimeMillis());
    notification.with(NotificationArguments.REQUEST_CREATOR.getKey(), REQUESTER);
    notification.with(NotificationArguments.REQUEST_COMMENT_AUTHOR.getKey(), REQUESTER);
    notification.with(NotificationArguments.REQUEST_TITLE.getKey(), "request");
    notification.with(NotificationArguments.REQUEST_DESCRIPTION.getKey(), "description");
    notification.with(NotificationArguments.PROCESS_URL.getKey(), "/process/1");
    notification.with(NotificationArguments.REQUEST_URL.getKey(), "/request/1");
    notification.with(NotificationArguments.REQUEST_COMMENT.getKey(), "comment");
    notification.with(NotificationArguments.REQUEST_COMMENT_URL.getKey(), "/request/1/comments");
    when(notificationContext.getNotificationInfo()).thenReturn(notification);

    MessageInfo messageInfo = mailTemplateProvider.getTemplateBuilder().get(PluginKey.key(pluginId)).buildMessage(notificationContext);

    assertNotNull(messageInfo);
    ArgumentCaptor<Exception> exceptions = ArgumentCaptor.forClass(Exception.class);
    verify(notificationContext, atLeastOnce()).setException(exceptions.capture());
    exceptions.getAllValues().forEach(e -> assertNull(e, () -> "the mail rendering failed: " + e));
    TemplateContext templateContext = renderedContext.get();
    assertNotNull(templateContext, "the mail body was not rendered");
    assertEquals("", templateContext.get("PROCESS_TITLE"));
  }

  /**
   * The rich text of a request's description and of a comment is rendered with
   * the context of the builder, whose content links show the title of their
   * target only for the user the context names: the context names the receiver
   * of the notification, never the requester or the comment's author.
   */
  @ParameterizedTest
  @ValueSource(strings = { CreateRequestPlugin.ID, CancelRequestPlugin.ID, RequestCommentPlugin.ID })
  void shouldNameTheRecipientOnTheTemplateContext(String pluginId) {
    when(notificationContext.getNotificationInfo()).thenReturn(notificationOf(pluginId));

    mailTemplateProvider.getTemplateBuilder().get(PluginKey.key(pluginId)).buildMessage(notificationContext);

    TemplateContext templateContext = renderedContext.get();
    assertNotNull(templateContext, "the mail body was not rendered");
    assertEquals(RECEIVER, templateContext.get(RECIPIENT_KEY), "The template context must name the receiver of the notification");
    assertEquals(pluginId, templateContext.getPluginId());
    assertEquals("en", templateContext.getLanguage());
    assertEquals("MAIL_CHANNEL", templateContext.getChannelKey().getId());
  }

  private NotificationInfo notificationOf(String pluginId) {
    NotificationInfo notification = new NotificationInfo();
    notification.key(pluginId);
    notification.setTo(RECEIVER);
    notification.setLastModifiedDate(System.currentTimeMillis());
    notification.with(NotificationArguments.REQUEST_CREATOR.getKey(), REQUESTER);
    notification.with(NotificationArguments.REQUEST_COMMENT_AUTHOR.getKey(), REQUESTER);
    notification.with(NotificationArguments.REQUEST_PROCESS.getKey(), "process");
    notification.with(NotificationArguments.REQUEST_TITLE.getKey(), "request");
    notification.with(NotificationArguments.REQUEST_DESCRIPTION.getKey(), "description");
    notification.with(NotificationArguments.PROCESS_URL.getKey(), "/process/1");
    notification.with(NotificationArguments.REQUEST_URL.getKey(), "/request/1");
    notification.with(NotificationArguments.REQUEST_COMMENT.getKey(), "comment");
    notification.with(NotificationArguments.REQUEST_COMMENT_URL.getKey(), "/request/1/comments");
    return notification;
  }
}
