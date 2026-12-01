package com.mobiledevpro.scanner.home.domain.usecase

import com.mobiledevpro.coroutines.BaseCoroutinesFLowUseCase
import com.mobiledevpro.database.dao.ScannedDocumentDao
import com.mobiledevpro.domain.model.ScannedDocument
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ObserveDocumentsUseCase(
    private val dao: ScannedDocumentDao,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
) : BaseCoroutinesFLowUseCase<Unit, List<ScannedDocument>>(dispatcher) {

    override fun buildUseCaseFlow(params: Unit?): Flow<List<ScannedDocument>> =
        dao.observeAll().map { entities ->
            entities.map { entity ->
                ScannedDocument(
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
}
