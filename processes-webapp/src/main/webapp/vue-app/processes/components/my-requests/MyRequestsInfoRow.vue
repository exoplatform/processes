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
  <tr
    v-if="item.type === 'header'"
    :id="`myRequestsGroup-${item.hook}`"
    :class="`my-request-group-${item.hook}`"
    class="my-request-group-row">
    <td :colspan="colspan" class="my-request-group-header text-light-color subtitle-2">
      {{ item.label }} ({{ item.count }})
    </td>
  </tr>
  <tr
    v-else-if="item.type === 'more'"
    class="my-request-more-row">
    <td :colspan="colspan">
      <v-btn
        :id="`myRequestsShowMore-${item.hook}`"
        class="my-requests-show-more text-none"
        color="primary"
        small
        text
        @click="$emit('expand')">
        {{ $t('processes.myRequests.showMore', {0: item.hidden}) }}
      </v-btn>
    </td>
  </tr>
  <tr
    v-else-if="item.type === 'older'"
    class="my-request-older-row">
    <td :colspan="colspan">
      <v-btn
        id="myRequestsShowOlderCompleted"
        class="my-requests-show-older text-none"
        color="primary"
        small
        text
        @click="$root.$emit('load-more-completed-works')">
        {{ $t('processes.myRequests.showOlderCompleted') }}
      </v-btn>
    </td>
  </tr>
  <tr
    v-else
    class="my-request-hint-row">
    <td
      id="myRequestsDraftsOnlyHint"
      :colspan="colspan"
      class="caption text-light-color">
      {{ item.text }}
    </td>
  </tr>
</template>

<script>
/**
 * A row of « My requests » that is no request: a group's header, « Show N more », « Show older completed
 * requests » or a hint.
 */
export default {
  props: {
    /** The row, whose type is header, more, older or hint */
    item: {
      type: Object,
      required: true,
    },
    colspan: {
      type: Number,
      required: true,
    },
  },
};
</script>
