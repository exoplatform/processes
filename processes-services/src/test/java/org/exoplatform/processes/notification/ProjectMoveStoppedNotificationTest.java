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
package org.exoplatform.processes.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import org.apache.commons.text.StringEscapeUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.api.notification.NotificationContext;
import org.exoplatform.commons.api.notification.model.MessageInfo;
import org.exoplatform.commons.api.notification.model.NotificationInfo;
import org.exoplatform.commons.api.notification.model.PluginKey;
import org.exoplatform.commons.api.notification.plugin.NotificationPluginUtils;
import org.exoplatform.commons.api.notification.service.template.TemplateContext;
import org.exoplatform.commons.notification.impl.NotificationContextImpl;
import org.exoplatform.commons.notification.template.TemplateUtils;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.commons.utils.TimeConvertUtils;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.notification.plugin.ProjectMoveStoppedPlugin;
import org.exoplatform.processes.notification.provider.MailTemplateProvider;
import org.exoplatform.processes.notification.provider.PushTemplateProvider;
import org.exoplatform.processes.notification.pwa.ProjectMoveStoppedPwaPlugin;
import org.exoplatform.processes.notification.utils.NotificationArguments;
import org.exoplatform.processes.service.ProcessTranslationService;
import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.idgenerator.IDGeneratorService;
import org.exoplatform.services.resources.LocaleConfig;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.social.notification.LinkProviderUtils;

/**
 * The notification of a stopped move: who receives it, and what each channel
 * says, the process named in the receiver's language and never by a user.
 */
class ProjectMoveStoppedNotificationTest {

  private static final String                   LINK     = "/portal/dw/processes/7/editProcess";

  private static final Path                     LOCALE   = Path.of("../processes-webapp/src/main/resources/locale");

  private final Map<String, Object>             rendered = new HashMap<>();

  private MockedStatic<CommonsUtils>            commonsUtils;

  private MockedStatic<ExoContainerContext>     containerContext;

  private MockedStatic<TemplateUtils>           templateUtils;

  private MockedStatic<NotificationPluginUtils> pluginUtils;

  private MockedStatic<LinkProviderUtils>       linkProviderUtils;

  private MockedStatic<TimeConvertUtils>        timeConvertUtils;

  private SpaceService                          spaceService;

  private WorkFlow                              workFlow;

  /**
   * Builds process 7 « Leave », translated « Congés & absences » in French,
   * managed by space 3, whose managers are mary and john and members are four.
   *
   * @throws Exception never, the services are mocks
   */
  @BeforeEach
  void setUp() throws Exception {
    workFlow = new WorkFlow();
    workFlow.setId(7L);
    workFlow.setTitle("Leave");
    workFlow.setSpaceId("3");
    ProcessesService processesService = mock(ProcessesService.class);
    when(processesService.getWorkFlow(7L, null)).thenReturn(workFlow);
    ProcessTranslationService translationService = mock(ProcessTranslationService.class);
    when(translationService.getTitle(workFlow, Locale.FRENCH)).thenReturn("Congés & absences");
    Space space = new Space();
    space.setManagers(new String[] { "mary", "john" });
    space.setMembers(new String[] { "mary", "john", "paul", "root" });
    spaceService = mock(SpaceService.class);
    when(spaceService.getSpaceById("3")).thenReturn(space);
    containerContext = mockStatic(ExoContainerContext.class);
    containerContext.when(() -> ExoContainerContext.getService(IDGeneratorService.class)).thenReturn(null);
    commonsUtils = mockStatic(CommonsUtils.class);
    commonsUtils.when(CommonsUtils::getCurrentDomain).thenReturn("https://company.example.com");
    commonsUtils.when(() -> CommonsUtils.getService(ProcessesService.class)).thenReturn(processesService);
    commonsUtils.when(() -> CommonsUtils.getService(ProcessTranslationService.class)).thenReturn(translationService);
    commonsUtils.when(() -> CommonsUtils.getService(SpaceService.class)).thenReturn(spaceService);
    pluginUtils = mockStatic(NotificationPluginUtils.class);
    pluginUtils.when(() -> NotificationPluginUtils.getLanguage(anyString())).thenReturn("fr");
    linkProviderUtils = mockStatic(LinkProviderUtils.class);
    timeConvertUtils = mockStatic(TimeConvertUtils.class);
    templateUtils = mockStatic(TemplateUtils.class);
    templateUtils.when(() -> TemplateUtils.processSubject(any())).thenAnswer(invocation -> {
      // As commons renders a subject: it decodes the values of the context
      TemplateContext context = invocation.getArgument(0);
      context.replaceAll((key, value) -> value instanceof String text ? StringEscapeUtils.unescapeHtml4(text) : value);
      return "subject";
    });
    templateUtils.when(() -> TemplateUtils.processGroovy(any())).thenAnswer(invocation -> {
      rendered.putAll(invocation.getArgument(0));
      return "body";
    });
  }

