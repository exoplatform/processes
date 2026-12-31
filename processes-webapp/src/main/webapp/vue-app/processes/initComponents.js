import Processes from './components/Processes.vue';
import WorkFlowList from './components/WorkFlowList.vue';
import WorkFlowCardItem from './components/WorkFlowCardItem.vue';
import WorkFlowListToolbar from './components/WorkFlowListToolbar.vue';
import WorkFlowCardMenu from './components/WorkFlowCardMenu.vue';
import WorkFlowEnableToggle from './components/WorkFlowEnableToggle.vue';
import WorkFlowEmptyState from './components/WorkFlowEmptyState.vue';
import MyWorkList from './components/MyWorkList.vue';
import Work from './components/Work.vue';
import AddWorkFlowDrawer from './components/AddWorkFlowDrawer.vue';
import WorkFlowSuggesterSpace from './components/WorkFlowSuggesterSpace.vue';
import WorkFlowSuggesterRequest from './components/WorkFlowSuggesterRequest.vue';
import WorkFlowProjectChoice from './components/WorkFlowProjectChoice.vue';
import WorkFlowLabelsField from './components/WorkFlowLabelsField.vue';
import WorkFlowProjectItem from './components/WorkFlowProjectItem.vue';
import WorkflowFormAttendeeItem from './components/WorkflowFormAttendeeItem.vue';
import AddWorkDrawer from './components/AddWorkDrawer.vue';
import MyWorkListToolbar from './components/my-requests/MyWorkListToolbar.vue';
import MyRequestsFilterDrawer from './components/my-requests/MyRequestsFilterDrawer.vue';
import WorkFlowFilterDrawer from './components/WorkFlowFilterDrawer.vue';
import MyRequestsTable from './components/my-requests/MyRequestsTable.vue';
import MyRequestStatusChip from './components/my-requests/MyRequestStatusChip.vue';
import MyWorkListEmpty from './components/my-requests/MyWorkListEmpty.vue';
import WorkRow from './components/my-requests/WorkRow.vue';
import WorkActionsMenu from './components/my-requests/WorkActionsMenu.vue';
import ProcessesExtensionSections from './components/ProcessesExtensionSections.vue';
import RequestFillStatus from './components/RequestFillStatus.vue';
import RequestDrawerActions from './components/RequestDrawerActions.vue';
import RequestGuideCard from './components/RequestGuideCard.vue';
import RequestProgressChecklist from './components/RequestProgressChecklist.vue';
import RequestFieldsSection from './components/RequestFieldsSection.vue';
import RequestDocumentLine from './components/RequestDocumentLine.vue';
import RequestDocumentsCard from './components/RequestDocumentsCard.vue';
import RequestDrawerTitle from './components/RequestDrawerTitle.vue';
import RequestMessageRow from './components/RequestMessageRow.vue';
import RequestViewBody from './components/RequestViewBody.vue';
import RequestComments from './components/RequestComments.vue';
import WorkFlowCardsRow from './components/WorkFlowCardsRow.vue';
import WorkFlowCardCategories from './components/WorkFlowCardCategories.vue';
import WorkFlowCardOpenRequests from './components/WorkFlowCardOpenRequests.vue';
import WorkFlowAddButton from './components/WorkFlowAddButton.vue';
import ProcessEditorSteps from './components/process-editor/ProcessEditorSteps.vue';
import ProcessEditorStepLabel from './components/process-editor/ProcessEditorStepLabel.vue';
import ProcessEditorStepActions from './components/process-editor/ProcessEditorStepActions.vue';
import ProcessEditorGeneral from './components/process-editor/ProcessEditorGeneral.vue';
import ProcessTranslatedField from './components/process-editor/ProcessTranslatedField.vue';
import ProcessEditorManagement from './components/process-editor/ProcessEditorManagement.vue';
import ProcessMoveNotice from './components/process-editor/ProcessMoveNotice.vue';
import ProcessEditorRequesters from './components/process-editor/ProcessEditorRequesters.vue';
import ProcessEditorDocuments from './components/process-editor/ProcessEditorDocuments.vue';
import MyRequestsCount from './components/my-requests/MyRequestsCount.vue';
import MyRequestsInfoRow from './components/my-requests/MyRequestsInfoRow.vue';
import RequestViewStatus from './components/RequestViewStatus.vue';
import RequestViewMessage from './components/RequestViewMessage.vue';
import RequestMessageFiles from './components/RequestMessageFiles.vue';
import FilterCountButton from './components/commons/FilterCountButton.vue';
import FilterRadioGroup from './components/commons/FilterRadioGroup.vue';

