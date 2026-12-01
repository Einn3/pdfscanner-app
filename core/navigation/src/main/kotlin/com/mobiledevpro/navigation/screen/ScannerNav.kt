package com.mobiledevpro.navigation.screen

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.mobiledevpro.di.rememberNavViewModel
import com.mobiledevpro.navigation.Screen
import com.mobiledevpro.pdf.detail.di.featurePdfDetailModule
import com.mobiledevpro.pdf.detail.view.PdfDetailScreen
import com.mobiledevpro.pdf.detail.view.vm.PdfDetailViewModel
import com.mobiledevpro.scanner.home.di.featureScannerHomeModule
import com.mobiledevpro.scanner.home.view.ScannerHomeScreen
import com.mobiledevpro.scanner.home.view.vm.ScannerHomeViewModel
import com.mobiledevpro.ui.compositionlocal.LocalAnalytics
import com.mobiledevpro.ui.ext.findActivity

fun NavGraphBuilder.scannerHomeScreen(
    onOpenDocument: (String) -> Unit
) {
    composable(route = Screen.ScannerHome.route) {
        val context = LocalContext.current
        val analytics = LocalAnalytics.current
        val viewModel = rememberNavViewModel<ScannerHomeViewModel> {
            listOf(featureScannerHomeModule)
        }

        LaunchedEffect(Unit) {
            analytics.trackScreen("ScannerHomeScreen", context.findActivity())
        }

        ScannerHomeScreen(
            viewModel = viewModel,
            onOpenDocument = onOpenDocument
        )
    }
}

fun NavGraphBuilder.pdfDetailScreen(
    onNavigateBack: () -> Unit
) {
    composable(
        route = Screen.PdfDetail.route,
        arguments = listOf(
            navArgument(Screen.PdfDetail.ARG_DOC_ID) { type = NavType.StringType }
        )
    ) {
        val context = LocalContext.current
        val analytics = LocalAnalytics.current
        val viewModel = rememberNavViewModel<PdfDetailViewModel> {
            listOf(featurePdfDetailModule)
        }

        LaunchedEffect(Unit) {
            analytics.trackScreen("PdfDetailScreen", context.findActivity())
        }

        PdfDetailScreen(
            viewModel = viewModel,
            onNavigateBack = onNavigateBack
        )
    }
}
