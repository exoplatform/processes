package org.exoplatform.processes.service;

import org.exoplatform.processes.model.RequestFiles;
import org.exoplatform.services.attachments.model.Attachment;

import java.util.List;

public interface ProcessesAttachmentService {

    /**
     * Links a list of attachments to entity, moving or copying their files
     * with the platform's rights: the caller passes only attachments selected
     * by {@link #selectProcessAttachments(long, long, long, Attachment[])}, or
     * a document the user has just created
     *
     * @param attachments list of attachments
     * @param userId user identity id
     * @param entityId entity id
     * @param entityType entity type
     * @param projectId task project id
     * @return true when every attachment was linked and its file moved or
     *         copied; false when at least one was not, the others being done
     */
    boolean linkAttachmentsToEntity(Attachment[] attachments, Long userId, Long entityId, String entityType, Long projectId);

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
     * platform's rights: the caller has checked the user's right on each
     * attachment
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
     * Copy attachments from source entity to a dest entity
     *
     * @param userId user identity id
     * @param sourceEntityId source entity of attachments
     * @param sourceEntityType target entity type to attach files from source entity
     * @param destEntityId target entity id
     * @param destEntityType target entity type
     * @param projectId task project id
     */
    void copyAttachmentsToEntity(Long userId, Long sourceEntityId, String sourceEntityType, Long destEntityId, String destEntityType, Long projectId);

    /**
     * Selects the files a request created from a draft takes: those the draft
     * links, never a list the client sends. A file in the draft's own folder,
     * {@code workdraft/<draftId>} at the root of the drive of an existing space
     * or of a user's Public folder, is taken as it is, unless a space keeps its
     * document inside, as told below. Any other one is left out
     * and counted when it no longer exists, is in the recycle bin or is
     * quarantined, or when the user may not read it; a shortcut is, too, when
     * the file it leads to is in one of these cases. The user's right to read
     * isn't asked for a file the process holds, which is meant for every
     * requester. A shortcut outside the draft's folder is taken neither beside
     * the file it leads to nor beside a former shortcut to it, and isn't
     * counted. A file is to be moved only when the client names it among the
     * uploaded ones and the user may remove it, otherwise copied: one picked
     * from a drive stays there, and so does one the process holds. A folder
     * refuses the request: a copy would take every node below it, whatever the
     * user may read. A document that its space keeps inside (eXIP 7.3.0.51)
     * refuses a request whose files go to another space, and is left out, told
     * apart from the files counted, when they go to its own space and the user
     * can open it but isn't a member of it. A copy made for the draft is decided
     * by the space recorded for its document, wherever the copy lies, and so is a
     * shortcut to it; a file in the draft's own folder isn't decided by the space
     * it lies in, a shortcut's target's, when that is the request's. A copy that a
     * former sending left out and deleted is told again, even when the draft no
     * longer links it. Nothing is written.
     *
     * @param userId identity id of the user creating the request, the current
     *          user
     * @param draftId id of the request draft
     * @param workflowId id of the draft's process
     * @param projectId task project id of the draft's process
     * @param uploadedAttachmentIds ids of the files the client says were
     *          uploaded, or created from the form, since the form was opened,
     *          read only to choose between a move and a copy; may be null
     * @return the files to take, and the count of those left out
     * @throws IllegalAccessException when the user isn't the current user while
     *           the draft has a file, or, as a SpaceSecurityRefusedException whose
     *           message is the refusal's code, when a document would leave the
     *           space that keeps it inside
     * @throws IllegalArgumentException when the draft links a node that is not a
     *           document, a folder for instance, or a shortcut to one
     * @throws IllegalStateException when the repository or its recycle bin can't
     *           be read
     */
    RequestFiles selectRequestAttachments(long userId,
                                          long draftId,
                                          long workflowId,
                                          long projectId,
                                          List<String> uploadedAttachmentIds) throws IllegalAccessException;

    /**
     * Selects, among the attachments sent for a process, the ones to link to
     * it. An attachment the processes placed in the process folder is kept;
     * any other one must be readable by the user, and is moved only when the
     * user may remove it and didn't pick it from a drive, otherwise copied. On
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
     *           the process's attachment list doesn't hold, or isn't the current
     *           user while such an attachment is sent
     */
    Attachment[] selectProcessAttachments(long userId,
                                          long workflowId,
                                          long projectId,
                                          Attachment[] sentAttachments) throws IllegalAccessException;

    /**
     * Creates a new onlyoffice document form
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

    /**
     * Lists a process's own documents for a user, the list a request's draft
     * copies from: a document the user may read as the attachment service
     * gives it to them; one they may not read, which that service gives by its
     * id alone, read as the platform and reduced to its id, title, path (its
     * stored name), type, size and update date, with the user's denied
     * access: no link, preview, author, creation date or version.
     * The caller checks the user's right on the process first.
     *
     * @param userId the identity id of the user
     * @param workflowId the process id
     * @return the process's documents, each with the user's permission on it
     * @throws IllegalAccessException when the attachment service refuses the
     *           user, which it declares and does not throw at this version
     */
    List<Attachment> getProcessDocuments(long userId, long workflowId) throws IllegalAccessException;
}
