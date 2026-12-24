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
  <v-form
    :value="valid"
    @input="$emit('update:valid', $event)">
    <process-translated-field
      v-for="field in fields"
      :key="`${field.name}-${formKey}`"
      :value="workflow[field.name]"
      :translations="translations[field.name]"
      :object-id="translationFetchId(field.name)"
      :name="field.name"
      :input-name="field.inputName"
      :label="field.label"
      :placeholder="field.placeholder"
      :drawer-title="field.drawerTitle"
      :max-length="field.maxLength"
      :rows="field.rows"
      :row-height="field.rowHeight"
      :dense="field.dense"
      @input="$emit('field-changed', field.name, $event)"
      @update:translations="$emit('translations-changed', field.name, $event)"
      @initialized="$emit('translations-read', field.name)" />
    <v-label for="processImageInput">
      {{ $t('processes.workflow.image.label') }}
    </v-label>
    <process-image-input
      :key="`image-${formKey}`"
      :workflow="workflow"
      :icon="workflow.image"
      :illustration="illustration"
      class="mt-2 mb-5"
      @update:icon="$emit('field-changed', 'image', $event || null)"
      @update:illustration="$emit('update:illustration', $event)" />
    <div class="d-flex mt-1">
      <div>
        {{ $t(enabled ? 'processes.works.form.label.enabled' : 'processes.works.form.label.disabled') }}
      </div>
      <v-switch
        :input-value="enabled"
        class="mt-n1 ms-auto pe-2"
        color="primary"
        value
        name="status"
        @change="$emit('update:enabled', $event)" />
    </div>
    <!-- the platform's categories the process is filed under, saved once the process is saved -->
    <category-input
      v-if="categoriesOffered"
      id="processCategoriesInput"
      :key="`categoriesInput${formKey}`"
      :value="categoryIds"
      label="processes.workflow.form.categories"
      label-class="text-header"
      class="mt-4"
      @input="$emit('update:categoryIds', $event)" />
    <div v-if="!expanded" class="mt-10">
      <v-btn
        :disabled="!valid"
        class="btn btn-primary v-btn--outlined float-e"
        color="primary"
        @click="$emit('continue')">
        {{ $t('processes.works.form.label.continue') }}
      </v-btn>
    </div>
  </v-form>
</template>

<script>
/** What a process is: its texts, its image, whether it is enabled, and the categories it is filed under. */
export default {
  props: {
    workflow: {
      type: Object,
      required: true,
    },
    /** The title, the description and the summary per language */
    translations: {
      type: Object,
      required: true,
    },
    /** Gives the process a field reads its stored translations of, null once it read them */
    translationFetchId: {
      type: Function,
      required: true,
    },
    illustration: {
      type: Object,
      default: null,
    },
    enabled: {
      type: Boolean,
      default: true,
    },
    categoryIds: {
      type: Array,
      default: () => [],
    },
    categoriesOffered: {
      type: Boolean,
      default: false,
    },
    /** Whether the texts are valid, synced */
    valid: {
      type: Boolean,
      default: false,
    },
    /** The editor's opening, which mounts the fields afresh */
    formKey: {
      type: Number,
      default: 0,
    },
    /** True while the drawer is in full screen */
    expanded: {
      type: Boolean,
      default: false,
    },
  },
  computed: {
    /** @returns {Array} the texts of a process, in the order they show */
    fields() {
      return [{
        name: 'title',
        inputName: 'name',
        label: this.$t('processes.works.form.label.title'),
        placeholder: this.$t('processes.works.form.placeholder.addTitle'),
        drawerTitle: 'processes.workflow.form.translateTitle',
        maxLength: 50,
      }, {
        name: 'description',
        inputName: 'description',
        label: this.$t('processes.works.form.label.presentation'),
        placeholder: this.$t('processes.works.form.placeholder.addPresentation'),
        drawerTitle: 'processes.workflow.form.translateDescription',
        maxLength: 250,
        rows: '10',
        rowHeight: '8',
        dense: true,
      }, {
        name: 'summary',
        inputName: 'summary',
        label: this.$t('processes.works.form.label.summary'),
        placeholder: this.$t('processes.works.form.placeholder.addSummary'),
        drawerTitle: 'processes.workflow.form.translateSummary',
        maxLength: 250,
        rows: '12',
        rowHeight: '10',
      }];
    },
  },
};
</script>
