package org.exoplatform.processes.notification.provider;

import org.exoplatform.commons.api.notification.NotificationContext;
import org.exoplatform.commons.api.notification.NotificationMessageUtils;
import org.exoplatform.commons.api.notification.annotation.TemplateConfig;
import org.exoplatform.commons.api.notification.annotation.TemplateConfigs;
import org.exoplatform.commons.api.notification.channel.template.AbstractTemplateBuilder;
import org.exoplatform.commons.api.notification.channel.template.TemplateProvider;
import org.exoplatform.commons.api.notification.model.MessageInfo;
import org.exoplatform.commons.api.notification.model.NotificationInfo;
import org.exoplatform.commons.api.notification.model.PluginKey;
import org.exoplatform.commons.api.notification.service.template.TemplateContext;
import org.exoplatform.commons.notification.template.TemplateUtils;
import org.exoplatform.commons.utils.HTMLEntityEncoder;
import org.exoplatform.commons.utils.TimeConvertUtils;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.processes.notification.plugin.CancelRequestPlugin;
import org.exoplatform.processes.notification.plugin.CreateRequestPlugin;
import org.exoplatform.processes.notification.plugin.ProjectMoveStoppedPlugin;
import org.exoplatform.processes.notification.plugin.RequestCommentPlugin;
import org.exoplatform.processes.notification.utils.NotificationArguments;
import org.exoplatform.processes.notification.utils.NotificationUtils;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.notification.LinkProviderUtils;

import java.util.Calendar;
import java.util.Locale;

@TemplateConfigs(templates = {
    @TemplateConfig(pluginId = CreateRequestPlugin.ID, template = "war:/notification/templates/mail/CreateRequestPlugin.gtmpl"),
    @TemplateConfig(pluginId = CancelRequestPlugin.ID, template = "war:/notification/templates/mail/CancelRequestPlugin.gtmpl"),
    @TemplateConfig(pluginId = RequestCommentPlugin.ID, template = "war:/notification/templates/mail/RequestCommentPlugin.gtmpl"),
    @TemplateConfig(pluginId = ProjectMoveStoppedPlugin.ID, template = "war:/notification/templates/mail/ProjectMoveStoppedPlugin.gtmpl"),})
public class MailTemplateProvider extends TemplateProvider {

  /**
   * The key of the {@link TemplateContext} entry naming the user a rendered
   * notification is addressed to. The content links of the rich text a template
   * renders show the title of their target only for that user, and a restricted
   * label when the context names none. It holds the value of
   * {@code MailTemplateContentTransformerService.RECIPIENT_KEY}
   * (social-component-notification), which the transformer reads; it is a
   * literal so that this module compiles against a social release that does
   * not declare that constant.
   */
  private static final String RECIPIENT_KEY = "RECIPIENT";

  private IdentityManager identityManager;

  public MailTemplateProvider(InitParams initParams, IdentityManager identityManager) {
    super(initParams);
    this.identityManager = identityManager;
    this.templateBuilders.put(PluginKey.key(CreateRequestPlugin.ID), new TemplateBuilder());
    this.templateBuilders.put(PluginKey.key(CancelRequestPlugin.ID), new TemplateBuilder());
    this.templateBuilders.put(PluginKey.key(RequestCommentPlugin.ID), new RequestCommentTemplateBuilder());
    this.templateBuilders.put(PluginKey.key(ProjectMoveStoppedPlugin.ID), new ProjectMoveStoppedTemplateBuilder());
  }

  private class TemplateBuilder extends AbstractTemplateBuilder {

    @Override
    protected MessageInfo makeMessage(NotificationContext notificationContext) {
      NotificationInfo notificationInfo = notificationContext.getNotificationInfo();
      String pluginId = notificationInfo.getKey().getId();

      String language = getLanguage(notificationInfo);
      HTMLEntityEncoder encoder = HTMLEntityEncoder.getInstance();
      TemplateContext templateContext = newTemplateContext(pluginId, notificationInfo, language);
      String requester = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_CREATOR.getKey());
      String processUrl = notificationInfo.getValueOwnerParameter(NotificationArguments.PROCESS_URL.getKey());
      String requestUrl = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_URL.getKey());

