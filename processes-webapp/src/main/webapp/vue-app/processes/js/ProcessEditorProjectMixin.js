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
 * The process editor's task project: a new one or an existing one of the managing space, the labels of the
 * requests, and the move of an edited process's requests to another project. The editor gives `workflow`
 * and `editMode`.
 */
export default {
  data: () => ({
    projectMode: 'NEW',
    projectId: null,
    projectName: null,
    originalProjectChoice: null,
    labels: [],
    openedLabels: [],
    labelsRead: false,
    requestCount: null,
  }),
  computed: {
    managingSpaceId() {
      return this.workflow && this.workflow.parentSpace && this.workflow.parentSpace.id || null;
    },
    projectChosen() {
      return this.projectMode === 'NEW' || !!this.projectId;
    },
    /**
     * @returns {Boolean} true when an edited process is given another task
     *          project: a new one, or another existing one
     */
    projectChanged() {
      return this.editMode
        && (this.projectMode === 'NEW' || !!this.projectId && this.projectId !== (this.workflow.projectId || null));
    },
    /**
     * @returns {Boolean} true when the move of an edited process's requests to
     *          its project stopped: any save restarts it
     */
    moveStopped() {
      return this.editMode && Number.isFinite(this.workflow.stoppedMoveRequestsCount);
    },
  },
  methods: {
    /**
     * Starts the project choice of an opening: the process's own project and labels, or a new project.
     * Labels are taken only from a process read with them, so a process opened without them sends none
     * back and keeps its stored labels.
     *
     * @param {Object} workflow the process, or null
     * @returns {void}
     */
    initProjectState(workflow) {
      this.labels = workflow && Array.isArray(workflow.labels) && workflow.labels.slice() || [];
      this.openedLabels = this.labels.slice();
      this.labelsRead = !!workflow && Array.isArray(workflow.labels);
      this.projectMode = workflow && workflow.id ? 'EXISTING' : 'NEW';
      this.projectId = workflow && workflow.projectId || null;
      this.projectName = null;
      this.originalProjectChoice = this.projectChoiceString();
    },
    /**
     * Gives the project fields of a save. On create it states the project mode, the project and the
     * labels; on an edit that changes the project, the same, the labels being those of the new project;
     * on an edit that keeps it, no project mode, so the process keeps its project, and labels only when
     * they were read.
     *
     * @returns {Object} the fields to send
     */
    projectFields() {
      if (!this.editMode || this.projectChanged) {
        return {
          projectMode: this.projectMode,
          projectId: this.projectMode === 'EXISTING' && this.projectId || null,
          labels: this.labels,
        };
      }
      return this.labelsRead ? {labels: this.labels} : {};
    },
    /**
     * Reads how many requests, open and completed, an edited process has: the
     * ones a change of its project moves. A count that cannot be read shows
     * no warning.
     *
     * @param {Number} workflowId the process id
     * @returns {void}
     */
    readRequestCount(workflowId) {
      this.requestCount = null;
      this.$processesService.countRequests(workflowId)
        .then(count => {
          if (this.editMode && this.workflow && this.workflow.id === workflowId) {
            this.requestCount = Number(count) || 0;
          }
        })
        .catch(() => {
          this.requestCount = null;
        });
    },
    /**
     * Switches between a new and an existing project, which resets the
     * project and the labels.
     *
     * @param {String} mode NEW or EXISTING
     * @returns {void}
     */
    changeProjectMode(mode) {
      if (mode !== this.projectMode) {
        this.projectMode = mode;
        this.resetProjectChoice();
      }
    },
    /**
     * Chooses an existing project, which resets the labels of the former one.
     * Choosing again the project an edited process opened with gives back the
     * labels it opened with, so a choice undone saves no change of labels.
     *
     * @param {Number} projectId the project id
     * @returns {void}
     */
    changeProject(projectId) {
      if (projectId !== this.projectId) {
        this.projectId = projectId;
        this.labels = this.editMode && projectId && projectId === (this.workflow.projectId || null)
          ? this.openedLabels.slice() : [];
      }
    },
    /**
     * Follows a change of managing space, which resets the project and the
     * labels: a process takes a project of its new space, and on edit its
     * requests move to it.
     *
     * @returns {void}
     */
    changeSpace() {
      this.resetProjectChoice();
    },
    /**
     * Gives the project choice and the labels as text, to tell whether the
     * form changed since it was opened.
     *
     * @return {String} the project mode, the project and the labels
     */
    projectChoiceString() {
      return JSON.stringify({mode: this.projectMode, projectId: this.projectId, labels: this.labels});
    },
    /**
     * Empties the project and the labels chosen.
     *
     * @returns {void}
     */
    resetProjectChoice() {
      this.projectId = null;
      this.projectName = null;
      this.labels = [];
    },
  },
};