import EmptyOrLoading from './components/commons/EmptyOrLoading.vue';
import CustomCounter from './components/commons/CustomCounter.vue';
import CustomDateFormat from './components/commons/CustomDateFormat.vue';
import ProcessAvatar from './components/commons/ProcessAvatar.vue';
import ProcessImageInput from './components/commons/ProcessImageInput.vue';

import CreateDocumentForm from './components/attachments-integration/CreateDocumentForm.vue';
import ProcessesAttachments from './components/attachments-integration/ProcessesAttachments.vue';

import ProcessMobileActionDrawer from './components/mobile/ProcessMobileActionDrawer.vue';

import * as processesService from './js/ProcessesService.js';
import * as ProcessesAttachmentService from './js/ProcessesAttachmentService.js';

const components = {
  'processes': Processes,
  'workflow-list': WorkFlowList,
  'workflow-card-item': WorkFlowCardItem,
  'workflow-list-toolbar': WorkFlowListToolbar,
  'workflow-card-menu': WorkFlowCardMenu,
  'workflow-enable-toggle': WorkFlowEnableToggle,
  'workflow-empty-state': WorkFlowEmptyState,
  'my-work-list': MyWorkList,
  'work': Work,
  'add-workflow-drawer': AddWorkFlowDrawer,
  'workflow-suggester-space': WorkFlowSuggesterSpace,
  'workflow-suggester-request': WorkFlowSuggesterRequest,
  'workflow-project-choice': WorkFlowProjectChoice,
  'workflow-labels-field': WorkFlowLabelsField,
  'workflow-project-item': WorkFlowProjectItem,
  'workflow-form-attendee-item': WorkflowFormAttendeeItem,
  'add-work-drawer': AddWorkDrawer,
  'my-work-list-toolbar': MyWorkListToolbar,
  'my-requests-filter-drawer': MyRequestsFilterDrawer,
  'workflow-filter-drawer': WorkFlowFilterDrawer,
  'my-requests-table': MyRequestsTable,
  'my-request-status-chip': MyRequestStatusChip,
  'my-work-list-empty': MyWorkListEmpty,
  'work-row': WorkRow,
  'work-actions-menu': WorkActionsMenu,
  'processes-extension-sections': ProcessesExtensionSections,
  'request-fill-status': RequestFillStatus,
  'request-drawer-actions': RequestDrawerActions,
  'request-guide-card': RequestGuideCard,
  'request-progress-checklist': RequestProgressChecklist,
  'request-fields-section': RequestFieldsSection,
  'request-document-line': RequestDocumentLine,
  'request-documents-card': RequestDocumentsCard,
  'request-drawer-title': RequestDrawerTitle,
  'request-message-row': RequestMessageRow,
  'request-view-body': RequestViewBody,
  'request-comments': RequestComments,
  'processes-attachments': ProcessesAttachments,
  'empty-or-loading': EmptyOrLoading,
  'custom-counter': CustomCounter,
  'custom-date-format': CustomDateFormat,
  'process-avatar': ProcessAvatar,
  'process-image-input': ProcessImageInput,
  'create-document-from': CreateDocumentForm,
  'process-mobile-action-drawer': ProcessMobileActionDrawer,
  'workflow-cards-row': WorkFlowCardsRow,
  'workflow-card-categories': WorkFlowCardCategories,
  'workflow-card-open-requests': WorkFlowCardOpenRequests,
  'workflow-add-button': WorkFlowAddButton,
  'process-editor-steps': ProcessEditorSteps,
  'process-editor-step-label': ProcessEditorStepLabel,
  'process-editor-step-actions': ProcessEditorStepActions,
  'process-editor-general': ProcessEditorGeneral,
  'process-translated-field': ProcessTranslatedField,
  'process-editor-management': ProcessEditorManagement,
  'process-move-notice': ProcessMoveNotice,
  'process-editor-requesters': ProcessEditorRequesters,
  'process-editor-documents': ProcessEditorDocuments,
  'my-requests-count': MyRequestsCount,
  'my-requests-info-row': MyRequestsInfoRow,
  'request-view-status': RequestViewStatus,
  'request-view-message': RequestViewMessage,
  'request-message-files': RequestMessageFiles,
  'filter-count-button': FilterCountButton,
  'filter-radio-group': FilterRadioGroup
};

for (const key in components) {
  // the request drawer opened over the Processes page keeps the page's own components
  if (!Vue.options.components[key]) {
    Vue.component(key, components[key]);
  }
}

if (!Vue.prototype.$processesService) {
  window.Object.defineProperty(Vue.prototype, '$processesService', {
    value: processesService,
  });
}
if (!Vue.prototype.$processesAttachmentService) {
  window.Object.defineProperty(Vue.prototype, '$processesAttachmentService', {
    value: ProcessesAttachmentService,
  });
}
