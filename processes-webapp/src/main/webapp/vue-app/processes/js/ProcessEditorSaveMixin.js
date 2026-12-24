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
 * Saving the process editor's form, which the application does, and following its answer. The editor gives
 * its form's state, its other mixins and `close`.
 */
export default {
  data: () => ({
    saving: false,
  }),
  computed: {
    canCreate() {
      return this.valid && this.workflowChanged && this.validSpace && this.projectChosen && this.workflowRequestChanged;
    },
  },
  created() {
    this.$root.$on('workflow-added', this.finishSave);
    this.$root.$on('workflow-updated', this.finishSave);
    this.$root.$on('workflow-save-failed', this.allowSave);
  },
  beforeDestroy() {
    this.$root.$off('workflow-added', this.finishSave);
    this.$root.$off('workflow-updated', this.finishSave);
    this.$root.$off('workflow-save-failed', this.allowSave);
  },
  methods: {
    /** @returns {void} once the form of a saved process is emptied and closed */
    finishSave() {
      this.allowSave();
      this.resetInputs();
      this.close();
    },
    /** @returns {void} once the save's answer lets the form be saved again */
    allowSave() {
      this.saving = false;
    },
    /**
     * Asks the application to create the process from the form.
     *
     * @returns {void}
     */
    addNewWorkFlow() {
      this.saving = true;
      this.$root.$emit('add-workflow', this.buildSavePayload(), this.translationsToSave(), this.categoriesToSave());
    },
    /**
     * Asks the application to update the process from the form.
     *
     * @returns {void}
     */
    updateWorkFlow() {
      this.saving = true;
      this.$root.$emit('update-workflow', this.buildSavePayload(), this.translationsToSave(), this.categoriesToSave());
    },
    /**
     * Builds the body of a save, the one place the form's fields are put
     * together. The sections other add-ons register add their fields, the request
     * form's included.
     *
     * @return {Object} the process to save
     */
    buildSavePayload() {
      const payload = Object.assign({}, this.workflow, {
        requestsCreators: this.workflowRequest,
        illustrativeAttachment: this.illustrativeImage,
      }, this.sectionFields());
      delete payload.labels;
      delete payload.projectMode;
      if (!this.editMode) {
        payload.attachments = this.attachments;
      }
      return Object.assign(payload, this.projectFields());
    },
  },
};
