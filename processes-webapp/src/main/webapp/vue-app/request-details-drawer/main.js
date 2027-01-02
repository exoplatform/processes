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

import '../processes/initComponents.js';
import RequestDetails from './components/RequestDetails.vue';
import {getWorkById} from '../processes/js/ProcessesService.js';

const appId = 'requestDetailsDrawer';

const lang = eXo?.env?.portal?.language || 'en';
const urls = ['locale.portlet.Processes', 'locale.portlet.taskManagement']
  .map(bundle => `${eXo.env.portal.context}/${eXo.env.portal.rest}/i18n/bundle/${bundle}-${lang}.json`);

let app = null;

/**
 * Opens one of the user's own requests over the page, whichever it is, as
 * « My requests » shows it.
 *
 * @param {Number|String} requestId the request's id
 * @param {Function} isWanted tells, once the request is read, whether it is
 *   still to be shown: the user may have opened something else meanwhile
 * @returns {Promise<void>} resolved once the request is asked to open, or no
 *   longer wanted; rejected when it can't be shown: it is gone, or isn't the
 *   user's
 */
export async function openRequestDetails(requestId, isWanted = () => true) {
  const work = await getWorkById(requestId, 'workFlow');
  if (!work?.id) {
    throw new Error(`Request ${requestId} can't be read`);
  }
  if (!app) {
    app = initApp().catch(e => {
      // the next click tries again
      app = null;
      throw e;
    });
  }
  const drawer = await app;
  if (isWanted()) {
    drawer.$emit('open-request-details', work);
  }
}

/**
 * @returns {Promise<Vue>} the application holding the drawer, added to the page
 */
async function initApp() {
  const [i18n] = await Promise.all([
    exoi18n.loadLanguageAsync(lang, urls),
    // the drawer stays usable without them
    Vue.prototype.$utils.importSkin('processes', 'Processes').catch(() => null),
    Vue.prototype.$utils.importSkin('portal', 'taskCommentsDrawer').catch(() => null),
  ]);
  (extensionRegistry.loadComponents('Processes') || []).forEach(({componentName, componentOptions}) => Vue.component(componentName, componentOptions));
  const el = document.createElement('div');
  el.id = appId;
  document.querySelector('#vuetify-apps').append(el);
  return Vue.createApp({
    components: {
      'request-details': RequestDetails,
    },
    template: '<request-details />',
    vuetify: Vue.prototype.vuetifyOptions,
    i18n,
  }, el, 'Request Details Drawer');
}
