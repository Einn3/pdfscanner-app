package com.mobiledevpro.scanner.home.domain.usecase

import com.mobiledevpro.coroutines.BaseCoroutinesUseCase
import com.mobiledevpro.coroutines.None
import com.mobiledevpro.database.AppDatabase
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.util.PdfStorageManager
import kotlinx.coroutines.Dispatchers

class DeleteScannedDocumentUseCase(
    private val database: AppDatabase
) : BaseCoroutinesUseCase<ScannedDocument, None>(Dispatchers.IO) {

    override suspend fun buildUseCase(params: ScannedDocument?): None {
        val doc = requireNotNull(params)
        PdfStorageManager.deleteFiles(doc.pdfPath, doc.thumbnailPath)
        database.scannedDocumentDao().deleteById(doc.id)
        return None()
    }
}
