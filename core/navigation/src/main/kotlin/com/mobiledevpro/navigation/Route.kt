package com.mobiledevpro.navigation

const val navigationRouteScannerHome = "scanner_home"
const val navigationRoutePdfDetail = "pdf_detail/{docId}"

sealed class Screen(
    val route: String,
    var routePath: String? = null,
    var popUpToScreen: Screen? = null,
    var clearBackStack: Boolean = false,
    val restoreState: Boolean = true
) {
    fun withClearBackStack() = apply { clearBackStack = true }

    fun routeWith(path: String) = apply {
        routePath = path
    }

    fun popUpTo(screen: Screen) = apply {
        popUpToScreen = screen
    }

    object ScannerHome : Screen(navigationRouteScannerHome)

    object PdfDetail : Screen(navigationRoutePdfDetail) {
        const val ARG_DOC_ID = "docId"
        fun createRoute(docId: String): String = "pdf_detail/$docId"
    }
}
