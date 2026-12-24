<template>
  <div id="workflows">
    <workflow-list-toolbar
      :is-processes-manager="isProcessesManager"
      :show-filter="showWorkflowFilter || allDisabled"
      :loading="loading || loadingMore"
      :categories="categories"
      @add="open"
      @change="applyFilter" />
    <v-container
      v-if="!loading && workflows.length"
      id="processesCardList"
      class="pa-0 pt-2"
      fluid>
      <template v-if="grouped">
        <section
          v-for="group in categoryGroups"
          :id="`processesCategoryGroup-${group.category && group.category.id || 'none'}`"
          :key="group.key"
          class="processes-category-group mb-4">
          <h2 class="processes-category-group-title text-header text-truncate mb-1">
            {{ group.category && group.category.path.join(' › ') || $t('processes.workflow.filter.noCategory') }}
          </h2>
          <workflow-cards-row
            :workflows="group.workflows"
            :categories-of="categoriesOf"
            :is-processes-manager="isProcessesManager" />
        </section>
      </template>
      <workflow-cards-row
        v-else
        :workflows="workflows"
        :categories-of="categoriesOf"
        :is-processes-manager="isProcessesManager" />
      <v-btn
        v-if="hasMore"
        id="processesLoadMoreButton"
        :loading="loadingMore"
        class="btn text-none mt-2"
        block
        @click="loadMore">
        {{ $t('processes.load.more.label') }}
      </v-btn>
    </v-container>
    <empty-or-loading
      v-else
      :loading="loading || checkingDisabled && !isFiltered">
      <template #empty>
        <workflow-empty-state
          :can-add="isProcessesManager"
          :filtered="isFiltered"
          :all-disabled="allDisabled"
          @add="open" />
      </template>
    </empty-or-loading>
  </div>
</template>

<script>
import WorkFlowListCategoriesMixin from '../js/WorkFlowListCategoriesMixin.js';
import WorkFlowListDataMixin from '../js/WorkFlowListDataMixin.js';

export default {
  mixins: [WorkFlowListDataMixin, WorkFlowListCategoriesMixin],
  props: {
    isProcessesManager: {type: Boolean, default: false},
  },
  data: () => ({
    filter: null,
    isFiltered: false,
    allDisabled: false,
    checkingDisabled: false,
    checkId: 0,
  }),
  computed: {
    showsEmptyDefaultView() {
      return this.isProcessesManager && !this.loading && !this.workflows.length && !this.isFiltered;
    },
  },
  watch: {
    showsEmptyDefaultView(value) {
      if (value) {
        this.checkAllDisabled();
      }
    },
  },
  created() {
    this.filter = this.isProcessesManager ? 'activated' : null;
    this.$root.$on('workflow-updated', this.replaceWorkflow);
    this.$root.$on('workflow-removed', this.removeWorkflow);
  },
  beforeDestroy() {
    this.$root.$off('workflow-updated', this.replaceWorkflow);
    this.$root.$off('workflow-removed', this.removeWorkflow);
  },
  methods: {
    /**
     * Replaces an updated process in the list, or removes it when it no longer matches the selected
     * status or category. An answer that carries no categories, as the enable toggle's, keeps the
     * ones the list holds.
     *
     * @param {String} workflowJson the updated process, as JSON
     * @returns {void}
     */
    replaceWorkflow(workflowJson) {
      const workflow = JSON.parse(workflowJson);
      const index = this.workflows.findIndex(item => item.id === workflow.id);
      if (index >= 0) {
        if (!Array.isArray(workflow.categoryIds)) {
          workflow.categoryIds = this.workflows[index].categoryIds;
        }
        // a non-administrator's « I manage » and « All » views list enabled processes only
        const enabledOrAdministrator = this.isProcessesManager || workflow.enabled;
        const matches = {
          activated: workflow.enabled,
          deactivated: !workflow.enabled,
          manager: !!(workflow.acl && workflow.acl.canEdit) && enabledOrAdministrator,
        }[this.filter] ?? enabledOrAdministrator;
        const listed = matches !== false && this.isUnderChosenCategory(workflow);
        this.workflows.splice(index, 1, ...(listed ? [workflow] : []));
      }
    },
    /**
     * Removes a deleted process from the list.
     *
     * @param {Object} workflow the removed process
     * @returns {void}
     */
    removeWorkflow(workflow) {
      const index = this.workflows.indexOf(workflow);
      if (index >= 0) {
        this.workflows.splice(index, 1);
      }
    },
    /**
     * Opens the process editor drawer to create a process.
     *
     * @returns {void}
     */
    open() {
      this.$root.$emit('open-workflow-drawer', {workflow: null, mode: 'create_workflow'});
    },
    /**
     * Tells whether the processes an administrator does not see on the default view, which lists
     * the enabled ones, all exist as disabled processes. The empty state waits for the answer, so it
     * never says « No process yet » before knowing. An answer that a newer check replaced changes
     * nothing; one that fails ends the wait and keeps the previous answer, « No process yet » on a
     * first check.
     *
     * @returns {Promise} resolved once the answer is read
     */
    checkAllDisabled() {
      const checkId = ++this.checkId;
      this.checkingDisabled = true;
      return this.$processesService.getWorkFlows({enabled: false, manager: false}, 0, 1)
        .then(workflows => {
          if (checkId === this.checkId) {
            this.allDisabled = !!(workflows && workflows.length);
          }
        })
        .catch(() => null)
        .finally(() => {
          if (checkId === this.checkId) {
            this.checkingDisabled = false;
          }
        });
    },
    /**
     * Keeps the status and the category the toolbar selected, which decide whether an updated process
     * stays listed, and whether the processes are grouped by category.
     *
     * @param {Object} event the selected status, the category, the grouping, and whether the view
     *          differs from the default one
     * @returns {void}
     */
    applyFilter(event) {
      this.filter = event.filter;
      this.categoryId = event.categoryId || null;
      this.isFiltered = event.filtered;
      this.grouped = !!event.grouped;
    },
  },
};
</script>
