<template>
  <div
    id="myWorks">
    <my-work-list-toolbar
      v-show="requestSubmitted || draftList.length"
      :key="toolbarKey"
      :available-work-statuses="availableWorkStatuses || []"
      :processes="processes"
      :total-count="totalCount"
      :drafts-count="draftList.length"
      :shown-count="shownCount"
      :hide-filters="isEmpty"
      :archivable-count="archivableCount"
      @change="filter = $event"
      @archive-all="$root.$emit('archive-finished-works', archivableCount)" />
    <div
      v-if="loading && !shownCount"
      class="d-flex justify-center py-10">
      <v-progress-circular color="primary" indeterminate />
    </div>
    <my-work-list-empty
      v-else-if="!shownCount"
      :never-requested="isEmpty"
      :filtered="!!(filter.query || filter.workflowId || filter.status)"
      @clear="clearFilters" />
    <my-requests-table
      v-else
      id="myRequestsList"
      :groups="groups"
      :options.sync="tableOptions" />
  </div>
</template>

<script>
import {GROUP_BY_NONE, isFinished, processesOf} from '../js/MyRequestsFilters.js';
import MyRequestsGroupsMixin from '../js/MyRequestsGroupsMixin.js';
import MyWorkListDataMixin from '../js/MyWorkListDataMixin.js';
import MyWorkListUpdatesMixin from '../js/MyWorkListUpdatesMixin.js';

export default {
  mixins: [MyWorkListDataMixin, MyWorkListUpdatesMixin, MyRequestsGroupsMixin],
  data: () => ({
    filter: {query: null, workflowId: null, status: null, groupBy: GROUP_BY_NONE},
    toolbarKey: 0,
    // the table's sort, held here so it outlives the table between a loading and its rows
    tableOptions: {sortBy: ['date'], sortDesc: [true]},
  }),
  computed: {
    draftList() {
      return this.workDrafts;
    },
    workList() {
      return this.works;
    },
    completedWorkList() {
      return this.completedWorks;
    },
    /**
     * Lists every request and draft loaded, whatever the filters.
     *
     * @returns {Array} the requests and the drafts
     */
    allWorks() {
      return [...this.draftList, ...this.workList, ...this.completedWorkList];
    },
    /**
     * Counts the user's requests and drafts as the toolbar shows them: the completed ones as the
     * server counts them while they load page by page.
     *
     * @returns {Number} the count
     */
    totalCount() {
      const completedCount = this.completedTotal == null ? this.completedWorkList.length : Math.max(this.completedTotal, this.completedWorkList.length);
      return this.draftList.length + this.workList.length + completedCount;
    },
    /**
     * Counts the open requests « Archive all » archives: the finished ones, decided or canceled.
     * Every open request is loaded, so the count is the server's.
     *
     * @returns {Number} the count
     */
    archivableCount() {
      return this.workList.filter(isFinished).length;
    },
    /**
     * Tells whether a text or a process filter is chosen, or the rows are sorted otherwise than
     * newest first: the completed requests then all load, so the filter or the order reads every
     * one of them.
     *
     * @returns {Boolean} true when a text or a process is chosen, or another order
     */
    narrowed() {
      return !!(this.filter.query || this.filter.workflowId) || this.sortedOtherwise;
    },
    /**
     * Tells whether the rows are sorted otherwise than newest first: the completed requests load
     * page by page, newest first, so any other order needs them all.
     *
     * @returns {Boolean} true unless the rows are sorted by date, newest first
     */
    sortedOtherwise() {
      const options = this.tableOptions;
      return !((options.sortBy[0] || 'date') === 'date' && !!options.sortDesc[0]);
    },
    /**
     * Lists the processes of the loaded requests, with their counts, for the process filter.
     *
     * @returns {Array} the processes, as {id, title, count}
     */
    processes() {
      return processesOf(this.allWorks);
    },
    /**
     * Tells whether the user has no request at all: none loaded, and none sent, completed ones included.
     *
     * @returns {Boolean} true when the user never made a request
     */
    isEmpty() {
      return !this.allWorks.length && !this.requestSubmitted;
    },
  },
  watch: {
    /**
     * Loads every remaining completed request once a text or a process filter, or another order, is
     * chosen, so the filter or the order reads all of them, as it did when they loaded at once.
     *
     * @returns {void}
     */
    narrowed() {
      this.loadAllCompletedWhenNarrowed();
    },
    /**
     * Loads the remaining completed requests when a page arrives while a filter is chosen.
     *
     * @returns {void}
     */
    completedHasMore() {
      this.loadAllCompletedWhenNarrowed();
    },
  },
  created() {
    // Loads the modules whose name contains ProcessRequestDetailExtension, which register the rows'
    // summaries and the sent request's forms
    this.$utils.includeExtensions('ProcessRequestDetailExtension');
  },
  methods: {
    /**
     * Loads every remaining completed request while a text or a process
     * filter is chosen.
     *
     * @returns {void}
     */
    loadAllCompletedWhenNarrowed() {
      if (this.narrowed && this.completedHasMore) {
        this.loadOlderCompletedWorks(true);
      }
    },
    /**
     * Resets the text, the process and the status filters, the grouping, and the toolbar that holds them.
     *
     * @returns {void}
     */
    clearFilters() {
      if (this.filter.status) {
        this.$root.$emit('work-filter-changed', {status: null});
      }
      // the grouping is no filter: the toolbar, mounted again, keeps the one this browser remembers
      this.filter = {query: null, workflowId: null, status: null, groupBy: this.filter.groupBy};
      this.toolbarKey++;
    },
  }
};
</script>
