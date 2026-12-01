package com.mobiledevpro.pdf.detail.di

import com.mobiledevpro.database.AppDatabase
import com.mobiledevpro.pdf.detail.domain.usecase.ObserveDocumentByIdUseCase
import com.mobiledevpro.pdf.detail.domain.usecase.RenameDocumentUseCase
import com.mobiledevpro.pdf.detail.view.vm.PdfDetailViewModel
import org.koin.core.module.dsl.scopedOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val featurePdfDetailModule = module {
    scope<PdfDetailViewModel> {
        viewModelOf(::PdfDetailViewModel)
        scoped { get<AppDatabase>().scannedDocumentDao() }
        scoped { ObserveDocumentByIdUseCase(get()) }
        scoped { RenameDocumentUseCase(get()) }
    }
}
