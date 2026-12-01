package com.mobiledevpro.scanner.home.domain.usecase

import com.mobiledevpro.coroutines.BaseCoroutinesFLowUseCase
import com.mobiledevpro.coroutines.None
import com.mobiledevpro.database.AppDatabase
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.scanner.home.domain.toDomain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ObserveScannedDocumentsUseCase(
    private val database: AppDatabase
) : BaseCoroutinesFLowUseCase<None, List<ScannedDocument>>(Dispatchers.IO) {

    override fun buildUseCaseFlow(params: None?): Flow<List<ScannedDocument>> =
        database.scannedDocumentDao()
            .observeAll()
            .map { entities -> entities.map { it.toDomain() } }
}
