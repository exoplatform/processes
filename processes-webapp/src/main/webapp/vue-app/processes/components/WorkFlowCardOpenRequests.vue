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
  <div
    v-if="openRequestsCount !== null"
    class="workflow-card-footer d-flex align-center mt-auto ps-3 pe-2 py-2">
    <v-tooltip bottom>
      <template #activator="{ on: linkOn }">
        <a
          :href="projectLink"
          class="workflow-card-open-requests caption text-light-color"
          target="_blank"
          rel="noopener"
          v-on="linkOn"
          @click.stop>
          <v-icon size="14" class="icon-default-color me-1">mdi-clock-time-four-outline</v-icon>
          {{ openRequestsLabel }}
        </a>
      </template>
      <span>{{ $t('processes.workflow.card.openInTasks') }}</span>
    </v-tooltip>
  </div>
</template>

<script>
// The page's events that change how many open requests a process has
const REQUEST_EVENTS = ['work-added', 'work-canceled', 'work-uncanceled', 'work-completed', 'work-removed'];
// How long the count waits before it is read again, so the events of one action read it once
const RECOUNT_DELAY_MS = 300;

/** How many open requests a process has, at the foot of its card, as a link to its task project. */
export default {
  props: {
    workflow: {
      type: Object,
      default: () => ({}),
    },
  },
  data: () => ({
    openRequestsCount: null,
  }),
  computed: {
    openRequestsLabel() {
      return this.openRequestsCount === 1
        ? this.$t('processes.workflow.card.openRequest')
        : this.$t('processes.workflow.card.openRequests', {0: this.openRequestsCount});
    },
    projectLink() {
      return `${eXo.env.portal.context}/${eXo.env.portal.portalName}/tasks/projectDetail/${this.workflow.projectId}`;
    },
  },
  watch: {
    'workflow.openRequestsCount'() {
      this.showOpenRequestsCount();
    },
  },
  created() {
    this.showOpenRequestsCount();
    REQUEST_EVENTS.forEach(event => this.$root.$on(event, this.recountOnRequestChange));
  },
  beforeDestroy() {
    REQUEST_EVENTS.forEach(event => this.$root.$off(event, this.recountOnRequestChange));
    window.clearTimeout(this.recountTimer);
  },
  methods: {
    /**
     * Reads the count again once a request of this process is sent, canceled, reopened, completed or deleted on the
     * page, the card staying shown meanwhile. A request that names no process may be one of this process's: the count
     * is read again then too.
     *
     * @param {Object} event the request, or for a sent one the event that carries it as work
     * @returns {void}
     */
    recountOnRequestChange(event) {
      const work = event && event.work || event;
      const workflowId = work && work.workFlow && work.workFlow.id;
      if (workflowId && String(workflowId) !== String(this.workflow.id)) {
        return;
      }
      window.clearTimeout(this.recountTimer);
      // Not reactive: the pending read of the count
      this.recountTimer = window.setTimeout(() => {
        this.recountTimer = null;
        this.countOpenRequests();
      }, RECOUNT_DELAY_MS);
    },
    /**
     * Shows the number of open requests the process list came with, one read for all its processes; it is read for
     * this process alone only when the process came without it, as after its save.
     *
     * @returns {void}
     */
    showOpenRequestsCount() {
      if (Number.isFinite(this.workflow.openRequestsCount)) {
        this.openRequestsCount = this.workflow.openRequestsCount;
      } else {
        this.countOpenRequests();
      }
    },
    /**
     * Reads the number of open requests of the process, whatever task project they are in; the endpoint answers it as text.
     *
     * @returns {Promise} resolved once the count is read
     */
    countOpenRequests() {
      return this.$processesService.countRequests(this.workflow.id, false).then(value => {
        const count = Number(value);
        this.openRequestsCount = Number.isFinite(count) ? count : null;
      }).catch(() => this.openRequestsCount = null);
    },
  },
};
</script>
