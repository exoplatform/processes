package org.exoplatform.processes.service;

import org.exoplatform.processes.model.SkippedAttachment;
import org.exoplatform.services.attachments.model.Attachment;

import java.util.List;
import java.util.Map;
import java.util.Set;

public interface ProcessesAttachmentService {

    /**
     * Links a list of attachments to entity, moving or copying their files
     * with the platform's rights: the caller passes only attachments selected
     * by {@link #selectProcessAttachments(long, long, long, Attachment[])}, or
     * a document the user has just created. Only the attachments whose link is
     * stored are moved or copied; one whose link is refused, or fails, stays
     * where it is.
     *
     * @param attachments list of attachments
     * @param userId user identity id
     * @param entityId entity id
     * @param entityType entity type
     * @param projectId task project id
     */
    void linkAttachmentsToEntity(Attachment[] attachments, Long userId, Long entityId, String entityType, Long projectId);

    /**
     * Move attachments from source entity to a dest entity
     *
     * @param userId user identity id
     * @param sourceEntityId source entity of attachments
     * @param sourceEntityType target entity type to attach files from source entity
     * @param destEntityId target entity id
     * @param destEntityType target entity type
     * @param projectId task project id
     */
    void moveAttachmentsToEntity(Long userId, Long sourceEntityId, String sourceEntityType, Long destEntityId, String destEntityType, Long projectId);


    /**
     * Move attachments from source entity to a dest entity, with the
     * platform's rights: the caller passes only attachments selected by
     * {@link #selectRequestAttachments(long, long, long, long, List)}
     *
     * @param attachments list of attachment
     * @param userId user identity id
     * @param sourceEntityId source entity of attachments
     * @param sourceEntityType target entity type to attach files from source entity
     * @param destEntityId target entity id
     * @param destEntityType target entity type
     * @param projectId task project id
     */
    void moveAttachmentsToEntity(List<Attachment> attachments,
                                 Long userId,
                                 Long sourceEntityId,
                                 String sourceEntityType,
                                 Long destEntityId,
                                 String destEntityType,
                                 Long projectId);

    /**
     * Tells whether a user requests from outside a process's space that keeps
     * its documents inside. Asked before the request's documents are decided
     * ({@link #checkRequestAttachments}), which leaves out every document of
     * the process for such a requester: what is left is their own.
     *
     * @param userId the requester's identity id, who must be the current user
     * @param projectId the process's project id
     * @return true when the process's space keeps its documents inside now and
     *         the requester is not a member of it
     * @throws IllegalAccessException when the requester isn't the current user
     */
    boolean isOutsideRequester(long userId, long projectId) throws IllegalAccessException;

    /**
     * Moves or copies the own files of a requester outside a space that keeps
     * its documents inside ({@link #isOutsideRequester}) from their draft into
     * their request, and links them. The request's folder doesn't name the
     * requester: each file takes its folder's access, with the requester's
     * read added on the file itself, and is linked as brought by the request's
     * creator.
     *
     * @param attachments the attachments {@link #checkRequestAttachments} left
     * @param userId the requester's identity id
     * @param draftId the request draft's id
     * @param taskId the id of the request's task
     * @param projectId the process's project id
     * @return the attachments that could not be placed or linked, which the
     *         requester is told about
     */
    List<SkippedAttachment> moveOutsideRequesterAttachments(List<Attachment> attachments,
                                                            long userId,
                                                            long draftId,
                                                            long taskId,
                                                            long projectId);

    /**
     * Copy attachments from source entity to a dest entity
     *
     * @param userId user identity id
     * @param sourceEntityId source entity of attachments
     * @param sourceEntityType target entity type to attach files from source entity
     * @param destEntityId target entity id
     * @param destEntityType target entity type
     * @param projectId task project id
     * @deprecated use
     *             {@link #copyAttachmentsToEntity(List, Long, Long, String, Long, String, Long)}
     *             instead, with the attachments
     *             {@link #selectDraftAttachments(long, long, long, List)}
     *             selects, which this method doesn't decide under "Keep
     *             documents inside the space". Since 7.3.0, for removal.
     */
    @Deprecated(forRemoval = true)
    void copyAttachmentsToEntity(Long userId, Long sourceEntityId, String sourceEntityType, Long destEntityId, String destEntityType, Long projectId);

