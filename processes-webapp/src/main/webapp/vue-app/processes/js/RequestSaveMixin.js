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

import {KEPT_INSIDE_CODE, leftOutFilesMessage} from './LeftOutFiles.js';
import {formsRefusalMessage, refusalOf} from './SaveRefusal.js';

/** The codes of a refused request or draft save that are shown with their own label */
const REQUEST_SAVE_ERROR_CODES = [
  'processes.request.formValuesInvalid',
  'processes.request.formValuesUnsupported',
  'processes.request.draftMismatch',
  'attachment_is_not_a_document',
  'processes.project.noStatus',
  'processes.project.notFound',
];

/**
 * Sends the request, and saves the draft, the request drawer gives (`add-work`, `create-work-draft`,
 * `update-work-draft`), then tells the page the outcome, which the drawer and « My requests » follow.
 * The application gives `displayMessage`.
 */
export default {
  created() {
    this.$root.$on('add-work', this.addWork);
    this.$root.$on('create-work-draft', this.onCreateWorkDraft);
    this.$root.$on('update-work-draft', this.updateWorkDraft);
  },
  beforeDestroy() {
    this.$root.$off('add-work', this.addWork);
    this.$root.$off('create-work-draft', this.onCreateWorkDraft);
    this.$root.$off('update-work-draft', this.updateWorkDraft);
  },
  methods: {
    /**
     * @param {Object} event the event carrying the draft to create
     * @returns {void}
     */
    onCreateWorkDraft(event) {
      this.createWorkDraft(event.draft);
    },
    /**
     * Sends a request, then tells the drawer: work-added, or work-add-failed
     * with the refusal's code and field key, each naming the request sent. The
     * page warns of the files the request was sent without.
     *
     * @param {Object} work the request to send
     * @returns {void}
     */
    addWork(work) {
      this.$processesService.addWork(work).then(newWork => {
        if (newWork) {
          this.$root.$emit('work-added', {work: newWork, draftId: work.draftId, sent: work});
          const leftOut = leftOutFilesMessage(newWork, this);
          this.displayMessage(leftOut ? {type: 'warning', message: leftOut}
            : {type: 'success', message: this.$t('processes.work.add.success.message')});
        }
      }).catch(e => {
        this.$root.$emit('work-add-failed', Object.assign(refusalOf(e), {sent: work}));
        this.displayMessage({type: 'error', message: this.requestRefusalMessage(e, 'processes.work.add.error.message')});
      });
    },
    /**
     * Creates the draft the user's first input in the request drawer starts,
     * silently, then tells the drawer; a refusal tells the drawer too.
     *
     * @param {Object} workDraft the draft to create
     * @returns {Promise} settled once the drawer is told
     */
    createWorkDraft(workDraft) {
      return this.$processesService.createWorkDraft(workDraft).then(draft => {
        if (draft) {
          this.$root.$emit('pre-save-work-draft-added', draft);
        }
      }).catch(e => {
        this.$root.$emit('work-draft-save-failed', refusalOf(e));
        this.displayMessage({type: 'error', message: this.requestRefusalMessage(e, 'processes.workDraft.save.error.message')});
      });
    },
    /**
     * Updates a draft, then tells the drawer: work-draft-updated, or
     * work-draft-save-failed with the refusal's code and field key.
     *
     * @param {Object} workDraft the draft to update
     * @returns {Promise} settled once the drawer is told
     */
    updateWorkDraft(workDraft) {
      return this.$processesService.updateWorkDraft(workDraft).then(draft => {
        if (draft) {
          this.$root.$emit('work-draft-updated', draft);
          this.displayMessage({type: 'success', message: this.$t('processes.workDraft.update.success.message')});
        }
      }).catch(e => {
        this.$root.$emit('work-draft-save-failed', refusalOf(e));
        this.displayMessage({type: 'error', message: this.requestRefusalMessage(e, 'processes.workDraft.save.error.message')});
      });
    },
    /**
     * Words a refused request or draft save: the label of the code the server
     * answered, or the generic message of the save otherwise.
     *
     * @param {Error} error the error of the save
     * @param {String} genericKey the generic message's key
     * @returns {String} the message
     */
    requestRefusalMessage(error, genericKey) {
      const code = refusalOf(error).code;
      if (REQUEST_SAVE_ERROR_CODES.includes(code)) {
        return this.$t(`processes.request.saveError.${code}`);
      }
      if (code === KEPT_INSIDE_CODE) {
        return this.$t(KEPT_INSIDE_CODE);
      }
      return formsRefusalMessage(code, this, 'processes.requestDraft') || this.$t(genericKey);
    },
  },
};
