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
 * Adding documents to an entity and detaching them, through the Documents drawers. The list gives its props
 * and `attachments`, and AttachmentsListMixin.
 */
export default {
  data: () => ({
    // The ids of the documents whose detach is under way, so that a second click sends no second detach
    detaching: [],
  }),
  computed: {
    /**
     * Builds the configuration Documents' drawers open with: the entity, its files, whether they are attached to
     * it, and excludedIds, the documents to fill in, which the drawers neither list nor detach.
     *
     * @returns {Object} the drawers' opening configuration
     */
    attachmentDrawerParams() {
      return {
        entityType: this.entityType,
        entityId: this.entityId,
        defaultFolder: 'Documents',
        sourceApp: 'processesApp',
        attachments: JSON.parse(JSON.stringify(this.attachments)),
        // the documents another list shows are neither listed nor detached there
        excludedIds: this.hiddenIds,
        spaceId: this.workflowParentSpace && this.workflowParentSpace.id,
        attachToEntity: this.editMode,
        openAttachmentsInEditor: true,
        canFillAttachments: !this.editWorkflow
      };
    },
  },
  methods: {
    /**
     * Detaches a document: from the entity first when the list attaches its documents to it (a draft), as
     * the Documents drawer does, then from the list, through the attachment-removed event every list of the
     * page follows.
     *
     * @param {Object} attachment the document
     * @returns {Promise} settled once the document is detached, or its failure shown
     */
    detachAttachment(attachment) {
      if (!attachment || !attachment.id || this.detaching.includes(attachment.id)) {
        return Promise.resolve();
      }
      this.detaching.push(attachment.id);
      const outdated = this.outdated;
      return this.upToDate()
        .then(current => {
          if (!current) {
            return;
          }
          if (outdated && !this.attachments.some(listed => listed.id === attachment.id)) {
            // The new list shows the document under another id: its card is the one to detach
            return;
          }
          return this.detachListed(attachment);
        })
        .catch(() => this.$root.$emit('show-alert', {type: 'error', message: this.$t('processes.work.attachment.detach.error')}))
        .finally(() => this.detaching.splice(this.detaching.indexOf(attachment.id), 1));
    },
    /**
     * @param {Object} attachment a document of the list
     * @returns {Promise} resolved once it is detached and the lists of the page told
     */
    detachListed(attachment) {
      const detached = this.editMode && this.entityId
        ? this.$processesAttachmentService.removeEntityAttachment(this.entityType, this.entityId, attachment.id)
        : Promise.resolve();
      return detached.then(() => document.dispatchEvent(new CustomEvent('attachment-removed', {detail: attachment})));
    },
    /**
     * Opens the drawer that adds a document to the entity, once it exists.
     *
     * @returns {void}
     */
    openAddDocumentDrawer() {
      this.withEntity(() => document.dispatchEvent(new CustomEvent('open-attachments-app-drawer', {detail: this.attachmentDrawerParams})));
    },
    /**
     * Opens the list of the entity's documents, or the drawer that adds one
     * when it has none. The choice waits for the entity, whose creation may
     * give it documents.
     *
     * @returns {void}
     */
    openAttachmentDrawer() {
      this.withEntity(() => document.dispatchEvent(new CustomEvent(this.attachments.length === 0 ? 'open-attachments-app-drawer'
        : 'open-attachments-list-drawer', {detail: this.attachmentDrawerParams})));
    },
    /**
     * Runs an action once the attachments have an entity: at once when there
     * is one or nothing prepares it, else after prepareEntity resolved, the
     * new entity reached the props and its documents were listed. Documents a
     * refused submission may have changed are read again first, and the action
     * is dropped when the list is reset, destroyed or given another entity
     * meanwhile.
     *
     * @param {Function} action the action
     * @returns {void}
     */
    withEntity(action) {
      if (this.outdated) {
        this.upToDate()
          .then(current => current && action())
          .catch(() => this.$root.$emit('show-alert', {type: 'error', message: this.$t('processes.work.attachments.read.error')}));
        return;
      }
      if (this.entityId || !this.prepareEntity) {
        action();
        return;
      }
      this.prepareEntity()
        .then(() => this.$nextTick())
        .then(() => this.attachmentsLoaded && this.attachmentsLoaded.catch(() => null))
        .then(action)
        .catch(() => {
          // The preparation was refused, and its caller shows why
        });
    },
  },
};
