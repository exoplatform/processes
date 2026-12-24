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
  <span
    id="myRequestsCount"
    class="my-requests-count text-light-color subtitle-2"
    aria-live="polite">
    {{ countLabel }}
  </span>
</template>

<script>
/** How many requests « My requests » holds, or how many of them its filters keep. */
export default {
  props: {
    filtered: {
      type: Boolean,
      default: false,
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
  },
  computed: {
    /**
     * Says how many requests the list holds, « 13 requests · 2 drafts », or how many of them
     * the filters keep, « 2 of 13 requests ».
     *
     * @returns {String} the count
     */
    countLabel() {
      if (this.filtered) {
        return this.$t('processes.myRequests.count.filtered', {0: this.shownCount, 1: this.totalCount});
      }
      const requests = this.totalCount === 1
        ? this.$t('processes.myRequests.count.request')
        : this.$t('processes.myRequests.count.requests', {0: this.totalCount});
      if (!this.draftsCount) {
        return requests;
      }
      const drafts = this.draftsCount === 1
        ? this.$t('processes.myRequests.count.draft')
        : this.$t('processes.myRequests.count.drafts', {0: this.draftsCount});
      return `${requests} · ${drafts}`;
    },
  },
};
</script>
