<template>
  <v-app class="ProcessesApplication">
    <div>
      <v-toolbar
        flat
        class="pr-4 pl-4 application-body">
        <v-tabs
          v-model="tab"
          slider-size="4">
          <v-tabs-slider />
          <v-tab>
            {{ $t('processes.toolbar.label.workflow') }}
          </v-tab>
          <v-tab>
            {{ $t('processes.toolbar.label.myWorks') }}
          </v-tab>
        </v-tabs>
      </v-toolbar>
      <v-card
        elevation="0"
        class="pa-5 application-body process-tab-items">
        <v-tabs-items
          v-model="tab">
          <v-tab-item>
            <workflow-list
              v-if="!initializing"
              :is-processes-manager="isManager" />
          </v-tab-item>
          <v-tab-item>
            <my-work-list
              :draft-id="draftId"
              :draft-updated="updated" />
          </v-tab-item>
        </v-tabs-items>
      </v-card>
    </div>
    <exo-confirm-dialog
      ref="confirmDialog"
      :title="confirmTitle"
      :message="confirmMessage"
      :ok-label="$t('processes.workflow.ok.label')"
      :cancel-label="$t('processes.workflow.cancel.label')"
      @ok="confirmAction" />
    <add-workflow-drawer
      ref="addWorkFlow" />
    <add-work-drawer
      ref="addWork" />
    <task-comments-drawer
      ref="taskCommentDrawer"
      :task="work"
      :comments="workComments" />
  </v-app>
</template>

<script>
import ConfirmedActionsMixin from '../js/ConfirmedActionsMixin.js';
import ProcessSaveMixin from '../js/ProcessSaveMixin.js';
import ProcessesRoutingMixin from '../js/ProcessesRoutingMixin.js';
import RequestSaveMixin from '../js/RequestSaveMixin.js';

/**
 * The Processes application: its two tabs, its drawers and its alerts. Each list loads its own data; the
 * mixins hold the addresses, the saves and the confirmed actions the page's events ask for.
 */
export default {
  mixins: [ProcessesRoutingMixin, ProcessSaveMixin, RequestSaveMixin, ConfirmedActionsMixin],
  data: () => ({
    isManager: false,
    initializing: true,
    work: null,
    workComments: [],
  }),
  beforeCreate() {
    this.$processesService.initCometd();
    this.$processesService.isProcessesManager().then(value => {
      this.isManager = value === 'true';
    }).finally(() => {
      this.initializing = false;
    });
  },
  created() {
    this.$root.$on('show-alert', this.displayMessage);
    this.$root.$on('processes-attachments-notification-alert', this.displayMessage);
    this.$root.$on('open-add-work-drawer', this.openWorkDrawer);
    this.$root.$on('open-workflow-drawer', this.openWorkflowDrawer);
    this.$root.$on('show-work-comments', this.showWorkComments);
  },
  beforeDestroy() {
    this.$root.$off('show-alert', this.displayMessage);
    this.$root.$off('processes-attachments-notification-alert', this.displayMessage);
    this.$root.$off('open-add-work-drawer', this.openWorkDrawer);
    this.$root.$off('open-workflow-drawer', this.openWorkflowDrawer);
    this.$root.$off('show-work-comments', this.showWorkComments);
  },
  methods: {
    /**
     * @param {Object} event the process, the draft or the request to open as its object, and how to open it
     * @returns {void}
     */
    openWorkDrawer(event) {
      this.work = event.object;
      this.workComments = event.object.comments;
      this.$refs.addWork.open(event.object, event.mode, event.isDraft, event.allowSave);
    },
    /**
     * @param {Object} event the process to edit, none to create one, and the editor's mode
     * @returns {void}
     */
    openWorkflowDrawer(event) {
      this.$refs.addWorkFlow.open(event.workflow, event.mode);
    },
    /**
     * Opens the comments of a request. A user opens those of their own requests only, and may always comment on them.
     *
     * @param {Object} work the request
     * @param {Array} comments its comments
     * @returns {void}
     */
    showWorkComments(work, comments) {
      this.work = Object.assign({}, work, {commentable: true});
      this.workComments = comments;
      this.$root.$emit('displayTaskComment');
      this.handleUpdateUrlPath('requestComments', `/myRequests/requestDetails/${this.work.id}/comments`);
    },
    /**
     * Shows an alert, whose link, when it has one, emits the page event it names.
     *
     * @param {Object} alert the message, its type, and its link's label and event
     * @returns {void}
     */
    displayMessage(alert) {
      const action = alert.messageAction;
      document.dispatchEvent(new CustomEvent('alert-message', {
        detail: {
          alertMessage: alert.message,
          alertType: alert.type,
          alertLinkText: alert.messageActionLabel,
          alertLinkCallback: action && (() => this.$root.$emit(action)) || null,
        }
      }));
    },
  }
};
</script>
