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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Pins what the webapp shows when the link to a request answers none, which it
 * has no JavaScript test harness to run.
 */
class RequestLinkStructureTest {

  /**
   * A link to a request that is no more, or to a task that is no request
   * (EXO-97360), shows an error, from the details and from the comments, whose
   * read is part of the same chain. Mutation: drop either catch, or the message.
   *
   * @throws IOException when a file can't be read
   */
  @Test
  void aLinkToNoRequestShowsAnError() throws IOException {
    String mixin = Files.readString(Path.of("src/main/webapp/vue-app/processes/js/ProcessesRoutingMixin.js"));
    String shown = "}).catch(() => this.displayMessage({type: 'error', message: this.$t('processes.work.open.error.message')}));";
    assertEquals(3, mixin.split(Pattern.quote(shown), -1).length);
    assertTrue(mixin.contains("return this.$processesService.getWorkComments(work.id)"));

    Properties messages = new Properties();
    try (InputStream file = Files.newInputStream(Path.of("src/main/resources/locale/portlet/Processes_en.properties"))) {
      messages.load(file);
    }
    assertTrue(messages.containsKey("processes.work.open.error.message"));
  }
}