      if (pluginId.equals(CreateRequestPlugin.ID)) {
        String requestTitle = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_TITLE.getKey());
        String requestDescription = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_DESCRIPTION.getKey());
        templateContext.put("PROCESS_TITLE", encodedProcessTitle(notificationInfo, language, encoder));
        templateContext.put("REQUEST_TITLE", encoder.encode(requestTitle));
        templateContext.put("REQUEST_DESCRIPTION", requestDescription);
      }
      templateContext.put("PROCESS_URL", encoder.encode(processUrl));
      templateContext.put("REQUEST_URL", encoder.encode(requestUrl));
      buildCommonTemplateParams(templateContext, notificationInfo, language, requester, encoder);
      String subject = TemplateUtils.processSubject(templateContext);
      String body = TemplateUtils.processGroovy(templateContext);

      notificationContext.setException(templateContext.getException());
      MessageInfo messageInfo = new MessageInfo();
      return messageInfo.subject(subject).body(body).end();
    }
  }

  private class RequestCommentTemplateBuilder extends AbstractTemplateBuilder {

    @Override
    protected MessageInfo makeMessage(NotificationContext notificationContext) {
      NotificationInfo notificationInfo = notificationContext.getNotificationInfo();
      String pluginId = notificationInfo.getKey().getId();
      HTMLEntityEncoder encoder = HTMLEntityEncoder.getInstance();
      String requestTitle = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_TITLE.getKey());
      String commentAuthor = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_COMMENT_AUTHOR.getKey());
      String comment = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_COMMENT.getKey());
      String requestCommentUrl = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_COMMENT_URL.getKey());
      String language = getLanguage(notificationInfo);
      TemplateContext templateContext = newTemplateContext(pluginId, notificationInfo, language);
      String commentText = NotificationUtils.formatMention(comment);

      templateContext.put("PROCESS_TITLE", encodedProcessTitle(notificationInfo, language, encoder));
      templateContext.put("REQUEST_TITLE", encoder.encode(requestTitle));
      templateContext.put("REQUEST_COMMENT_AUTHOR", encoder.encode(commentAuthor));
      templateContext.put("REQUEST_COMMENT_URL", encoder.encode(requestCommentUrl));
      templateContext.put("REQUEST_COMMENT", commentText);
      buildCommonTemplateParams(templateContext, notificationInfo, language, commentAuthor, encoder);

      String subject = TemplateUtils.processSubject(templateContext);
      String body = TemplateUtils.processGroovy(templateContext);
      notificationContext.setException(templateContext.getException());
      MessageInfo messageInfo = new MessageInfo();
      return messageInfo.subject(subject).body(body).end();
    }
  }

  private class ProjectMoveStoppedTemplateBuilder extends AbstractTemplateBuilder {

    @Override
    protected MessageInfo makeMessage(NotificationContext notificationContext) {
      NotificationInfo notificationInfo = notificationContext.getNotificationInfo();
      String language = getLanguage(notificationInfo);
      HTMLEntityEncoder encoder = HTMLEntityEncoder.getInstance();
      TemplateContext templateContext = newTemplateContext(notificationInfo.getKey().getId(), notificationInfo, language);
      String processTitle = encodedProcessTitle(notificationInfo, language, encoder);
      String processUrl = encoder.encode(notificationInfo.getValueOwnerParameter(NotificationArguments.PROCESS_URL.getKey()));
      templateContext.put("PROCESS_TITLE", processTitle);
      String subject = TemplateUtils.processSubject(templateContext);
      // The subject is plain text: its rendering decodes the context's values,
      // which the HTML body takes encoded
      templateContext.put("PROCESS_TITLE", processTitle);
      templateContext.put("PROCESS_URL", processUrl);
      buildReceiverTemplateParams(templateContext, notificationInfo, language, encoder);
      String body = TemplateUtils.processGroovy(templateContext);
      notificationContext.setException(templateContext.getException());
      return new MessageInfo().subject(subject).body(body).end();
    }
  }

  /**
   * Creates the template context of a mail notification, naming the user it is
   * addressed to so that the content links of the rich text it renders are
   * resolved for that user.
   *
   * @param pluginId the id of the plugin whose template is processed
   * @param notificationInfo the notification the message is built for
   * @param language the language of the recipient
   * @return a new {@link TemplateContext} on the channel of this provider naming
   *         the notification's recipient
   */
  private TemplateContext newTemplateContext(String pluginId, NotificationInfo notificationInfo, String language) {
    TemplateContext templateContext = TemplateContext.newChannelInstance(getChannelKey(), pluginId, language);
    templateContext.put(RECIPIENT_KEY, notificationInfo.getTo());
    return templateContext;
  }

  /**
   * Returns a notification's process title in a recipient's language, HTML
   * encoded for a mail, or empty when none can be read: the encoder refuses a
   * null text, and a mail is sent without its title rather than not at all.
   *
   * @param notificationInfo the notification
   * @param language the recipient's language
   * @param encoder the mail's HTML encoder
   * @return the encoded process title, or an empty one
   */
  private static String encodedProcessTitle(NotificationInfo notificationInfo, String language, HTMLEntityEncoder encoder) {
    String processTitle = NotificationUtils.getProcessTitle(notificationInfo, language);
    return processTitle == null ? "" : encoder.encode(processTitle);
  }

  private void buildCommonTemplateParams(TemplateContext templateContext,
                                         NotificationInfo notificationInfo,
                                         String language,
                                         String user,
                                         HTMLEntityEncoder encoder) {
    Profile userProfile = NotificationUtils.getUserProfile(user);
    templateContext.put("USER", encoder.encode(userProfile.getFullName()));
    templateContext.put("PROFILE_URL", encoder.encode(userProfile.getUrl()));
    templateContext.put("AVATAR", encoder.encode(LinkProviderUtils.getUserAvatarUrl(userProfile)));
    buildReceiverTemplateParams(templateContext, notificationInfo, language, encoder);
  }

  /**
   * Binds what every mail reads, whoever it is about: its date, its state, its
   * recipient's first name and the footer's links.
   *
   * @param templateContext the context to fill
   * @param notificationInfo the notification
   * @param language the recipient's language
   * @param encoder the mail's HTML encoder
   */
  private void buildReceiverTemplateParams(TemplateContext templateContext,
                                           NotificationInfo notificationInfo,
                                           String language,
                                           HTMLEntityEncoder encoder) {
    Calendar lastModified = Calendar.getInstance();
    lastModified.setTimeInMillis(notificationInfo.getLastModifiedDate());
    templateContext.put("LAST_UPDATED_TIME",
                        TimeConvertUtils.convertXTimeAgoByTimeServer(lastModified.getTime(),
                                                                     "EE, dd yyyy",
                                                                     new Locale(language),
                                                                     TimeConvertUtils.YEAR));
    boolean isRead = Boolean.parseBoolean(notificationInfo.getValueOwnerParameter(NotificationMessageUtils.READ_PORPERTY.getKey()));
    templateContext.put("READ", isRead ? "read" : "unread");
    templateContext.put("NOTIFICATION_ID", notificationInfo.getId());

    Identity receiver = identityManager.getOrCreateIdentity(OrganizationIdentityProvider.NAME, notificationInfo.getTo());
    templateContext.put("FIRST_NAME", encoder.encode(receiver.getProfile().getProperty(Profile.FIRST_NAME).toString()));
    // Footer
    templateContext.put("FOOTER_LINK", LinkProviderUtils.getRedirectUrl("notification_settings", receiver.getRemoteId()));
    templateContext.put("COMPANY_LINK", LinkProviderUtils.getBaseUrl());
  }
}
