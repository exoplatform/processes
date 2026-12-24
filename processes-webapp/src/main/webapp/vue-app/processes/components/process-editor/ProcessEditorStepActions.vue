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
  <v-card-actions class="d-flex flex-row mt-4 ms-2 px-0">
    <v-btn class="btn" @click="$emit('back')">
      <v-icon size="18" class="me-2">
        {{ $vuetify.rtl && 'fa-caret-right' || 'fa-caret-left' }}
      </v-icon>
      {{ $t('processes.works.form.label.back') }}
    </v-btn>
    <v-spacer />
    <v-btn
      class="btn btn-primary me-4"
      outlined
      :disabled="disabled"
      @click="$emit('continue')">
      {{ $t('processes.works.form.label.continue') }}
      <v-icon size="18" class="ms-2">
        {{ $vuetify.rtl && 'fa-caret-left' || 'fa-caret-right' }}
      </v-icon>
    </v-btn>
  </v-card-actions>
</template>

<script>
/** « Back » and « Continue », under a step of the process editor in the drawer. */
export default {
  props: {
    /** True while the step holds too little to continue */
    disabled: {
      type: Boolean,
      default: false,
    },
  },
};
</script>
