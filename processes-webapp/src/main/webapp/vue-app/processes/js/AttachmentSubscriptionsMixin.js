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

/** Follows the changes the editor makes to the documents a list holds, as its `attachments`. */
export default {
  data: () => ({
    subscribedDocuments: new Map(),
  }),
  beforeDestroy() {
    for (const docId of this.subscribedDocuments.keys()){
      this.unsubscribeDocument(docId);
    }
  },
  methods: {
    /**
     * Releases a document's subscription. It leaves the map at once, so that
     * a later subscription to the same document, made before this release is
     * confirmed, is never the one the confirmation removes.
     *
     * @param {Number} docId the document
     * @returns {void}
     */
    unsubscribeDocument(docId) {
      const subscription = this.subscribedDocuments.get(docId);
      if (!subscription) {
        return;
      }
      this.subscribedDocuments.delete(docId);
      cCometd.unsubscribe(subscription, {});
    },
    /**
     * Follows a document's changes in the editor. Its confirmation keeps the
     * subscription, or releases it at once when the list is gone, the
     * document was detached, or another subscription to it is held, since
     * nothing else would release it then.
     *
     * @param {Number} docId the document
     * @returns {void}
     */
    subscribeDocument(docId) {
      const cometdContext = eXo.env.portal.cometdContext;
      const self = this;
      const subscription = cCometd.subscribe(`/eXo/Application/Onlyoffice/editor/${docId}`, function (message) {
        if (message.data && message.data.type === 'DOCUMENT_CHANGED') {
          self.$root.$emit('attachment-content-updated', docId);
        }
      }, cometdContext, function (subscribeReply) {
        if (!subscribeReply.successful) {
          return;
        }
        if (self._isDestroyed || self.subscribedDocuments.has(docId)
            || !self.attachments.some(attachment => attachment.id === docId)) {
          // Confirmed once the list was gone (its host re-mounted it), once the document was detached, or while
          // another subscription to it is held: released at once, as nothing else would release it
          cCometd.unsubscribe(subscription, {});
        } else {
          self.subscribedDocuments.set(docId, subscription);
        }
      });
    },
  },
};
