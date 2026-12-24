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
  <div>
    <!-- the list holds the attachments and their events; the task drawer's cards show them -->
    <processes-attachments
      v-show="false"
      ref="supportingDocuments"
      v-model="attachmentList"
      :workflow-parent-space="workflowParentSpace"
      :edit-mode="editDraft"
      :entity-id="entityId"
      :entity-type="entityType"
      :hidden-ids="hiddenIds"
      :preview-workflow-id="previewWorkflowId"
      :prepare-entity="prepareEntity"
      class="request-documents full-width mt-1"
      list-only />
    <template v-if="cardsReady && cardFiles.length">
      <div class="attachmentsPreview mt-2">
        <a
          class="viewAllAttachments primary--text font-weight-bold text-decoration-underline"
          role="button"
          tabindex="0"
          @click="openAttachmentDrawer"
          @keydown.enter.prevent="openAttachmentDrawer">
          {{ $t('attachments.view.all') }} ({{ cardFiles.length }})
        </a>
      </div>
      <notes-attachment-carousel
        :files="cardFiles"
        :space-id="workflowParentSpace && workflowParentSpace.id || null"
        class="request-documents-cards mt-2"
        allow-to-detach
        @detach="detachAttachment" />
    </template>
  </div>
</template>

<script>
/** The files attached with the message of a request being written: the list that holds them, and their cards. */
export default {
  props: {
    /** The request's attachments, synced through the attachments event */
    attachments: {
      type: Array,
      default: () => []
    },
    workflowParentSpace: {
      type: Object,
      default: null
    },
    editDraft: {
      type: Boolean,
      default: false
    },
    entityId: {
      type: [String, Number],
      default: null
    },
    entityType: {
      type: String,
      default: 'task'
    },
    /** The ids of the documents to fill in, which the list does not repeat */
    hiddenIds: {
      type: Array,
      default: () => []
    },
    previewWorkflowId: {
      type: [String, Number],
      default: null
    },
    /** Creates the draft the attachments need */
    prepareEntity: {
      type: Function,
      default: null
    }
  },
  data: () => ({
    cardsReady: !!Vue.options.components['notes-attachment-carousel'],
  }),
  computed: {
    attachmentList: {
      /** @returns {Array} the request's attachments */
      get() {
        return this.attachments;
      },
      /**
       * @param {Array} list the attachments the list reports
       * @returns {void}
       */
      set(list) {
        this.$emit('update:attachments', list);
      }
    },
    /**
     * Lists the attachments the cards show: the attached ones, but the documents to fill in. Before the
     * request has its draft, the list shows the process's documents only, which are not the requester's to
     * detach: no card then.
     *
     * @returns {Array} the attachments shown as cards
     */
    cardFiles() {
      if (!this.entityId) {
        return [];
      }
      const hiddenIds = (this.hiddenIds || []).map(String);
      return (this.attachments || []).filter(attachment => attachment && attachment.id && !hiddenIds.includes(String(attachment.id)));
    }
  },
  /**
   * Loads the Documents module that registers the task drawer's cards, when the page has not loaded it yet.
   *
   * @returns {void}
   */
  created() {
    if (!this.cardsReady) {
      window.require(['PORTLET/documents-portlet/AttachmentApp'], () => this.cardsReady = true);
    }
  },
  methods: {
    /** @returns {Object} the list that holds the attachments, which tells what the editor supports */
    documents() {
      return this.$refs.supportingDocuments;
    },
    /**
     * Opens the list of the attachments, where they can be added, detached or edited.
     *
     * @returns {void}
     */
    openAttachmentDrawer() {
      this.documents().openAttachmentDrawer();
    },
    /**
     * Detaches the attachment a card names, through the list that holds them.
     *
     * @param {Object} attachment the attachment
     * @returns {void}
     */
    detachAttachment(attachment) {
      this.documents().detachAttachment(attachment);
    }
  }
};
</script>
