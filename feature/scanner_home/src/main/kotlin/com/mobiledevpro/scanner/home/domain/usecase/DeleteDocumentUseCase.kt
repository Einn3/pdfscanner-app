package com.mobiledevpro.scanner.home.domain.usecase

import com.mobiledevpro.coroutines.BaseCoroutinesUseCase
import com.mobiledevpro.database.dao.ScannedDocumentDao
import com.mobiledevpro.domain.model.ScannedDocument
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File

class DeleteDocumentUseCase(
    private val dao: ScannedDocumentDao,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
) : BaseCoroutinesUseCase<ScannedDocument, Unit>(dispatcher) {

    override suspend fun buildUseCase(params: ScannedDocument?) {
        val doc = requireNotNull(params) { "Documento nulo" }
        runCatching { File(doc.pdfPath).delete() }
        doc.thumbnailPath?.let { path ->
            runCatching { File(path).delete() }
        }
        dao.deleteById(doc.id)
    }
}
