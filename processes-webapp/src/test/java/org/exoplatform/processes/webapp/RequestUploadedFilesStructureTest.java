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
package org.exoplatform.processes.webapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * Pins how the request form tells the server which files were uploaded, the only ones it may move, the
 * webapp having no JavaScript test harness to run it.
 */
class RequestUploadedFilesStructureTest {

  private static final Path APP = Path.of("src/main/webapp/vue-app/processes");

  /**
   * The list keeps the files uploaded or created, never one picked from a drive, nor one whose upload
   * may be a new version of a file that was there. Mutation: keep every file, or drop a source.
   *
   * @throws IOException when the script can't be read
   */
  @Test
  void theListKeepsTheUploadedFilesOnly() throws IOException {
    String list = read("js/AttachmentsListMixin.js");
    assertTrue(list.contains("['device', 'created'].includes(attachment.source) && attachment.waitAction !== false"));
    assertTrue(list.contains("this.recordOrigin(event.detail.attachment);"));
    assertTrue(list.contains("this.uploadedAttachmentIds.push(doc.id);"));
  }

  /**
   * The ids are forgotten when the form closes, and at no other time: the list is read again while the
   * form is open. Mutation: reset them with the reading of the list.
   *
   * @throws IOException when the script can't be read
   */
  @Test
  void theIdsAreForgottenWhenTheFormCloses() throws IOException {
    String list = read("js/AttachmentsListMixin.js");
    int reset = list.indexOf("this.uploadedAttachmentIds = [];");
    assertTrue(reset > list.indexOf("    resetList() {") && reset < list.indexOf("    initList(event) {"));
    assertEquals(reset, list.lastIndexOf("this.uploadedAttachmentIds = [];"));
  }

  /**
   * The submission sends the ids under the name the server reads. Mutation: rename the field.
   *
   * @throws IOException when the script can't be read
   */
  @Test
  void theSubmissionSendsTheIds() throws IOException {
    assertTrue(read("js/RequestDraftMixin.js").contains("this.work.uploadedAttachmentIds = this.$refs.messageRow?.getUploadedAttachmentIds() || [];"));
    assertTrue(read("components/RequestMessageRow.vue").contains("this.$refs.files?.documents()?.uploadedAttachmentIds || []"));
  }

  private static String read(String file) throws IOException {
    return Files.readString(APP.resolve(file), StandardCharsets.UTF_8);
  }
}
