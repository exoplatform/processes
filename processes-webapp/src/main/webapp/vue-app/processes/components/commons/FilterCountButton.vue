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
  <!-- sized as the platform toolbar's own filter icon: a small icon button with no padding, a solid 20px icon,
       16px from the previous one -->
  <v-btn
    :aria-label="label"
    :title="label"
    class="px-0 ms-4"
    small
    icon
    @click="$emit('click')">
    <v-badge
      :value="count > 0"
      :content="count"
      class="processes-filter-count"
      color="primary"
      offset-x="8"
      offset-y="8"
      bordered
      overlap>
      <v-icon
        :class="count && 'primary--text' || 'icon-default-color'"
        size="20">
        fa-sliders-h
      </v-icon>
    </v-badge>
  </v-btn>
</template>

<script>
/** A toolbar's button opening its filter drawer, with how many filters are chosen. */
export default {
  props: {
    count: {
      type: Number,
      default: 0,
    },
    /** The keys of the button's name: with no filter, with one, and with several, whose count is {0} */
    labelNone: {
      type: String,
      required: true,
    },
    labelOne: {
      type: String,
      required: true,
    },
    labelMany: {
      type: String,
      required: true,
    },
  },
  computed: {
    label() {
      if (!this.count) {
        return this.$t(this.labelNone);
      }
      return this.count === 1 ? this.$t(this.labelOne) : this.$t(this.labelMany, {0: this.count});
    },
  },
};
</script>
