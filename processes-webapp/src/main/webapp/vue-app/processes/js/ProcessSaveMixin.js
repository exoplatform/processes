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

import {formsRefusalMessage, refusalOf} from './SaveRefusal.js';

/** The codes of a refused process save that are shown with their own label */
const WORKFLOW_SAVE_ERROR_CODES = [
  'processes.project.invalidMode',
  'processes.project.notEligible',
  'processes.label.notInProject',
  'processes.label.invalidName',
  'processes.space.notFound',
  'processes.workflow.formUnsupported',
  'processes.workflow.requesterFormInvalid',
  'forms.form.otherSpace',
];

/**
 * Saves the process the editor sends (`add-workflow`, `update-workflow`), with its translations and its
 * categories, then tells the page: `workflow-added` or `workflow-updated`, which the list and the editor
 * follow, or `workflow-save-failed`. The application gives `displayMessage`.
 */
export default {
  created() {
    this.$root.$on('add-workflow', this.onAddWorkflow);
    this.$root.$on('update-workflow', this.onUpdateWorkflow);
  },
  beforeDestroy() {
    this.$root.$off('add-workflow', this.onAddWorkflow);
    this.$root.$off('update-workflow', this.onUpdateWorkflow);
  },
  methods: {
    /**
     * @param {Object} workflow the process to create
     * @param {Object} translations its texts per language
     * @param {Object} categories the categories to file it under
     * @returns {void}
     */
    onAddWorkflow(workflow, translations, categories) {
      this.addNewWorkFlow(this.withTranslations(workflow, translations), categories);
    },
    /**
     * @param {Object} workflow the process to update
     * @param {Object} translations its texts per language
     * @param {Object} categories the categories to file it under, and those it leaves
     * @returns {void}
     */
    onUpdateWorkflow(workflow, translations, categories) {
      this.updateWorkFlow(this.withTranslations(workflow, translations), categories);
    },
    /**
     * Creates a process, then reports the outcome; a refusal tells the drawer
     * so it can be saved again.
     *
     * @param {Object} workflow the process to create
     * @param {Object} categories the categories to file it under, once created
     * @returns {void}
     */
    addNewWorkFlow(workflow, categories) {
      this.$processesService.addNewWorkFlow(workflow).then(workflow => {
        if (workflow){
          // filed under its categories before the list reads it again, so it shows with them
          return this.saveCategories(workflow, categories).then(categoryIds => {
            workflow.categoryIds = categoryIds;
            this.reportSavedProcess(workflow, 'workflow-added', workflow, 'processes.workflow.add.success.message');
          });
        }
      }).catch(e => {
        this.$root.$emit('workflow-save-failed');
        this.displayMessage( {type: 'error', message: this.saveErrorMessage(e, 'add')});
      });
    },
    /**
     * Updates a process, then reports the outcome; a refusal tells the drawer
     * so it can be saved again.
     *
     * @param {Object} workflow the process to update
     * @param {Object} categories the categories to file it under, and those it leaves
     * @returns {void}
     */
    updateWorkFlow(workflow, categories) {
      this.$processesService.updateWorkflow(workflow).then(newWorkflow => {
        if (newWorkflow) {
          const saved = JSON.parse(newWorkflow);
          return this.saveCategories(saved, categories).then(categoryIds => {
            saved.categoryIds = categoryIds;
            this.reportSavedProcess(saved, 'workflow-updated', JSON.stringify(saved), 'processes.workflow.update.success.message');
          });
        }
      }).catch(e => {
        this.$root.$emit('workflow-save-failed');
        this.displayMessage({type: 'error', message: this.saveErrorMessage(e, 'update', workflow)});
      });
    },
    /**
     * Reports a saved process. When the save could not write its documents or its translations, it
     * shows what is missing and keeps the editor open on the saved process, so that saving again
     * updates it.
     *
     * @param {Object} workflow the saved process, with its warnings
     * @param {String} event the event that tells the save
     * @param {Object|String} payload what the event carries
     * @param {String} successKey the label of a save that wrote everything
     * @returns {void}
     */
    reportSavedProcess(workflow, event, payload, successKey) {
      const warnings = workflow.warnings || [];
      this.$root.$emit(event, payload);
      if (warnings.length) {
        this.$root.$emit('open-workflow-drawer', {workflow, mode: 'edit_workflow'});
        this.displayMessage({type: 'warning', message: warnings.map(warning => this.$t(warning)).join(' ')});
      } else {
        this.displayMessage({type: 'success', message: this.$t(successKey)});
      }
    },
    /**
     * Words a refused process save: the message of the code the server
     * answered with a 400, worded for an update where its cause differs, the
     * process editor's own wording first, then Forms' label for a Forms code,
     * or the generic message of the save otherwise.
     *
     * @param {Error} error the error of the save
     * @param {String} action add or update
     * @param {Object} workflow the process sent, whose project mode tells
     *          whether the update changed the project
     * @return {String} the message
     */
    saveErrorMessage(error, action, workflow) {
      const code = refusalOf(error).code;
      if (!WORKFLOW_SAVE_ERROR_CODES.includes(code)) {
        return formsRefusalMessage(code, this) || this.$t(`processes.workflow.${action}.error.message`);
      }
      // On an update that keeps the project, an ineligible project means the
      // managing space changed with no project of the new space chosen; on one
      // that changes it, the project chosen can no longer receive the requests
      const keptProject = !workflow || !workflow.projectMode;
      return action === 'update' && keptProject && code === 'processes.project.notEligible'
        && this.$t('processes.workflow.updateError.processes.project.spaceNeedsProject')
        || this.$t(`processes.workflow.saveError.${code}`);
    },
    /**
     * Files a saved process under the categories added in its editor and takes it out of those
     * removed, one at a time: social's link service answers each refusal, which this method reports
     * once, the process staying saved. The category list is read again when anything changed.
     *
     * @param {Object} workflow the saved process
     * @param {Object} categories the chosen, added and removed category ids, or nothing
     * @returns {Promise<Array<Number>>} the categories the process is filed under afterwards
     */
    saveCategories(workflow, categories) {
      const chosen = categories && categories.categoryIds || [];
      if (!categories || !this.$categoryLinkService || (!categories.added.length && !categories.removed.length)) {
        return Promise.resolve(chosen);
      }
      const object = {
        type: 'process',
        id: String(workflow.id),
        spaceId: workflow.parentSpace && Number(workflow.parentSpace.id) || 0,
      };
      const filed = chosen.slice();
      let failed = false;
      const steps = [
        ...categories.added.map(id => () => this.$categoryLinkService.link(id, object)
          .catch(() => {
            failed = true;
            filed.splice(filed.indexOf(id), 1);
          })),
        ...categories.removed.map(id => () => this.$categoryLinkService.unlink(id, object)
          .catch(() => {
            failed = true;
            filed.push(id);
          })),
      ];
      return steps.reduce((done, step) => done.then(step), Promise.resolve())
        .then(() => {
          if (failed) {
            this.displayMessage({type: 'error', message: this.$t('processes.workflow.categories.error')});
          }
          this.$root.$emit('workflow-categories-updated');
          return filed;
        });
    },
    /**
     * Adds to a process to save the title, description and summary per
     * language that changed, so that the process and its translations are
     * saved together.
     *
     * @param {Object} workflow the process to save
     * @param {Object} translations the values per language of each changed
     *          field, and whether there is any
     * @return {Object} the process to send
     */
    withTranslations(workflow, translations) {
      if (!translations || !translations.changed) {
        return workflow;
      }
      return Object.assign({}, workflow, {
        titleTranslations: translations.values.title,
        descriptionTranslations: translations.values.description,
        summaryTranslations: translations.values.summary,
      });
    },
  },
};
