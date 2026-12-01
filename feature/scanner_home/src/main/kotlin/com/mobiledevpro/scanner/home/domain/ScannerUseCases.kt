package com.mobiledevpro.scanner.home.domain

import android.net.Uri
import com.mobiledevpro.coroutines.BaseCoroutinesFLowUseCase
import com.mobiledevpro.coroutines.BaseCoroutinesUseCase
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.scanner.home.data.PdfRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

class ObserveDocumentsUseCase(
    private val repository: PdfRepository
) : BaseCoroutinesFLowUseCase<Unit, List<ScannedDocument>>(Dispatchers.IO) {
    override fun buildUseCaseFlow(params: Unit?): Flow<List<ScannedDocument>> =
        repository.observeDocuments()
}

data class SaveScanParams(
    val pdfUri: Uri? = null,
    val pageUris: List<Uri> = emptyList(),
    val pageCount: Int = 1,
    val title: String? = null
)

class SaveScannedDocumentUseCase(
    private val repository: PdfRepository
) : BaseCoroutinesUseCase<SaveScanParams, ScannedDocument>(Dispatchers.IO) {
    override suspend fun buildUseCase(params: SaveScanParams?): ScannedDocument {
        val input = requireNotNull(params)
        return if (input.pdfUri != null) {
            repository.importExistingPdf(
                pdfUri = input.pdfUri,
                pageCount = input.pageCount,
                customTitle = input.title
            )
        } else {
            repository.savePagesAsPdf(
                pageUris = input.pageUris,
                customTitle = input.title
            )
        }
    }
}

data class RenameDocumentParams(val id: String, val newTitle: String)

class RenameDocumentUseCase(
    private val repository: PdfRepository
) : BaseCoroutinesUseCase<RenameDocumentParams, Unit>(Dispatchers.IO) {
    override suspend fun buildUseCase(params: RenameDocumentParams?) {
        val input = requireNotNull(params)
        repository.renameDocument(input.id, input.newTitle)
    }
}

class DeleteDocumentUseCase(
    private val repository: PdfRepository
) : BaseCoroutinesUseCase<String, Unit>(Dispatchers.IO) {
    override suspend fun buildUseCase(params: String?) {
        repository.deleteDocument(requireNotNull(params))
    }
}
