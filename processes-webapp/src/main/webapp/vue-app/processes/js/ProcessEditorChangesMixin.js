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
 * Tells what changed in the process editor since it opened, which decides whether closing asks for a
 * confirmation and whether an edited process can be updated; and gives the categories to save. The editor
 * gives its form's state, ProcessEditorProjectMixin and ProcessEditorTranslationsMixin.
 */
export default {
  data: () => ({
    // The categories the process is filed under, and those the drawer opened with
    categoryIds: [],
    openedCategoryIds: [],
    openedIllustration: null,
    openedRequestCreators: null,
    sectionsChanged: false,
  }),
  computed: {
    /**
     * @returns {Boolean} true when closing asks for confirmation: the form
     *          changed, the project choice changed, or a section holds a change
     */
    confirmClose() {
      return this.valid && (JSON.stringify(this.workflow) !== JSON.stringify(this.oldWorkflow)
        || this.projectChoiceString() !== this.originalProjectChoice || this.sectionsChanged || this.categoriesChanged);
    },
    /**
     * @returns {Boolean} true when an edited process differs from what the
     *          drawer opened with: its fields, its image, its project choice
     *          and labels, an add-on section, a translation or its request
     *          creators
     */
    editChanged() {
      return this.processString(this.workflow) !== this.processString(this.oldWorkflow)
        || JSON.stringify(this.illustrativeImage) !== this.openedIllustration
        || this.projectChoiceString() !== this.originalProjectChoice
        || this.sectionsChanged
        || this.translationsToSave().changed
        || this.categoriesChanged
        || this.requestCreatorsString(this.workflowRequest) !== this.openedRequestCreators;
    },
    /**
     * @returns {Boolean} true when the categories module is on the page: social ships it
     */
    categoriesOffered() {
      return !!this.$categoryLinkService && !!this.$options.components['category-input'];
    },
    /**
     * @returns {Boolean} true when the categories chosen differ from those the drawer opened with
     */
    categoriesChanged() {
      return this.categoryIdsString(this.categoryIds) !== this.categoryIdsString(this.openedCategoryIds);
    },
    /**
     * @returns {Boolean} true when an edited process can be updated: its
     *          description is valid, something changed or a save restarts the
     *          stopped move of its requests, and it keeps a
     *          managing space, a project choice and request creators, with no
     *          step to go through: an existing-project choice emptied by a
     *          change of mode or of space is no project, and would otherwise
     *          save the process with no labels
     */
    canUpdate() {
      return this.valid && (this.editChanged || this.moveStopped) && !!this.workflow.parentSpace && this.projectChosen
        && this.workflowRequest.length > 0;
    },
  },
  methods: {
    /**
     * Gives a process as text, its managing space by id only: the space
     * picker replaces the space the server gave with the one it reads, which
     * carries other fields, when step 1's Continue or a change of layout
     * gives it the space.
     *
     * @param {Object} workflow the process
     * @return {String} the process as text
     */
    processString(workflow) {
      return JSON.stringify(Object.assign({}, workflow, {
        parentSpace: workflow && workflow.parentSpace && workflow.parentSpace.id || null,
      }));
    },
    /**
     * Gives request creators as text, by provider and id, to tell whether
     * they changed since the drawer opened.
     *
     * @param {Array} creators the request creators
     * @return {String} their providers and ids, in order
     */
    requestCreatorsString(creators) {
      return JSON.stringify((creators || []).map(creator => creator && creator.identity
        && `${creator.identity.providerId}:${creator.identity.remoteId}`));
    },
    /**
     * Gives the categories to file the process under once it is saved, and those it leaves.
     *
     * @return {Object} the category ids added and removed since the drawer opened
     */
    categoriesToSave() {
      const opened = this.openedCategoryIds.map(Number);
      const chosen = (this.categoryIds || []).map(Number);
      return {
        categoryIds: chosen,
        added: chosen.filter(id => !opened.includes(id)),
        removed: opened.filter(id => !chosen.includes(id)),
      };
    },
    /**
     * @param {Array<Number>} ids category ids
     * @return {String} the ids in an order-free form, to compare two choices
     */
    categoryIdsString(ids) {
      return JSON.stringify((ids || []).map(Number).sort((a, b) => a - b));
    },
  },
};
