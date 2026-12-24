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

import {categoriesOf, groupByCategory, isFiledUnder, loadCategories} from './ProcessCategories.js';

/**
 * The categories of the process list: the page's category tree, the grouping by category, and what a
 * category view keeps. The list gives its processes as `workflows`.
 */
export default {
  data: () => ({
    grouped: false,
    categoryId: null,
    categories: new Map(),
    categoriesReadId: 0,
  }),
  computed: {
    categoryGroups() {
      return groupByCategory(this.workflows, this.categories);
    },
  },
  created() {
    this.$root.$on('workflow-categories-updated', this.refreshCategories);
    this.refreshCategories();
  },
  beforeDestroy() {
    this.$root.$off('workflow-categories-updated', this.refreshCategories);
  },
  methods: {
    /**
     * Reads the categories the user may filter the processes by again: filing a process under a
     * category, or out of one, changes them. A category view then drops the processes the new tree
     * places outside the chosen category. Only the latest read applies, and only when it succeeds: two
     * saves in a row start two reads, which may answer in either order, and a failed read keeps the
     * tree the page holds.
     *
     * @returns {Promise} resolved once they are read
     */
    refreshCategories() {
      const readId = ++this.categoriesReadId;
      return loadCategories(this.$categoryService).then(categories => {
        if (readId !== this.categoriesReadId || !categories) {
          return;
        }
        this.categories = categories;
        this.dropOutsideChosenCategory();
      });
    },
    /**
     * Removes from a category view the processes no longer filed under the chosen category or one of
     * its subcategories, as the page's tree now places them.
     *
     * @returns {void}
     */
    dropOutsideChosenCategory() {
      if (!this.categoryId) {
        return;
      }
      for (let index = this.workflows.length - 1; index >= 0; index--) {
        if (!this.isUnderChosenCategory(this.workflows[index])) {
          this.workflows.splice(index, 1);
        }
      }
    },
    /**
     * @param {Object} workflow a process
     * @returns {Array<Object>} the categories it is filed under, by name
     */
    categoriesOf(workflow) {
      return categoriesOf(workflow, this.categories);
    },
    /**
     * @param {Object} workflow a process
     * @returns {Boolean} whether the chosen category, or no category, lists it: filed under that
     *          category or one of its subcategories, as the server's filter reads it. A process filed
     *          under a category the page's tree doesn't hold, as one just used for the first time
     *          while the tree reloads, stays until the reloaded tree places it.
     */
    isUnderChosenCategory(workflow) {
      return !this.categoryId
        || isFiledUnder(workflow, this.categoryId, this.categories)
        || (workflow.categoryIds || []).some(id => !this.categories.has(id));
    },
  },
};
