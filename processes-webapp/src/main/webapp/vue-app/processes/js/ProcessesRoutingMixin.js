/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

/**
 * The addresses of the Processes application: which tab, drawer or request the page's address opens,
 * and the address each of them writes. The application gives `$refs.addWork` and `$refs.addWorkFlow`.
 */
export default {
  data: () => ({
    tab: 0,
    // the draft the address names, which « My requests » opens once its drafts are read
    draftId: null,
    updated: false,
  }),
  watch: {
    tab(value) {
      this.updateState(value);
      if (value === 1) {
        this.trackAccess({operation: 'accessRequestsPage'});
      }
    },
  },
  created() {
    this.handleTabChanges();
    window.addEventListener('popstate', this.handleTabChanges);
    document.addEventListener('Task-comments-drawer-closed', this.leaveComments);
    this.$root.$on('add-work-drawer-closed', this.restoreTabAddress);
    this.$root.$on('processes-show-tab', this.showTab);
    this.$root.$on('update-url-path', this.handleUpdateUrlPath);
  },
  mounted() {
    this.trackAccess({operation: 'accessProcessesApp', name: 'access to processes application'});
  },
  beforeDestroy() {
    window.removeEventListener('popstate', this.handleTabChanges);
    document.removeEventListener('Task-comments-drawer-closed', this.leaveComments);
    this.$root.$off('add-work-drawer-closed', this.restoreTabAddress);
    this.$root.$off('processes-show-tab', this.showTab);
    this.$root.$off('update-url-path', this.handleUpdateUrlPath);
  },
  methods: {
    /**
     * Gives the application's own address: in the space that holds it, or on the platform's main site.
     *
     * @returns {String} the address, the tabs and the drawers adding their own part
     */
    applicationPath() {
      const portal = eXo.env.portal;
      const pagePath = portal.spaceName ? `${portal.context}/g/:spaces:${portal.spaceGroup}/${portal.selectedNodeUri}`
        : `${portal.context}/${portal.metaPortalName}`;
      return `${pagePath}/processes`;
    },
    /**
     * Tells the platform's statistics that the user opened the application or one of its tabs.
     *
     * @param {Object} access the operation, and its name when it has one
     * @returns {void}
     */
    trackAccess(access) {
      window.setTimeout(() => {
        document.dispatchEvent(new CustomEvent('exo-statistic-message', {
          detail: Object.assign({
            module: 'processes',
            subModule: 'application access',
            userId: eXo.env.portal.userIdentityId,
            userName: eXo.env.portal.userName,
            timestamp: Date.now(),
          }, access),
        }));
      }, 300);
    },
    handleUpdateUrlPath(data, path) {
      window.history.pushState(data, '', `${this.applicationPath()}${path}`);
    },
    /**
     * Writes the address of a tab.
     *
     * @param {Number} value the tab: 1 for « My requests », 0 for the processes
     * @returns {void}
     */
    updateState(value) {
      if (value === 1) {
        window.history.pushState('myRequests', '', `${this.applicationPath()}/myRequests`);
      } else {
        window.history.replaceState('processes', '', this.applicationPath());
      }
    },
    /** @returns {void} once the address names the tab shown again, the request drawer being closed */
    restoreTabAddress() {
      this.updateState(this.tab);
    },
    /**
     * @param {Number} tab the tab to show
     * @returns {void}
     */
    showTab(tab) {
      this.tab = tab;
    },
    /**
     * Goes back from the comments drawer to the request it was opened on, when the address names one.
     *
     * @returns {void}
     */
    leaveComments() {
      const address = window.location.href;
      if (address.includes('comments')) {
        const segments = address.split('/');
        this.openWorkDetails(segments[segments.length - 2]);
      }
      window.history.pushState('myRequests', '', `${this.applicationPath()}/myRequests`);
    },
    handleTabChanges() {
      const path = document.location.pathname;
      if (path.endsWith('/processes')) {
        this.tab = 0;
        this.$root.$emit('close-work-drawer');
      }
      if (path.endsWith('/myRequests')) {
        this.tab = 1;
        this.$root.$emit('close-work-drawer');
        this.$root.$emit('hideTaskComment');
      }
      if (path.includes('/myRequests/draftDetails')) {
        this.tab = 1;
        this.draftId =path.split('draftDetails/')[1].split(/\D/)[0];
      }
      if (path.includes('/requestDetails') && !path.endsWith('/comments')) {
        this.tab = 1;
        const workId = path.split('requestDetails/')[1].split(/\D/)[0];
        this.openWorkDetails(workId);
      }
      if (path.endsWith('/createRequest')) {
        this.tab = 0;
        const match = path.match(/\/(\d+)\/createRequest$/);
        const workflowId = match ? match[1] : null;
        if (workflowId) {
          this.openCreateWork(workflowId);
        }
      }
      if (path.endsWith('/editProcess')) {
        this.tab = 0;
        const match = path.match(/\/(\d+)\/editProcess$/);
        // The address opens the editor once: a reload, or the link of a card, starts from the list's
        this.updateState(0);
        if (match) {
          this.openEditProcess(match[1]);
        }
      }
      if (path.includes('/myRequests/requestDetails') && path.endsWith('/comments')) {
        this.tab = 1;
        const workId = path.split('requestDetails/')[1].split(/\D/)[0];
        this.openWorkComments(workId);
      }
      if (path.includes('/myRequests/draftDetails')||path.includes('/myRequests/requestDetails')) {
        const currentUrlSearchParams = window.location.search;
        const queryParams = new URLSearchParams(currentUrlSearchParams);
        if (queryParams.has('updated')) {
          this.updated = queryParams.get('updated') === 'true';
        }
      }
    },
    openCreateWork(workflowId) {
      this.$processesService.getWorkflowById(workflowId, '').then(workflow => {
        if (workflow.acl.canAddRequest) {
          this.$root.$emit('open-add-work-drawer', {object: workflow, mode: 'create_work'});
        }
      });
    },
    /**
     * Opens the editor of the process an address names, for a user who can edit it; another user stays on the list.
     *
     * @param {String} workflowId the process id
     * @returns {Promise} resolved once the editor is asked to open, or the failure is shown
     */
    openEditProcess(workflowId) {
      return this.$processesService.getWorkflowById(workflowId, '', false).then(workflow => {
        if (workflow.acl && workflow.acl.canEdit) {
          this.$root.$emit('open-workflow-drawer', {workflow, mode: 'edit_workflow'});
        }
      }).catch(() => this.displayMessage({type: 'error', message: this.$t('processes.workflow.open.error.message')}));
    },
    openWorkDetails(workId) {
      this.$processesService.getWorkById(workId, 'workFlow').then(work => {
        if (work) {
          this.$root.$emit('open-add-work-drawer', {object: work, mode: 'view_work', isDraft: false});
        }
      }).catch(() => this.displayMessage({type: 'error', message: this.$t('processes.work.open.error.message')}));
    },
    openWorkComments(workId) {
      this.$processesService.getWorkById(workId, 'workFlow').then(work => {
        if (work) {
          return this.$processesService.getWorkComments(work.id).then(comments => {
            work.comments = comments;
            const mappedWork = Object.assign({}, work);
            mappedWork.status = {
              project: {}
            };
            this.$root.$emit('show-work-comments', mappedWork, comments);
          });
        }
      }).catch(() => this.displayMessage({type: 'error', message: this.$t('processes.work.open.error.message')}));
    },
  },
};
