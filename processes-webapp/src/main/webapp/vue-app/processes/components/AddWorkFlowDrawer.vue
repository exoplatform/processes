<template>
  <exo-drawer
    :confirm-close="confirmClose"
    :confirm-close-labels="confirmCloseLabels"
    @closed="close()"
    @expand-updated="onExpandUpdated"
    ref="workFlow"
    id="addWorkFlowDrawer"
    class="ProcessesApplication"
    allow-expand
    right>
    <template #title>
      <span v-if="!editMode">
        {{ $t('processes.works.label.creatProcessType') }}
      </span>
      <span v-if="editMode">
        {{ $t('processes.works.label.editProcessType') }}
      </span>
    </template>
    <template v-if="!$vuetify.breakpoint.smAndDown" #expandAction>
      <v-btn
        id="processEditorExpandButton"
        :title="$refs.workFlow && $refs.workFlow.expandTooltip"
        icon
        @click="$refs.workFlow.toogleExpand()">
        <v-icon v-text="$refs.workFlow && $refs.workFlow.expandIcon" size="20" />
      </v-btn>
    </template>
    <template #content>
      <process-editor-steps v-model="step" :expanded="expanded">
        <template #description>
          <process-editor-general
            :workflow="workflow"
            :translations="translations"
            :translation-fetch-id="translationFetchId"
            :illustration.sync="illustrativeImage"
            :enabled.sync="workflowEnabled"
            :category-ids.sync="categoryIds"
            :categories-offered="categoriesOffered"
            :valid.sync="valid"
            :form-key="formKey"
            :expanded="expanded"
            @field-changed="(name, value) => $set(workflow, name, value)"
            @translations-changed="(name, values) => translations[name] = values"
            @translations-read="keepOpenedTranslation"
            @continue="setSpace(); nextStep()" />
        </template>
        <template #management>
          <process-editor-management
            ref="management"
            :workflow="workflow"
            :space-id="managingSpaceId"
            :project-mode="projectMode"
            :project-id="projectId"
            :project-changed="projectChanged"
            :request-count="requestCount"
            :stopped-count="moveStopped ? workflow.stoppedMoveRequestsCount : null"
            :labels.sync="labels"
            :sections-params="editorSectionsParams"
            :can-continue="!!workflowChanged && validSpace && projectChosen"
            :form-key="formKey"
            :expanded="expanded"
            @initialized="formInitialized"
            @space-changed="changeSpace"
            @mode-changed="changeProjectMode"
            @project-changed="changeProject"
            @project-named="projectName = $event"
            @sections-changed="sectionsChanged = $event"
            @back="previousStep"
            @continue="setCreators(); nextStep()" />
        </template>
        <template #requesters>
          <process-editor-requesters
            :requesters="workflowRequest"
            :can-continue="!!workflowRequestChanged"
            :expanded="expanded"
            @initialized="formInitialized"
            @back="previousStep"
            @continue="nextStep" />
        </template>
        <template #documents>
          <process-editor-documents
            :documents.sync="attachments"
            :workflow="workflow"
            :edit-mode="editMode"
            :expanded="expanded"
            @back="previousStep" />
        </template>
      </process-editor-steps>
    </template>
    <template #footer>
      <v-btn
        :disabled="!canCreate"
        v-if="!editMode"
        :loading="saving"
        @click="addNewWorkFlow"
        class="btn btn-primary float-e"
        color="primary">
        {{ $t('processes.works.form.label.save') }}
      </v-btn>
      <v-btn
        :disabled="!canUpdate"
        v-if="editMode"
        :loading="saving"
        @click="updateWorkFlow"
        class="btn btn-primary float-e"
        color="primary">
        {{ $t('processes.workflow.label.update') }}
      </v-btn>
      <v-btn
        @click="close"
        class="btn me-4 float-e">
        {{ $t('processes.workflow.cancel.label') }}
      </v-btn>
    </template>
  </exo-drawer>
</template>

<script>
import ProcessEditorChangesMixin from '../js/ProcessEditorChangesMixin.js';
import ProcessEditorLayoutMixin from '../js/ProcessEditorLayoutMixin.js';
import ProcessEditorOpenMixin from '../js/ProcessEditorOpenMixin.js';
import ProcessEditorProjectMixin from '../js/ProcessEditorProjectMixin.js';
import ProcessEditorSaveMixin from '../js/ProcessEditorSaveMixin.js';
import ProcessEditorTranslationsMixin from '../js/ProcessEditorTranslationsMixin.js';

export default {
  mixins: [
    ProcessEditorProjectMixin,
    ProcessEditorTranslationsMixin,
    ProcessEditorChangesMixin,
    ProcessEditorLayoutMixin,
    ProcessEditorOpenMixin,
    ProcessEditorSaveMixin,
  ],
  data() {
    return {
      step: 1,
      editMode: false,
      valid: false,
      validSpace: false,
      oldWorkflow: {},
      workflow: {title: '', description: '', summary: '', enabled: true, parentSpace: null, projectId: null},
      originalWorkflowString: null,
      workflowEnabled: true,
      workflowRequest: [],
      illustrativeImage: null,
      attachments: [],
      confirmCloseLabels: {
        title: this.$t('processes.workflow.action.confirmation.label'),
        message: this.$t('processes.workflow.cancelCreation.confirm.message'),
        ok: this.$t('processes.workflow.ok.label'),
        cancel: this.$t('processes.workflow.cancel.label')
      },
    };
  },
  computed: {
    workflowChanged() {
      return this.originalWorkflowString && this.workflow.parentSpace;
    },
    workflowRequestChanged() {
      return this.originalWorkflowString && this.workflowRequest.length;
    },
  },
  watch: {
    workflowEnabled(value) {
      this.workflow.enabled = value;
    },
    originalWorkflowString() {
      this.validSpace = !!this.workflow.parentSpace;
    },
  },
  created() {
    // Loads the modules whose name contains ProcessEditorExtension, which register their sections
    this.$utils.includeExtensions('ProcessEditorExtension');
  },
  methods: {
    formInitialized() {
      this.originalWorkflowString = JSON.stringify(this.workflow);
    },
    close() {
      this.$root.$emit('reset-list-attachments');
      this.$refs.workFlow.closeEffectively();
    },
    nextStep() {
      if (this.valid) {
        this.step++;
      }
    },
    previousStep() {
      this.step--;
    },
  },
};
</script>
