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
 * Builds the status choices of the process list: a processes administrator gets them all, any other user
 * gets « I manage » and « Disabled » only when they manage a process's space.
 *
 * @param {Boolean} isProcessesManager whether the user is a processes administrator
 * @param {Boolean} managesProcess whether the user manages a process's space
 * @param {String} allValue the value of the choice that keeps every status
 * @param {Function} translate the page's $t
 * @returns {Array} the choices, as {text, value}
 */
export function processStatusChoices(isProcessesManager, managesProcess, allValue, translate) {
  const all = {text: translate('processes.workflow.all.label'), value: allValue};
  const activated = {text: translate('processes.workflow.activated.label'), value: 'activated'};
  const deactivated = {text: translate('processes.workflow.deactivated.label'), value: 'deactivated'};
  const managed = {text: translate('processes.workflow.manager.label'), value: 'manager'};
  if (isProcessesManager) {
    return [activated, deactivated, managed, all];
  }
  return managesProcess ? [managed, deactivated, all] : [all];
}
