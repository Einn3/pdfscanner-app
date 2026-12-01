package com.mobiledevpro.database.dao

import androidx.room.Dao
import androidx.room.Query
import com.mobiledevpro.database.entity.ScannedDocumentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScannedDocumentDao : BaseDao<ScannedDocumentEntity> {

    @Query("SELECT * FROM scanned_documents ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ScannedDocumentEntity>>

    @Query("SELECT * FROM scanned_documents WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ScannedDocumentEntity?>

    @Query("SELECT * FROM scanned_documents WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ScannedDocumentEntity?

    @Query("UPDATE scanned_documents SET title = :newTitle, updatedAt = :updatedAt WHERE id = :id")
    suspend fun rename(id: String, newTitle: String, updatedAt: Long)

    @Query("DELETE FROM scanned_documents WHERE id = :id")
    suspend fun deleteById(id: String)
}
