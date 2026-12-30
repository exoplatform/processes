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
package org.exoplatform.processes.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.util.List;

import javax.jcr.RepositoryException;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

import org.exoplatform.processes.service.RequestFolderService;
import org.exoplatform.services.cms.documents.security.DocumentAccessRuleService;

/**
 * Pins that the documents' guard is told of the files of the requests.
 */
class RequestFilesAccessRulePluginTest {

  private static final String                FILE                 = "/Groups/spaces/hr/processes-requests/7/12/form.docx";

  private final RequestFolderService         requestFolderService = mock(RequestFolderService.class);

  private final RequestFilesAccessRulePlugin plugin               = new RequestFilesAccessRulePlugin() {
                                                                    @Override
                                                                    RequestFolderService getRequestFolderService() {
                                                                      return requestFolderService;
                                                                    }
                                                                  };

  /** Mutation: answer the code for any path, or for none, and this test fails. */
  @Test
  void aRequestsFileIsRefused() throws Exception {
    when(requestFolderService.isInProjectFolder("collaboration", FILE)).thenReturn(true);

    assertEquals("documents.request.projectMembersOnly", plugin.getRefusalCode("collaboration", FILE));
    assertNull(plugin.getRefusalCode("collaboration", FILE.replace("/7/", "/8/")));
  }

  /**
   * Users can rename the folders that hold those of the requests. Mutation:
   * look for the name of one of them and this test fails.
   */
  @Test
  void aRequestsFileBelowARenamedFolderIsRefused() throws Exception {
    when(requestFolderService.isInProjectFolder(any(), any())).thenReturn(true);

    for (String path : List.of("/Groups/spaces/hr/renamed/7/12/form.docx",
                               "/Groups/spaces/hr/renamed/12/form.docx",
                               "/Groups/spaces/hr/renamed/none/12/form.docx",
                               "/Groups/spaces/hr/renamed/7",
                               "/Groups/spaces/hr/renamed/7[2]")) {
      assertEquals("documents.request.projectMembersOnly", plugin.getRefusalCode("collaboration", path), path);
    }
  }

  /** Mutation: ask the service for every path and this test fails. */
  @Test
  void anotherFileCostsNoRead() throws Exception {
    assertNull(plugin.getRefusalCode("collaboration", "/Groups/spaces/hr/Documents/form.docx"));

    verify(requestFolderService, never()).isInProjectFolder(any(), any());
  }

  /** The guard refuses what throws. Mutation: answer null on a failure and this test fails. */
  @Test
  void aFailedReadIsNotAnswered() throws Exception {
    when(requestFolderService.isInProjectFolder("collaboration", FILE)).thenThrow(new RepositoryException("down"));

    assertThrows(RepositoryException.class, () -> plugin.getRefusalCode("collaboration", FILE));
  }

  /** Mutation: remove the plugin's entry, or change its target, method or type, and this test fails. */
  @Test
  void thePluginIsAddedToTheRules() throws Exception {
    try (InputStream stream = getClass().getClassLoader().getResourceAsStream("conf/portal/configuration.xml")) {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      Document configuration = factory.newDocumentBuilder().parse(stream);
      String plugins = "count(//external-component-plugins[normalize-space(target-component)='%s']/component-plugin[normalize-space(set-method)='addPlugin' and normalize-space(type)='%s'])";
      assertEquals("1",
                   XPathFactory.newInstance()
                               .newXPath()
                               .evaluate(plugins.formatted(DocumentAccessRuleService.class.getName(),
                                                           RequestFilesAccessRulePlugin.class.getName()),
                                         configuration));
    }
  }

}
