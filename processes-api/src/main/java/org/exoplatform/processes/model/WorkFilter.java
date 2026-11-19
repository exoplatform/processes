package org.exoplatform.processes.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class WorkFilter {

    private String status;
    private String query;
    /**
     * @deprecated no listing reads it: a user's request draft listing returns
     *             every row of the user, whatever draft flag it was stored
     *             with; leave it unset
     */
    @Deprecated
    private Boolean isDraft;
    private Boolean completed;

    /**
     * Whether each listed request carries its comments count, replies
     * included, read from its task; null or false leaves the count unset.
     */
    private Boolean withCommentsCount;
}
