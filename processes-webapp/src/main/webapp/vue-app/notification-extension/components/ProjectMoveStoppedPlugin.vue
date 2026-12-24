<!--
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
-->

<template>
  <user-notification-template
    :notification="notification"
    :message="message"
    :url="processUrl">
    <template #avatar>
      <v-icon size="28" color="warning">fas fa-exclamation-triangle</v-icon>
    </template>
  </user-notification-template>
</template>
<script>
import {getProcessTitle} from '../js/ProcessTitle.js';

export default {
  props: {
    notification: {
      type: Object,
      default: null,
    },
  },
  data: () => ({
    translatedProcessTitle: null,
  }),
  computed: {
    processTitle() {
      return this.translatedProcessTitle || this.notification?.parameters?.REQUEST_PROCESS || '';
    },
    processUrl() {
      return this.notification?.parameters?.PROCESS_URL;
    },
    /**
     * Builds the message, which the notification renders as HTML: the process title is escaped.
     *
     * @returns {String} the message
     */
    message() {
      const title = this.processTitle.replace(/[&<>"']/g, c => `&#${c.charCodeAt(0)};`);
      return this.$t('Notification.process.move.stopped', {0: `<span class="font-weight-bold">${title}</span>`});
    },
  },
  created() {
    getProcessTitle(this.notification).then(title => this.translatedProcessTitle = title);
  },
};
</script>
