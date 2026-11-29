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
package org.exoplatform.processes.mcp.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * The page get_my_requests returns: the user's own requests, with their
 * number, so that an answer gives that number instead of counting the list
 * itself, and whether more requests exist beyond the page. The used_limit and
 * has_more keys make it a list envelope for the MCP server, whose fields
 * argument then projects each request.
 *
 * @param count the number of requests listed
 * @param requests the requests, most recent first
 * @param usedLimit the most requests one call lists
 * @param hasMore true when more requests match beyond those listed
 */
@JsonPropertyOrder({ "count", "requests", "used_limit", "has_more" })
public record MyRequestsModel(int count,
                              List<RequestModel> requests,
                              @JsonProperty("used_limit") int usedLimit,
                              @JsonProperty("has_more") boolean hasMore) {
}
