package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VaultDao {

    @Query("SELECT * FROM notes WHERE isArchived = 0 ORDER BY isPinned DESC, updatedAt DESC")
    fun getAllActiveNotesFlow(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getNoteById(id: String): NoteEntity?

    @Query("SELECT * FROM notes")
    suspend fun getAllNotesSnapshot(): List<NoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateNote(note: NoteEntity)

    @Delete
    suspend fun deleteNote(note: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNoteById(id: String)

    @Query("SELECT * FROM notes WHERE isArchived = 1 ORDER BY updatedAt DESC")
    fun getTrashedNotesFlow(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE isArchived = 1")
    suspend fun getTrashedNotesSnapshot(): List<NoteEntity>

    @Query("UPDATE notes SET isArchived = 1, isPinned = 0, updatedAt = :updatedAt WHERE id = :id")
    suspend fun moveNoteToTrash(id: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE notes SET isArchived = 0, updatedAt = :updatedAt WHERE id = :id")
    suspend fun restoreNoteFromTrash(id: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM notes WHERE isArchived = 1")
    suspend fun deleteAllTrashedNotes()

    @Query("DELETE FROM notes")
    suspend fun deleteAllNotes()

    @Query("DELETE FROM attachments")
    suspend fun deleteAllAttachments()

    @Query("SELECT DISTINCT folder FROM notes WHERE isArchived = 0")
    fun getAllFoldersFlow(): Flow<List<String>>

    @Query("UPDATE notes SET folder = :newFolder, updatedAt = :updatedAt WHERE LOWER(TRIM(folder)) = LOWER(TRIM(:oldFolder))")
    suspend fun renameFolder(oldFolder: String, newFolder: String, updatedAt: Long = System.currentTimeMillis())

    // Attachments
    @Query("SELECT * FROM attachments WHERE noteId = :noteId ORDER BY createdAt ASC")
    fun getAttachmentsForNoteFlow(noteId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachments WHERE noteId = :noteId")
    suspend fun getAttachmentsForNote(noteId: String): List<AttachmentEntity>

    @Query("SELECT * FROM attachments")
    suspend fun getAllAttachments(): List<AttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttachment(attachment: AttachmentEntity)

    @Query("DELETE FROM attachments WHERE id = :id")
    suspend fun deleteAttachment(id: String)

    @Query("DELETE FROM attachments WHERE noteId = :noteId")
    suspend fun deleteAllAttachmentsForNote(noteId: String)
}
