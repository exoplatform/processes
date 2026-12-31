<template>
  <div>
    <exo-confirm-dialog
      ref="confirmDialog"
      :title="confirmTitle"
      :message="confirmMessage"
      :ok-label="$t('processes.workflow.ok.label')"
      :cancel-label="$t('processes.workflow.cancel.label')"
      @ok="confirmAction" />
    <add-work-drawer
      ref="drawer" />
  </div>
</template>

<script>
import AlertMessageMixin from '../../processes/js/AlertMessageMixin.js';
import ConfirmedActionsMixin from '../../processes/js/ConfirmedActionsMixin.js';

/**
 * The request drawer of the Processes application, over a page that isn't that application's: it shows one sent
 * request, with its actions and their confirmation. It leaves the address of the page as it is.
 */
export default {
  mixins: [ConfirmedActionsMixin, AlertMessageMixin],
  provide: () => ({
    requestsPagePath: `${eXo.env.portal.context}/${eXo.env.portal.metaPortalName}`,
  }),
  created() {
    this.$processesService.initCometd();
    this.$root.$on('show-alert', this.displayMessage);
    this.$root.$on('processes-attachments-notification-alert', this.displayMessage);
    this.$root.$on('open-request-details', this.open);
  },
  beforeDestroy() {
    this.$root.$off('show-alert', this.displayMessage);
    this.$root.$off('processes-attachments-notification-alert', this.displayMessage);
    this.$root.$off('open-request-details', this.open);
  },
  methods: {
    /**
     * @param {Object} work the request to show, with its process
     * @returns {void}
     */
    open(work) {
      this.$refs.drawer.open(work, 'view_work', false);
    },
  },
};
</script>