    /**
     * Copies attachments from a source entity to a dest entity, with the
     * platform's rights: the caller passes only attachments selected by
     * {@link #selectDraftAttachments(long, long, long, List)}. Each node is
     * read again by its id and copied from where it lies then, without being
     * decided again: a node moved into a space keeping its documents inside,
     * or whose space turns that setting on, or whose requester leaves that
     * space, between the selection and the copy, within the same request, is
     * copied as the selection saw it. Each copy's origin is returned, read
     * from its source before it is made: a source whose space can't be read
     * is not copied, and stays its source document in the list.
     *
     * @param attachments the attachments to copy
     * @param userId user identity id
     * @param sourceEntityId source entity of attachments
     * @param sourceEntityType source entity type
     * @param destEntityId target entity id
     * @param destEntityType target entity type
     * @param projectId task project id
     * @return the id of the space each copy's source lay in, 0 for none, by
     *         the copy's attachment id
     */
    Map<String, Long> copyAttachmentsToEntity(List<Attachment> attachments,
                                              Long userId,
                                              Long sourceEntityId,
                                              String sourceEntityType,
                                              Long destEntityId,
                                              String destEntityType,
                                              Long projectId);

    /**
     * Selects the process's attachments a new request draft copies, deciding
     * them under "Keep documents inside the space": a document of a space
     * keeping its documents inside, a shortcut deciding as its target, is
     * copied only into a draft of a process of that same space: a process of
     * another space, or of none, refuses the draft. When the process's space
     * keeps its documents inside, a requester who is not a member of it when
     * the draft is saved takes none of the process's documents, whatever space
     * they come from: each is left out and reported under the process's space,
     * as its copy would lie in that space's drive. Whether a space keeps its
     * documents inside is read once per space. Nothing is written: the draft's
     * copy follows, as
     * {@link #copyAttachmentsToEntity(List, Long, Long, String, Long, String, Long)}
     * describes it.
     *
     * @param userId identity id of the requester, the current user
     * @param workflowId id of the process
     * @param projectId task project id of the process
     * @param skippedAttachments the list each attachment left out is added to
     * @return the attachments the draft copies
     * @throws IllegalAccessException a {@code DocumentKeptInsideRefusedException}
     *           naming the space and the document, when the draft would take a
     *           document out of its space; or when the requester isn't the
     *           current user while the process's space keeps its documents
     *           inside
     * @throws IllegalStateException when the space of one of them can't be
     *           read
     */
    List<Attachment> selectDraftAttachments(long userId,
                                            long workflowId,
                                            long projectId,
                                            List<SkippedAttachment> skippedAttachments) throws IllegalAccessException;

    /**
     * Selects the attachments a request created from a draft takes: the
     * attachments stored on the draft, never a list the client sends. An
     * attachment the process's attachment list returns, which lists a shortcut
     * and its target once, is kept without the user's read check and copied,
     * never moved: the draft copy hands the process's
     * attachments to every requester, and leaves the original id on the draft
     * when a copy fails. Any other attachment in the draft's folder,
     * {@code workdraft/<draftId>} at the root of the drive of an existing
     * space, where the processes place the draft's copies of the process
     * attachments, is kept and moved.
     * Any other one must be readable by the user and a document, a file or a
     * shortcut, and is moved only when the user may remove it and didn't pick
     * it from a drive, otherwise copied.
     * Nothing is written.
     *
     * @param userId identity id of the user creating the request, the current
     *          user
     * @param draftId id of the request draft
     * @param workflowId id of the draft's process
     * @param projectId task project id of the draft's process
     * @param sentAttachments attachments the client sent, read only to know
     *          which ones were picked from a drive
     * @return the attachments to move or copy, a copy being marked by
     *         {@link Attachment#isEXoDrive()}
     * @throws IllegalAccessException when the user can't read one of the
     *           draft's attachments the process doesn't hold, or isn't the
     *           current user while the draft has one
     * @throws IllegalArgumentException when one of those the user reads is not
     *           a document, a folder for instance
     */
    List<Attachment> selectRequestAttachments(long userId,
                                              long draftId,
                                              long workflowId,
                                              long projectId,
                                              List<Attachment> sentAttachments) throws IllegalAccessException;

