package com.ecosuma.app.mobile

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosuma.app.mobile.theme.MobileAppearanceStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ecosuma.app.mobile.di.MobileAppContainer
import com.ecosuma.app.mobile.navigation.MobileNavigation
import com.ecosuma.app.mobile.theme.MobileTheme

/** Punto de entrada exclusivo de EcoSuma Android. */
@Composable
fun MobileApp(
    services: MobileAndroidServices = MobileAndroidServices.Unconfigured,
    notificationActivity: Class<out Activity>? = null
) {
    val context = LocalContext.current.applicationContext
    val dependencies = viewModel { MobileAppDependencies(MobileAppContainer(context, services, notificationActivity), MobileAppearanceStore(context)) }
    val appearance by dependencies.appearance.state.collectAsStateWithLifecycle()
    MobileTheme(appearance.mode, appearance.accent, appearance.textSize) {
        MobileNavigation(dependencies.container, appearance, dependencies.appearance::update)
    }
}

private class MobileAppDependencies(
    val container: MobileAppContainer,
    val appearance: MobileAppearanceStore
) : ViewModel(container)
