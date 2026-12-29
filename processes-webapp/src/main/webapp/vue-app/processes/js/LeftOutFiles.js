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

/** The code, and the label, of a document that its space keeps inside */
export const KEPT_INSIDE_CODE = 'documents.space.keptInside.copyMoveShortcut';

/**
 * Words the files a request was sent without: the rule of the space that keeps
 * some inside, the names of those that could not be brought, then the count of
 * those its sender may no longer open, which are not named.
 *
 * @param {Object} work the request, as its creation answered it
 * @param {Object} vm the component that translates
 * @returns {String} the message, empty when the request has all its files
 */
export function leftOutFilesMessage(work, vm) {
  const names = work.leftOutAttachmentNames || [];
  const count = work.unavailableAttachmentsCount || 0;
  const messages = [];
  if (names.length) {
    messages.push(vm.$t('processes.work.add.leftOut.files', {0: names.join(', ')}));
  }
  if (count) {
    const key = names.length ? 'processes.work.add.leftOut.unavailableToo' : 'processes.work.add.leftOut.unavailable';
    messages.push(count === 1 ? vm.$t(`${key}.one`) : vm.$t(`${key}.many`, {0: count}));
  }
  if (work.attachmentRefusalCode === KEPT_INSIDE_CODE) {
    // The label has no full stop: one is added when another sentence follows
    messages.unshift(`${vm.$t(KEPT_INSIDE_CODE)}${messages.length ? '.' : ''}`);
  }
  return messages.join(' ');
}
