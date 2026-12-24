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
      <span class="ms-1 pe-1">
        {{ $t('processes.works.form.label.add.manage') + ' *' }}
      </span>
    </v-label>
    <div class="d-flex flex-row">
      <workflow-suggester-space
        :workflow="workflow"
        class="ms-1 pe-1"
        @initialized="$emit('initialized')"
        @space-changed="$emit('space-changed')" />
    </div>
    <workflow-project-choice
      :key="`projectChoice${formKey}`"
      class="mt-4"
      :mode="projectMode"
      :project-id="projectId"
      :space-id="spaceId"
      :workflow-id="workflow.id || null"
      @update:mode="$emit('mode-changed', $event)"
      @update:projectId="$emit('project-changed', $event)"
      @update:projectName="$emit('project-named', $event)" />
    <process-move-notice
      :project-changed="projectChanged"
      :request-count="requestCount"
      :stopped-count="stoppedCount" />
    <workflow-labels-field
      :key="`labelsField${formKey}`"
      :value="labels"
      :project-id="projectMode === 'EXISTING' && projectId || null"
      :space-id="spaceId"
      @input="$emit('update:labels', $event)" />
    <processes-extension-sections
      ref="sections"
      :key="`editorSections${formKey}`"
      :params="sectionsParams"
      hook-id="processEditorSections"
      name="ProcessEditor"
      type="process-editor-section"
      class="mt-4"
      @changed="$emit('sections-changed', $event)" />
    <process-editor-step-actions
      v-if="!expanded"
      :disabled="!canContinue"
      @back="$emit('back')"
      @continue="$emit('continue')" />
  </div>
</template>

<script>
/**
 * How a process is managed: its managing space, the task project its requests go to, their labels, and the
 * sections other add-ons register, the request form's included.
 */
export default {
  props: {
    workflow: {
      type: Object,
      required: true,
    },
    spaceId: {
      type: String,
      default: null,
    },
    /** NEW or EXISTING */
    projectMode: {
      type: String,
      default: 'NEW',
    },
    projectId: {
      type: Number,
      default: null,
    },
    projectChanged: {
      type: Boolean,
      default: false,
    },
    requestCount: {
      type: Number,
      default: null,
    },
    /** How many requests a stopped move left in their former project, null when no move stopped */
    stoppedCount: {
      type: Number,
      default: null,
    },
    /** The labels of the process's requests, synced */
    labels: {
      type: Array,
      default: () => [],
    },
    /** What the add-ons' sections are given */
    sectionsParams: {
      type: Object,
      default: () => ({}),
    },
    canContinue: {
      type: Boolean,
      default: false,
    },
    formKey: {
      type: Number,
      default: 0,
    },
    expanded: {
      type: Boolean,
      default: false,
    },
  },
  methods: {
    /** @returns {Object} the fields the add-ons' sections add to the process to save */
    sectionFields() {
      return this.$refs.sections && this.$refs.sections.fields() || {};
    },
  },
};
</script>
