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
 * What a refused save of a process, a request or a draft says: its code, the field it names, and the
 * label the Forms add-on registers for its own codes.
 */

/**
 * Reads a refused save's error: its message is the code the server answered, then,
 * for a refused field, its form's id and its key (code:formId:fieldKey)
 * or its key alone (code:fieldKey). A code holds no colon and a form id
 * is a number, so splitting on colons tells them apart.
 *
 * @param {Error} error the error of the save
 * @returns {Object} the code, the field's form id and its key, null when none
 */
export function refusalOf(error) {
  const parts = (error && error.message || '').split(':');
  if (parts.length >= 3) {
    return {code: parts[0], formId: parts[1], fieldKey: parts.slice(2).join(':')};
  }
  return {code: parts[0], formId: null, fieldKey: parts.length === 2 ? parts[1] : null};
}

/**
 * Gives the label Forms registers for one of its codes: the one worded
 * for the object kind first, under the key Forms' own sections read
 * (formsObject.error.<kind>.<code>), then the general one.
 *
 * @param {String} code the refusal's code
 * @param {Object} translations the component giving $t and $te
 * @param {String} [kind] the Forms object kind, processes.requestDraft for a request or its draft
 * @returns {String} the label, null for another code or none registered
 */
export function formsRefusalMessage(code, translations, kind) {
  if (!code || !code.startsWith('forms.')) {
    return null;
  }
  const key = [kind && `formsObject.error.${kind}.${code}`, `formsObject.error.${code}`].find(candidate => candidate && translations.$te(candidate));
  return key && translations.$t(key) || null;
}
