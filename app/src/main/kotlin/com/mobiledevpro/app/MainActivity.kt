package com.mobiledevpro.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mobiledevpro.analytics.ImplAnalytics
import com.mobiledevpro.app.di.mainModule
import com.mobiledevpro.app.ui.MainApp
import com.mobiledevpro.di.koinScope
import com.mobiledevpro.main.view.state.MainUIState
import com.mobiledevpro.main.view.vm.MainViewModel
import com.mobiledevpro.ui.compositionlocal.LocalAnalytics
import com.mobiledevpro.ui.theme.AppTheme
import org.koin.core.component.KoinComponent
import org.koin.core.context.loadKoinModules

class MainActivity : ComponentActivity(), KoinComponent {

    private val viewModel: MainViewModel by koinScope<MainActivity>().inject()

    init {
        loadKoinModules(mainModule)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            val darkMode by rememberUpdatedState(
                newValue = if (uiState is MainUIState.Success) {
                    (uiState as MainUIState.Success).settings.darkMode
                } else false
            )

            AppTheme(darkTheme = darkMode) {
                CompositionLocalProvider(LocalAnalytics provides ImplAnalytics()) {
                    MainApp()
                }
            }
        }
    }
}
