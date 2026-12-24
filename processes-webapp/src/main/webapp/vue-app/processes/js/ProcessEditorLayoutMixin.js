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
 * The process editor's full screen, and what the sections re-mounted by a change of layout show again. The
 * editor gives its form's state, ProcessEditorProjectMixin, and its workFlow and management refs.
 */
export default {
  data: () => ({
    // True while the drawer is in full screen
    expanded: false,
    // The form chosen in the Forms section before the layout changed, which the re-mounted section shows again
    pendingFormId: null,
    // The project's forms checked for the requesters before the layout changed, which the re-mounted section checks
    // again; null when the checklist kept the saved choice
    pendingRequesterFormIds: null,
  }),
  computed: {
    /**
     * @returns {Object} the props of the sections other add-ons register:
     *          the process, its managing space, its Task project (the
     *          existing project chosen, the stored one on an edit that keeps
     *          it, none for a new project) and that project's name, once the
     *          project choice lists it,
     *          the form chosen and the project's forms checked for the requesters before the layout changed, if any, and in
     *          full screen the preview of the form picked
     */
    editorSectionsParams() {
      return {
        workflow: this.workflow,
        spaceId: this.managingSpaceId,
        projectId: this.editMode && !this.projectChanged ? this.workflow.projectId || null
          : this.projectMode === 'EXISTING' && this.projectId || null,
        projectName: this.projectMode === 'EXISTING' && this.projectName || null,
        selected: this.pendingFormId,
        selectedRequesterFormIds: this.pendingRequesterFormIds,
        preview: this.expanded,
      };
    },
  },
  watch: {
    // The form chosen before a change of layout was offered in the former managing space: the first one chosen
    // included, which the space picker does not report as a change. Re-feeding the same space changes nothing
    managingSpaceId() {
      this.forgetPendingForms();
    },
  },
  methods: {
    /** @returns {void} once the re-mounted section no longer shows the forms chosen before */
    forgetPendingForms() {
      this.pendingFormId = null;
      this.pendingRequesterFormIds = null;
    },
    /** @returns {Object} the fields the add-ons' sections add to the process to save */
    sectionFields() {
      return this.$refs.management && this.$refs.management.sectionFields() || {};
    },
    /**
     * Follows the drawer's full screen. Changing the layout re-mounts the
     * settings and the Forms section: the form chosen and the project's
     * forms checked for the requesters are kept for the new section, read
     * while the former one is still mounted, and the space and
     * request pickers, which the steps' Continue fill, are given their values
     * once the new ones are mounted. A drawer that is closing keeps its
     * layout, so that nothing is re-mounted while it closes: the next
     * opening starts in the drawer.
     *
     * @param {Boolean} expanded true in full screen
     * @returns {void}
     */
    onExpandUpdated(expanded) {
      if (expanded === this.expanded) {
        return;
      }
      if (!this.$refs.workFlow || !this.$refs.workFlow.drawer) {
        return;
      }
      const fields = this.sectionFields();
      this.pendingFormId = fields.requestFormId ?? null;
      this.pendingRequesterFormIds = fields.requesterFormIds ?? null;
      this.expanded = expanded;
      this.$nextTick(() => this.syncPickers());
    },
    /**
     * Gives the space and request pickers the process's values, as the
     * steps' Continue do: the managing space, and the request creators the
     * drawer holds, which an edited process starts from its own.
     *
     * @returns {void}
     */
    syncPickers() {
      this.setSpace();
      this.$root.$emit('set-workflow-creators', this.workflowRequest);
    },
    setSpace() {
      this.$root.$emit('set-workflow-space',this.workflow.parentSpace );
    },
    /**
     * Gives the request creators picker the creators to show: on edit, those
     * the drawer holds, which start from the process's own and keep what was
     * changed since, in full screen included.
     *
     * @returns {void}
     */
    setCreators() {
      const creators = this.editMode ? this.workflowRequest : this.workflow.requestsCreators;
      if (creators) {
        this.$root.$emit('set-workflow-creators', creators);
        this.workflowRequest = creators;
      }
    },
  },
};
