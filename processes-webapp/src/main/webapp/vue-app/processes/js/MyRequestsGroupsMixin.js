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

import {CAPPED_GROUP_SIZE, GROUP_BY_PROCESS, GROUP_BY_STATUS, isFinished, matchesQuery, processesOf, sortRecentFirst, statusLabel, statusName, statusesOf, workflowIdOf} from './MyRequestsFilters.js';

/**
 * What « My requests » shows of the requests it holds: the ones the filters keep, in one list or in
 * groups. The list gives `filter`, `draftList`, `workList`, `completedWorkList`, `completedTotal`,
 * `completedHasMore` and `narrowed`.
 */
export default {
  computed: {
    /**
     * Builds what the table shows: by default one flat list of every kept request, drafts included,
     * or, when a grouping is chosen, the status groups or the process groups.
     *
     * @returns {Array} the groups, as {key, label, works, isDraft, cap, hint}, or the flat list's
     *   single group, as {key, flat, works, drafts, hint}
     */
    groups() {
      if (this.filter.groupBy === GROUP_BY_STATUS) {
        return this.statusGroups;
      }
      if (this.filter.groupBy === GROUP_BY_PROCESS) {
        return this.processGroups;
      }
      const works = this.statusGroups.flatMap(group => group.works);
      if (!works.length) {
        return [];
      }
      return [{
        key: 'all',
        flat: true,
        works,
        drafts: new Set(this.draftList),
        hint: this.isDraftsOnlyProcess && this.$t('processes.myRequests.draftsOnly') || null,
        hasMore: this.statusGroups.some(group => group.hasMore),
      }];
    },
    /**
     * Builds the status groups: the drafts, each status label in the order the processes list
     * their statuses, then the completed requests, each filtered and sorted most recent first,
     * without the empty ones. Statuses shown with the same label are one group, and the status
     * filter keeps the group of the chosen status's label.
     *
     * @returns {Array} the groups, as {key, label, works, isDraft, cap, hint}
     */
    statusGroups() {
      const status = this.filter.status;
      const groups = [];
      if (!status || status === 'drafts') {
        groups.push({key: 'drafts', label: this.$t('processes.myWorks.status.draft'), works: this.draftList, isDraft: true});
      }
      if (status !== 'drafts' && status !== 'completed') {
        const chosenLabel = status && statusName(status, key => this.$t(key));
        const namesByLabel = new Map();
        statusesOf(this.workList).forEach(name => {
          const label = statusName(name, key => this.$t(key));
          namesByLabel.set(label, [...(namesByLabel.get(label) || []), name]);
        });
        namesByLabel.forEach((names, label) => {
          if (!chosenLabel || label === chosenLabel) {
            const works = this.workList.filter(work => names.includes(work.status));
            groups.push({
              key: `status-${names[0]}`,
              label,
              works,
              // a column whose requests are all closed shows its most recent ones first
              cap: works.length && works.every(isFinished) ? CAPPED_GROUP_SIZE : 0,
            });
          }
        });
      }
      if (!status || status === 'completed') {
        groups.push({
          key: 'completed',
          label: this.$t('label.task.completed'),
          works: this.completedWorkList,
          // the server's count while pages remain, unless a filter narrows the list
          total: this.narrowed || this.completedTotal == null ? null : Math.max(this.completedTotal, this.completedWorkList.length),
          hasMore: this.completedHasMore,
        });
      }
      groups.forEach(group => group.works = sortRecentFirst(group.works.filter(this.matches)));
      const shown = groups.filter(group => group.works.length || group.hasMore);
      const drafts = shown.find(group => group.isDraft);
      if (drafts && this.isDraftsOnlyProcess) {
        drafts.hint = this.$t('processes.myRequests.draftsOnly');
      }
      return shown;
    },
    /**
     * Builds the process groups: the requests and drafts the filters keep, one group per process,
     * sorted by title, each most recent first; the loading of older completed requests follows the
     * last group.
     *
     * @returns {Array} the groups, as {key, label, works, drafts, hasMore}
     */
    processGroups() {
      const works = this.statusGroups.flatMap(group => group.works);
      const drafts = new Set(this.draftList);
      const groups = processesOf(works).map(process => ({
        key: `process-${process.id}`,
        label: process.title,
        works: sortRecentFirst(works.filter(work => workflowIdOf(work) === process.id)),
        drafts,
      }));
      const withoutProcess = works.filter(work => !workflowIdOf(work));
      if (withoutProcess.length) {
        groups.push({key: 'process-none', label: this.$t('processes.myRequests.group.noProcess'), works: withoutProcess, drafts});
      }
      if (groups.length && this.statusGroups.some(group => group.hasMore)) {
        groups[groups.length - 1].hasMore = true;
      }
      return groups;
    },
    /**
     * Tells whether the chosen process holds drafts only among the loaded requests: no open request.
     *
     * @returns {Boolean} true when a process is chosen and none of its loaded requests was sent
     */
    isDraftsOnlyProcess() {
      const workflowId = this.filter.workflowId;
      return !!workflowId
        && this.draftList.some(work => workflowIdOf(work) === workflowId)
        && ![...this.workList, ...this.completedWorkList].some(work => workflowIdOf(work) === workflowId);
    },
    /**
     * Counts the requests and drafts the filters keep.
     *
     * @returns {Number} the shown count
     */
    shownCount() {
      return this.groups.reduce((count, group) => count + group.works.length, 0);
    },
  },
  methods: {
    /**
     * Tells whether a request matches the chosen process and the typed text.
     *
     * @param {Object} work the request or the draft
     * @returns {Boolean} true when the filters keep it
     */
    matches(work) {
      return (!this.filter.workflowId || workflowIdOf(work) === this.filter.workflowId)
        && matchesQuery(work, this.filter.query, statusLabel(work.status, isFinished(work), key => this.$t(key)));
    },
  },
};
