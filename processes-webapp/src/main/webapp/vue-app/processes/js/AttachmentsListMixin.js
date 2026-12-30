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
 * Documents drawers attach and detach. It keeps the ids of the files uploaded or created since it was last reset,
 * the only ones a request's submission may move from where they lie. The list gives its `entityIdVal`, `entityTypeVal`, `preview` and
 * `attachments`, and AttachmentSubscriptionsMixin.
 */
export default {
  data: () => ({
    listRequest: 0,
    // Counts the times the list was reset, destroyed or given another entity: what waited for its documents before is not done after
    droppedReads: 0,
    isLoading: false,
    // True from a refused submission, which may have changed the documents, until they are read again
    outdated: false,
    uploadedAttachmentIds: [],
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
    // A read still in flight subscribes to no document once the list is gone
    this.dropRead();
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
      this.recordOrigin(event.detail.attachment);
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
      this.uploadedAttachmentIds.push(doc.id);
      this.attachments.push(doc);
      this.subscribeDocument(doc.id);
      this.$root.$emit('attachments-updated', this.attachments);
    },
    /**
     * Keeps the id of a file that was uploaded or created, and forgets the one of a file picked from a drive. An
     * upload that met a file of its name, whose user chose what to do of it, may be a new version of that file,
     * which was there before: it is not kept.
     *
     * @param {Object} attachment the attached document
     * @returns {void}
     */
    recordOrigin(attachment) {
      this.uploadedAttachmentIds = this.uploadedAttachmentIds.filter(id => id !== attachment.id);
      if (['device', 'created'].includes(attachment.source) && attachment.waitAction !== false) {
        this.uploadedAttachmentIds.push(attachment.id);
      }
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
      // A read still in flight belongs to the former opening
      this.dropRead();
      this.attachments = [];
      this.uploadedAttachmentIds = [];
      // The list stays mounted between the host's openings, which subscribe their own documents
      [...this.subscribedDocuments.keys()].forEach(docId => this.unsubscribeDocument(docId));
    },
    /** @returns {void} once the read in flight is ignored, the loading it shows ended and who waits for it released */
    dropRead() {
      this.listRequest++;
      this.droppedReads++;
      this.isLoading = false;
      this.outdated = false;
    },
    /**
     * Lists the documents of the entity an opening names.
     *
     * @param {Object} event {entityId, entityType, preview}
     * @returns {void}
     */
    initList(event) {
      if (event.entityId !== this.entityIdVal || event.entityType !== this.entityTypeVal) {
        // What waits for the documents of the former entity isn't for this one
        this.dropRead();
      }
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
     * and upToDate wait for.
     *
     * @returns {void}
     */
    initEntityAttachmentsList() {
      if (this.entityTypeVal && this.entityIdVal) {
        this.isLoading = true;
        // Only the latest read is applied, with the preview state it was asked with
        const request = ++this.listRequest;
        const preview = this.preview;
        // Not reactive: settled once the documents are listed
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
          this.outdated = false;
        }).catch(e => {
          if (request === this.listRequest) {
            this.isLoading = false;
            throw e;
          }
        });
      }
    },
    /**
     * Reads the documents again after a refused submission: a copy may have
     * taken a document's place, under another id.
     *
     * @returns {Promise} settled as upToDate
     */
    refreshList() {
      this.outdated = !!(this.entityTypeVal && this.entityIdVal);
      this.initEntityAttachmentsList();
      return this.upToDate();
    },
    /**
     * Waits for the documents to be the entity's, reading them again when the
     * last read failed.
     *
     * @returns {Promise} resolved with true once they are, or with false when the
     *          list was reset, destroyed or given another entity meanwhile, rejected when they can't be read
     */
    upToDate() {
      if (!this.outdated) {
        return Promise.resolve(true);
      }
      if (!this.isLoading) {
        this.initEntityAttachmentsList();
      }
      // A read another one replaced settles without applying its list: the last one is waited for
      const droppedReads = this.droppedReads;
      return this.attachmentsLoaded.then(() => droppedReads === this.droppedReads && this.upToDate());
    },
  },
};
