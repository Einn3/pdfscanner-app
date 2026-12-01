package com.mobiledevpro.pdf.detail.view.state

import android.graphics.Bitmap
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.ui.state.UIState

sealed interface PdfDetailUIState : UIState {
    data object Loading : PdfDetailUIState

    data class Success(
        val document: ScannedDocument,
        val pages: List<Bitmap>,
        val isLoadingPages: Boolean = true,
        val statusMessage: String? = null
    ) : PdfDetailUIState

    data class Fail(
        val message: String
    ) : PdfDetailUIState
}
