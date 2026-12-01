package com.mobiledevpro.scanner.home.di

import com.mobiledevpro.database.AppDatabase
import com.mobiledevpro.scanner.home.data.PdfBuilderEngine
import com.mobiledevpro.scanner.home.domain.usecase.CreatePdfFromImagesUseCase
import com.mobiledevpro.scanner.home.domain.usecase.DeleteDocumentUseCase
import com.mobiledevpro.scanner.home.domain.usecase.ObserveDocumentsUseCase
import com.mobiledevpro.scanner.home.view.vm.ScannerHomeViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.scopedOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val featureScannerHomeModule = module {
    scope<ScannerHomeViewModel> {
        viewModelOf(::ScannerHomeViewModel)
        scoped { PdfBuilderEngine(androidContext()) }
        scoped { get<AppDatabase>().scannedDocumentDao() }
        scoped { ObserveDocumentsUseCase(get()) }
        scoped { CreatePdfFromImagesUseCase(get(), get()) }
        scoped { DeleteDocumentUseCase(get()) }
    }
}
