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
  <!-- the state, the day it was sent, and its task, linked when the viewer may open it -->
  <div id="requestDetailStatus" class="d-flex align-center flex-wrap mb-5">
    <my-request-status-chip
      :status="work.status"
      :is-draft="isDraft"
      :is-completed="work.completed"
      :is-canceled="work.canceled"
      :archived="work.archived"
      class="me-3" />
    <span class="text-caption text-light-color">
      <custom-date-format
        :timestamp="work.createdTime && work.createdTime.time"
        :message="$t('processes.myRequests.sentOn')" />
      <!-- the task's number and link, only for a viewer who may edit the task: not for a requester outside the process's space -->
      <template v-if="!isDraft && taskId && taskLink">
        ·
        <a
          id="requestDetailTaskLink"
          :href="taskLink"
          target="_blank"
          rel="noopener">{{ $t('processes.request.taskNumber', {0: taskId}) }}</a>
      </template>
    </span>
  </div>
</template>

<script>
/** The state of a sent request, the day it was sent, and its task. */
export default {
  props: {
    /** The request viewed */
    work: {
      type: Object,
      default: null
    },
    isDraft: {
      type: Boolean,
      default: false
    },
    /** The task's link, null while the viewer may not edit the task: the number is then not shown either */
    taskLink: {
      type: String,
      default: null
    }
  },
  computed: {
    /**
     * Reads the id of the request's task.
     *
     * @returns {Number} the task's id, null for a draft
     */
    taskId() {
      return this.work && (this.work.taskId || this.work.id) || null;
    }
  }
};
</script>
