package com.mobiledevpro.pdf.detail.view.vm

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.pdf.detail.domain.usecase.ObserveDocumentByIdUseCase
import com.mobiledevpro.pdf.detail.domain.usecase.RenameDocumentParams
import com.mobiledevpro.pdf.detail.domain.usecase.RenameDocumentUseCase
import com.mobiledevpro.pdf.detail.view.state.PdfDetailUIState
import com.mobiledevpro.ui.vm.BaseViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

class PdfDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val observeDocumentByIdUseCase: ObserveDocumentByIdUseCase,
    private val renameDocumentUseCase: RenameDocumentUseCase
) : BaseViewModel<PdfDetailUIState>() {

    private val docId: String = savedStateHandle.get<String>("docId").orEmpty()

    override val initialState: PdfDetailUIState = PdfDetailUIState.Loading

    private val statusMessage = MutableStateFlow<String?>(null)
    private var lastRenderedPath: String? = null
    private var cachedPages: List<Bitmap> = emptyList()

    override fun observeState(): Flow<PdfDetailUIState> {
        if (docId.isBlank()) {
            return flowOf(PdfDetailUIState.Fail("No encontré este documento"))
        }

        val pagesFlow: Flow<List<Bitmap>> = observeDocumentByIdUseCase.execute(docId)
            .map { result -> result.getOrNull() }
            .flatMapLatest { doc ->
                if (doc == null) {
                    flowOf(emptyList())
                } else if (doc.pdfPath == lastRenderedPath && cachedPages.isNotEmpty()) {
                    flowOf(cachedPages)
                } else {
                    flowOf(renderAllPages(doc.pdfPath))
                        .map { rendered ->
                            lastRenderedPath = doc.pdfPath
                            cachedPages = rendered
                            rendered
                        }
                        .flowOn(Dispatchers.IO)
                }
            }

        return combine(
            observeDocumentByIdUseCase.execute(docId),
            pagesFlow,
            statusMessage
        ) { docResult, pages, banner ->
            docResult.fold(
                onSuccess = { doc ->
                    if (doc == null) {
                        PdfDetailUIState.Fail("El documento ya no existe")
                    } else {
                        PdfDetailUIState.Success(
                            document = doc,
                            pages = pages,
                            isLoadingPages = false,
                            statusMessage = banner
                        )
                    }
                },
                onFailure = { err ->
                    PdfDetailUIState.Fail(err.message ?: "Error al abrir el PDF")
                }
            )
        }
    }

    fun renameDocument(newTitle: String) {
        if (docId.isBlank() || newTitle.isBlank()) return
        viewModelScope.launch {
            renameDocumentUseCase.execute(RenameDocumentParams(docId, newTitle)).fold(
                onSuccess = {
                    statusMessage.value = "Nombre actualizado"
                },
                onFailure = { err ->
                    statusMessage.value = err.message ?: "No se pudo renombrar"
                }
            )
        }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    private fun renderAllPages(pdfPath: String): List<Bitmap> {
        val file = File(pdfPath)
        if (!file.exists()) return emptyList()

        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        val result = mutableListOf<Bitmap>()

        return try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val maxPages = minOf(renderer.pageCount, 40)

            for (i in 0 until maxPages) {
                val page = renderer.openPage(i)
                try {
                    val targetW = 900
                    val targetH = (targetW * (page.height.toFloat() / page.width.coerceAtLeast(1)))
                        .toInt()
                        .coerceIn(400, 1400)
                    val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    result.add(bitmap)
                } finally {
                    page.close()
                }
            }
            result
        } catch (_: Exception) {
            result
        } finally {
            renderer?.close()
            pfd?.close()
        }
    }
}
