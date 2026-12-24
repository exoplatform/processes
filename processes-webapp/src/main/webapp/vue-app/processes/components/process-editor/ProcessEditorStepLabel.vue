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
  <span v-if="!info">{{ label }}</span>
  <div v-else :class="expanded ? 'd-flex align-center' : 'width-full d-flex'">
    <template v-if="expanded">{{ label }}</template>
    <div v-else class="width-full">{{ label }}</div>
    <v-spacer v-if="!expanded" />
    <v-tooltip bottom>
      <template #activator="{ on, attrs }">
        <v-icon
          :class="expanded && 'ms-2'"
          dark
          v-bind="attrs"
          v-on="on"
          size="17"
          class="primary--text"
          @mouseenter="placeHint">
          fa-info-circle
        </v-icon>
      </template>
      <span class="center">{{ info }}</span>
    </v-tooltip>
  </div>
</template>

<script>
/** The label of a step of the process editor, and the hint its icon shows when it has one. */
export default {
  props: {
    label: {
      type: String,
      default: '',
    },
    info: {
      type: String,
      default: null,
    },
    /** True while the drawer is in full screen */
    expanded: {
      type: Boolean,
      default: false,
    },
  },
  methods: {
    /**
     * Places the hint over the drawer, not in full screen, where it shows under its icon.
     *
     * @returns {void}
     */
    placeHint() {
      if (this.expanded) {
        return;
      }
      window.setTimeout(() => {
        Array.from(document.getElementsByClassName('v-tooltip__content'))
          .filter(element => element.innerText.includes(this.info))
          .forEach(element => element.style.left = '880px');
      }, 100);
    },
  },
};
</script>
