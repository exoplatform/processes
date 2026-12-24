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
  <div>
    <processes-attachments
      :files="documents"
      :workflow-parent-space="workflow.parentSpace"
      :allow-doc-form-creation="true"
      :edit-mode="editMode"
      :edit-workflow="true"
      :entity-id="workflow.id"
      entity-type="workflow"
      @processes-attachments-updated="$emit('update:documents', $event)" />
    <v-btn
      v-if="!expanded"
      class="btn mt-4"
      @click="$emit('back')"
      text>
      <v-icon size="18" class="me-2">
        {{ $vuetify.rtl && 'fa-caret-right' || 'fa-caret-left' }}
      </v-icon>
      {{ $t('processes.works.form.label.back') }}
    </v-btn>
  </div>
</template>

<script>
/** The documents of a process: those its requesters read, and those they fill in. */
export default {
  props: {
    workflow: {
      type: Object,
      required: true,
    },
    /** The documents, synced */
    documents: {
      type: Array,
      default: () => [],
    },
    editMode: {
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
