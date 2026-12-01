package com.mobiledevpro.pdf.detail.domain.usecase

import com.mobiledevpro.coroutines.BaseCoroutinesFLowUseCase
import com.mobiledevpro.database.dao.ScannedDocumentDao
import com.mobiledevpro.domain.model.ScannedDocument
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ObserveDocumentByIdUseCase(
    private val dao: ScannedDocumentDao,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
) : BaseCoroutinesFLowUseCase<String, ScannedDocument?>(dispatcher) {

    override fun buildUseCaseFlow(params: String?): Flow<ScannedDocument?> {
        val docId = requireNotNull(params) { "Falta el ID del documento" }
        return dao.observeById(docId).map { entity ->
            entity?.let {
                ScannedDocument(
                    id = it.id,
                    title = it.title,
                    pdfPath = it.pdfPath,
                    thumbnailPath = it.thumbnailPath,
                    pageCount = it.pageCount,
                    fileSizeBytes = it.fileSizeBytes,
                    createdAt = it.createdAt,
                    updatedAt = it.updatedAt
                )
            }
        }
    }
}
