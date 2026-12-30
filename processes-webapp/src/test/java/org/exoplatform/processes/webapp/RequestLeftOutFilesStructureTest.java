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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.junit.jupiter.api.Test;

/**
 * Pins what the request form says of the files a request was sent without, and that it reads its files again
 * after a refused submission, the webapp having no JavaScript test harness to run it.
 */
class RequestLeftOutFilesStructureTest {

  private static final Path APP    = Path.of("src/main/webapp/vue-app/processes");

  private static final Path LABELS = Path.of("src/main/resources/locale/portlet/Processes_en.properties");

  /**
   * One alert is shown for a sent request: a warning when files were left out, else the success message.
   * Mutation: show both, or the success message alone.
   *
   * @throws IOException when the script can't be read
   */
  @Test
  void aSentRequestShowsOneAlert() throws IOException {
    String save = read("js/RequestSaveMixin.js");
    String addWork = save.substring(save.indexOf("    addWork(work) {"), save.indexOf("    createWorkDraft(workDraft) {"));
    assertTrue(addWork.contains("this.displayMessage(leftOut ? {type: 'warning', message: leftOut}"));
    assertEquals(2, addWork.split("this\\.displayMessage\\(", -1).length - 1, "one for the sent request, one for its refusal");
  }

  /**
   * The warning reads the fields the server answers, and each of its labels exists. Mutation: rename a field or
   * a label.
   *
   * @throws IOException when a file can't be read
   */
  @Test
  void theWarningNamesTheFilesThenCountsTheOthers() throws IOException {
    String message = read("js/LeftOutFiles.js");
    assertTrue(message.contains("work.leftOutAttachmentNames") && message.contains("work.unavailableAttachmentsCount"));
    Properties labels = new Properties();
    labels.load(Files.newBufferedReader(LABELS, StandardCharsets.UTF_8));
    assertEquals("Your request was sent without these files: {0}.", labels.getProperty("processes.work.add.leftOut.files"));
    for (String key : new String[] { "unavailable", "unavailableToo" }) {
      assertTrue(message.contains("'processes.work.add.leftOut." + key + "'"));
      assertFalse(labels.getProperty("processes.work.add.leftOut." + key + ".one").contains("{0}"));
      assertTrue(labels.getProperty("processes.work.add.leftOut." + key + ".many").contains("{0}"));
    }
  }

  /**
   * A document its space keeps inside has eXIP 7.3.0.51's text, first in the one alert of a sent request and as the
   * refusal of one that isn't, whose 403 is read. Mutation: put it after the names, drop the refusal's label, or read
   * the body of a 400 only.
   *
   * @throws IOException when a file can't be read
   */
  @Test
  void aDocumentKeptInsideHasItsOwnText() throws IOException {
    String message = read("js/LeftOutFiles.js");
    assertTrue(message.contains("KEPT_INSIDE_CODE = 'documents.space.keptInside.copyMoveShortcut'"));
    assertTrue(message.contains("work.attachmentRefusalCode === KEPT_INSIDE_CODE") && message.contains("messages.unshift("));
    assertTrue(read("js/RequestSaveMixin.js").replaceAll("\\s+", " ")
                                             .contains("if (code === KEPT_INSIDE_CODE) { return this.$t(KEPT_INSIDE_CODE); }"));
    String service = read("js/ProcessesService.js");
    assertTrue(service.contains("readRefusal(resp, 'Error while adding a new work', [400, 403])"));
    assertTrue(service.contains("!statuses.includes(resp.status)"));
    Properties labels = new Properties();
    labels.load(Files.newBufferedReader(LABELS, StandardCharsets.UTF_8));
    assertEquals("Copying, moving or adding a shortcut outside this space is disabled by the space settings",
                 labels.getProperty("documents.space.keptInside.copyMoveShortcut"));
  }

  /**
   * A request refused for a folder says so: the form doesn't list a folder, which its requester couldn't find.
   * Mutation: drop the code, or its label.
   *
   * @throws IOException when a file can't be read
   */
  @Test
  void aRequestRefusedForAFolderSaysSo() throws IOException {
    assertTrue(read("js/RequestSaveMixin.js").contains("  'attachment_is_not_a_document',\n"));
    Properties labels = new Properties();
    labels.load(Files.newBufferedReader(LABELS, StandardCharsets.UTF_8));
    assertEquals("A folder is attached to this request, and a folder can't be sent. Delete this draft and start a new request",
                 labels.getProperty("processes.request.saveError.attachment_is_not_a_document"));
  }

