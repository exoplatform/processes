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
  <div
    v-if="categories.length"
    class="workflow-card-header-categories d-flex align-center ms-2"
    @click.stop
    @keydown.stop>
    <category-chip
      :category="categories[0]"
      :max-width="categoryMaxWidth"
      chip-class="workflow-card-category"
      small
      @select="chooseCategory" />
    <v-btn
      v-if="categories.length > 1"
      :aria-label="$t('processes.workflow.card.showCategories')"
      class="workflow-card-more-categories flex-shrink-0 ms-1 px-0"
      height="24"
      width="24"
      icon
      @click="openCategoriesDrawer">
      <span class="primary--text text-subtitle-font-size">{{ $t('processes.workflow.card.moreCategories', {0: categories.length - 1}) }}</span>
    </v-btn>
    <v-btn
      v-if="!workflow.enabled"
      :aria-label="$t('processes.workflow.card.showCategories')"
      class="workflow-card-all-categories flex-shrink-0 px-0"
      height="24"
      width="24"
      icon
      @click="openCategoriesDrawer">
      <span class="primary--text text-subtitle-font-size">{{ $t('processes.workflow.card.moreCategories', {0: categories.length}) }}</span>
    </v-btn>
    <categories-list-drawer
      v-if="categoriesDrawer"
      ref="categoriesDrawer"
      @select="chooseCategoryOnceDrawerClosed" />
  </div>
</template>

<script>
/**
 * The categories a process is filed under, in its card's header: the first one as the platform's chip,
 * and a button opening the platform's drawer on them all.
 */
export default {
  props: {
    workflow: {
      type: Object,
      default: () => ({}),
    },
    /** The categories the process is filed under, by name */
    categories: {
      type: Array,
      default: () => [],
    },
  },
  data: () => ({
    categoriesDrawer: false,
  }),
  computed: {
    /**
     * @returns {number} the widest of the category chip's name, in px, the chip's padding and border adding 26px to it:
     * a chip of 120px from 1264px, of 80px below, where the list's grid gives a card the whole row on a phone, half of it
     * from 600px and a third from 960px. The width is read directly, as the stylesheet's media queries do: the
     * platform's breakpoint names are shifted, lgAndUp being true from 944px.
     */
    categoryMaxWidth() {
      return this.$vuetify.breakpoint.width >= 1264 ? 94 : 54;
    },
  },
  /**
   * Takes the drawer's element away: the drawer moved it out of the card when it was opened.
   *
   * @returns {void}
   */
  beforeDestroy() {
    // the drawer exists only once opened
    if (this.$refs.categoriesDrawer) {
      this.$refs.categoriesDrawer.$el.remove();
    }
  },
  methods: {
    /**
     * Opens the platform's categories drawer on every category the process is filed under.
     *
     * @returns {void}
     */
    openCategoriesDrawer() {
      this.categoriesDrawer = true;
      this.$nextTick(() => this.$refs.categoriesDrawer.open(this.categories));
    },
    /**
     * Filters the list by a category chosen on the card or in its categories drawer, as the toolbar's category chips do.
     *
     * @param {Object} category the chosen category
     * @returns {void}
     */
    chooseCategory(category) {
      this.$root.$emit('workflow-category-chosen', category.id);
    },
    /**
     * Filters the list by the category chosen in the categories drawer once the drawer has closed: the filter reloads
     * the list, which replaces this card, and a drawer destroyed with it before its closing render would stay open.
     *
     * @param {Object} category the chosen category
     * @returns {void}
     */
    chooseCategoryOnceDrawerClosed(category) {
      window.setTimeout(() => this.chooseCategory(category));
    },
  },
};
</script>
