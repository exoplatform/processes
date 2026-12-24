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
  <v-row class="mx-n2 my-0">
    <v-col
      v-for="workflow in workflows"
      :key="workflow.id"
      class="px-2 py-2"
      cols="12"
      sm="6"
      md="4"
      lg="4"
      xl="3">
      <workflow-card-item
        :is-processes-manager="isProcessesManager"
        :categories="categoriesOf(workflow)"
        :workflow="workflow" />
    </v-col>
  </v-row>
</template>

<script>
export default {
  props: {
    workflows: {
      type: Array,
      default: () => [],
    },
    /** Gives the categories a process is filed under, by name */
    categoriesOf: {
      type: Function,
      default: () => [],
    },
    isProcessesManager: {
      type: Boolean,
      default: false,
    },
  },
};
</script>
