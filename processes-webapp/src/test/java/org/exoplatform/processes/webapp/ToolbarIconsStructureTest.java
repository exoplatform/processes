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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Pins the size and spacing of the icon buttons the Processes toolbars add beside the platform
 * toolbar's own filter icon, which the webapp has no JavaScript test harness to render: each one is
 * a small icon button with no padding and a solid 20px Font Awesome icon, as the platform toolbar's
 * filter icon is, and the filter buttons stand 16px after the button before them.
 */
class ToolbarIconsStructureTest {

  private static final Path COMPONENTS  = Path.of("src/main/webapp/vue-app/processes/components");

  private static final Path MY_REQUESTS = COMPONENTS.resolve("my-requests/MyWorkListToolbar.vue");

  private static final Path FILTER      = COMPONENTS.resolve("commons/FilterCountButton.vue");

  private static final Path PROCESSES   = COMPONENTS.resolve("WorkFlowListToolbar.vue");

  @Test
  void archiveAllIsASmallButtonWithASolidIcon() throws IOException {
    String button = button(read(MY_REQUESTS), "myRequestsArchiveAllButton");
    assertSmallIconButton(button);
    assertTrue(button.contains("size=\"20\">fa-archive</v-icon>"), "« Archive all » shows the solid 20px archive icon");
    assertFalse(button.contains("mdi-"), "« Archive all » shows no outline icon");
  }

  @Test
  void theFilterButtonIsASmallButtonAfterTheFilterIcon() throws IOException {
    String component = read(FILTER);
    String button = component.substring(component.indexOf("<v-btn"), component.indexOf("</v-btn>"));
    assertSmallIconButton(button);
    assertTrue(button.contains("class=\"px-0 ms-4\""), "the filter button stands 16px after the filter icon");
    assertTrue(Pattern.compile("size=\"20\">\\s*fa-sliders-h\\s*</v-icon>").matcher(button).find(),
               "the filter button shows the solid 20px sliders icon");
  }

  @Test
  void bothToolbarsShowTheFilterButtonWithNoMarginOfTheirOwn() throws IOException {
    assertTrue(Pattern.compile("<filter-count-button\\s+id=\"myRequestsAdvancedFilterButton\"").matcher(read(MY_REQUESTS)).find(),
               "« My requests » shows the filter button");
    String template = read(PROCESSES);
    int id = template.indexOf("id=\"processesFilterButton\"");
    assertTrue(id > 0, "the processes toolbar shows the filter button");
    String wrapper = template.substring(template.lastIndexOf("<div", id), id);
    assertTrue(wrapper.contains("<filter-count-button"), "it is the shared one");
    assertFalse(wrapper.matches("(?s).*\\bm[se]-\\d.*"), "the button's wrapper adds no margin of its own");
  }

  /**
   * Checks a toolbar button is a small icon button with no padding, as the platform toolbar's filter icon.
   *
   * @param button the button's markup
   */
  private static void assertSmallIconButton(String button) {
    assertTrue(Pattern.compile("(?m)^\\s*small\\s*$").matcher(button).find(), "the button is small");
    assertTrue(Pattern.compile("(?m)^\\s*icon\\s*$").matcher(button).find(), "the button is an icon button");
    assertTrue(Pattern.compile("class=\"[^\"]*\\bpx-0\\b").matcher(button).find(), "the button has no padding");
  }

  /**
   * Cuts a button's markup out of a toolbar template.
   *
   * @param template the toolbar component's source
   * @param id the button's id
   * @return the button's markup, from its opening to its closing tag
   */
  private static String button(String template, String id) {
    int at = template.indexOf("id=\"" + id + "\"");
    assertTrue(at > 0, id + " is in the toolbar");
    return template.substring(template.lastIndexOf("<v-btn", at), template.indexOf("</v-btn>", at));
  }

  /**
   * Reads a source file of the webapp.
   *
   * @param file the file
   * @return its content
   * @throws IOException when it cannot be read
   */
  private static String read(Path file) throws IOException {
    return Files.readString(file, StandardCharsets.UTF_8);
  }
}
