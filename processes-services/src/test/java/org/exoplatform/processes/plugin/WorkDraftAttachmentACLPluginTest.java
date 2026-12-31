/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <gnu.org/licenses>.
 */
package org.exoplatform.processes.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import org.exoplatform.processes.service.ProcessesService;

/**
 * Attaching a document to a request draft, detaching one and viewing them take
 * being the draft's creator.
 */
class WorkDraftAttachmentACLPluginTest {

  private static final long            CREATOR = 1L;

  private static final long            OTHER   = 2L;

  private WorkDraftAttachmentACLPlugin plugin;

  @BeforeEach
  void setUp() {
    ProcessesService processesService = mock(ProcessesService.class);
    when(processesService.isWorkDraftCreator(50L, CREATOR)).thenReturn(true);
    plugin = new WorkDraftAttachmentACLPlugin(processesService);
  }

  @Test
  void theCreatorAloneViewsAttachesAndDetaches() {
    assertEquals("workdraft", plugin.getEntityType());
    assertTrue(plugin.canView(CREATOR, "workdraft", "50"));
    assertTrue(plugin.canAttach(CREATOR, "workdraft", "50"));
    assertTrue(plugin.canDetach(CREATOR, "workdraft", "50"));
    assertFalse(plugin.canView(OTHER, "workdraft", "50"));
    assertFalse(plugin.canAttach(OTHER, "workdraft", "50"));
    assertFalse(plugin.canDetach(OTHER, "workdraft", "50"));
  }

  @Test
  void aMissingDraftOrAMalformedIdGrantsNothing() {
    for (String entityId : new String[] { "51", "x" }) {
      assertFalse(plugin.canView(CREATOR, "workdraft", entityId), entityId);
      assertFalse(plugin.canAttach(CREATOR, "workdraft", entityId), entityId);
      assertFalse(plugin.canDetach(CREATOR, "workdraft", entityId), entityId);
    }
  }

  @Test
  void theConfigurationRegistersThePluginOnTheAttachmentService() throws Exception {
    Document configuration;
    try (InputStream stream = getClass().getClassLoader().getResourceAsStream("conf/portal/configuration.xml")) {
      configuration = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream);
    }
    NodeList plugins = (NodeList) XPathFactory.newInstance()
                                              .newXPath()
                                              .evaluate("//*[local-name()='external-component-plugins']"
                                                  + "[*[local-name()='target-component']='org.exoplatform.services.attachments.service.AttachmentService']"
                                                  + "/*[local-name()='component-plugin']"
                                                  + "[*[local-name()='set-method']='addACLPlugin']"
                                                  + "[*[local-name()='type']='" + WorkDraftAttachmentACLPlugin.class.getName() + "']",
                                                configuration,
                                                XPathConstants.NODESET);
    assertEquals(1, plugins.getLength());
  }

}
