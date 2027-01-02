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

/** The alerts the request drawer and the confirmed actions show, whichever application holds them. */
export default {
  methods: {
    /**
     * Shows an alert, whose link, when it has one, emits the page event it names.
     *
     * @param {Object} alert the message, its type, and its link's label and event
     * @returns {void}
     */
    displayMessage(alert) {
      const action = alert.messageAction;
      document.dispatchEvent(new CustomEvent('alert-message', {
        detail: {
          alertMessage: alert.message,
          alertType: alert.type,
          alertLinkText: alert.messageActionLabel,
          alertLinkCallback: action && (() => this.$root.$emit(action)) || null,
        }
      }));
    },
  },
};
