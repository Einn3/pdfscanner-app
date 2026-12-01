package com.mobiledevpro.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "scanned_documents",
    indices = [
        Index(value = ["createdAt"])
    ]
)
data class ScannedDocumentEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val pdfPath: String,
    val thumbnailPath: String?,
    val pageCount: Int,
    val fileSizeBytes: Long,
    val createdAt: Long,
    val updatedAt: Long
)
