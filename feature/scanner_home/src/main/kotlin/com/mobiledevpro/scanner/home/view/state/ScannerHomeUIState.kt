package com.mobiledevpro.scanner.home.view.state

import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.ui.state.UIState

sealed interface ScannerHomeUIState : UIState {
    data object Loading : ScannerHomeUIState

    data class Success(
        val documents: List<ScannedDocument>,
        val searchQuery: String = "",
        val isBuildingPdf: Boolean = false,
        val statusBanner: String? = null,
        val newlyCreatedDocId: String? = null
    ) : ScannerHomeUIState

    data class Fail(
        val message: String
    ) : ScannerHomeUIState
}
