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
  <v-radio-group
    :id="id"
    :value="value"
    class="mt-2 ms-3"
    mandatory
    @change="$emit('input', $event)">
    <v-radio
      v-for="item in items"
      :id="`${itemId}-${item.value}`"
      :key="item.value"
      :value="item.value"
      class="mt-0">
      <template #label>
        <div :class="truncate && 'text-truncate'" class="text-body">{{ item.text }}</div>
      </template>
    </v-radio>
  </v-radio-group>
</template>

<script>
/** The choices of one filter, in a filter drawer. */
export default {
  props: {
    id: {
      type: String,
      required: true,
    },
    /** What each choice's id starts with, its value following */
    itemId: {
      type: String,
      required: true,
    },
    /** The chosen value, v-model */
    value: {
      type: String,
      default: null,
    },
    /** The choices, as {text, value} */
    items: {
      type: Array,
      default: () => [],
    },
    /** Whether a long choice is cut on one line */
    truncate: {
      type: Boolean,
      default: false,
    },
  },
};
</script>
