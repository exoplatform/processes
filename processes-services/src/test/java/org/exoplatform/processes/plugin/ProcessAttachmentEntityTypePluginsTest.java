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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import org.exoplatform.processes.service.ProcessesService;
import org.exoplatform.services.attachments.service.AttachmentEntityTypePlugin;

/**
 * The attachment service attaches a document of a space keeping its
 * documents inside only to an entity lying in that space alone, as the entity
 * type's plugin names its spaces (EXO-93226): a process and a request draft
 * name theirs through the processes service.
 */
class ProcessAttachmentEntityTypePluginsTest {

  private static final long                  ENTITY_ID = 7L;

  private ProcessesService                   processesService;

  private WorkflowAttachmentEntityTypePlugin workflowPlugin;

  private WorkDraftAttachmentEntityTypePlugin workDraftPlugin;

  @BeforeEach
  void setUp() {
    processesService = mock(ProcessesService.class);
    workflowPlugin = new WorkflowAttachmentEntityTypePlugin(processesService);
    workDraftPlugin = new WorkDraftAttachmentEntityTypePlugin(processesService);
  }

  /**
   * Each plugin answers for the entity type the processes link documents
   * with, and names the spaces the service names for that type. Mutants: the
   * answer left to the base class, which names none; the draft plugin asking
   * for the process's spaces; another entity type.
   */
  @Test
  void eachPluginNamesTheSpacesTheServiceNamesForItsType() {
    when(processesService.getWorkFlowSpaceIds(ENTITY_ID)).thenReturn(Set.of(1L, AttachmentEntityTypePlugin.OUTSIDE_SPACES));
    when(processesService.getWorkDraftSpaceIds(ENTITY_ID)).thenReturn(Set.of(2L));

    assertEquals("workflow", workflowPlugin.getEntityType());
    assertEquals("workdraft", workDraftPlugin.getEntityType());
    assertEquals(Set.of(1L, AttachmentEntityTypePlugin.OUTSIDE_SPACES), workflowPlugin.getEntitySpaceIds(ENTITY_ID));
    assertEquals(Set.of(2L), workDraftPlugin.getEntitySpaceIds(ENTITY_ID));
  }

  /**
   * Spaces that cannot be read are none, so that a document a space keeps
   * inside is refused rather than its attachment failing. Mutant: the failure
   * passed on.
   */
  @Test
  void spacesThatCannotBeReadAreNone() {
    when(processesService.getWorkFlowSpaceIds(ENTITY_ID)).thenThrow(new IllegalStateException("unreadable project"));
    when(processesService.getWorkDraftSpaceIds(ENTITY_ID)).thenThrow(new IllegalStateException("unreadable project"));

    assertTrue(workflowPlugin.getEntitySpaceIds(ENTITY_ID).isEmpty());
    assertTrue(workDraftPlugin.getEntitySpaceIds(ENTITY_ID).isEmpty());
  }

  /**
   * The Kernel registers both plugins on the attachment service, whose
   * addAttachmentEntityTypePlugin indexes them by their entity type. Mutant:
   * a registration dropped from the configuration, or made through another
   * method.
   */
  @Test
  void theConfigurationRegistersBothPluginsOnTheAttachmentService() throws Exception {
    Document configuration;
    try (InputStream stream = getClass().getClassLoader().getResourceAsStream("conf/portal/configuration.xml")) {
      configuration = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream);
    }
    for (Class<?> pluginClass : new Class<?>[] { WorkflowAttachmentEntityTypePlugin.class,
        WorkDraftAttachmentEntityTypePlugin.class }) {
      NodeList plugins = (NodeList) XPathFactory.newInstance()
                                                .newXPath()
                                                .evaluate("//*[local-name()='external-component-plugins']"
                                                    + "[*[local-name()='target-component']='org.exoplatform.services.attachments.service.AttachmentService']"
                                                    + "/*[local-name()='component-plugin']"
                                                    + "[*[local-name()='set-method']='addAttachmentEntityTypePlugin']"
                                                    + "[*[local-name()='type']='" + pluginClass.getName() + "']",
                                                  configuration,
                                                  XPathConstants.NODESET);
      assertEquals(1, plugins.getLength(), pluginClass.getName());
    }
  }

}
