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
        <div
          v-if="showPending && openRequestsCount !== null"
          class="workflow-card-footer d-flex align-center mt-auto ps-3 pe-2 py-2">
          <v-tooltip bottom>
            <template #activator="{ on: linkOn }">
              <a
                :href="projectLink"
                class="workflow-card-open-requests caption text-light-color"
                target="_blank"
                rel="noopener"
                v-on="linkOn"
                @click.stop>
                <v-icon size="14" class="icon-default-color me-1">mdi-clock-time-four-outline</v-icon>
                {{ openRequestsLabel }}
              </a>
            </template>
            <span>{{ $t('processes.workflow.card.openInTasks') }}</span>
          </v-tooltip>
        </div>
      </v-card>
    </template>
    <span>{{ requestDisabledReason }}</span>
  </v-tooltip>
</template>

<script>
// The page's events that change how many open requests a process has
const REQUEST_EVENTS = ['work-added', 'work-canceled', 'work-uncanceled', 'work-completed', 'work-removed'];
// How long the count waits before it is read again, so the events of one action read it once
const RECOUNT_DELAY_MS = 300;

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
  data: () => ({
    openRequestsCount: null,
    categoriesDrawer: false,
  }),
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
    /**
     * @returns {number} the widest of the category chip's name, in px, the chip's padding and border adding 26px to it:
     * a chip of 120px from 1264px, of 80px below, where the list's grid gives a card the whole row on a phone, half of it
     * from 600px and a third from 960px. The width is read directly, as the stylesheet's media queries do: the
     * platform's breakpoint names are shifted, lgAndUp being true from 944px.
     */
    categoryMaxWidth() {
      return this.$vuetify.breakpoint.width >= 1264 ? 94 : 54;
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
    openRequestsLabel() {
      return this.openRequestsCount === 1
        ? this.$t('processes.workflow.card.openRequest')
        : this.$t('processes.workflow.card.openRequests', {0: this.openRequestsCount});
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
    projectLink() {
      return `${eXo.env.portal.context}/${eXo.env.portal.portalName}/tasks/projectDetail/${this.workflow.projectId}`;
    },
  },
  watch: {
    showPending() {
      this.showOpenRequestsCount();
    },
    'workflow.openRequestsCount'() {
      this.showOpenRequestsCount();
    },
  },
  created() {
    if (this.showPending) {
      this.showOpenRequestsCount();
      REQUEST_EVENTS.forEach(event => this.$root.$on(event, this.recountOnRequestChange));
    }
  },
  /**
   * Releases what the card leaves outside itself: its listeners of the page's request events, its pending read of the
   * count, and the element of its categories drawer, which the drawer moved out of the card when it was opened.
   *
   * @returns {void}
   */
  beforeDestroy() {
    REQUEST_EVENTS.forEach(event => this.$root.$off(event, this.recountOnRequestChange));
    window.clearTimeout(this.recountTimer);
    // the drawer exists only once opened
    if (this.$refs.categoriesDrawer) {
      this.$refs.categoriesDrawer.$el.remove();
    }
  },
  methods: {
    /**
     * Reads the count again once a request of this process is sent, canceled, reopened, completed or deleted on the
     * page, the card staying shown meanwhile. A request that names no process may be one of this process's: the count
     * is read again then too.
     *
     * @param {Object} event the request, or for a sent one the event that carries it as work
     * @returns {void}
     */
    recountOnRequestChange(event) {
      const work = event && event.work || event;
      const workflowId = work && work.workFlow && work.workFlow.id;
      if (workflowId && String(workflowId) !== String(this.workflow.id)) {
        return;
      }
      window.clearTimeout(this.recountTimer);
      // Not reactive: the pending read of the count
      this.recountTimer = window.setTimeout(() => {
        this.recountTimer = null;
        this.countOpenRequests();
      }, RECOUNT_DELAY_MS);
    },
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
    /**
     * Shows the number of open requests the process list came with, one read for all its processes; it is read for
     * this process alone only when the process came without it, as after its save.
     *
     * @returns {void}
     */
    showOpenRequestsCount() {
      if (!this.showPending) {
        return;
      }
      if (Number.isFinite(this.workflow.openRequestsCount)) {
        this.openRequestsCount = this.workflow.openRequestsCount;
      } else {
        this.countOpenRequests();
      }
    },
    /**
     * Reads the number of open requests of the process, whatever task project they are in; the endpoint answers it as text.
     *
     * @returns {Promise} resolved once the count is read
     */
    countOpenRequests() {
      return this.$processesService.countRequests(this.workflow.id, false).then(value => {
        const count = Number(value);
        this.openRequestsCount = Number.isFinite(count) ? count : null;
      }).catch(() => this.openRequestsCount = null);
    },
  },
};
</script>