  @AfterEach
  void tearDown() {
    List.of(templateUtils, timeConvertUtils, linkProviderUtils, pluginUtils, commonsUtils, containerContext).forEach(MockedStatic::close);
  }

  /**
   * The receivers are the managers of the managing space, whole, and no other
   * member; the notification comes from no user. Mutation: read the members and
   * paul and root receive it.
   */
  @Test
  void onlyTheManagersOfTheManagingSpaceReceiveIt() {
    NotificationInfo notification = build("7");
    assertEquals(List.of("mary", "john"), notification.getSendToUserIds());
    assertEquals("7", notification.getValueOwnerParameter(NotificationArguments.WORKFLOW_ID.getKey()));
    assertEquals("Leave", notification.getValueOwnerParameter(NotificationArguments.REQUEST_PROCESS.getKey()));
    assertTrue(notification.getFrom() == null || notification.getFrom().isEmpty());

    when(spaceService.getSpaceById("3")).thenReturn(new Space());
    assertEquals(List.of(), build("7").getSendToUserIds(), "a space with no manager");
    assertEquals(List.of(), build("8").getSendToUserIds(), "a process deleted meanwhile");
  }

  /**
   * A notification that names no process is not sent. Mutation: answer true.
   */
  @Test
  void aNotificationWithoutAProcessIsNotValid() {
    ProjectMoveStoppedPlugin plugin = new ProjectMoveStoppedPlugin(new InitParams());
    NotificationContext ctx = NotificationContextImpl.cloneInstance();
    assertFalse(plugin.isValid(ctx));
    ctx.append(NotificationArguments.WORKFLOW_ID, "7");
    assertTrue(plugin.isValid(ctx));
  }

  /**
   * The mail names the process in the receiver's language, encoded in its
   * body, and links to it; it needs no user. Mutation: leave the title the
   * subject decoded and the body holds a bare ampersand; bind the first name
   * before the subject and the body holds its markup.
   */
  @Test
  void theMailNamesTheProcessEncoded() {
    IdentityManager identityManager = mock(IdentityManager.class);
    Identity receiver = new Identity(OrganizationIdentityProvider.NAME, "mary");
    Profile profile = new Profile(receiver);
    profile.setProperty(Profile.FIRST_NAME, "Mary <b>");
    receiver.setProfile(profile);
    when(identityManager.getOrCreateIdentity(OrganizationIdentityProvider.NAME, "mary")).thenReturn(receiver);
    linkProviderUtils.when(() -> LinkProviderUtils.getRedirectUrl("notification_settings", "mary")).thenReturn("/settings");
    linkProviderUtils.when(LinkProviderUtils::getBaseUrl).thenReturn("https://company.example.com");

    NotificationContext ctx = received();
    MessageInfo message = new MailTemplateProvider(channel("MAIL_CHANNEL"), identityManager).getTemplateBuilder()
                                                                                          .get(PluginKey.key(ProjectMoveStoppedPlugin.ID))
                                                                                          .buildMessage(ctx);
    assertNull(ctx.getException());
    assertEquals("body", message.getBody());
    String title = (String) rendered.get("PROCESS_TITLE");
    assertTrue(title.contains("&amp;") && !title.contains("& "), title);
    assertTrue(String.valueOf(rendered.get("PROCESS_URL")).contains("editProcess"));
    assertEquals("Mary &lt;b&gt;", rendered.get("FIRST_NAME"));
    assertEquals("/settings", rendered.get("FOOTER_LINK"));
    assertEquals("https://company.example.com", rendered.get("COMPANY_LINK"));
    assertFalse(rendered.containsKey("USER"));
  }

