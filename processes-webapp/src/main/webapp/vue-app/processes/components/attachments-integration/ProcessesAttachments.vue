<!--
Copyright (C) 2021 eXo Platform SAS.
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
    <div
      class="ma-auto"
      v-if="isLoading">
      <v-progress-circular
        :size="20"
        color="primary"
        indeterminate />
    </div>
    <div v-else>
      <div v-if="!listOnly" class="d-inline">
        <v-icon
          color="primary"
          small>
          fa-paperclip
        </v-icon>
        <a
          @click="openAttachmentDrawer"
          class="viewAllAttachments primary--text font-weight-bold">
          {{ $t('processes.work.add.attachment.label') }} {{ attachmentsLength }}
          <v-btn
            @click.stop.prevent="openAddDocumentDrawer"
            class="ms-n2"
            icon>
            <v-icon
              size="15"
              color="primary">
              fa-plus
            </v-icon>
          </v-btn>
        </a>
      </div>
      <create-document-from
        v-if="allowDocFormCreation"
        :drive="drive"
        :entity-type="entityType"
        :entity-id="entityId"
        :edit-mode="editMode" />
      <v-list v-if="shownAttachments.length" dense>
        <v-list-item-group>
          <attachment-item
            v-for="attachment in (listOnly ? shownAttachments : shownAttachments.slice(0, 2))"
            :key="attachment.id"
            :attachment="attachment"
            :attachments="shownAttachments"
            :can-access="attachment.acl && attachment.acl.canAccess"
            :allow-to-detach="false"
            :entity-id="readonly && entityId ? String(entityId) : ''"
            :open-in-editor="true"
            :is-file-editable="!preview && !readonly && isFileEditable(attachment)"
            :is-file-fillable="!preview && !readonly && isFileFillable(attachment)"
            :is-file-readable="(preview || readonly) && isFileSupported(attachment)"
            allow-to-preview
            small-attachment-icon />
        </v-list-item-group>
      </v-list>
    </div>
  </div>
</template>

<script>
import AttachmentsDrawerMixin from '../../js/AttachmentsDrawerMixin.js';
import AttachmentsListMixin from '../../js/AttachmentsListMixin.js';
import AttachmentSubscriptionsMixin from '../../js/AttachmentSubscriptionsMixin.js';
import SupportedDocumentsMixin from '../../js/SupportedDocumentsMixin.js';

export default {
  mixins: [AttachmentsListMixin, AttachmentSubscriptionsMixin, AttachmentsDrawerMixin, SupportedDocumentsMixin],
  data () {
    return {
      attachments: this.files,
      entityIdVal: this.entityId || this.previewWorkflowId,
      entityTypeVal: this.entityId || !this.previewWorkflowId ? this.entityType : 'workflow',
      // True while the list shows another entity's documents, read-only (the editor's view mode), the readable ones only
      preview: !this.entityId && !!this.previewWorkflowId,
    };
  },
  props: {
    editMode: {
      type: Boolean,
      default: false,
    },
    editWorkflow: {
      type: Boolean,
      default: false,
    },
    entityType: {
      type: String,
      default: null
    },
    entityId: {
      type: Number,
      default: null
    },
    workflowParentSpace: {
      type: Number,
      default: null
    },
    allowDocFormCreation: {
      type: Boolean,
      default: false,
    },
    files: {
      type: Array,
      default: () => {
        return [];
      }
    },
    /**
     * Called before the attachments drawer opens while there is no entity:
     * it resolves once the entity exists, the drawer then attaching to it,
     * and rejects to keep the drawer closed.
     */
    prepareEntity: {
      type: Function,
      default: null
    },
    /**
     * A process whose documents the list shows read-only while there is no
     * entity, when the list is created; afterwards init-list-attachments
     * names what to show.
     */
    previewWorkflowId: {
      type: Number,
      default: null
    },
    // Shows the documents alone, every one, the actions being the host's
    listOnly: {
      type: Boolean,
      default: false,
    },
    // The ids of the documents another list shows, left out of this one
    hiddenIds: {
      type: Array,
      default: () => [],
    },
    // A sent request's files: each one opens read-only, never to be edited or filled in
    readonly: {
      type: Boolean,
      default: false,
    },
  },
  model: {
    prop: 'files',
    event: 'processes-attachments-updated'
  },
  watch: {
    attachments(value) {
      this.$emit('processes-attachments-updated', value);
    },
  },
  computed: {
    attachmentsLength() {
      return this.shownAttachments.length > 0 ? `(${this.shownAttachments.length})` : '';
    },
    shownAttachments() {
      return (this.attachments || []).filter(attachment => !this.hiddenIds.includes(attachment.id));
    }
  },
  created() {
    // attachment-item is registered by the Documents attachment application, which the page loads on its
    // own: a list rendered before it would keep an unknown element, so it renders again once it is there
    if (!Vue.options.components['attachment-item']) {
      window.require(['PORTLET/documents-portlet/AttachmentApp'], () => this.$forceUpdate());
    }
    if (this.workflowParentSpace) {
      this.$spaceService.getSpaceByPrettyName(this.workflowParentSpace.prettyName)
        .then(space => {
          this.drive = {
            name: `${space.groupId.replaceAll('/', '.')}`,
            title: space.displayName,
            isSelected: true
          };
        });
    }
  },
};
</script>
