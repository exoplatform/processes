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

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import org.exoplatform.processes.ProcessesApplication;

/**
 * Pins the scan that builds the plug-in keeping a requester's access to the
 * task of their request.
 */
class RequestCreatorAccessScanTest {

  /**
   * The package of the plug-in is scanned: a bean outside the scanned packages
   * is never built, and every requester outside the project's space would lose
   * the task of their request (EXO-97360). Mutation: drop the package from the
   * scan.
   */
  @Test
  void thePluginsPackageIsScanned() {
    String[] scanned = ProcessesApplication.class.getAnnotation(SpringBootApplication.class).scanBasePackages();
    assertTrue(List.of(scanned).contains("org.exoplatform.processes.access"));
  }
}
