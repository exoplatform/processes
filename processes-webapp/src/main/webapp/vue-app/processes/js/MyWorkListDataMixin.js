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

import {COMPLETED_PAGE_SIZE} from './MyRequestsFilters.js';

/**
 * Loads « My requests »: the drafts and the open requests as the list is created, the completed ones
 * page by page once the status filter asks for them; and adds what the request drawer creates.
 */
export default {
  props: {
    /** The draft the page's address names, opened once the drafts are read */
    draftId: {
      type: String,
      default: null,
    },
    /** Whether the address says that draft's documents changed, so it may be saved */
    draftUpdated: {
      type: Boolean,
      default: false,
    },
  },
  data: () => ({
    works: [],
    workDrafts: [],
    completedWorks: [],
    // how many completed requests the user has, as the server counts them, null while they are not shown
    completedTotal: null,
    completedHasMore: false,
    completedLoads: 0,
    loadingOlderCompleted: false,
    loadAllCompletedPending: false,
    loadedStatus: null,
    // true from the start: the list waits for its first loads before it says it is empty
    worksLoading: true,
    requestSubmitted: false,
    availableWorkStatuses: null,
  }),
  computed: {
    loading() {
      return this.worksLoading || this.completedLoads > 0;
    },
  },
  created() {
    this.$root.$on('refresh-works', this.getWorks);
    this.$root.$on('work-added', this.showSentWork);
    this.$root.$on('pre-save-work-draft-added', this.showCreatedDraft);
    this.$root.$on('work-filter-changed', this.loadStatus);
    this.$root.$on('load-more-completed-works', this.loadOlderCompletedWorks);
    this.$root.$on('finished-works-archived', this.reloadWorks);
    this.$root.$on('work-uncanceled', this.discountCompleted);
    Promise.all([this.getWorkDrafts(), this.getWorks(), this.checkRequestSubmitted()])
      .finally(() => this.worksLoading = false);
    this.$processesService.getAvailableWorkStatuses().then(statuses => {
      this.availableWorkStatuses = statuses;
    });
  },
  beforeDestroy() {
    this.$root.$off('refresh-works', this.getWorks);
    this.$root.$off('work-added', this.showSentWork);
    this.$root.$off('pre-save-work-draft-added', this.showCreatedDraft);
    this.$root.$off('work-filter-changed', this.loadStatus);
    this.$root.$off('load-more-completed-works', this.loadOlderCompletedWorks);
    this.$root.$off('finished-works-archived', this.reloadWorks);
    this.$root.$off('work-uncanceled', this.discountCompleted);
  },
  methods: {
    /**
     * Loads the open requests.
     *
     * @returns {Promise} resolved once they are listed
     */
    getWorks() {
      return this.$processesService.getWorks({archived: false}, 0, 0, 'workFlow,commentsCount').then(works => {
        this.works = works || [];
      });
    },
    /**
     * Loads the drafts, then opens the one the page's address names.
     *
     * @returns {Promise} resolved once they are listed
     */
    getWorkDrafts() {
      return this.$processesService.getWorkDrafts(null, 0, 0, '').then(drafts => {
        this.workDrafts = drafts || [];
        const draft = this.draftId && this.workDrafts.find(item => String(item.id) === this.draftId);
        if (draft) {
          this.$root.$emit('open-add-work-drawer', {object: draft, mode: 'edit_work_draft', allowSave: this.draftUpdated});
        }
      });
    },
    /**
     * Reads whether the user ever sent a request, archived ones included: one request, without its process.
     *
     * @returns {Promise} resolved once it is known, or could not be read
     */
    checkRequestSubmitted() {
      return this.$processesService.getWorks(null, 0, 1, '')
        .then(works => this.requestSubmitted = this.requestSubmitted || works.length > 0)
        .catch(() => null);
    },
    /**
     * Lists a request just sent, in place of its draft.
     *
     * @param {Object} event the request as `work`, and the id of the draft it was
     * @returns {void}
     */
    showSentWork(event) {
      this.works.unshift(event.work);
      const index = event.draftId ? this.workDrafts.findIndex(draft => draft.id === event.draftId) : -1;
      if (index >= 0) {
        this.workDrafts.splice(index, 1);
      }
      this.requestSubmitted = true;
    },
    /**
     * @param {Object} draft the draft the request drawer just created
     * @returns {void}
     */
    showCreatedDraft(draft) {
      this.workDrafts.unshift(draft);
    },
    /**
     * Follows the status filter, which the list applies to the requests it holds: only the completed ones
     * load on demand.
     *
     * @param {Object} event the chosen status
     * @returns {void}
     */
    loadStatus(event) {
      this.loadedStatus = event.status;
      if (this.loadedStatus === 'completed') {
        this.getCompletedWorks();
      } else {
        this.completedWorks = [];
        this.completedTotal = null;
        this.completedHasMore = false;
      }
    },
    /**
     * Loads again the lists « Archive all » changed.
     *
     * @returns {void}
     */
    reloadWorks() {
      this.getWorks();
      if (this.loadedStatus === 'completed') {
        this.getCompletedWorks();
      }
    },
    /** @returns {void} once a restored request no longer counts among the completed ones */
    discountCompleted() {
      if (this.completedTotal) {
        this.completedTotal--;
      }
    },
    /**
     * Loads the most recent completed requests, a page of them, with the server's count; or, when
     * appending, the next page, and every remaining one when asked for all.
     *
     * @param {Boolean} append whether the page follows the loaded ones
     * @param {Boolean} all whether every remaining page loads
     * @returns {Promise} resolved once the pages are loaded
     */
    getCompletedWorks(append, all) {
      const expand = 'workFlow,commentsCount';
      const filter = {
        archived: true
      };
      const offset = append ? this.completedWorks.length : 0;
      // counted, not flagged: a quick Completed, All, Completed starts a second load before the first answers
      this.completedLoads++;
      const page = this.$processesService.getWorks(filter, offset, COMPLETED_PAGE_SIZE + 1, expand);
      const count = append ? Promise.resolve(this.completedTotal) : this.$processesService.countWorks(filter).catch(() => null);
      return Promise.all([page, count]).then(([works, total]) => {
        if (this.loadedStatus !== 'completed') {
          // the status changed while the completed requests were loading
          return;
        }
        const list = works || [];
        const hasMore = list.length > COMPLETED_PAGE_SIZE;
        const pageWorks = hasMore ? list.slice(0, COMPLETED_PAGE_SIZE) : list;
        if (append) {
          // a request archived meanwhile shifts the pages: one already shown is not added twice
          const shownIds = new Set(this.completedWorks.map(work => work.id));
          this.completedWorks.push(...pageWorks.filter(work => !shownIds.has(work.id)));
        } else {
          this.completedWorks = pageWorks;
        }
        this.completedTotal = total;
        this.completedHasMore = hasMore;
        if (all && hasMore) {
          return this.getCompletedWorks(true, true);
        }
      }).finally(() => this.completedLoads--);
    },
    /**
     * Loads the next page of completed requests, or every remaining one, one load at a time. Asked
     * for all while a page loads, it loads the rest once that page lands, rather than waiting for a
     * change of `completedHasMore` that a page leaving more to load does not make.
     *
     * @param {Boolean} all whether every remaining page loads
     * @returns {void}
     */
    loadOlderCompletedWorks(all) {
      if (this.loadingOlderCompleted) {
        this.loadAllCompletedPending = this.loadAllCompletedPending || !!all;
        return;
      }
      if (!this.completedHasMore) {
        return;
      }
      this.loadingOlderCompleted = true;
      this.getCompletedWorks(true, all).finally(() => {
        this.loadingOlderCompleted = false;
        if (this.loadAllCompletedPending) {
          this.loadAllCompletedPending = false;
          this.loadOlderCompletedWorks(true);
        }
      });
    },
  },
};
