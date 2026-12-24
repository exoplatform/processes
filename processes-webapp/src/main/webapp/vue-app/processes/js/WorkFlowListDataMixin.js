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
 * Loads the processes of the list, page by page, as the toolbar filters them. The list gives
 * `isProcessesManager`, the chosen `categoryId`, and `isFiltered`, whether its view differs from the default one.
 */
export default {
  data: () => ({
    workflows: [],
    // true from the start: the first page loads as the list is created
    loading: true,
    loadingMore: false,
    hasMore: false,
    showWorkflowFilter: false,
    query: null,
    // the page opens on the enabled processes, whoever the user is
    enabled: true,
    manager: false,
    limit: 0,
    managesWorkflow: null,
  }),
  computed: {
    pageSize() {
      return ['xs', 'sm'].includes(this.$vuetify.breakpoint.name) ? 4 : 9;
    },
  },
  watch: {
    workflows() {
      this.updateFilterShown();
    },
  },
  created() {
    this.$root.$on('workflow-filter-changed', this.filterWorkflows);
    this.$root.$on('workflow-added', this.showAddedWorkflow);
    this.getWorkFlows();
  },
  beforeDestroy() {
    this.$root.$off('workflow-filter-changed', this.filterWorkflows);
    this.$root.$off('workflow-added', this.showAddedWorkflow);
  },
  methods: {
    /**
     * Loads the processes again as the toolbar filters them: by status, category and text. A user who
     * is no processes administrator sees the enabled ones, and the disabled ones among those they manage.
     *
     * @param {Object} event the chosen status as `filter`, the `query` and the `categoryId`
     * @returns {void}
     */
    filterWorkflows(event) {
      this.workflows = [];
      this.query = event.query;
      this.categoryId = event.categoryId || null;
      if (this.isProcessesManager) {
        this.manager = event.filter === 'manager';
        this.enabled = {activated: true, deactivated: false}[event.filter] ?? null;
      } else {
        // a user who manages a process finds the disabled ones they manage, to enable them again
        this.manager = ['manager', 'deactivated'].includes(event.filter);
        this.enabled = event.filter !== 'deactivated';
      }
      this.getWorkFlows();
    },
    /**
     * Loads what follows the processes listed, once one is created, as the view shown filters them, and
     * shows the toolbar's filter.
     *
     * @returns {void}
     */
    showAddedWorkflow() {
      this.getWorkFlows();
      this.showWorkflowFilter = true;
    },
    /**
     * Loads the next page of processes.
     *
     * @returns {void}
     */
    loadMore() {
      this.loadingMore = true;
      this.getWorkFlows();
    },
    /**
     * Loads the processes that follow those listed, as the view shown filters them, and appends them.
     *
     * @returns {Promise} resolved once they are listed
     */
    getWorkFlows() {
      const filter = {enabled: this.enabled, manager: this.manager};
      if (this.query) {
        filter.query = this.query;
      }
      if (this.categoryId) {
        filter.categoryId = this.categoryId;
      }
      this.limit = this.limit || this.pageSize;
      this.loading = !this.loadingMore;
      return this.$processesService.getWorkFlows(filter, this.workflows.length, this.limit + 1, 'requestsCount').then(workflows => {
        this.hasMore = workflows && workflows.length > this.limit;
        let page = this.hasMore ? workflows.slice(0, -1) : workflows || [];
        if (!this.isProcessesManager && filter.enabled === false) {
          // a guard: the server's manager scope already lists only the processes the user may edit
          page = page.filter(workflow => workflow.acl && workflow.acl.canEdit);
        }
        this.workflows.push(...page);
      })
        .finally(() => {
          this.loading = false;
          this.loadingMore = false;
          if (this.isProcessesManager) {
            this.updateFilterShown();
          }
        });
    },
    /**
     * Tells whether the toolbar offers its filter: once there is a process to filter.
     *
     * @returns {void}
     */
    updateFilterShown() {
      if (this.isProcessesManager){
        // hidden only once the default view is read and empty: a view the filters narrow to nothing keeps them, and
        // so does a list emptied to be read again
        if (this.workflows.length) {
          this.showWorkflowFilter = true;
        } else if (!this.loading && !this.isFiltered) {
          this.showWorkflowFilter = false;
        }
      } else {
        // whether the user manages a process is read once: the toolbar then offers its « Disabled » view
        this.managesWorkflow = this.managesWorkflow || this.$processesService.getWorkFlows({manager: true}, 0, 1)
          .then(managedWorkflows => managedWorkflows.length > 0)
          .catch(() => {
            this.managesWorkflow = null;
            return false;
          });
        Promise.all([this.$processesService.getWorkFlows({enabled: true, manager: false}), this.managesWorkflow])
          .then(([workflows, managesWorkflow]) => {
            this.showWorkflowFilter = workflows.length > 0 || managesWorkflow;
          });
      }
    },
  },
};
