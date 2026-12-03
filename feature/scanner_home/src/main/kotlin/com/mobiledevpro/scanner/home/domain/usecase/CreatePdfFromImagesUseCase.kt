package com.mobiledevpro.scanner.home.domain.usecase

import android.net.Uri
import com.mobiledevpro.coroutines.BaseCoroutinesUseCase
import com.mobiledevpro.database.dao.ScannedDocumentDao
import com.mobiledevpro.database.entity.ScannedDocumentEntity
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.scanner.home.data.PdfBuilderEngine
import com.mobiledevpro.scanner.home.domain.model.GalleryPageDraft
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

data class CreatePdfFromImagesParams(
    val imageUris: List<Uri> = emptyList(),
    val drafts: List<GalleryPageDraft> = emptyList(),
    val title: String? = null
)

class CreatePdfFromImagesUseCase(
    private val dao: ScannedDocumentDao,
    private val pdfBuilderEngine: PdfBuilderEngine,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
) : BaseCoroutinesUseCase<CreatePdfFromImagesParams, ScannedDocument>(dispatcher) {

    override suspend fun buildUseCase(params: CreatePdfFromImagesParams?): ScannedDocument {
        val safeParams = requireNotNull(params) { "Parámetros faltantes para crear PDF" }
        val built = if (safeParams.drafts.isNotEmpty()) {
            pdfBuilderEngine.createPdfFromDrafts(
                drafts = safeParams.drafts,
                customTitle = safeParams.title
            )
        } else {
            pdfBuilderEngine.createPdfFromUris(
                uris = safeParams.imageUris,
                customTitle = safeParams.title
            )
        }
        val entity = ScannedDocumentEntity(
            id = built.id,
            title = built.title,
            pdfPath = built.pdfPath,
            thumbnailPath = built.thumbnailPath,
            pageCount = built.pageCount,
            fileSizeBytes = built.fileSizeBytes,
            createdAt = built.createdAt,
            updatedAt = built.createdAt
        )
        dao.insert(entity)
        return ScannedDocument(
            id = entity.id,
            title = entity.title,
            pdfPath = entity.pdfPath,
            thumbnailPath = entity.thumbnailPath,
            pageCount = entity.pageCount,
            fileSizeBytes = entity.fileSizeBytes,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt
        )
    }
}
