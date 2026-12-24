/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

/**
 * The process editor's texts per language, as its translated fields edit them, and as they were when the
 * drawer opened. The editor gives `workflow` and `editMode`.
 */
export default {
  data: () => ({
    translations: {title: {}, description: {}, summary: {}},
    openedTranslations: {},
    // The translation fields that read their stored translations since the drawer opened, by field name
    initializedTranslations: {},
  }),
  methods: {
    /** @returns {void} once the texts of a former opening are forgotten */
    initTranslationsState() {
      this.translations = {title: {}, description: {}, summary: {}};
      this.openedTranslations = {};
      this.initializedTranslations = {};
    },
    /**
     * Keeps a translation field's values as the drawer opened with them. A
     * field that loaded holds at least its default-language value, which a
     * stored process always has; one whose translations could not be read
     * holds no value, or only the empty one a previous opening's field left,
     * and is never saved, so that its stored translations stay.
     *
     * @param {String} fieldName the translated field
     * @returns {void}
     */
    keepOpenedTranslation(fieldName) {
      if (this.initializedTranslations[fieldName]) {
        // A field re-mounted by a change of layout holds what was typed, not what the drawer opened with
        return;
      }
      this.$set(this.initializedTranslations, fieldName, true);
      const values = this.translations[fieldName] || {};
      if (Object.values(values).some(value => value)) {
        this.openedTranslations[fieldName] = JSON.stringify(values);
      }
    },
    /**
     * Gives the title, description and summary per language to save with the
     * process: only the fields whose translations changed since the drawer
     * opened, each read from the server first, so that a save never replaces
     * translations it did not load. A new process written in one language
     * only has none to save.
     *
     * @return {Object} the values per language of each changed field, by
     *          field name, and whether there is any
     */
    translationsToSave() {
      const values = {};
      Object.keys(this.translations).forEach(fieldName => {
        const fieldValues = this.translations[fieldName] || {};
        const opened = this.openedTranslations[fieldName];
        const changed = this.editMode
          ? !!opened && JSON.stringify(fieldValues) !== opened
          : Object.values(fieldValues).filter(value => value).length > 1;
        if (changed) {
          values[fieldName] = JSON.parse(JSON.stringify(fieldValues));
        }
      });
      return {
        values,
        changed: Object.keys(values).length > 0,
      };
    },
    /**
     * The process a translation field reads its stored translations of: the
     * edited process, until the field read them once since the drawer
     * opened. A field re-mounted by a change of layout then starts from the
     * values typed, which the drawer holds, rather than reading the stored
     * ones over them.
     *
     * @param {String} fieldName the translated field
     * @returns {String} the process id, or null
     */
    translationFetchId(fieldName) {
      return this.initializedTranslations[fieldName] || !this.workflow.id ? null : String(this.workflow.id);
    },
  },
};
