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
package org.exoplatform.processes.job;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Iterator;
import java.util.List;
import java.util.Set;

import javax.jcr.RepositoryException;
import javax.jcr.observation.Event;
import javax.jcr.observation.EventIterator;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import org.exoplatform.processes.service.RequestFolderService;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ManageableRepository;

/**
 * What the listener takes from a save, and what it lets out of it: nothing.
 */
class RequestFolderWriteListenerTest {

  private final RequestFolderService       service           = mock(RequestFolderService.class);

  private final RepositoryService          repositoryService = mock(RepositoryService.class);

  private final RequestFolderWriteListener listener          = new RequestFolderWriteListener(service, repositoryService);

  /**
   * A save of many nodes asks once, and names a request once. Mutation: ask for
   * each node and this test fails.
   */
  @Test
  void aSaveAsksForOneWorkPerRequest() throws Exception {
    listener.onEvent(events(event("mary", Event.NODE_ADDED, "/d/processes-requests/1/2/a.docx"),
                            event("mary", Event.NODE_ADDED, "/d/processes-requests/1/2/a.docx/jcr:content"),
                            event("mary", Event.PROPERTY_ADDED, "/d/processes-requests/1/2/a.docx/exo:permissions"),
                            event("mary", Event.PROPERTY_CHANGED, "/d/processes-requests/1/exo:permissions"),
                            event("mary", Event.PROPERTY_CHANGED, "/d/processes-requests/1/3/exo:title"),
                            event("mary", Event.PROPERTY_CHANGED, "/d/processes-requests/exo:permissions"),
                            event("mary", Event.NODE_ADDED, "/d/other/a.docx"),
                            event("mary", Event.NODE_ADDED, "/d/renamed/1/2/a.docx"),
                            event("mary", Event.NODE_REMOVED, "/d/processes-requests"),
                            event("mary", Event.NODE_REMOVED, "/d/processes-requests/1"),
                            event("mary", Event.NODE_REMOVED, "/d/processes-requests/none"),
                            event("mary", Event.NODE_REMOVED, "/d/processes-requests/1/2"),
                            event("mary", Event.NODE_REMOVED, "/d/processes-requests/a.docx"),
                            event("mary", Event.NODE_REMOVED, "/d/other/1"),
                            event("mary", Event.NODE_REMOVED, "/d/processes-requests/08"),
                            event("mary", Event.NODE_REMOVED, "/d/processes-requests/010"),
                            event("mary", Event.NODE_REMOVED, "/d/processes-requests/0"),
                            event("mary", Event.NODE_REMOVED, "/d/processes-requests/20260930123456789012"),
                            event("__system", Event.NODE_REMOVED, "/d/processes-requests/5"),
                            event("__system", Event.NODE_ADDED, "/d/processes-requests/1/4")));

    verify(service).nodesWritten(Set.of("/d/processes-requests/1/2", "/d/processes-requests/1", "/d/renamed/1/2/a.docx"));
    verify(service).folderMoved("/d/processes-requests");
    verify(service).folderMoved("/d/processes-requests/1");
    verify(service).folderMoved("/d/processes-requests/none");
    verifyNoMoreInteractions(service);
  }

  /**
   * An event that can't be read, or a submit that fails, keeps back neither the
   * save nor the next event. Mutation: let either out and this test fails.
   */
  @Test
  void nothingEscapesIntoTheSave() throws Exception {
    Event unreadable = event("mary", Event.NODE_ADDED, null);
    when(unreadable.getPath()).thenThrow(new RepositoryException("unreadable"));
    Event broken = event("mary", Event.NODE_ADDED, null);
    when(broken.getPath()).thenThrow(new IllegalStateException("broken"));
    doThrow(new IllegalStateException("down")).when(service).nodesWritten(any());

    listener.onEvent(events(unreadable,
                            broken,
                            event("mary", Event.NODE_ADDED, "/d/processes-requests/1/2"),
                            event("mary", Event.NODE_REMOVED, "/d/processes-requests/1")));

    verify(service).nodesWritten(Set.of("/d/processes-requests/1/2"));
    verify(service).folderMoved("/d/processes-requests/1");
  }

  /**
   * The context starts the listener once the works it asks for can be recorded.
   * Mutation: drop its annotations and this test fails.
   */
  @Test
  void springStartsTheListener() throws Exception {
    ManageableRepository repository = mock(ManageableRepository.class, RETURNS_DEEP_STUBS);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration().getDefaultWorkspaceName()).thenReturn("collaboration");
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.registerBean(RequestFolderService.class, () -> service);
      context.registerBean(RepositoryService.class, () -> repositoryService);
      context.register(RequestFolderWriteListener.class, RequestFolderExecutorConfiguration.class);
      context.refresh();

      var observation = repository.getSystemSession("collaboration").getWorkspace().getObservationManager();
      InOrder order = inOrder(service, observation);
      order.verify(service).setInsertExecutor(any());
      order.verify(observation)
           .addEventListener(eq(context.getBean(RequestFolderWriteListener.class)),
                             anyInt(),
                             eq("/"),
                             eq(true),
                             isNull(),
                             isNull(),
                             eq(false));
    }
  }

  private static Event event(String user, int type, String path) throws Exception {
    Event event = mock(Event.class);
    when(event.getUserID()).thenReturn(user);
    when(event.getType()).thenReturn(type);
    when(event.getPath()).thenReturn(path);
    return event;
  }

  private static EventIterator events(Event... events) {
    Iterator<Event> iterator = List.of(events).iterator();
    EventIterator eventIterator = mock(EventIterator.class);
    when(eventIterator.hasNext()).thenAnswer(call -> iterator.hasNext());
    when(eventIterator.nextEvent()).thenAnswer(call -> iterator.next());
    return eventIterator;
  }

}
