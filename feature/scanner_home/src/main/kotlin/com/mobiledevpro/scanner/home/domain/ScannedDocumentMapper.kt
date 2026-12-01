package com.mobiledevpro.scanner.home.domain

import com.mobiledevpro.database.entity.ScannedDocumentEntity
import com.mobiledevpro.domain.model.ScannedDocument

fun ScannedDocumentEntity.toDomain(): ScannedDocument = ScannedDocument(
    id = id,
    title = title,
    pdfPath = pdfPath,
    thumbnailPath = thumbnailPath,
    pageCount = pageCount,
    fileSizeBytes = fileSizeBytes,
    createdAt = createdAt,
    updatedAt = updatedAt
)
