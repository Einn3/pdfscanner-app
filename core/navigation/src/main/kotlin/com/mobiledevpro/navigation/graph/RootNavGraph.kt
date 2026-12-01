package com.mobiledevpro.navigation.graph

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import com.mobiledevpro.navigation.Screen
import com.mobiledevpro.navigation.screen.pdfDetailScreen
import com.mobiledevpro.navigation.screen.scannerHomeScreen

@Composable
fun RootNavGraph(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    startDestination: Screen = Screen.ScannerHome
) {
    NavHost(
        navController = navController,
        route = "root_host",
        startDestination = Screen.ScannerHome.route,
        modifier = modifier
    ) {
        scannerHomeScreen(
            onOpenDocument = { docId ->
                navController.navigate(Screen.PdfDetail.createRoute(docId))
            }
        )

        pdfDetailScreen(
            onNavigateBack = {
                navController.navigateUp()
            }
        )
    }
}
