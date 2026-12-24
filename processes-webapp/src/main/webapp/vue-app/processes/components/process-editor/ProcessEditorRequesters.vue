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
  <div class="processEditorSection">
    <v-label>
      <span class="text-color body-2">
        {{ $t('processes.works.form.label.add.request') + ' *' }}
      </span>
    </v-label>
    <div class="d-flex flex-row">
      <workflow-suggester-request
        :workflow-request="requesters"
        class="ms-1 pe-1"
        @initialized="$emit('initialized')" />
    </div>
    <process-editor-step-actions
      v-if="!expanded"
      :disabled="!canContinue"
      @back="$emit('back')"
      @continue="$emit('continue')" />
  </div>
</template>

<script>
/** Who may make a request on a process: users, spaces and groups. */
export default {
  props: {
    requesters: {
      type: Array,
      default: () => [],
    },
    canContinue: {
      type: Boolean,
      default: false,
    },
    /** True while the drawer is in full screen */
    expanded: {
      type: Boolean,
      default: false,
    },
  },
};
</script>