    /**
     * Decides, under "Keep documents inside the space", the attachments
     * selected for a request created from a draft: a document of a space
     * keeping its documents inside, a shortcut deciding as its target, is
     * taken only by a request of a process of that same space: a process of
     * another space, or of none, refuses the request.
     * A draft's copy of a process document, made and recorded by the draft's
     * first save, refuses as the document it was copied from, by the space
     * recorded for it, and, unless it still lies in the draft's folder in the
     * process space's drive, also by the drive it lies in (a copy left in
     * another space's drive after its process moved); any other node, one
     * with no origin recorded included (a copy made before origins were
     * recorded, a node placed there by hand), is decided by the drive it lies
     * in.
     * When the process's space keeps its documents inside, a requester who is
     * not a member of it when the request is created takes none of the
     * process's documents, the draft's recorded copies and the ones linked to
     * the process, whatever space they come from, nor any other document that
     * space keeps inside: each is left out and reported under the process's
     * space. A draft's copy still lying in one of the draft's folders is
     * deleted rather than moved into the request, any other node is left where
     * it is. A document the requester adds is decided by the drive it lies in.
     * Whether a space keeps its documents inside is read once per space.
     * The draft's folder is deleted too when those deletions leave it empty.
     * Nothing is written but those deletions, made only once every attachment
     * is decided and none is refused. The request's save then moves or copies
     * each attachment taken, read again by its id, without deciding it again:
     * a node moved into a space keeping its documents inside, or whose space
     * turns that setting on, or whose requester leaves that space, between
     * this decision and that move, within the same request, is moved or
     * copied as this decision saw it.
     *
     * @param userId identity id of the requester, the current user
     * @param draftId id of the request draft
     * @param workflowId id of the draft's process
     * @param projectId task project id of the draft's process
     * @param selectedAttachments the attachments
     *          {@link #selectRequestAttachments(long, long, long, long, List)}
     *          selected
     * @param copyOrigins the space each draft copy was copied from, 0 for
     *          none, by attachment id, as the draft's first save recorded it
     * @param skippedAttachments the list each attachment left out is added to
     * @return the attachments the request takes, in their order
     * @throws IllegalAccessException a {@code DocumentKeptInsideRefusedException}
     *           naming the space and the document, when the request would take
     *           a document out of its space; or when the requester isn't the
     *           current user while the process's space keeps its documents
     *           inside
     * @throws IllegalStateException when the space of one of them can't be
     *           read
     */
    List<Attachment> checkRequestAttachments(long userId,
                                             long draftId,
                                             long workflowId,
                                             long projectId,
                                             List<Attachment> selectedAttachments,
                                             Map<String, Long> copyOrigins,
                                             List<SkippedAttachment> skippedAttachments) throws IllegalAccessException;

