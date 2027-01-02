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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Pins the module that opens one of the user's requests over any page, which the webapp has no
 * JavaScript test harness to run: the names another add-on calls it by, what its drawer needs from
 * the page that holds it, and the page's address it leaves alone.
 */
class RequestDetailsDrawerStructureTest {

  private static final Path APPS = Path.of("src/main/webapp/vue-app");

  private static final Path APP  = APPS.resolve("request-details-drawer");

  /**
   * EVA requires SHARED/requestDetailsDrawer and calls openRequestDetails with the request's id, and
   * with what tells whether it is still wanted once read. Mutation: rename the module, its file or
   * the function; show the request without asking.
   *
   * @throws IOException when a file can't be read
   */
  @Test
  void theModuleKeepsTheNamesItIsCalledBy() throws IOException {
    String module = module(read(Path.of("src/main/webapp/WEB-INF/gatein-resources.xml")));
    assertTrue(module.contains("<path>/js/requestDetailsDrawer.bundle.js</path>"));
    assertTrue(read(Path.of("webpack.prod.js")).contains("requestDetailsDrawer: './src/main/webapp/vue-app/request-details-drawer/main.js'"));
    String main = read(APP.resolve("main.js"));
    assertTrue(main.contains("export async function openRequestDetails(requestId, isWanted = () => true)"));
    assertTrue(main.contains("if (isWanted()) {\n    drawer.$emit('open-request-details', work);"));
  }

  /**
   * A request shows its forms over any page as on the Processes page: the add-ons put their
   * ProcessRequestDetailExtension modules in that page's group, and includeExtensions finds only
   * the modules of a group the page loaded. Mutation: leave the drawer out of the group, or in
   * another one.
   *
   * @throws IOException when a file can't be read
   */
  @Test
  void theModuleComesWithTheExtensionsOfARequest() throws IOException {
    String resources = read(Path.of("src/main/webapp/WEB-INF/gatein-resources.xml"));
    String page = resources.substring(resources.indexOf("<portlet>"), resources.indexOf("</portlet>"));
    assertTrue(page.contains("<load-group>ProcessesGRP</load-group>"));
    assertTrue(module(resources).contains("<load-group>ProcessesGRP</load-group>"));
    assertTrue(read(APPS.resolve("processes/components/RequestViewBody.vue")).contains("includeExtensions('ProcessRequestDetailExtension')"));
  }

  /**
   * The drawer finds in this module what it finds on the Processes page. Mutation: drop a
   * dependency.
   *
   * @throws IOException when the file can't be read
   */
  @Test
  void theModuleDependsOnWhatThePageDependsOn() throws IOException {
    String resources = read(Path.of("src/main/webapp/WEB-INF/gatein-resources.xml"));
    String page = resources.substring(resources.indexOf("<portlet>"), resources.indexOf("</portlet>"));
    List<String> needed = dependencies(page).stream().filter(name -> !"applicationToolbarComponent".equals(name)).toList();
    assertFalse(needed.isEmpty());
    assertEquals(needed, dependencies(module(resources)));
  }

  /**
   * The request opens to be read, its actions are confirmed and their outcome shown, and nothing
   * handles the page's address. Mutation: drop the confirmation, the alerts, or add the routing.
   *
   * @throws IOException when a file can't be read
   */
  @Test
  void theDrawerKeepsItsActionsAndThePagesAddress() throws IOException {
    String details = read(APP.resolve("components/RequestDetails.vue"));
    assertTrue(details.contains("open(work, 'view_work', false)"));
    assertTrue(details.contains("mixins: [ConfirmedActionsMixin, AlertMessageMixin]"));
    assertTrue(details.contains("ref=\"confirmDialog\""));
    assertTrue(details.contains("$on('show-alert', this.displayMessage)"));
    try (Stream<Path> files = Files.walk(APP)) {
      for (Path file : files.filter(Files::isRegularFile).toList()) {
        String text = read(file);
        assertFalse(text.contains("update-url-path") || text.contains("ProcessesRoutingMixin"), file.toString());
      }
    }
  }

  /**
   * Over another page, « Copy link » copies the address of the user's own requests: the page
   * shown, a space's one for example, doesn't hold them. Mutation: drop one of the two sides.
   *
   * @throws IOException when a file can't be read
   */
  @Test
  void theCopiedLinkDoesntDependOnThePageShown() throws IOException {
    assertTrue(read(APP.resolve("components/RequestDetails.vue")).contains("requestsPagePath: `${eXo.env.portal.context}/${eXo.env.portal.metaPortalName}`"));
    String menu = read(APPS.resolve("processes/components/my-requests/WorkActionsMenu.vue"));
    assertTrue(menu.contains("inject: {") && menu.contains("spacePath = this.requestsPagePath || (eXo.env.portal.spaceName"));
  }

  private static String module(String resources) {
    int start = resources.indexOf("<name>requestDetailsDrawer</name>");
    assertTrue(start > 0);
    return resources.substring(start, resources.indexOf("</module>\n\n", start));
  }

  private static List<String> dependencies(String xml) {
    return Pattern.compile("<depends>\\s*<module>([^<]+)</module>").matcher(xml).results().map(r -> r.group(1)).toList();
  }

  private static String read(Path file) throws IOException {
    return Files.readString(file);
  }

}
