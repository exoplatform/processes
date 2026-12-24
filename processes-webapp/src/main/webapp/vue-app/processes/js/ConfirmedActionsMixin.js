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

/** The codes of a refused cancel that are shown with their own label */
const CANCEL_REFUSALS = ['processes.request.busy', 'processes.request.closed'];

/**
 * The actions on a process or a request, most of them once the user confirmed: deleting, canceling
 * and archiving. Each tells the page its outcome, which the lists follow. The application gives
 * `$refs.confirmDialog` and `displayMessage`.
 */
export default {
  data() {
    return {
      confirmTitle: this.$t('processes.workflow.action.confirmation.label'),
      confirmMessage: '',
      dialogAction: null,
      targetModel: null,
    };
  },
  created() {
    this.$root.$on('show-confirm-action', this.onConfirmAction);
    this.$root.$on('archive-finished-works', this.confirmArchiveFinished);
    this.$root.$on('update-work-completed', this.toggleArchived);
  },
  beforeDestroy() {
    this.$root.$off('show-confirm-action', this.onConfirmAction);
    this.$root.$off('archive-finished-works', this.confirmArchiveFinished);
    this.$root.$off('update-work-completed', this.toggleArchived);
  },
  methods: {
    /**
     * @param {Object} event the process or the request, and the action to confirm as its reason
     * @returns {void}
     */
    onConfirmAction(event) {
      this.showConfirmDialog(event.model, event.reason);
    },
    /**
     * @param {Number} count how many requests the archive takes
     * @returns {void}
     */
    confirmArchiveFinished(count) {
      this.showConfirmDialog(count, 'archive_finished_works');
    },
    /**
     * @param {Object} work the request to archive, or to restore when it is archived
     * @returns {void}
     */
    toggleArchived(work) {
      this.archiveWork(work, !work.archived);
    },
    showConfirmDialog(model, reason){
      this.dialogAction = reason;
      this.targetModel = model;
      if (reason === 'delete_workflow') {
        this.confirmMessage = this.$t('processes.workflow.delete.keepRequests.confirmDialog.message', {0: `<strong>${model.title}</strong>`});
      }
      if (reason === 'cancel_work') {
        this.confirmMessage = this.$t('processes.work.delete.confirmDialog.message');
      }
      if (reason === 'delete_work_draft') {
        this.confirmMessage = this.$t('processes.work.draft.delete.confirmDialog.message');
      }
      if (reason === 'archive_finished_works') {
        // the model is the number of requests the archive takes
        this.confirmMessage = model === 1
          ? this.$t('processes.myRequests.archiveAll.finished.confirm.one')
          : this.$t('processes.myRequests.archiveAll.finished.confirm.many', {0: model});
      }
      this.$refs.confirmDialog.open();
    },
    confirmAction() {
      if (this.dialogAction && this.dialogAction === 'delete_workflow') {
        this.deleteWorkflowById(this.targetModel);
      }
      if (this.dialogAction && this.dialogAction === 'delete_work') {
        this.deleteWorkById(this.targetModel);
      }
      if (this.dialogAction && this.dialogAction === 'delete_work_draft') {
        this.deleteWorkDraftById(this.targetModel);
      }
      if (this.dialogAction && this.dialogAction === 'cancel_work') {
        this.cancelWork(this.targetModel);
      }
      if (this.dialogAction === 'archive_finished_works') {
        this.archiveFinishedWorks();
      }
      this.onDialogClosed();
    },
    onDialogClosed() {
      this.dialogAction = null;
      this.targetModel = null;
    },
    deleteWorkDraftById(workDraft) {
      return this.$processesService.deleteWorkDraftById(workDraft.id).then(value => {
        if (value === 'ok') {
          this.$root.$emit('work-draft-removed', workDraft);
          this.displayMessage({type: 'success', message: this.$t('processes.work.draft.delete.success.message')});
        }
      }).catch(() => {
        this.displayMessage({type: 'error', message: this.$t('processes.work.draft.delete.error.message')});
      });
    },
    deleteWorkflowById(workflow) {
      return this.$processesService.deleteWorkflowById(workflow.id).then(value => {
        if (value === 'ok') {
          this.$root.$emit('workflow-removed', workflow);
          this.displayMessage({type: 'success', message: this.$t('processes.workflow.delete.success.message')});
        }
      }).catch(() => {
        this.displayMessage({type: 'error', message: this.$t('processes.workflow.delete.error.message')});
      });
    },
    deleteWorkById(work) {
      return this.$processesService.deleteWorkById(work.id).then(value => {
        if (value === 'ok') {
          this.$root.$emit('work-removed', work);
          this.displayMessage({type: 'success', message: this.$t('processes.work.delete.success.message')});
        }
      }).catch(() => {
        this.displayMessage({type: 'error', message: this.$t('processes.work.delete.error.message')});
      });
    },
    /**
     * Cancels one of the user's pending requests: it closes as canceled, its column left as it is.
     *
     * @param {Object} work the request
     * @returns {Promise} resolved once the outcome is shown
     */
    cancelWork(work) {
      return this.$processesService.cancelWork(work.id).then(canceledWork => {
        this.$root.$emit('work-canceled', canceledWork);
        this.displayMessage({type: 'success', message: this.$t('processes.work.cancel.success.message')});
      }).catch(error => {
        const refusal = CANCEL_REFUSALS.includes(error && error.message) ? error.message : 'processes.work.cancel.error.message';
        this.displayMessage({type: 'error', message: this.$t(refusal)});
      });
    },
    /**
     * Archives a finished request in « My requests », or restores an archived one: its task is not
     * touched.
     *
     * @param {Object} work the request
     * @param {Boolean} archived true to archive it, false to restore it
     * @returns {Promise} resolved once the outcome is shown
     */
    archiveWork(work, archived) {
      return this.$processesService.archiveWork(work.id, archived).then(patchedWork => {
        if (archived) {
          this.$root.$emit('work-completed', patchedWork);
          this.displayMessage({type: 'success', message: this.$t('processes.work.complete.success.message')});
        } else {
          this.$root.$emit('work-uncanceled', patchedWork);
          this.displayMessage({type: 'success', message: this.$t('processes.work.unComplete.success.message')});
        }
      }).catch(() => {
        this.displayMessage({type: 'error', message: this.$t('processes.work.complete.error.message')});
      });
    },
    /**
     * Archives every finished request of the user (decided or canceled), then reloads the lists
     * the archive changed, after a failure too: the requests archived before it stay archived.
     *
     * @returns {Promise} resolved once the outcome is shown
     */
    archiveFinishedWorks() {
      return this.$processesService.archiveFinishedWorks().then(archived => {
        const message = archived === 1
          ? this.$t('processes.myRequests.archiveAll.success.one')
          : this.$t('processes.myRequests.archiveAll.success.many', {0: archived});
        this.displayMessage({type: 'success', message});
      }).catch(() => {
        this.displayMessage({type: 'error', message: this.$t('processes.myRequests.archiveAll.error')});
      }).finally(() => this.$root.$emit('finished-works-archived'));
    },
  },
};
