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
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Pins the structure of the « My requests » toolbar, which the webapp has no JavaScript test
 * harness to render: « Archive all » is an icon button with the hint as its tooltip and accessible
 * name, it comes before the text filter's icon and the advanced filter button, and its old text
 * label is gone from the bundles.
 */
class MyRequestsToolbarStructureTest {

  private static final Path   WEBAPP     = Path.of("src/main/webapp");

  private static final Path   TOOLBAR    = WEBAPP.resolve("vue-app/processes/components/my-requests/MyWorkListToolbar.vue");

  private static final Path   LESS       = WEBAPP.resolve("skin/less/processes.less");

  private static final Path   LOCALES    = Path.of("src/main/resources/locale/portlet");

  private static final String HINT_KEY   = "processes.myRequests.archiveAll.finished.hint";

  private static final String ARCHIVE_ID = "myRequestsArchiveAllButton";

  @Test
  void archiveAllIsAnIconButtonWithTheHintAsTooltipAndName() throws IOException {
    String button = archiveButton(read(TOOLBAR));
    assertTrue(Pattern.compile("(?m)^\\s*icon\\s*$").matcher(button).find(), "the button is an icon button");
    assertTrue(button.contains(":aria-label=\"$t('" + HINT_KEY + "')\""), "its accessible name is the hint");
    assertTrue(button.contains(":title=\"$t('" + HINT_KEY + "')\""), "its tooltip is the hint");
    assertTrue(button.contains("mdi-archive-outline"), "it shows the archive icon");
    assertFalse(button.contains("<span"), "it carries no text label");
    assertFalse(button.contains("processes.myRequests.archiveAll')"), "it does not show « Archive all »");
  }

  @Test
  void archiveAllComesBeforeTheFilterIconAndTheAdvancedFilter() throws IOException {
    String template = read(TOOLBAR);
    int archive = template.indexOf("id=\"" + ARCHIVE_ID + "\"");
    int advanced = template.indexOf("id=\"myRequestsAdvancedFilterButton\"");
    assertTrue(archive > 0 && archive < advanced, "« Archive all » is written before the advanced filter button");

    String block = myRequestsOrderBlock(read(LESS));
    assertTrue(Pattern.compile("> div\\.d-flex\\.width-auto \\{\\s*display:\\s*contents\\s*!important;").matcher(block).find(),
               "the toolbar's right-slot wrapper lets its buttons into the toolbar's row, over its d-flex class");
    int archiveOrder = order(block, "#" + ARCHIVE_ID);
    assertTrue(archiveOrder < -1, "« Archive all » is ordered before the filter icon, which processes.less orders -1");
    assertEquals(-1, order(read(LESS), "#applicationToolbarConeButton"), "the filter icon keeps its place before the advanced filter");
  }

  @Test
  void theOldTextLabelKeyIsInNoBundle() throws IOException {
    assertTrue(read(LOCALES.resolve("Processes_en.properties")).contains(HINT_KEY + "="), "the hint stays in the English bundle");
    List<Path> bundles;
    try (Stream<Path> files = Files.list(LOCALES)) {
      bundles = files.filter(file -> file.getFileName().toString().startsWith("Processes_")).toList();
    }
    assertFalse(bundles.isEmpty(), "the processes bundles are found");
    for (Path bundle : bundles) {
      assertFalse(Pattern.compile("(?m)^processes\\.myRequests\\.archiveAll\\s*=").matcher(read(bundle)).find(),
                  bundle.getFileName() + " no longer holds « Archive all »");
    }
  }

  /**
   * Cuts the « Archive all » button's markup out of the toolbar template.
   *
   * @param template the toolbar component's source
   * @return the button's markup, from its opening to its closing tag
   */
  private static String archiveButton(String template) {
    int id = template.indexOf("id=\"" + ARCHIVE_ID + "\"");
    assertTrue(id > 0, "the « Archive all » button is in the toolbar");
    int start = template.lastIndexOf("<v-btn", id);
    int end = template.indexOf("</v-btn>", id);
    return template.substring(start, end);
  }

  /**
   * Cuts the My requests rule that orders « Archive all » out of the stylesheet.
   *
   * @param less the stylesheet's source
   * @return the rule's body
   */
  private static String myRequestsOrderBlock(String less) {
    int archive = less.indexOf("#" + ARCHIVE_ID + " {");
    assertTrue(archive > 0, "a rule places « Archive all »");
    String selector = "#myRequestsToolbar #applicationToolbarRight {";
    int start = less.lastIndexOf(selector, archive);
    assertTrue(start > 0, "the rule placing « Archive all » is a My requests one");
    String selectors = less.substring(less.lastIndexOf('}', start) + 1, start + selector.length())
                           .replaceAll("(?m)^\\s*//.*$", "")
                           .trim();
    assertEquals(selector, selectors, "the rule is My requests' own, not one shared with another toolbar");
    String block = less.substring(start, less.indexOf("\n  }", archive));
    assertFalse(block.contains("#processesToolbar"), "the rule leaves the Processes toolbar alone");
    return block;
  }

  /**
   * Reads the flex order the stylesheet gives a selector.
   *
   * @param less the stylesheet or the part of it to read
   * @param selector the selector
   * @return the order
   */
  private static int order(String less, String selector) {
    Matcher order = Pattern.compile(Pattern.quote(selector) + "\\s*\\{\\s*order:\\s*(-?\\d+);").matcher(less);
    assertTrue(order.find(), selector + " has an order");
    return Integer.parseInt(order.group(1));
  }

  /**
   * Reads a source file of the module.
   *
   * @param file the file, relative to the module
   * @return its text
   * @throws IOException when it cannot be read
   */
  private static String read(Path file) throws IOException {
    return Files.readString(file, StandardCharsets.UTF_8);
  }
}
