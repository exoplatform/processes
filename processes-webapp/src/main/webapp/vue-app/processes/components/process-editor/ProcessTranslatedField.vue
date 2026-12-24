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
    <translation-text-field
      ref="translation"
      v-model="translatedValues"
      :field-value.sync="text"
      :object-id="objectId"
      :maxlength="maxLength"
      :field-name="name"
      :drawer-title="drawerTitle"
      object-type="process"
      back-icon
      required
      @initialized="$emit('initialized')">
      <template #title>
        <v-label :for="inputName">
          {{ label }}
        </v-label>
      </template>
      <v-text-field
        v-if="!rows"
        v-model="text"
        :name="inputName"
        :rules="rules"
        :placeholder="placeholder"
        class="mt-n3 mb-1"
        dense
        outlined />
      <v-textarea
        v-else
        v-model="text"
        :name="inputName"
        :rules="rules"
        :rows="rows"
        :row-height="rowHeight"
        :placeholder="placeholder"
        :dense="dense"
        class="mt-n3 mb-1"
        outlined
        auto-grow />
    </translation-text-field>
    <custom-counter
      :max-length="maxLength"
      :value="text" />
  </div>
</template>

<script>
/** A required text of a process, written in several languages: its title, its description or its summary. */
export default {
  props: {
    /** The text in the platform's default language, v-model */
    value: {
      type: String,
      default: '',
    },
    /** The text per language, synced */
    translations: {
      type: Object,
      default: () => ({}),
    },
    /** The process whose stored translations the field reads, null to start from the given ones */
    objectId: {
      type: String,
      default: null,
    },
    /** The name of the process's field */
    name: {
      type: String,
      required: true,
    },
    inputName: {
      type: String,
      required: true,
    },
    label: {
      type: String,
      default: '',
    },
    placeholder: {
      type: String,
      default: '',
    },
    /** The key of the translation drawer's title */
    drawerTitle: {
      type: String,
      default: null,
    },
    maxLength: {
      type: Number,
      required: true,
    },
    /** The rows of a text area, none for a one-line field */
    rows: {
      type: String,
      default: null,
    },
    rowHeight: {
      type: String,
      default: null,
    },
    /** Whether the text area is dense */
    dense: {
      type: Boolean,
      default: false,
    },
  },
  computed: {
    text: {
      /** @returns {String} the text in the default language */
      get() {
        return this.value;
      },
      /**
       * @param {String} text the text typed
       * @returns {void}
       */
      set(text) {
        this.$emit('input', text);
      },
    },
    translatedValues: {
      /** @returns {Object} the text per language */
      get() {
        return this.translations;
      },
      /**
       * @param {Object} translations the text per language, as the translation drawer gives it
       * @returns {void}
       */
      set(translations) {
        this.$emit('update:translations', translations);
      },
    },
    rules() {
      return [
        value => !!value || this.$t('processes.work.form.required.error.message'),
        value => (value || '').length <= this.maxLength || this.$t('processes.work.form.description.maxLength.message', {0: this.maxLength}),
      ];
    },
  },
  watch: {
    // A translation field showing its own input in its slot is told when the default-language value is typed there
    value(value) {
      this.$refs.translation?.setValue(value);
    },
  },
};
</script>
