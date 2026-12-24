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
    v-if="moveWarning"
    id="processProjectMoveWarning"
    class="d-flex align-start text-start caption ms-1 pe-1 mt-1">
    <span
      style="height: 1.25rem"
      class="d-inline-flex align-center flex-shrink-0 me-2">
      <v-icon
        color="warning"
        size="14"
        aria-hidden="true">
        fas fa-exclamation-triangle
      </v-icon>
    </span>
    <span class="text-break">{{ moveWarning }}</span>
  </div>
  <div
    v-else-if="stoppedMoveNotice"
    id="processStoppedMoveNotice"
    class="d-flex align-start text-start ms-1 pe-1 mt-1">
    <v-icon
      color="warning"
      size="14"
      class="flex-shrink-0 me-2 mt-1"
      aria-hidden="true">
      fas fa-exclamation-triangle
    </v-icon>
    <span class="text-subtitle text-break">{{ stoppedMoveNotice }}</span>
  </div>
</template>

<script>
/** What a save does to the requests of an edited process: the move it starts, or the stopped one it restarts. */
export default {
  props: {
    /** Whether the process is given another task project */
    projectChanged: {
      type: Boolean,
      default: false,
    },
    /** How many requests the process has, null until they are counted */
    requestCount: {
      type: Number,
      default: null,
    },
    /** How many requests a stopped move left in their former project, null when no move stopped */
    stoppedCount: {
      type: Number,
      default: null,
    },
  },
  computed: {
    /**
     * @returns {String} the warning that the requests of an edited process
     *          will move to the project chosen, once their count is read;
     *          null when the project is kept
     */
    moveWarning() {
      if (!this.projectChanged || this.requestCount === null) {
        return null;
      }
      if (this.requestCount === 0) {
        return this.$t('processes.workflow.project.moveWarning.none');
      }
      return this.requestCount === 1 ? this.$t('processes.workflow.project.moveWarning.one')
        : this.$t('processes.workflow.project.moveWarning.many', {0: this.requestCount});
    },
    /**
     * @returns {String} how many requests the stopped move left in their former
     *          project and how to retry; null when none
     */
    stoppedMoveNotice() {
      const count = this.stoppedCount;
      if (!count) {
        return null;
      }
      const left = count === 1 ? this.$t('processes.workflow.stoppedMove.one') : this.$t('processes.workflow.stoppedMove.many', {0: count});
      return `${left} ${this.$t('processes.workflow.stoppedMove.retry')}`;
    },
  },
};
</script>
