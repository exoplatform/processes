/*
 * Copyright (C) 2026 eXo Platform SAS
 *
 *  This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <gnu.org/licenses>.
 */
package org.exoplatform.processes.webapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import org.exoplatform.processes.ProcessesApplication;

/**
 * Pins what the webapp shows of a stopped move, which it has no JavaScript test harness to render:
 * the card's line, the editor's notice and its enabled update, the address the notification opens,
 * and the scan that builds the job.
 */
class ProjectMoveStoppedStructureTest {

  private static final Path COMPONENTS = Path.of("src/main/webapp/vue-app/processes/components");

  /**
   * The package of the job is scanned: a bean outside the scanned packages is never built, and no
   * move would run. Mutation: drop the package from the scan.
   */
  @Test
  void theJobsPackageIsScanned() {
    String[] scanned = ProcessesApplication.class.getAnnotation(SpringBootApplication.class).scanBasePackages();
    assertTrue(List.of(scanned).contains("org.exoplatform.processes.job"));
  }

  /**
   * The card shows the count under the description, read out with the card. Mutation: drop the line
   * or its part of the accessible name.
   *
   * @throws IOException when the component can't be read
   */
  @Test
  void theCardShowsTheRequestsLeft() throws IOException {
    String card = read("WorkFlowCardItem.vue");
    int line = card.indexOf("v-if=\"stoppedMoveLabel\"");
    assertTrue(line > card.indexOf("class=\"workflow-card-description"));
    assertTrue(line < card.indexOf("<workflow-card-open-requests"));
    assertTrue(card.contains("[label, this.categoriesLabel, this.stoppedMoveLabel]"));
  }

  /**
   * The editor shows the notice, and updates a process with no change when its move is stopped, even
   * with no request left to count. Mutation: require a change again.
   *
   * @throws IOException when the component can't be read
   */
  @Test
  void theEditorRestartsAStoppedMoveWithNoChange() throws IOException {
    assertTrue(read("process-editor/ProcessMoveNotice.vue").contains("id=\"processStoppedMoveNotice\""));
    assertTrue(read("process-editor/ProcessEditorManagement.vue").contains("<process-move-notice"));
    assertTrue(read("../js/ProcessEditorChangesMixin.js").contains("(this.editChanged || this.moveStopped)"));
    assertTrue(read("../js/ProcessEditorProjectMixin.js").contains("Number.isFinite(this.workflow.stoppedMoveRequestsCount)"));
  }

  /**
   * The address the notification links to opens the editor, for a user who can edit the process.
   * Mutation: rename the address on one side.
   *
   * @throws IOException when the component can't be read
   */
  @Test
  void theNotificationsAddressOpensTheEditor() throws IOException {
    String processes = read("../js/ProcessesRoutingMixin.js");
    assertTrue(processes.contains("path.endsWith('/editProcess')"));
    assertTrue(processes.contains("workflow.acl && workflow.acl.canEdit"));
  }

  /**
   * The labels say how many requests are left and how to retry. Mutation: change a label.
   *
   * @throws IOException when the bundle can't be read
   */
  @Test
  void theLabelsSayWhatIsLeftAndHowToRetry() throws IOException {
    Properties labels = new Properties();
    labels.load(Files.newBufferedReader(Path.of("src/main/resources/locale/portlet/Processes_en.properties"), StandardCharsets.UTF_8));
    assertEquals("1 request could not be moved to the new project.", labels.getProperty("processes.workflow.stoppedMove.one"));
    assertEquals("{0} requests could not be moved to the new project.", labels.getProperty("processes.workflow.stoppedMove.many"));
    assertEquals("Save the process again to retry.", labels.getProperty("processes.workflow.stoppedMove.retry"));
  }

  private static String read(String component) throws IOException {
    return Files.readString(COMPONENTS.resolve(component), StandardCharsets.UTF_8);
  }
}
