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
  <!-- In full screen the steps are sections, in two columns: step 1, the description, then step 2, the management
       and the form, step 3, the request makers, and step 4, the documents; each under the drawer's numbered step
       and each field as the drawer shows it -->
  <component
    :is="expanded ? 'div' : 'v-stepper'"
    :id="expanded && 'processEditorFull' || null"
    :class="expanded && 'processEditorFull'"
    :vertical="!expanded"
    class="pa-4"
    v-model="current">
    <template v-for="(step, index) in steps">
      <v-stepper-step
        v-if="!expanded"
        :key="`step-${step.name}`"
        :class="step.labelClass"
        :complete="current > index + 1"
        :step="index + 1">
        <process-editor-step-label :label="step.label" :info="step.info" />
      </v-stepper-step>
      <component
        :is="expanded ? 'section' : 'v-stepper-content'"
        :id="step.id"
        :key="`content-${step.name}`"
        :class="expanded && step.fullClass"
        :step="index + 1">
        <v-stepper
          v-if="expanded"
          :value="index + 1"
          class="processEditorStepHeading elevation-0 transparent">
          <v-stepper-header class="elevation-0">
            <v-stepper-step :step="index + 1" class="primary--text">
              <process-editor-step-label
                :label="step.label"
                :info="step.info"
                expanded />
            </v-stepper-step>
            <v-divider />
          </v-stepper-header>
        </v-stepper>
        <slot :name="step.name"></slot>
      </component>
    </template>
  </component>
</template>

<script>
/**
 * The steps of the process editor, each filled by the slot of its name: a vertical stepper in the drawer,
 * numbered sections in full screen.
 */
export default {
  props: {
    /** The step open in the drawer, v-model */
    value: {
      type: Number,
      default: 1,
    },
    /** True while the drawer is in full screen */
    expanded: {
      type: Boolean,
      default: false,
    },
  },
  computed: {
    current: {
      /** @returns {Number} the step open in the drawer */
      get() {
        return this.value;
      },
      /**
       * @param {Number} step the step the stepper opens
       * @returns {void}
       */
      set(step) {
        this.$emit('input', step);
      },
    },
    /** @returns {Array} the steps, in order: the slot, the label with its hint, and the hooks of each */
    steps() {
      return [{
        name: 'description',
        id: 'processEditorDescriptionSection',
        fullClass: 'processEditorFullDescription',
        label: this.$t('processes.workflow.form.label.description'),
        labelClass: 'primary--text',
      }, {
        name: 'management',
        id: 'processEditorManagementSection',
        fullClass: 'processEditorFullManagement',
        label: this.$t('processes.works.form.label.manage'),
        info: this.$t('processes.works.form.label.associate.process'),
        labelClass: 'primary--text width-full d-flex',
      }, {
        name: 'requesters',
        id: 'processEditorRequestersSection',
        fullClass: 'processEditorFullRequesters',
        label: this.$t('processes.works.form.label.request'),
        info: this.$t('processes.works.form.label.associate.request'),
      }, {
        name: 'documents',
        id: 'processEditorDocumentsSection',
        fullClass: 'processEditorFullDocuments',
        label: this.$t('processes.works.form.label.documents'),
      }];
    },
  },
};
</script>
