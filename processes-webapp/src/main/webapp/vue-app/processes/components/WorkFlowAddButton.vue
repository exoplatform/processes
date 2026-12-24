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
  <v-btn
    id="addProcessButton"
    :aria-label="$t('processes.works.label.addRequestType')"
    :title="isMobile && $t('processes.works.label.addRequestType') || null"
    :class="isMobile && 'px-0'"
    class="btn btn-primary text-none"
    @click="$emit('click')">
    <v-icon
      :class="!isMobile && 'me-2'"
      size="16"
      dark>
      fa-plus
    </v-icon>
    <span v-if="!isMobile">{{ $t('processes.works.label.addRequestType') }}</span>
  </v-btn>
</template>

<script>
/** The toolbar's button opening the process editor: its icon alone on a phone. */
export default {
  computed: {
    isMobile() {
      return this.$vuetify.breakpoint.mobile;
    },
  },
};
</script>
