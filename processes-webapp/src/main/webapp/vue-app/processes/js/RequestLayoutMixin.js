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

import {toProcessDocument} from './ProcessesService.js';

/**
 * The file name a document is stored under, the last segment of its path: a
 * draft's copy of a process document keeps its original's, while its title
 * gets the requester's name and the date.
 *
 * @param {Object} attachment a listed document
 * @returns {String} its stored file name
 */
function storedName(attachment) {
  if (attachment && attachment.fileName) {
    // a process's document to fill in carries its stored name, not its path, which a requester may not read
    return attachment.fileName;
  }
  const path = attachment && attachment.path || '';
  return path.substring(path.lastIndexOf('/') + 1);
}

/**
 * The request drawer's layout state: the process's own documents, which the
 * guide lists and which tell the request's documents to fill in (a draft
 * document stored under a process document's file name is the requester's
 * copy of it) from its supporting documents; the fill state of the whole « Your request »
 * section; and the header's process line, shown once the content is scrolled
 * past the guide's name row. The drawer provides work, attachments,
 * sectionsFill, descriptionHasText, viewMode and openKey, and calls
 * initLayoutState() from each opening.
 */
export default {
  data: () => ({
    processDocuments: [],
    titleLineShown: false,
  }),
  computed: {
    /** @returns {String} the address of the process's image, none when it has none */
    workflowAvatarUrl() {
      return this.work.workFlow && this.work.workFlow.illustrativeAttachment
                                && this.work.workFlow.illustrativeAttachment.id
                                && `${eXo.env.portal.context}/${eXo.env.portal.rest}/v1/processes/illustration/${this.work.workFlow.id}`;
    },
    /** @returns {Array} the request's copies of the process's documents, for the requester to fill in */
    documentsToFill() {
      const names = this.processDocuments.map(storedName);
      return (this.attachments || []).filter(attachment => names.includes(storedName(attachment)));
    },
    /** @returns {Array} the ids of the documents to fill in, which the supporting documents' list leaves out */
    documentsToFillIds() {
      return this.documentsToFill.map(attachment => attachment.id);
    },
    /**
     * The request's required items: the form's required fields as the
     * section reports them, plus each document to fill in, which the request
     * needs filled too; each part is given apart, and requiredMissing counts
     * what is left of both. The optional fields and message are not counted.
     *
     * @returns {Object} {total, filled, missing, requiredMissing, fieldsTotal, fieldsFilled, documentsTotal, documentsFilled}
     */
    requestFill() {
      const fill = this.sectionsFill;
      const fieldsTotal = fill.requiredTotal ?? fill.total ?? 0;
      const fieldsFilled = fill.requiredFilled ?? fill.filled ?? 0;
      const documentsTotal = this.processDocuments.length;
      const documentsFilled = this.hasDraft ? this.documentsToFill.filter(this.isCopyFilled).length : 0;
      return {
        total: fieldsTotal + documentsTotal,
        filled: fieldsFilled + documentsFilled,
        missing: fill.missing || [],
        requiredMissing: (fill.missing || []).length + documentsTotal - documentsFilled,
        fieldsTotal,
        fieldsFilled,
        documentsTotal,
        documentsFilled,
      };
    },
  },
  beforeDestroy() {
    if (this.scrolledContent) {
      this.scrolledContent.removeEventListener('scroll', this.onContentScroll);
    }
  },
  methods: {
    /**
     * Starts the layout state of a newly opened drawer, and reads the
     * process's documents to fill in, which the server gives a requester
     * whatever their right on the process's own files.
     *
     * @returns {void}
     */
    initLayoutState() {
      const openKey = this.openKey;
      const workflowId = this.work && this.work.workFlow && this.work.workFlow.id;
      this.processDocuments = [];
      this.titleLineShown = false;
      if (this.viewMode || !workflowId) {
        return;
      }
      this.$processesService.getDocumentsToFill(workflowId)
        .then(documents => {
          if (openKey === this.openKey) {
            this.processDocuments = (documents || []).map(toProcessDocument);
          }
        })
        .catch(() => null);
    },
    /**
     * @param {Object} copy the request's copy of a process document
     * @returns {Boolean} true once the requester wrote in it: a copy keeps its original's update date until then
     */
    /**
     * @param {Object} attachment a listed document
     * @returns {String} its stored file name
     */
    storedName(attachment) {
      return storedName(attachment);
    },
    isCopyFilled(copy) {
      const original = this.processDocuments.find(attachment => storedName(attachment) === storedName(copy));
      return !!original && !!copy.updated && copy.updated !== original.updated;
    },
    /**
     * Follows the scroll of the drawer's content, which the drawer mounts on
     * its first opening: called once it is opened, and again shortly while
     * the content is not mounted yet.
     *
     * @param {Number} [attempt] how many times the content was looked for
     * @returns {void}
     */
    watchContentScroll(attempt = 0) {
      const content = this.$refs.work && this.$refs.work.$el && this.$refs.work.$el.querySelector('.drawerContent');
      if (!content && attempt < 10) {
        // The drawer tells it is opened before it mounts its content
        window.setTimeout(() => this.watchContentScroll(attempt + 1), 150);
        return;
      }
      if (content && content !== this.scrolledContent) {
        // Not reactive: the element whose scroll is followed
        this.scrolledContent = content;
        content.addEventListener('scroll', this.onContentScroll, {passive: true});
      }
    },
    /**
     * Shows the header's process line once the guide's name row scrolled out.
     *
     * @returns {void}
     */
    onContentScroll() {
      const row = this.$refs.guide && this.$refs.guide.$refs.nameRow;
      this.titleLineShown = !!row && row.getBoundingClientRect().bottom < this.scrolledContent.getBoundingClientRect().top;
    },
  },
};
