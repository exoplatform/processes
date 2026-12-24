<!--
Copyright (C) 2026 eXo Platform SAS.
This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.
This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.
You should have received a copy of the GNU Affero General Public License
along with this program. If not, see <http://www.gnu.org/licenses/>.
-->
<template>
  <div>
    <!-- compact at every width: the toolbar's filter icon opens the text filter across the toolbar,
         then the advanced filter button, left out while the text filter is open as social's spaces
         directory does, opens the drawer holding the grouping, the status and the process -->
    <application-toolbar
      id="myRequestsToolbar"
      :hide-right="hideFilters"
      :right-text-filter="{placeholder: $t('processes.myRequests.filter.query')}"
      compact
      @filter-expand="filterExpand = $event"
      @filter-text-input-end-typing="updateQuery">
      <template #left>
        <my-requests-count
          v-if="!hideFilters"
          :filtered="filtered"
          :total-count="totalCount"
          :drafts-count="draftsCount"
          :shown-count="shownCount" />
      </template>
      <!-- the two buttons sit in the slot directly, so the toolbar's right section can order
           « Archive all » before its filter icon (processes.less): archive, filter, advanced filter.
           Each one is sized as the toolbar's own filter icon: a small icon button with no padding, a
           solid 20px icon, 16px from the previous one -->
      <template v-if="!filterExpand" #right>
        <v-btn
          v-if="archivableCount"
          id="myRequestsArchiveAllButton"
          :aria-label="$t('processes.myRequests.archiveAll.finished.hint')"
          :title="$t('processes.myRequests.archiveAll.finished.hint')"
          class="my-requests-archive-all px-0"
          small
          icon
          @click="$emit('archive-all')">
          <v-icon class="icon-default-color" size="20">fa-archive</v-icon>
        </v-btn>
        <filter-count-button
          id="myRequestsAdvancedFilterButton"
          :count="filtersCount"
          label-none="processes.myRequests.filter.advanced"
          label-one="processes.myRequests.filter.advancedOne"
          label-many="processes.myRequests.filter.advancedCount"
          @click="openFilterDrawer" />
      </template>
    </application-toolbar>
    <my-requests-filter-drawer
      ref="filterDrawer"
      :status-items="filterItems"
      :processes="processes"
      :all-value="ALL_FILTER"
      @apply="applyFilters" />
  </div>
</template>

<script>
import {GROUP_BY_NONE, readGroupBy, statusChoices, storeGroupBy} from '../../js/MyRequestsFilters.js';

export default {
  props: {
    availableWorkStatuses: {
      type: Array,
      default: () => [],
    },
    processes: {
      type: Array,
      default: () => [],
    },
    totalCount: {
      type: Number,
      default: 0,
    },
    draftsCount: {
      type: Number,
      default: 0,
    },
    shownCount: {
      type: Number,
      default: 0,
    },
    hideFilters: {
      type: Boolean,
      default: false,
    },
    /**
     * How many open requests « Archive all » would archive: the button shows only when some.
     */
    archivableCount: {
      type: Number,
      default: 0,
    },
  },
  data: () => ({
    ALL_FILTER: 'all',
    filter: 'all',
    workflowId: 'all',
    query: null,
    groupBy: readGroupBy(),
    filterExpand: false,
  }),
  computed: {
    /** @returns {Array} the status choices, as {text, value} */
    filterItems() {
      return statusChoices(this.availableWorkStatuses, this.ALL_FILTER, key => this.$t(key));
    },
    /**
     * Tells whether a filter is applied.
     *
     * @returns {Boolean} true when a text, a process or a status is chosen
     */
    filtered() {
      return !!this.query || this.workflowId !== this.ALL_FILTER || this.filter !== this.ALL_FILTER;
    },
    /**
     * Counts the chosen process and status, shown on the advanced filter button.
     *
     * @returns {Number} how many of the two are chosen
     */
    filtersCount() {
      return (this.workflowId !== this.ALL_FILTER ? 1 : 0) + (this.filter !== this.ALL_FILTER ? 1 : 0);
    },
  },
  created() {
    // the grouping this browser remembers applies from the list's first display
    if (this.groupBy !== GROUP_BY_NONE) {
      this.emitFilter(false);
    }
  },
  methods: {
    /**
     * Applies the text typed in the filter.
     *
     * @param {String} query the typed text
     * @returns {void}
     */
    updateQuery(query) {
      this.query = query || null;
      this.emitFilter(false);
    },
    /**
     * Opens the advanced filter drawer on the applied status and process.
     *
     * @returns {void}
     */
    openFilterDrawer() {
      this.$refs.filterDrawer.open(this.filter, this.workflowId, this.groupBy);
    },
    /**
     * Applies the grouping, the status and the process chosen in the advanced filter drawer.
     *
     * @param {Object} filters the chosen `groupBy`, `status` and `workflowId`
     * @returns {void}
     */
    applyFilters(filters) {
      const statusChanged = filters.status !== this.filter;
      this.filter = filters.status;
      this.workflowId = filters.workflowId;
      this.groupBy = filters.groupBy;
      storeGroupBy(this.groupBy);
      this.emitFilter(statusChanged);
    },
    /**
     * Sends the text, the process, the status and the grouping to the list, which filters the
     * requests it holds and, told when the status changed, loads the completed
     * requests only when « completed » is chosen.
     *
     * @param {Boolean} statusChanged whether the status is what changed
     * @returns {void}
     */
    emitFilter(statusChanged) {
      const status = this.filter === this.ALL_FILTER ? null : this.filter;
      const workflowId = this.workflowId === this.ALL_FILTER ? null : this.workflowId;
      this.$emit('change', {query: this.query, workflowId, status, groupBy: this.groupBy});
      if (statusChanged) {
        this.$root.$emit('work-filter-changed', {status});
      }
    },
  },
};
</script>
