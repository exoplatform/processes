<!--
Copyright (C) 2026 eXo Platform SAS.
This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.
This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.
You should have received a copy of the GNU Affero General Public License
along with this program. If not, see <http://www.gnu.org/licenses/>.
-->
<template>
  <!-- the message and its files; with neither, no block shows, but the list stays mounted, since it
       loads the request's files, among them the documents to fill in the card shows -->
  <div
    id="requestDetailMessage"
    :class="hasMessage && 'mb-5'"
    class="requestViewBody-message">
    <template v-if="hasMessageText">
      <div class="text-header mb-2">{{ $t('processes.work.message.to.manager') }}</div>
      <div
        v-sanitized-html="work.description"
        class="work-description rich-editor-content"></div>
    </template>
    <!-- the message's files as the task drawer shows a task's attachments, read-only: the platform's link to
         the list drawer, then its cards; the request is sent, and its documents to fill in stay in their card -->
    <template v-if="attachmentAppReady && messageFiles.length">
      <attachment-app
        :key="`requestFiles${openKey}`"
        :entity-id="String(work.id)"
        :entity-type="entityType"
        :excluded-ids="documentIds"
        :class="hasMessageText && 'mt-2'"
        readonly>
        <template #attachmentsList></template>
        <template #attachedFilesList="{attachments}">
          <div class="attachmentsPreview v-card__text ms-3 pa-0">
            <a
              v-if="attachments.length"
              class="viewAllAttachments primary--text font-weight-bold text-decoration-underline"
              role="button"
              tabindex="0"
              @keydown.enter.prevent="$event.currentTarget.click()">
              {{ $t('attachments.view.all') }} ({{ attachments.length }})
            </a>
          </div>
        </template>
      </attachment-app>
      <notes-attachment-carousel
        :key="`requestCards${openKey}`"
        :entity-id="String(work.id)"
        :entity-type="entityType"
        :space-id="workflowParentSpace && workflowParentSpace.id || null"
        :excluded-ids="documentIds"
        readonly />
    </template>
    <!-- not shown: it loads the request's files, which the document card and the platform list read -->
    <processes-attachments
      v-show="false"
      ref="attachments"
      v-model="attachmentList"
      :workflow-parent-space="workflowParentSpace"
      :entity-id="work.id"
      :entity-type="entityType"
      :hidden-ids="documentIds"
      list-only
      readonly />
  </div>
</template>

<script>
/** The message of a sent request and the files attached with it, read-only. */
export default {
  props: {
    /** The request viewed */
    work: {
      type: Object,
      default: null
    },
    /** The request's attachments, v-model */
    value: {
      type: Array,
      default: () => []
    },
    entityType: {
      type: String,
      default: 'task'
    },
    workflowParentSpace: {
      type: Object,
      default: null
    },
    /** The request's copies of its process's documents to fill in, which their own card shows */
    documents: {
      type: Array,
      default: () => []
    },
    /** The drawer's opening, which mounts the files' list and cards afresh */
    openKey: {
      type: Number,
      default: 0
    }
  },
  data: () => ({
    attachmentAppReady: !!Vue.options.components.AttachmentApp && !!Vue.options.components['notes-attachment-carousel'],
  }),
  computed: {
    attachmentList: {
      /** @returns {Array} the request's attachments */
      get() {
        return this.value;
      },
      /**
       * @param {Array} list the attachments the list reports
       * @returns {void}
       */
      set(list) {
        this.$emit('input', list);
      }
    },
    /**
     * Lists the ids of the documents to fill in, which the card shows rather than the message's files.
     *
     * @returns {Array} the ids
     */
    documentIds() {
      return this.documents.map(document => document.id);
    },
    /**
     * Lists the files attached with the message: the request's files but its documents to fill in.
     *
     * @returns {Array} the files
     */
    messageFiles() {
      return (this.value || []).filter(attachment => !this.documentIds.includes(attachment.id));
    },
    /**
     * Tells whether the request has a message block to show: its text, or files attached with it.
     *
     * @returns {Boolean} true when the request has either
     */
    hasMessage() {
      return this.hasMessageText || this.messageFiles.length > 0;
    },
    /**
     * Tells whether the message holds text, an image or an embed: an editor left empty stores an empty
     * paragraph, which takes no heading.
     *
     * @returns {Boolean} true when the message has content to show
     */
    hasMessageText() {
      const description = this.work && this.work.description || '';
      return /<(img|iframe|video|oembed)\b/i.test(description) || !!description.replace(/<[^>]*>/g, '').replace(/&nbsp;/g, ' ').trim();
    }
  },
  /**
   * Loads, when the page has not loaded them yet, the Documents modules that show the request's files.
   *
   * @returns {void}
   */
  created() {
    // the task drawer's attachments: the list's link, registered by the Documents integration, and the cards,
    // registered by the Documents attachment application
    if (!this.attachmentAppReady) {
      window.require(['SHARED/AttachmentIntegration', 'PORTLET/documents-portlet/AttachmentApp'], () => this.attachmentAppReady = true);
    }
  },
  methods: {
    /**
     * Tells whether the platform's editor opens a file, so that a sent request's document opens there in
     * view mode rather than in the preview.
     *
     * @param {Object} attachment a document
     * @returns {Boolean} true when the editor supports it
     */
    isFileSupported(attachment) {
      return !!this.$refs.attachments && this.$refs.attachments.isFileSupported(attachment);
    }
  }
};
</script>
