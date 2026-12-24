package org.exoplatform.processes.notification.provider;

import org.exoplatform.commons.api.notification.NotificationContext;
import org.exoplatform.commons.api.notification.annotation.TemplateConfig;
import org.exoplatform.commons.api.notification.annotation.TemplateConfigs;
import org.exoplatform.commons.api.notification.channel.template.AbstractTemplateBuilder;
import org.exoplatform.commons.api.notification.channel.template.TemplateProvider;
import org.exoplatform.commons.api.notification.model.MessageInfo;
import org.exoplatform.commons.api.notification.model.NotificationInfo;
import org.exoplatform.commons.api.notification.model.PluginKey;
import org.exoplatform.commons.api.notification.service.template.TemplateContext;
import org.exoplatform.commons.notification.template.TemplateUtils;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.processes.notification.plugin.CancelRequestPlugin;
import org.exoplatform.processes.notification.plugin.CreateRequestPlugin;
import org.exoplatform.processes.notification.plugin.ProjectMoveStoppedPlugin;
import org.exoplatform.processes.notification.plugin.RequestCommentPlugin;
import org.exoplatform.processes.notification.utils.NotificationArguments;
import org.exoplatform.processes.notification.utils.NotificationUtils;
import org.exoplatform.social.core.identity.model.Profile;

@TemplateConfigs(templates = {
    @TemplateConfig(pluginId = CreateRequestPlugin.ID, template = "war:/notification/templates/push/CreateRequestPlugin.gtmpl"),
    @TemplateConfig(pluginId = CancelRequestPlugin.ID, template = "war:/notification/templates/push/CancelRequestPlugin.gtmpl"),
    @TemplateConfig(pluginId = RequestCommentPlugin.ID, template = "war:/notification/templates/push/RequestCommentPlugin.gtmpl"),
    @TemplateConfig(pluginId = ProjectMoveStoppedPlugin.ID, template = "war:/notification/templates/push/ProjectMoveStoppedPlugin.gtmpl"),})
public class PushTemplateProvider extends TemplateProvider {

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

  public PushTemplateProvider(InitParams initParams) {
    super(initParams);
    this.templateBuilders.put(PluginKey.key(CreateRequestPlugin.ID), new TemplateBuilder());
    this.templateBuilders.put(PluginKey.key(CancelRequestPlugin.ID), new TemplateBuilder());
    this.templateBuilders.put(PluginKey.key(RequestCommentPlugin.ID), new TemplateBuilder());
    this.templateBuilders.put(PluginKey.key(ProjectMoveStoppedPlugin.ID), new TemplateBuilder());
  }

  private class TemplateBuilder extends AbstractTemplateBuilder {

    @Override
    protected MessageInfo makeMessage(NotificationContext notificationContext) {
      NotificationInfo notificationInfo = notificationContext.getNotificationInfo();
      String pluginId = notificationInfo.getKey().getId();
      String language = getLanguage(notificationInfo);
      TemplateContext templateContext = newTemplateContext(pluginId, notificationInfo, language);
      String requester = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_CREATOR.getKey());
      String processTitle = NotificationUtils.getProcessTitle(notificationInfo, language);

      if (pluginId.equals(RequestCommentPlugin.ID)) {
        String requestTitle = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_TITLE.getKey());
        String commentAuthor = notificationInfo.getValueOwnerParameter(NotificationArguments.REQUEST_COMMENT_AUTHOR.getKey());
        Profile userProfile = NotificationUtils.getUserProfile(commentAuthor);
        templateContext.put("REQUEST_TITLE", requestTitle);
        templateContext.put("REQUEST_COMMENT_AUTHOR", commentAuthor);
        templateContext.put("USER", userProfile.getFullName());
      } else if (!pluginId.equals(ProjectMoveStoppedPlugin.ID)) {
        // A stopped move is the platform's notification: it names no user
        Profile userProfile = NotificationUtils.getUserProfile(requester);
        templateContext.put("USER", userProfile.getFullName());
      }
      templateContext.put("PROCESS_TITLE", processTitle);
      String body = TemplateUtils.processGroovy(templateContext);
      notificationContext.setException(templateContext.getException());
      MessageInfo messageInfo = new MessageInfo();
      return messageInfo.body(body).end();
    }
  }

  /**
   * Creates the template context of a push notification, naming the user it is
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
}
