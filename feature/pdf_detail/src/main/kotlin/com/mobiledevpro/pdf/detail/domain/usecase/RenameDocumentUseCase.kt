package com.mobiledevpro.pdf.detail.domain.usecase

import com.mobiledevpro.coroutines.BaseCoroutinesUseCase
import com.mobiledevpro.database.dao.ScannedDocumentDao
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

data class RenameDocumentParams(
    val id: String,
    val newTitle: String
)

class RenameDocumentUseCase(
    private val dao: ScannedDocumentDao,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
) : BaseCoroutinesUseCase<RenameDocumentParams, Unit>(dispatcher) {

    override suspend fun buildUseCase(params: RenameDocumentParams?) {
        val safe = requireNotNull(params) { "Parámetros faltantes" }
        val cleanTitle = safe.newTitle.trim()
        require(cleanTitle.isNotEmpty()) { "El nombre no puede quedar vacío" }
        dao.rename(
            id = safe.id,
            newTitle = cleanTitle,
            updatedAt = System.currentTimeMillis()
        )
    }
}
