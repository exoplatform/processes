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

/** Tells which documents the platform's editor opens, for writing, filling or reading. The list gives `editWorkflow`. */
export default {
  data: () => ({
    supportedDocuments: null,
  }),
  created() {
    document.addEventListener('documents-supported-document-types-updated', this.refreshSupportedDocumentExtensions);
    this.refreshSupportedDocumentExtensions();
  },
  beforeDestroy() {
    document.removeEventListener('documents-supported-document-types-updated', this.refreshSupportedDocumentExtensions);
  },
  methods: {
    isFileEditable(attachment) {
      const type = attachment && attachment.mimetype || '';
      return this.supportedDocuments && this.supportedDocuments.filter(doc => doc.edit && doc.mimeType === type
                                                                                && !attachment.cloudDriveFile).length > 0;
    },
    /**
     * @param {Object} attachment a listed document
     * @returns {Boolean} true when the editor supports the document's type, so it opens there in view mode: the
     *          test attachment-item makes before leaving a document out of its preview
     */
    isFileSupported(attachment) {
      const type = attachment && attachment.mimetype || '';
      return !!this.supportedDocuments && this.supportedDocuments.some(doc => doc.mimeType === type);
    },
    isFileFillable(attachment) {
      const type = attachment && attachment.mimetype || '';
      return !this.editWorkflow && type === 'application/pdf';
    },
    refreshSupportedDocumentExtensions () {
      this.supportedDocuments = extensionRegistry.loadExtensions('documents', 'supported-document-types');
    },
  },
};
