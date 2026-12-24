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
 * Pins where a process card shows its categories, which the webapp has no JavaScript test harness
 * to render: in the card's header, after the title and before the « ⋮ » menu, as the platform's
 * category chip for the first category then a « +N » button that opens the platform's categories
 * drawer on them all, and no longer as a row of chips under the description. A chosen category
 * filters the list as the toolbar's category chips do. The title gives way before the chip on a
 * narrow card, and below 1264px a disabled card shows only « +N », counting all its categories.
 */
class WorkflowCardHeaderStructureTest {

  private static final Path WEBAPP  = Path.of("src/main/webapp");

  private static final Path CARD    = WEBAPP.resolve("vue-app/processes/components/WorkFlowCardItem.vue");

  private static final Path CATEGORIES = WEBAPP.resolve("vue-app/processes/components/WorkFlowCardCategories.vue");

  private static final Path TOOLBAR = WEBAPP.resolve("vue-app/processes/components/WorkFlowListToolbar.vue");

  private static final Path LESS    = WEBAPP.resolve("skin/less/processes.less");

  private static final Path BUNDLE  = Path.of("src/main/resources/locale/portlet/Processes_en.properties");

  private static final String HEADER = "workflow-card-header-categories";

  @Test
  void theCategoriesSitInTheHeaderBetweenTheTitleAndTheMenu() throws IOException {
    String card = read(CARD);
    int title = card.indexOf("class=\"workflow-card-title");
    int categories = card.indexOf("<workflow-card-categories");
    int menu = card.indexOf("<workflow-card-menu");
    int description = card.indexOf("class=\"workflow-card-description");
    assertTrue(title > 0 && categories > title, "the categories come after the title");
    assertTrue(menu > categories, "the categories come before the « ⋮ » menu");
    assertTrue(description > menu, "the categories are in the header, above the description");
    assertFalse(card.substring(description).contains("workflow-card-categor"), "no category is shown under the description");
  }

  @Test
  void theHeaderShowsTheFirstCategoryAsThePlatformChipThenAButtonOpeningTheCategoriesDrawer() throws IOException {
    String categories = read(CATEGORIES);
    String block = headerBlock(categories);
    assertTrue(block.contains("v-if=\"categories.length\""), "a process with no category shows no chip");
    assertTrue(Pattern.compile("<category-chip\\s+:category=\"categories\\[0]\"\\s+:max-width=\"categoryMaxWidth\"\\s+"
        + "chip-class=\"workflow-card-category\"\\s+small\\s+@select=\"chooseCategory\" />").matcher(block).find(),
               "the first category shows as the platform's category chip, which filters the list when chosen");
    String more = button(block, "workflow-card-more-categories");
    assertTrue(more.contains("v-if=\"categories.length > 1\""), "« +N » shows only with more than one category");
    assertTrue(more.contains("$t('processes.workflow.card.moreCategories', {0: categories.length - 1})"), "« +N » counts the other categories");
    assertTrue(more.contains("@click=\"openCategoriesDrawer\""), "« +N » opens the categories drawer");
    assertTrue(Pattern.compile("<categories-list-drawer\\s+v-if=\"categoriesDrawer\"\\s+ref=\"categoriesDrawer\"\\s+"
        + "@select=\"chooseCategoryOnceDrawerClosed\" />").matcher(block).find(),
               "the platform's categories drawer, whose chosen category filters the list");
    assertTrue(categories.contains("this.$nextTick(() => this.$refs.categoriesDrawer.open(this.categories));"),
               "the drawer lists every category of the process");
    assertFalse(block.contains("<v-chip") || block.contains("<v-tooltip"), "no chip or tooltip of the card's own");
  }

  @Test
  void aChipOrButtonInTheHeaderNeverOpensTheRequest() throws IOException {
    // the card opens a request on a click or a key: the categories keep both to themselves
    assertTrue(Pattern.compile("class=\"" + HEADER + "[^\"]*\"\\s+@click\\.stop\\s+@keydown\\.stop>").matcher(read(CATEGORIES)).find(),
               "a click or a key on the categories does not reach the card");
  }

  @Test
  void aCategoryChosenInTheDrawerFiltersTheListOnceTheDrawerHasClosed() throws IOException {
    // the filter reloads the list, which replaces the card: a drawer destroyed with it before its closing render stays open
    String categories = read(CATEGORIES);
    assertTrue(categories.contains("window.setTimeout(() => this.chooseCategory(category));"),
               "the chosen category filters the list after the drawer's closing render");
    // the drawer moved its element out of the card, which takes away only its own
    String destroy = categories.substring(categories.indexOf("beforeDestroy() {"), categories.indexOf("methods: {"));
    assertTrue(Pattern.compile("if \\(this\\.\\$refs\\.categoriesDrawer\\) \\{\\s*this\\.\\$refs\\.categoriesDrawer\\.\\$el\\.remove\\(\\);")
                      .matcher(destroy).find(),
               "the card takes the drawer's element away with it, when it was opened: it exists only then");
  }

