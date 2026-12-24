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
 * Opening the process editor on a process or on none. The editor gives its form's state, its other mixins
 * and its workFlow ref.
 */
export default {
  data: () => ({
    // The opening, which mounts the form's fields afresh
    formKey: 0,
  }),
  methods: {
    /**
     * Opens the drawer: on edit, from the process as read by its id, which
     * carries its labels, rather than from the list object, which does not.
     *
     * @param {Object} workflow the process to edit, or null to add one
     * @param {String} mode the drawer mode
     * @returns {void}
     */
    open(workflow, mode) {
      this.initTranslationsState();
      this.forgetPendingForms();
      if (workflow && workflow.id && mode === 'edit_workflow') {
        // The editor edits the stored default-language texts: the list object
        // carries them in the user's language, so it is never edited
        this.$processesService.getWorkflowById(workflow.id, '', false)
          // The read by id names the illustration by its id only, so the list
          // object's illustration is kept, or the save would drop it
          .then(storedWorkflow => this.openWorkflow(Object.assign({}, storedWorkflow, {
            illustrativeAttachment: workflow.illustrativeAttachment,
            // The list object's categories are the stored ones, as the card shows them
            categoryIds: workflow.categoryIds,
          }), mode))
          .catch(() => this.$root.$emit('show-alert', {type: 'error', message: this.$t('processes.workflow.open.error.message')}));
      } else {
        this.openWorkflow(workflow, mode);
      }
    },
    /**
     * Fills the form with a process, or empties it, and opens the drawer.
     * Labels are taken only from a process read with them, so a process
     * opened without them sends none back and keeps its stored labels.
     *
     * @param {Object} workflow the process, or null
     * @param {String} mode the drawer mode
     * @returns {void}
     */
    openWorkflow(workflow, mode) {
      this.categoryIds = workflow && Array.isArray(workflow.categoryIds) && workflow.categoryIds.slice() || [];
      this.openedCategoryIds = this.categoryIds.slice();
      if (workflow) {
        workflow = Object.assign({}, workflow);
        delete workflow.categoryIds;
      }
      this.initProjectState(workflow);
      // A new key recreates the project choice and the labels field, so each
      // opening lists the projects and labels afresh
      this.formKey++;
      this.sectionsChanged = false;
      // Each opening starts in the drawer, with no document nor request creator of an earlier one: the list starts
      // from this.attachments when it is mounted, an edited process's documents are read again, and its request
      // creators, kept below for an update, are given to their picker by step 2's Continue or by the change of layout
      this.expanded = false;
      this.attachments = [];
      this.workflowRequest = [];
      if (workflow) {
        this.workflow = Object.assign({}, workflow);
        this.workflowEnabled = workflow.enabled;
        this.editMode = mode === 'edit_workflow';
        this.illustrativeImage = null;
        if (this.editMode) {
          this.oldWorkflow = Object.assign({}, this.workflow);
          this.illustrativeImage = this.toKeptIllustration(workflow.illustrativeAttachment);
          // The process's own request creators, as the server gave them, are
          // what an update saves until the picker changes them, so that an
          // update made before step 2's Continue keeps them
          this.workflowRequest = (workflow.requestsCreators || []).slice();
          this.readRequestCount(workflow.id);
        }
        this.openedIllustration = JSON.stringify(this.illustrativeImage);
        this.openedRequestCreators = this.requestCreatorsString(this.workflowRequest);
      } else {
        this.resetInputs();
        this.editMode = false;
      }
      this.step = 1;
      this.$root.$emit('init-list-attachments', {entityId: workflow && workflow.id || null, entityType: 'workflow'});
      this.$refs.workFlow.open();
    },
    /**
     * Gives the stored image to keep on save, null when the process has none.
     *
     * @param {Object} illustrativeAttachment the process's stored image
     * @returns {Object} the image to send back unchanged
     */
    toKeptIllustration(illustrativeAttachment) {
      if (!illustrativeAttachment || !illustrativeAttachment.id) {
        return null;
      }
      return {
        id: illustrativeAttachment.id,
        fileName: illustrativeAttachment.fileName || 'illustration',
        fileBody: null,
        mimeType: illustrativeAttachment.mimeType,
        fileSize: illustrativeAttachment.fileSize,
        lastUpdated: illustrativeAttachment.lastUpdated || null,
      };
    },
    /**
     * Empties the form for a new process: the texts as '', a managing space
     * declared for reactivity, no image, request makers or labels, and a new
     * Task project.
     *
     * @returns {void}
     */
    resetInputs() {
      // parentSpace is declared here so the space the suggester sets later is
      // reactive and reaches the project choice. The texts start empty rather
      // than undefined: a translation field sends back '' once it is mounted,
      // and a change from undefined to '' counts as typed, so the required
      // rules would show their error before anything was typed
      this.workflow = {enabled: true, parentSpace: null, title: '', description: '', summary: '', image: null};
      this.illustrativeImage = null;
      this.workflowRequest = [];
      this.initProjectState(null);
      this.requestCount = null;
    },
  },
};