    /**
     * Selects, among the attachments sent for a process, the ones to link to
     * it. An attachment the processes placed in the process folder is kept;
     * any other one must be readable by the user without the platform
     * administrators' entry, which gives access for administering, not for the
     * process's use (a shortcut read as its own link node), and a document, a
     * file or a shortcut, and is moved only when the user may remove it and
     * didn't pick it from a drive, otherwise copied. On
     * an update, an attachment the process's attachment list already holds is
     * left as it is, whatever the user's rights on it: it is neither linked
     * again, nor moved, nor copied. A linked attachment that list leaves out,
     * such as a trashed or quarantined one, or the second of a shortcut and
     * its target, which it lists once, is selected like one not linked yet.
     * Nothing is written.
     *
     * @param userId identity id of the user creating or updating the process,
     *          the current user
     * @param workflowId id of the process, 0 for a process to create
     * @param projectId task project id of the process, 0 for a process to
     *          create
     * @param sentAttachments attachments the client sent
     * @return the attachments to link, move or copy, a copy being marked by
     *         {@link Attachment#isEXoDrive()}
     * @throws IllegalAccessException when the user can't read an attachment
     *           the process's attachment list doesn't hold, or reads it only
     *           through the platform administrators' entry, or isn't the
     *           current user while such an attachment is sent
     * @throws IllegalArgumentException when such an attachment the user reads
     *           is not a document, a folder for instance
     */
    Attachment[] selectProcessAttachments(long userId,
                                          long workflowId,
                                          long projectId,
                                          Attachment[] sentAttachments) throws IllegalAccessException;

    /**
     * Decides, under "Keep documents inside the space", the documents a process
     * will hold once saved: the attachments selected for the save and, for a
     * process that exists, every attachment linked to it, those linked while
     * the process is being edited included. A document of a space that keeps
     * its documents inside, a shortcut deciding as its target, may be held
     * only by a process of that same space whose requesters are all members of
     * it: a requester entry passes when it is the space's group, under any
     * membership type, or the user name of one of its members; any other one,
     * another space, a group or a user who isn't a member, refuses the save.
     * Whether a space keeps its documents inside is read once per space.
     * Nothing is written: the save then links, moves or copies the attachments
     * selected, read again by their ids, without deciding them again, so a
     * node moved into a space keeping its documents inside, or whose space
     * turns that setting on, between this check and the save, within the same
     * request, is linked as this check saw it.
     *
     * @param userId identity id of the user saving the process, the current
     *          user
     * @param workflowId id of the process, 0 for a process to create
     * @param projectId task project id of the process, 0 for a process to
     *          create
     * @param spaceId id of the space the process will be in once saved; null
     *          for the space of its project, none for a process to create
     * @param requesterEntries the requester entries the save stores, as
     *          {@code ProcessesUtils#getRequesterEntries} converts the
     *          requester list
     * @param selectedAttachments the attachments selected for the save, as
     *          {@link #selectProcessAttachments(long, long, long, Attachment[])}
     *          returns them
     * @throws IllegalAccessException a {@code DocumentKeptInsideRefusedException}
     *           naming the space and the document, when the process may not
     *           hold one of them
     * @throws IllegalStateException when the space of one of them can't be
     *           read
     */
    void checkProcessAttachments(long userId,
                                 long workflowId,
                                 long projectId,
                                 String spaceId,
                                 Set<String> requesterEntries,
                                 Attachment[] selectedAttachments) throws IllegalAccessException;

    /**
     * Creates a new onlyoffice document form. For a process, the document is
     * created in the folder the user chose then moved into the process's
     * folder: under "Keep documents inside the space", a folder of a space
     * keeping its documents inside takes it only when the process is in that
     * space and its requesters are all members of it, as
     * {@link #checkProcessAttachments(long, long, long, String, java.util.Set, Attachment[])}
     * decides a document the process holds; otherwise the document is refused
     * before it exists, by a {@code DocumentKeptInsideRefusedException} naming
     * the space and the folder.
     *
     * @param userIdentityId user identity id
     * @param title document title
     * @param path document path
     * @param pathDrive drive path
     * @param templateName document template name
     * @param entityType entity type to attach created document
     * @param entityId entity id
     * @return {@link Attachment}
     * @throws Exception
     */
    Attachment createNewFormDocument(Long userIdentityId,
                                     String title,
                                     String path,
                                     String pathDrive,
                                     String templateName,
                                     String entityType,
                                     Long entityId) throws Exception;
}