  @Test
  void aChosenCategoryFiltersTheListThroughTheToolbar() throws IOException {
    assertTrue(read(CATEGORIES).contains("this.$root.$emit('workflow-category-chosen', category.id);"),
               "the card sends the chosen category");
    String toolbar = read(TOOLBAR);
    assertTrue(toolbar.contains("this.$root.$on('workflow-category-chosen', this.chooseCategory);"),
               "the toolbar applies it as its own category chips do");
    assertTrue(toolbar.contains("this.$root.$off('workflow-category-chosen', this.chooseCategory);"),
               "and stops listening when it goes");
  }

  @Test
  void theCardsAccessibleNameListsTheCategories() throws IOException {
    String card = read(CARD);
    // the content of a role="button" card is not read out: its categories are named in the card's own label
    assertTrue(card.contains("role=\"button\""), "the card is a button");
    assertTrue(card.contains("return [label, this.categoriesLabel, this.stoppedMoveLabel].filter(part => part).join('. ');"),
               "the card's accessible name lists its categories after its label");
    assertFalse(headerBlock(read(CATEGORIES)).contains("role=\"list"), "no list role the button's content would flatten");
  }

  @Test
  void theTitleGivesWayBeforeTheCategoryChip() throws IOException {
    String less = read(LESS);
    assertTrue(Pattern.compile("\\.workflow-card-title \\{\\s*min-width: 0;").matcher(less).find(),
               "the title can shrink below its content's width");
    assertTrue(Pattern.compile("\\." + HEADER + " \\{\\s*flex-shrink: 0;").matcher(less).find(), "the categories keep their width");
    // the platform's breakpoint names are shifted (lgAndUp from 944px): the width is read as the stylesheet's media queries do,
    // and the chip's padding and border add 26px to its name's widest
    assertTrue(read(CATEGORIES).contains("return this.$vuetify.breakpoint.width >= 1264 ? 94 : 54;"),
               "the chip measures 120px, and 80px wherever a card is narrow: the whole row on a phone, half or a third of it below 1264px");
  }

  @Test
  void aDisabledCardShowsOnlyTheCountOfAllItsCategoriesBelowTheLgBreakpoint() throws IOException {
    // a disabled card's header also holds its « Disabled » chip, which leaves its title no room beside the category chip
    // on a card that has half or a third of the row
    String all = button(headerBlock(read(CATEGORIES)), "workflow-card-all-categories");
    assertTrue(all.contains("v-if=\"!workflow.enabled\""), "only a disabled card has a « +N » of all its categories");
    assertTrue(all.contains("$t('processes.workflow.card.moreCategories', {0: categories.length})"), "it counts all the categories");
    assertTrue(all.contains("@click=\"openCategoriesDrawer\""), "it opens the categories drawer");
    String less = read(LESS);
    assertTrue(Pattern.compile("\\.workflow-card-all-categories \\{\\s*display: none;").matcher(less).find(),
               "that « +N » is hidden by default");
    assertTrue(Pattern.compile("&\\.workflow-card-disabled \\." + HEADER + " \\{\\s*@media \\(max-width: 1263px\\) \\{\\s*"
        + "\\.workflow-card-category,\\s*\\.workflow-card-more-categories \\{\\s*display: none;\\s*}\\s*"
        + "\\.workflow-card-all-categories \\{\\s*display: inline-flex;").matcher(less).find(),
               "below 1264px, a disabled card shows that « +N » instead of the chip and the others' count");
  }

  @Test
  void theBundleHoldsTheNewLabelsAndDropsTheOldOne() throws IOException {
    String bundle = read(BUNDLE);
    assertTrue(bundle.contains("\nprocesses.workflow.card.moreCategories=+{0}\n"), "« +N »");
    assertTrue(bundle.contains("\nprocesses.workflow.card.showCategories=Show the process categories\n"), "« +N »'s accessible name");
    assertTrue(bundle.contains("\nprocesses.workflow.card.categoriesList=Categories: {0}\n"), "the categories' accessible name");
    assertFalse(Pattern.compile("(?m)^processes\\.workflow\\.card\\.categories=").matcher(bundle).find(), "the row's label is gone");
  }

  /**
   * Cuts the header's categories out of their component's template.
   *
   * @param card the categories component's source
   * @return their markup, from their element's opening tag to its closing one, after the categories drawer
   */
  private static String headerBlock(String card) {
    int categories = card.indexOf("class=\"" + HEADER);
    assertTrue(categories > 0, "the header has its categories");
    int start = card.lastIndexOf("<div", categories);
    int end = card.indexOf("</div>", card.indexOf("<categories-list-drawer", categories));
    return card.substring(start, end);
  }

  /**
   * Cuts one button out of the header's categories.
   *
   * @param block the header's categories
   * @param name the button's class
   * @return the button's markup, from its opening tag to its closing one
   */
  private static String button(String block, String name) {
    int at = block.indexOf("class=\"" + name);
    assertTrue(at > 0, name + " is in the header");
    return block.substring(block.lastIndexOf("<v-btn", at), block.indexOf("</v-btn>", at));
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
