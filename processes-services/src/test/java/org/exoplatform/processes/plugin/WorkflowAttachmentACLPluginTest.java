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

import org.exoplatform.processes.model.ProcessPermission;
import org.exoplatform.processes.model.WorkFlow;
import org.exoplatform.processes.service.ProcessesService;

/**
 * Attaching a document to a process, or detaching one, takes the right to
 * edit the process, and viewing its documents the right to see it: the link
 * then proves an editor, whose read of the document it checks too, which a
 * request's copy of the document relies on (D-42).
 */
class WorkflowAttachmentACLPluginTest {

  private static final long         EDITOR    = 1L;

  private static final long         REQUESTER = 2L;

  private static final long         VIEWER    = 3L;

  private static final long         STRANGER  = 4L;

  private ProcessesService          processesService;

  private WorkflowAttachmentACLPlugin plugin;

  @BeforeEach
  void setUp() throws Exception {
    processesService = mock(ProcessesService.class);
    when(processesService.getWorkFlow(7L, EDITOR)).thenReturn(workFlow(new ProcessPermission(true, true, true, true)));
    when(processesService.getWorkFlow(7L, REQUESTER)).thenReturn(workFlow(new ProcessPermission(false, false, false, true)));
    when(processesService.getWorkFlow(7L, VIEWER)).thenReturn(workFlow(new ProcessPermission(true, false, false, false)));
    when(processesService.getWorkFlow(7L, STRANGER)).thenThrow(new IllegalAccessException("can't see"));
    plugin = new WorkflowAttachmentACLPlugin(processesService);
  }

  /**
   * Only the process's editor attaches or detaches; one who may add requests,
   * or only see it, views its documents. Mutants: edit taken from the see
   * right; detach not taken from the edit right; view refused to a requester
   * or to a viewer.
   */
  @Test
  void editorsAttachAndDetachAndRequestersOrViewersView() {
    assertEquals("workflow", plugin.getEntityType());
    assertTrue(plugin.canEdit(EDITOR, "workflow", "7"));
    assertTrue(plugin.canDetach(EDITOR, "workflow", "7"));
    assertTrue(plugin.canView(EDITOR, "workflow", "7"));
    assertFalse(plugin.canEdit(REQUESTER, "workflow", "7"));
    assertFalse(plugin.canDetach(REQUESTER, "workflow", "7"));
    assertTrue(plugin.canView(REQUESTER, "workflow", "7"));
    assertFalse(plugin.canEdit(VIEWER, "workflow", "7"));
    assertFalse(plugin.canDetach(VIEWER, "workflow", "7"));
    assertTrue(plugin.canView(VIEWER, "workflow", "7"));
  }

  /**
   * A process the user may not see, one that does not exist, or an id that is
   * not a number grants nothing. Mutant: the service's refusal passed on.
   */
  @Test
  void anUnseenMissingOrMalformedProcessGrantsNothing() {
    for (String[] call : new String[][] { { String.valueOf(STRANGER), "7" }, { String.valueOf(EDITOR), "8" },
        { String.valueOf(EDITOR), "x" } }) {
      long identityId = Long.parseLong(call[0]);
      assertFalse(plugin.canView(identityId, "workflow", call[1]), call[1]);
      assertFalse(plugin.canEdit(identityId, "workflow", call[1]), call[1]);
      assertFalse(plugin.canDetach(identityId, "workflow", call[1]), call[1]);
    }
  }

  /**
   * The Kernel registers the plugin on the attachment service, whose
   * addACLPlugin indexes it by its entity type. Mutant: the registration
   * dropped from the configuration.
   */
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
                                                  + "[*[local-name()='type']='" + WorkflowAttachmentACLPlugin.class.getName() + "']",
                                                configuration,
                                                XPathConstants.NODESET);
    assertEquals(1, plugins.getLength());
  }

  /**
   * A link to a process counts no platform administrators' entry as its
   * user's read (D-45): the attachment service's link and update endpoints
   * learn it from this answer, for the entity type workflow only. Mutant: the
   * answer left to the base class, false.
   */
  @Test
  void aLinkToAProcessCountsNoAdministratorsEntry() {
    assertTrue(plugin.readsWithoutAdministrators());
  }

  private static WorkFlow workFlow(ProcessPermission permission) {
    WorkFlow workFlow = new WorkFlow();
    workFlow.setAcl(permission);
    return workFlow;
  }

}
