package com.mobiledevpro.scanner.home.view.vm

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.scanner.home.domain.usecase.CreatePdfFromImagesParams
import com.mobiledevpro.scanner.home.domain.usecase.CreatePdfFromImagesUseCase
import com.mobiledevpro.scanner.home.domain.usecase.DeleteDocumentUseCase
import com.mobiledevpro.scanner.home.domain.usecase.ObserveDocumentsUseCase
import com.mobiledevpro.scanner.home.view.state.ScannerHomeUIState
import com.mobiledevpro.ui.vm.BaseViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class ScannerHomeViewModel(
    private val observeDocumentsUseCase: ObserveDocumentsUseCase,
    private val createPdfFromImagesUseCase: CreatePdfFromImagesUseCase,
    private val deleteDocumentUseCase: DeleteDocumentUseCase
) : BaseViewModel<ScannerHomeUIState>() {

    override val initialState: ScannerHomeUIState = ScannerHomeUIState.Loading

    private val searchQuery = MutableStateFlow("")
    private val isBuildingPdf = MutableStateFlow(false)
    private val statusBanner = MutableStateFlow<String?>(null)
    private val newlyCreatedDocId = MutableStateFlow<String?>(null)

    override fun observeState(): Flow<ScannerHomeUIState> =
        combine(
            observeDocumentsUseCase.execute(),
            searchQuery,
            isBuildingPdf,
            statusBanner,
            newlyCreatedDocId
        ) { docsResult, query, building, banner, createdId ->
            docsResult.fold(
                onSuccess = { allDocs ->
                    val filtered = if (query.isBlank()) {
                        allDocs
                    } else {
                        allDocs.filter { it.title.contains(query.trim(), ignoreCase = true) }
                    }
                    ScannerHomeUIState.Success(
                        documents = filtered,
                        searchQuery = query,
                        isBuildingPdf = building,
                        statusBanner = banner,
                        newlyCreatedDocId = createdId
                    )
                },
                onFailure = { throwable ->
                    ScannerHomeUIState.Fail(
                        message = throwable.message ?: "No pude cargar tus PDFs"
                    )
                }
            )
        }

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun onImagesSelected(uris: List<Uri>, customTitle: String? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            isBuildingPdf.value = true
            statusBanner.value = null
            val result = createPdfFromImagesUseCase.execute(
                CreatePdfFromImagesParams(imageUris = uris, title = customTitle)
            )
            isBuildingPdf.value = false
            result.fold(
                onSuccess = { doc ->
                    newlyCreatedDocId.value = doc.id
                    statusBanner.value = "Listo: \"${doc.title}\" guardado (${doc.pageCount} pág.)"
                },
                onFailure = { err ->
                    statusBanner.value = err.message ?: "Hubo un detalle al armar el PDF"
                }
            )
        }
    }

    fun onDeleteDocument(document: ScannedDocument) {
        viewModelScope.launch {
            deleteDocumentUseCase.execute(document).fold(
                onSuccess = {
                    statusBanner.value = "Quitamos \"${document.title}\" de tu lista"
                },
                onFailure = { err ->
                    statusBanner.value = err.message ?: "No se pudo borrar el documento"
                }
            )
        }
    }

    fun consumeCreatedDocNavigation() {
        newlyCreatedDocId.value = null
    }

    fun dismissBanner() {
        statusBanner.value = null
    }
}
