/*
 * Copyright (C) 2023 eXo Platform SAS.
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

import CreateRequestPlugin from './components/CreateRequestPlugin.vue';
import CancelRequestPlugin from './components/CancelRequestPlugin.vue';
import RequestCommentPlugin from './components/RequestCommentPlugin.vue';
import ProjectMoveStoppedPlugin from './components/ProjectMoveStoppedPlugin.vue';

const components = {
  'user-notification-create-request': CreateRequestPlugin,
  'user-notification-cancel-request': CancelRequestPlugin,
  'user-notification-request-comment': RequestCommentPlugin,
  'user-notification-project-move-stopped': ProjectMoveStoppedPlugin,
};

for (const key in components) {
  Vue.component(key, components[key]);
}