  /**
   * A refused submission has the files read again, and neither a new submission nor a detach goes on before that
   * read succeeds. Mutation: drop the read, or one of the two waits.
   *
   * @throws IOException when a script can't be read
   */
  @Test
  void aRefusedSubmissionReadsTheFilesAgain() throws IOException {
    String draft = read("js/RequestDraftMixin.js");
    int refuse = draft.indexOf("    refuseSubmit(refusal) {");
    int refresh = draft.indexOf("this.$refs.messageRow?.refreshFiles().catch(this.tellUnreadFiles);");
    assertTrue(refresh > refuse && refresh < draft.indexOf("    tellUnreadFiles() {"));
    int wait = draft.indexOf("this.$refs.messageRow?.filesUpToDate()");
    assertTrue(wait > draft.indexOf("    submitWork() {") && wait < draft.indexOf("this.$root.$emit('add-work', this.work);"));
    String detach = read("js/AttachmentsDrawerMixin.js");
    int listed = detach.indexOf("return this.upToDate()");
    assertTrue(listed > detach.indexOf("    detachAttachment(attachment) {") && listed < detach.indexOf("    detachListed(attachment) {"));
  }

  /**
   * What waits for the files to be read again is dropped with their list, reset, destroyed or given another
   * entity: a document isn't detached by the id it had, and no drawer opens over a closed form or another request.
   * Mutation: go on whatever the wait answers, don't count a dropped read, or let one of the three leave it in flight.
   *
   * @throws IOException when a script can't be read
   */
  @Test
  void whatWaitsForTheFilesIsDroppedWithTheirList() throws IOException {
    String list = read("js/AttachmentsListMixin.js");
    assertTrue(list.contains("droppedReads === this.droppedReads && this.upToDate()"));
    assertTrue(list.substring(list.indexOf("    dropRead() {"), list.indexOf("    initList(event) {")).contains("this.droppedReads++;"));
    assertTrue(list.substring(list.indexOf("    initList(event) {"), list.indexOf("    initEntityAttachmentsList() {"))
                   .replaceAll("\\s*(//.*)?\\R\\s*", " ")
                   .contains("if (event.entityId !== this.entityIdVal || event.entityType !== this.entityTypeVal) { this.dropRead(); }"));
    assertTrue(list.substring(list.indexOf("  beforeDestroy() {"), list.indexOf("  methods: {")).contains("this.dropRead();"));
    assertTrue(list.substring(list.indexOf("    resetList() {"), list.indexOf("    dropRead() {")).contains("this.dropRead();"));
    String drawer = read("js/AttachmentsDrawerMixin.js");
    assertTrue(drawer.contains("if (!current) {") && drawer.contains(".then(current => current && action())"));
  }

  /**
   * The documents checked again while the request is sent keep the draft's id, so that a refusal has them read again by
   * it. Mutation: ask for them whatever the draft's id.
   *
   * @throws IOException when the script can't be read
   */
  @Test
  void theDocumentsKeepTheirDraftWhileItIsSent() throws IOException {
    String documents = read("js/RequestDocumentsMixin.js");
    String reading = documents.substring(documents.indexOf("    readDraftDocuments() {"), documents.indexOf("    rememberOpenedCopy(copy) {"));
    assertTrue(reading.indexOf("if (this.hasDraft) {") >= 0
        && reading.indexOf("if (this.hasDraft) {") < reading.indexOf("this.$root.$emit('init-list-attachments'"));
  }

  /**
   * A read the server refuses fails, so that the form doesn't take its answer for the files. Mutation: accept any
   * answer.
   *
   * @throws IOException when the script can't be read
   */
  @Test
  void aRefusedReadOfTheFilesFails() throws IOException {
    String service = read("js/ProcessesAttachmentService.js");
    assertTrue(service.substring(service.indexOf("export function getEntityAttachments(")).contains("if (resp?.ok) {"));
  }

  private static String read(String file) throws IOException {
    return Files.readString(APP.resolve(file), StandardCharsets.UTF_8);
  }
}
