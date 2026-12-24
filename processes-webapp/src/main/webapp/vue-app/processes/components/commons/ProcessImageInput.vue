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
  <icon-image-input
    id="processImageInput"
    :icon="icon"
    :image-url="imageUrl"
    :default-icon="defaultIcon"
    :crop-options="cropOptions"
    :max-file-size="maxFileSize"
    crop-title="processes.workflow.image.cropTitle"
    @update:icon="$emit('update:icon', $event)"
    @image="changeImage" />
</template>

<script>
import {PROCESS_DEFAULT_ICON} from '../../js/ProcessDefaultIcon.js';

/** The icon or the square image of a process, chosen with the platform's shared input. */
export default {
  props: {
    /** The process being edited, whose stored image the preview shows */
    workflow: {
      type: Object,
      default: null,
    },
    /** The process's icon name, null when it has none */
    icon: {
      type: String,
      default: null,
    },
    /**
     * The image to save: null to remove it, the stored one to keep it, or a
     * new one carrying its content
     */
    illustration: {
      type: Object,
      default: null,
    },
  },
  data: () => ({
    defaultIcon: PROCESS_DEFAULT_ICON,
    maxFileSize: 1048576,
    cropOptions: {
      aspectRatio: 1,
      viewMode: 1,
    },
  }),
  computed: {
    /** @returns {String} the image to show: a new one not saved yet, else the stored one kept, else none */
    imageUrl() {
      if (this.illustration && this.illustration.fileBody) {
        return this.illustration.fileBody;
      }
      const stored = this.illustration && this.illustration.id && this.illustration.fileName && this.workflow && this.workflow.id;
      return stored
        && `${eXo.env.portal.context}/${eXo.env.portal.rest}/v1/processes/illustration/${this.workflow.id}?v=${this.illustration.lastUpdated || ''}`
        || null;
    },
  },
  created() {
    this.$root.$on('alert-message', this.showAlert);
  },
  beforeDestroy() {
    this.$root.$off('alert-message', this.showAlert);
  },
  methods: {
    /**
     * Gives the image to save with the process, or none once it is removed.
     *
     * @param {Object} image the cropped image's content and type, null for none
     * @returns {void}
     */
    changeImage(image) {
      this.$emit('update:illustration', image && {
        id: this.illustration && this.illustration.id || null,
        fileName: `illustration.${image.mimeType.split('/')[1]}`,
        fileBody: image.src,
        mimeType: image.mimeType,
        fileSize: Math.round((image.src.length - image.src.indexOf(',') - 1) * 3 / 4),
      });
    },
    /**
     * Shows the crop drawer's alerts, such as a file too big, in the
     * application's alert.
     *
     * @param {String} message the alert's text
     * @param {String} type the alert's type
     * @returns {void}
     */
    showAlert(message, type) {
      this.$root.$emit('show-alert', {type: type || 'error', message});
    },
  },
};
</script>
