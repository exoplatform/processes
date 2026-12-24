/*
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
 */

/**
 * The documents of an entity, a process, a draft or a request, read from the server and following what the
 * Documents drawers attach and detach. The list gives its `entityIdVal`, `entityTypeVal`, `preview` and
 * `attachments`, and AttachmentSubscriptionsMixin.
 */
export default {
  data: () => ({
    listRequest: 0,
    isLoading: false,
  }),
  created() {
    this.initEntityAttachmentsList();
    document.addEventListener('attachment-added', this.onAttachmentAdded);
    document.addEventListener('attachment-removed', this.onAttachmentRemoved);
    this.$root.$on('add-new-created-form-document', this.onFormDocumentCreated);
    this.$root.$on('reset-list-attachments', this.resetList);
    this.$root.$on('init-list-attachments', this.initList);
  },
  beforeDestroy() {
    // A read still in flight is dropped, so that it subscribes to no document once the list is gone
    this.listRequest++;
    // A list re-mounted by its host (the process editor's change of layout) leaves no listener behind
    document.removeEventListener('attachment-added', this.onAttachmentAdded);
    document.removeEventListener('attachment-removed', this.onAttachmentRemoved);
    this.$root.$off('add-new-created-form-document', this.onFormDocumentCreated);
    this.$root.$off('reset-list-attachments', this.resetList);
    this.$root.$off('init-list-attachments', this.initList);
  },
  methods: {
    /**
     * Lists a document attached through the attachments drawer.
     *
     * @param {CustomEvent} event the attachment-added event
     * @returns {void}
     */
    onAttachmentAdded(event) {
      this.attachments.push(event.detail.attachment);
      this.subscribeDocument(event.detail.attachment.id);
      this.$root.$emit('attachments-updated',this.attachments);
    },
    /**
     * Lists a document created from a form, which its creator edits.
     *
     * @param {Object} doc the created document
     * @returns {void}
     */
    onFormDocumentCreated(doc) {
      doc.acl.canEdit = true;
      doc.acl.canView = true;
      this.attachments.push(doc);
      this.subscribeDocument(doc.id);
      this.$root.$emit('attachments-updated', this.attachments);
    },
    /**
     * Removes a detached document from the list.
     *
     * @param {CustomEvent} event the attachment-removed event
     * @returns {void}
     */
    onAttachmentRemoved(event) {
      const index = this.attachments.findIndex(attachment => attachment.id === event.detail.id);
      if (index >= 0) {
        this.attachments.splice(index, 1);
      }
      this.unsubscribeDocument(event.detail.id);
      this.$root.$emit('attachments-updated', this.attachments);
    },
    /** @returns {void} once the list is emptied and its documents' subscriptions released */
    resetList() {
      // A read still in flight belongs to the former opening: it is dropped, and so is the loading it shows
      this.listRequest++;
      this.isLoading = false;
      this.attachments = [];
      // The list stays mounted between the host's openings, which subscribe their own documents
      [...this.subscribedDocuments.keys()].forEach(docId => this.unsubscribeDocument(docId));
    },
    /**
     * Lists the documents of the entity an opening names.
     *
     * @param {Object} event {entityId, entityType, preview}
     * @returns {void}
     */
    initList(event) {
      this.entityIdVal = event.entityId;
      this.entityTypeVal = event.entityType;
      this.preview = !!event.preview;
      this.initEntityAttachmentsList();
    },
    /**
     * Lists the entity's documents. Only the latest read is applied, with the
     * preview state it was asked with: a preview keeps the readable documents
     * only and follows no editor change, since they are another entity's.
     * attachmentsLoaded settles once the list is applied, which withEntity
     * waits for.
     *
     * @returns {void}
     */
    initEntityAttachmentsList() {
      if (this.entityTypeVal && this.entityIdVal) {
        this.isLoading = true;
        // Only the latest read is applied, with the preview state it was asked with
        const request = ++this.listRequest;
        const preview = this.preview;
        // Not reactive: settled once the documents are listed, which withEntity waits for
        this.attachmentsLoaded = this.$processesAttachmentService.getEntityAttachments(this.entityTypeVal, this.entityIdVal).then(attachments => {
          if (request !== this.listRequest) {
            return;
          }
          if (preview) {
            attachments = attachments.filter(attachment => attachment.acl && attachment.acl.canAccess);
          }
          attachments.forEach(attachment => attachment.name = attachment.title);
          // Listed first: a subscription's confirmation releases a document the list does not hold
          this.attachments = attachments;
          if (!preview) {
            attachments.forEach(attachment => this.subscribeDocument(attachment.id));
          }
          this.isLoading = false;
        });
      }
    },
  },
};
