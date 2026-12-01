package com.mobiledevpro.scanner.home.domain.usecase

import android.content.Context
import android.net.Uri
import com.mobiledevpro.coroutines.BaseCoroutinesUseCase
import com.mobiledevpro.database.AppDatabase
import com.mobiledevpro.database.entity.ScannedDocumentEntity
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.scanner.home.domain.toDomain
import com.mobiledevpro.util.PdfStorageManager
import kotlinx.coroutines.Dispatchers

data class SaveScannedPdfParams(
    val pdfUri: Uri,
    val pageCount: Int,
    val customTitle: String? = null
)

class SaveScannedPdfUseCase(
    private val context: Context,
    private val database: AppDatabase
) : BaseCoroutinesUseCase<SaveScannedPdfParams, ScannedDocument>(Dispatchers.IO) {

    override suspend fun buildUseCase(params: SaveScannedPdfParams?): ScannedDocument {
        val input = requireNotNull(params) { "Parámetros de escaneo requeridos" }
        val imported = PdfStorageManager.importFromScannerUri(
            context = context,
            sourcePdfUri = input.pdfUri,
            pageCount = input.pageCount,
            customTitle = input.customTitle
        )
        val now = System.currentTimeMillis()
        val entity = ScannedDocumentEntity(
            id = imported.id,
            title = imported.title,
            pdfPath = imported.pdfPath,
            thumbnailPath = imported.thumbnailPath,
            pageCount = imported.pageCount,
            fileSizeBytes = imported.fileSizeBytes,
            createdAt = now,
            updatedAt = now
        )
        database.scannedDocumentDao().insert(entity)
        return entity.toDomain()
    }
}
