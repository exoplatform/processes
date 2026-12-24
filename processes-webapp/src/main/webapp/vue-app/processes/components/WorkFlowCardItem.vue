<template>
  <v-tooltip
    :disabled="!requestDisabledReason"
    bottom>
    <template #activator="{ on }">
      <v-card
        :id="`workflowCard${workflow.id}`"
        :class="cardClass"
        :aria-label="cardAriaLabel"
        :aria-disabled="requestDisabledReason ? 'true' : null"
        :ripple="!requestDisabledReason"
        class="workflow-card d-flex flex-column"
        role="button"
        tabindex="0"
        outlined
        v-on="on"
        @click.native="openRequest"
        @keydown.native.enter.self="openRequest"
        @keydown.native.space.self.prevent="openRequest">
        <div class="workflow-card-head d-flex align-center text-start ps-3 pe-2 pt-3">
          <process-avatar
            :avatar-url="avatarUrl"
            :icon="workflow.image"
            class="workflow-card-avatar flex-shrink-0 me-3"
            size="40" />
          <div
            :title="workflow.title"
            class="workflow-card-title flex-grow-1 font-weight-bold">
            {{ workflow.title }}
          </div>
          <workflow-card-categories :workflow="workflow" :categories="categories" />
          <div class="d-flex align-center flex-shrink-0 ms-1">
            <v-chip
              v-if="!workflow.enabled"
              class="workflow-card-disabled-chip"
              small
              outlined>
              {{ $t('processes.workflow.deactivated.label') }}
            </v-chip>
            <workflow-card-menu
              v-if="canManage"
              :workflow="workflow" />
          </div>
        </div>
        <div
          v-if="workflow.description"
          :title="workflow.description"
          class="workflow-card-description text-light-color px-3 pt-2">
          {{ workflow.description }}
        </div>
        <div
          v-else
          class="workflow-card-description text-light-color font-italic px-3 pt-2">
          {{ $t('processes.workflow.card.noDescription') }}
        </div>
        <div
          v-if="stoppedMoveLabel"
          :id="`workflowStoppedMove${workflow.id}`"
          class="workflow-card-stopped-move d-flex align-start text-start px-3 pt-2">
          <v-icon
            size="14"
            color="warning"
            class="me-2 mt-1"
            aria-hidden="true">
            fas fa-exclamation-triangle
          </v-icon>
          <span class="text-subtitle text-break">{{ stoppedMoveLabel }}</span>
        </div>
        <workflow-card-open-requests v-if="showPending" :workflow="workflow" />
      </v-card>
    </template>
    <span>{{ requestDisabledReason }}</span>
  </v-tooltip>
</template>

<script>
export default {
  props: {
    /** The categories the process is filed under, by name. */
    categories: {
      type: Array,
      default: () => [],
    },
    workflow: {
      type: Object,
      default: () => ({}),
    },
    isProcessesManager: {
      type: Boolean,
      default: false
    },
  },
  computed: {
    /**
     * @returns {string} every category the process is filed under, by its path, for the card's accessible name: the
     * content of a role="button" card is not read out, and the header's chip names only the first category
     */
    categoriesLabel() {
      return this.categories.length
        ? this.$t('processes.workflow.card.categoriesList', {0: this.categories.map(category => category.path.join(' › ')).join(', ')})
        : '';
    },
    avatarUrl() {
      return this.workflow && this.workflow.illustrativeAttachment
                           && this.workflow.illustrativeAttachment.id
                           && `${eXo.env.portal.context}/${eXo.env.portal.rest}/v1/processes/illustration/${this.workflow.id}?v=${this.workflow.illustrativeAttachment.lastUpdated}`;
    },
    canManage() {
      return this.isProcessesManager || (this.workflow.acl && this.workflow.acl.canEdit);
    },
    showPending() {
      return this.workflow && this.workflow.canShowPending;
    },
    requestDisabledReason() {
      if (!this.workflow.enabled) {
        return this.$t('processes.workflow.request.disabled.processDisabled');
      }
      if (!this.workflow.acl || !this.workflow.acl.canAddRequest) {
        return this.$t('processes.workflow.request.disabled.notAllowed');
      }
      return null;
    },
    /**
     * @returns {string} how many requests a stopped move left in their former project, for a user who can edit the
     * process; empty when none
     */
    stoppedMoveLabel() {
      const count = this.workflow.stoppedMoveRequestsCount;
      if (!count) {
        return '';
      }
      return count === 1 ? this.$t('processes.workflow.stoppedMove.one') : this.$t('processes.workflow.stoppedMove.many', {0: count});
    },
    cardClass() {
      return {
        'workflow-card-disabled': !this.workflow.enabled,
        'workflow-card-requestable': !this.requestDisabledReason,
        'hover-elevation': !this.requestDisabledReason,
      };
    },
    /**
     * @returns {string} the card's accessible name: the request it makes or why it cannot, then its categories and its
     * stopped move
     */
    cardAriaLabel() {
      const label = this.requestDisabledReason
        ? `${this.workflow.title}: ${this.requestDisabledReason}`
        : this.$t('processes.workflow.card.makeRequest', {0: this.workflow.title});
      return [label, this.categoriesLabel, this.stoppedMoveLabel].filter(part => part).join('. ');
    },
  },
  methods: {
    /**
     * Opens the request drawer on this process, when the user may make a request on it.
     *
     * @returns {void}
     */
    openRequest() {
      if (!this.requestDisabledReason) {
        this.$root.$emit('open-add-work-drawer', {object: this.workflow, mode: 'create_work'});
      }
    },
  },
};
</script>