  /**
   * The push names the process in the receiver's language and no user.
   * Mutation: read the requester's profile, which this notification has not.
   */
  @Test
  void thePushNamesTheProcess() {
    MessageInfo message = new PushTemplateProvider(channel("PUSH_CHANNEL")).getTemplateBuilder()
                                                                           .get(PluginKey.key(ProjectMoveStoppedPlugin.ID))
                                                                           .buildMessage(received());
    assertEquals("body", message.getBody());
    assertEquals("Congés & absences", rendered.get("PROCESS_TITLE"));
    assertFalse(rendered.containsKey("USER"));
  }

  /**
   * The mobile push says the sentence in the receiver's language and opens the
   * process, its link without the domain. Mutation: use the stored title, or
   * keep the domain.
   */
  @Test
  void theMobilePushOpensTheProcess() {
    ResourceBundleService bundles = mock(ResourceBundleService.class);
    when(bundles.getSharedString("pwa.notification.ProjectMoveStoppedPwaPlugin.title", Locale.FRENCH)).thenReturn("Processus {0}");
    LocaleConfig localeConfig = mock(LocaleConfig.class);
    when(localeConfig.getLocale()).thenReturn(Locale.FRENCH);
    IdentityManager identityManager = mock(IdentityManager.class);
    ProjectMoveStoppedPwaPlugin plugin = new ProjectMoveStoppedPwaPlugin(bundles, identityManager);
    assertEquals(ProjectMoveStoppedPlugin.ID, plugin.getId());
    assertEquals(identityManager, plugin.getIdentityManager());
    assertEquals("Processus Congés & absences", plugin.process(notification(), localeConfig).getTitle());
    assertEquals(LINK, plugin.process(notification(), localeConfig).getUrl());
  }

  /**
   * The English labels are the ones the story gives, the same sentence onsite,
   * by mail and by push. Mutation: change a word in one bundle.
   *
   * @throws IOException when a bundle can't be read
   */
  @Test
  void theLabelsAreTheStorysOnes() throws IOException {
    String sentence = "The requests of the process {0} could not be moved to its new project. Save the process again to retry.";
    Properties labels = bundle("notification/ProcessesNotification_en.properties");
    assertEquals(sentence, labels.getProperty("Notification.process.move.stopped"));
    assertEquals("The requests of $PROCESS_TITLE could not be moved", labels.getProperty("Notification.subject.ProjectMoveStoppedPlugin"));
    assertEquals("Open the process", labels.getProperty("Notification.label.openTheProcess"));
    assertEquals(sentence, bundle("commons/Commons_en.properties").getProperty("pwa.notification.ProjectMoveStoppedPwaPlugin.title"));
  }

  private static Properties bundle(String name) throws IOException {
    Properties properties = new Properties();
    try (InputStream stream = Files.newInputStream(LOCALE.resolve(name))) {
      properties.load(stream);
    }
    return properties;
  }

  private static NotificationInfo build(String workflowId) {
    NotificationContext ctx = NotificationContextImpl.cloneInstance();
    ctx.append(NotificationArguments.WORKFLOW_ID, workflowId);
    ctx.append(NotificationArguments.REQUEST_PROCESS, "Leave");
    ctx.append(NotificationArguments.PROCESS_URL, LINK);
    return new ProjectMoveStoppedPlugin(new InitParams()).buildNotification(ctx);
  }

  private static NotificationInfo notification() {
    NotificationInfo notification = new NotificationInfo();
    notification.key(ProjectMoveStoppedPlugin.ID);
    notification.setTo("mary");
    notification.setLastModifiedDate(System.currentTimeMillis());
    notification.with(NotificationArguments.WORKFLOW_ID.getKey(), "7");
    notification.with(NotificationArguments.REQUEST_PROCESS.getKey(), "Leave");
    notification.with(NotificationArguments.PROCESS_URL.getKey(), "https://company.example.com" + LINK);
    return notification;
  }

  private static NotificationContext received() {
    NotificationContext ctx = NotificationContextImpl.cloneInstance();
    ctx.setNotificationInfo(notification());
    return ctx;
  }

  private static InitParams channel(String id) {
    ValueParam param = new ValueParam();
    param.setName("channel-id");
    param.setValue(id);
    InitParams params = new InitParams();
    params.addParameter(param);
    return params;
  }
}
