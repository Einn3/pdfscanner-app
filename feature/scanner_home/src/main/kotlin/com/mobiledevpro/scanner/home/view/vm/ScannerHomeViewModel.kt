package com.mobiledevpro.scanner.home.view.vm

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.scanner.home.data.PdfBuilderEngine
import com.mobiledevpro.scanner.home.domain.model.DocumentQuad
import com.mobiledevpro.scanner.home.domain.model.GalleryPageDraft
import com.mobiledevpro.scanner.home.domain.usecase.CreatePdfFromImagesParams
import com.mobiledevpro.scanner.home.domain.usecase.CreatePdfFromImagesUseCase
import com.mobiledevpro.scanner.home.domain.usecase.DeleteDocumentUseCase
import com.mobiledevpro.scanner.home.domain.usecase.ObserveDocumentsUseCase
import com.mobiledevpro.scanner.home.view.state.ScannerHomeUIState
import com.mobiledevpro.ui.vm.BaseViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class GalleryEditorState(
    val isDetecting: Boolean = false,
    val drafts: List<GalleryPageDraft> = emptyList(),
    val activeIndex: Int = 0
)

class ScannerHomeViewModel(
    private val observeDocumentsUseCase: ObserveDocumentsUseCase,
    private val createPdfFromImagesUseCase: CreatePdfFromImagesUseCase,
    private val deleteDocumentUseCase: DeleteDocumentUseCase,
    private val pdfBuilderEngine: PdfBuilderEngine
) : BaseViewModel<ScannerHomeUIState>() {

    override val initialState: ScannerHomeUIState = ScannerHomeUIState.Loading

    private val searchQuery = MutableStateFlow("")
    private val isBuildingPdf = MutableStateFlow(false)
    private val statusBanner = MutableStateFlow<String?>(null)
    private val newlyCreatedDocId = MutableStateFlow<String?>(null)
    private val galleryEditorState = MutableStateFlow(GalleryEditorState())

    override fun observeState(): Flow<ScannerHomeUIState> =
        combine(
            observeDocumentsUseCase.execute(),
            searchQuery,
            isBuildingPdf,
            galleryEditorState,
            combine(statusBanner, newlyCreatedDocId) { banner, createdId -> banner to createdId }
        ) { docsResult, query, building, editor, (banner, createdId) ->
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
                        isDetectingQuads = editor.isDetecting,
                        galleryDrafts = editor.drafts,
                        activeDraftIndex = editor.activeIndex.coerceIn(
                            0,
                            (editor.drafts.size - 1).coerceAtLeast(0)
                        ),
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

    fun onGalleryImagesPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            statusBanner.value = null
            galleryEditorState.value = GalleryEditorState(isDetecting = true)
            val detectedDrafts = uris.map { uri ->
                val quad = runCatching { pdfBuilderEngine.detectDocumentQuad(uri) }
                    .getOrDefault(DocumentQuad.DefaultInset)
                GalleryPageDraft(uri = uri, quad = quad, rotationDegrees = 0)
            }
            galleryEditorState.value = GalleryEditorState(
                isDetecting = false,
                drafts = detectedDrafts,
                activeIndex = 0
            )
        }
    }

    fun onSelectDraftPage(index: Int) {
        galleryEditorState.update { state ->
            if (index in state.drafts.indices) {
                state.copy(activeIndex = index)
            } else {
                state
            }
        }
    }

    fun onUpdateActiveDraftQuad(quad: DocumentQuad) {
        galleryEditorState.update { state ->
            val idx = state.activeIndex
            if (idx !in state.drafts.indices) return@update state
            val updated = state.drafts.toMutableList()
            updated[idx] = updated[idx].copy(quad = quad)
            state.copy(drafts = updated)
        }
    }

    fun onResetActiveDraftQuadToAuto() {
        val state = galleryEditorState.value
        val idx = state.activeIndex
        val draft = state.drafts.getOrNull(idx) ?: return
        viewModelScope.launch {
            var autoQuad = runCatching { pdfBuilderEngine.detectDocumentQuad(draft.uri) }
                .getOrDefault(DocumentQuad.DefaultInset)
            val steps = (((draft.rotationDegrees % 360) + 360) % 360) / 90
            repeat(steps) {
                autoQuad = autoQuad.rotate90Clockwise()
            }
            galleryEditorState.update { current ->
                if (idx !in current.drafts.indices) return@update current
                val updated = current.drafts.toMutableList()
                updated[idx] = updated[idx].copy(quad = autoQuad)
                current.copy(drafts = updated)
            }
        }
    }

    fun onSetActiveDraftQuadFull() {
        onUpdateActiveDraftQuad(DocumentQuad.Full)
    }

    fun onRotateActiveDraftClockwise() {
        galleryEditorState.update { state ->
            val idx = state.activeIndex
            if (idx !in state.drafts.indices) return@update state
            val currentDraft = state.drafts[idx]
            val updated = state.drafts.toMutableList()
            updated[idx] = currentDraft.copy(
                quad = currentDraft.quad.rotate90Clockwise(),
                rotationDegrees = (currentDraft.rotationDegrees + 90) % 360
            )
            state.copy(drafts = updated)
        }
    }

    fun onCancelGalleryEditor() {
        galleryEditorState.value = GalleryEditorState()
    }

    fun onConfirmGalleryDrafts(customTitle: String? = null) {
        val draftsToBuild = galleryEditorState.value.drafts
        if (draftsToBuild.isEmpty()) return
        galleryEditorState.value = GalleryEditorState()
        viewModelScope.launch {
            isBuildingPdf.value = true
            statusBanner.value = null
            val result = createPdfFromImagesUseCase.execute(
                CreatePdfFromImagesParams(drafts = draftsToBuild, title = customTitle)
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

    suspend fun loadPreviewBitmap(uri: Uri): Bitmap? =
        pdfBuilderEngine.loadPreviewBitmap(uri, maxDimension = 1280)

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
