package com.ecosuma.app.mobile.navigation

import android.widget.Toast
import androidx.compose.ui.platform.LocalContext

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ecosuma.app.mobile.data.MobileSessionState
import com.ecosuma.app.mobile.data.MobileGoogleOperation
import com.ecosuma.app.mobile.screens.MobileGoogleForm
import com.ecosuma.app.mobile.ui.MobileGoogleViewModel
import com.ecosuma.app.mobile.ui.MobileNotificationViewModel
import com.ecosuma.app.mobile.di.MobileAppContainer
import com.ecosuma.app.mobile.domain.MobileUser
import com.ecosuma.app.mobile.screens.MobileCitizenShell
import com.ecosuma.app.mobile.screens.MobileLoginScreen
import com.ecosuma.app.mobile.screens.MobilePasswordRecoveryScreen
import com.ecosuma.app.mobile.ui.MobileCatalogViewModel
import com.ecosuma.app.mobile.ui.MobileCitizenViewModel
import com.ecosuma.app.mobile.ui.MobileFeatureViewModel
import com.ecosuma.app.mobile.ui.MobileLoginViewModel
import com.ecosuma.app.mobile.ui.MobileProfileViewModel
import com.ecosuma.app.mobile.theme.MobileAppearance
import com.ecosuma.app.mobile.ui.MobilePasswordRecoveryViewModel

internal enum class MobileSignedOutRoute { Login, PasswordRecovery, GoogleRegistration }

@Composable
internal fun MobileNavigation(
    container: MobileAppContainer,
    appearance: MobileAppearance,
    updateAppearance: (MobileAppearance) -> Unit
) {
    val activityContext = LocalContext.current
    val context = activityContext.applicationContext
    val sessionManager = container.sessionManager
    val session by sessionManager.state.collectAsStateWithLifecycle()
    val access by sessionManager.activeCredentials.collectAsStateWithLifecycle()
    val current = session
    val credentials = access
    var requestedRoute by remember(credentials != null) { mutableStateOf(MobileSignedOutRoute.Login) }
    val destination = current.signedOutDestination(requestedRoute)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // Vuelve a comprobar exp si Android retrasó la corrutina de expiración.
        sessionManager.credentialsForRequest()
        container.devices.refresh()
    }

    if (credentials != null) {
        key(credentials) {
            val citizenOwner = rememberViewModelStoreOwner()
            val citizenViewModel = viewModel(viewModelStoreOwner = citizenOwner) {
                MobileCitizenViewModel(container.citizenActivity(credentials), sessionManager, credentials)
            }
            val catalogViewModel = viewModel(viewModelStoreOwner = citizenOwner) {
                MobileCatalogViewModel(container.catalog(credentials), sessionManager, credentials)
            }
            val featureViewModel = viewModel(viewModelStoreOwner = citizenOwner) {
                MobileFeatureViewModel(
                    feature = container.feature(credentials),
                    sessionManager = sessionManager,
                    session = credentials,
                    pending = container.pendingOperations,
                    onPointsUpdated = { citizenViewModel.refresh() }
                )
            }
            val profileViewModel = viewModel(viewModelStoreOwner = citizenOwner) {
                MobileProfileViewModel(
                    container.profile(credentials), sessionManager, credentials,
                    onPasswordChanged = {
                        Toast.makeText(context, "Contraseña actualizada. Inicia sesión de nuevo.", Toast.LENGTH_LONG).show()
                    }
                )
            }
            val notificationViewModel = viewModel(viewModelStoreOwner = citizenOwner) {
                MobileNotificationViewModel(container.notices(credentials), sessionManager, credentials)
            }
            val googleViewModel = viewModel(viewModelStoreOwner = citizenOwner) { MobileGoogleViewModel(container.google) }
            val pendingOpen by container.devices.open.collectAsStateWithLifecycle()
            val incoming by container.devices.incoming.collectAsStateWithLifecycle()
            LaunchedEffect(pendingOpen) {
                pendingOpen?.let {
                    citizenViewModel.open(MobileCitizenRoute.Notice(it))
                    container.devices.consumeOpen()
                }
            }
            LaunchedEffect(incoming) {
                if (incoming > 0) notificationViewModel.refreshInbox()
            }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                notificationViewModel.refreshUnread()
            }
            MobileCitizenShell(
                user = credentials.user,
                viewModel = citizenViewModel,
                catalogViewModel = catalogViewModel,
                featureViewModel = featureViewModel,
                profileViewModel = profileViewModel,
                noticeModel = notificationViewModel,
                devices = container.devices,
                pushAllowed = container::pushAllowed,
                googleModel = googleViewModel,
                linkGoogleSession = credentials,
                appearance = appearance,
                updateAppearance = updateAppearance,
                onSignOut = {
                    container.devices.signOut(credentials)
                }
            )
        }
    } else {
        if (current is MobileSessionState.Authenticated && current.citizenOrNull() == null) {
            LaunchedEffect(sessionManager, current) {
                if (sessionManager.state.value === current) sessionManager.signOut()
            }
        }

        val googleOwner = rememberViewModelStoreOwner()
        val googleViewModel = viewModel(viewModelStoreOwner = googleOwner) { MobileGoogleViewModel(container.google) }
        val googleState by googleViewModel.state.collectAsStateWithLifecycle()
        val transfer by container.devices.transferAvailable.collectAsStateWithLifecycle()

        when (destination) {
            MobileSignedOutRoute.Login -> {
                val loginOwner = rememberViewModelStoreOwner()
                val loginViewModel = viewModel(viewModelStoreOwner = loginOwner) {
                    MobileLoginViewModel(container.loginUseCase, sessionManager)
                }
                MobileLoginScreen(
                    viewModel = loginViewModel,
                    isGoogleSignInAvailable = googleViewModel.available,
                    googleBusy = googleState.busy,
                    googleMessage = googleState.message,
                    canAttachDevice = container.devices.available && container.pushAllowed(),
                    canTransferDevice = transfer,
                    onGoogleSignIn = {
                        if (!loginViewModel.state.value.isLoading) googleViewModel.start(activityContext, MobileGoogleOperation.Login)
                    },
                    onGoogleRegister = {
                        googleViewModel.abandon()
                        requestedRoute = MobileSignedOutRoute.GoogleRegistration
                    },
                    onForgotPassword = {
                        val loginState = loginViewModel.state.value
                        if (!loginState.isLoading && !loginState.isAuthenticated) {
                            requestedRoute = MobileSignedOutRoute.PasswordRecovery
                        }
                    }
                )
            }
            MobileSignedOutRoute.GoogleRegistration -> {
                MobileGoogleForm(googleViewModel, onCancel = {
                    googleViewModel.abandon()
                    requestedRoute = MobileSignedOutRoute.Login
                })
            }
            MobileSignedOutRoute.PasswordRecovery -> {
                val recoveryOwner = rememberViewModelStoreOwner()
                val recoveryViewModel = viewModel(viewModelStoreOwner = recoveryOwner) {
                    MobilePasswordRecoveryViewModel(container.passwordRecoveryUseCase, container.passwordRecoveryTimer)
                }
                DisposableEffect(recoveryViewModel) {
                    onDispose { recoveryViewModel.abandon() }
                }
                MobilePasswordRecoveryScreen(
                    viewModel = recoveryViewModel,
                    onReturnToLogin = {
                        recoveryViewModel.abandon()
                        requestedRoute = MobileSignedOutRoute.Login
                    }
                )
            }
            null -> Unit
        }
    }
}

internal fun MobileSessionState.signedOutDestination(requested: MobileSignedOutRoute): MobileSignedOutRoute? =
    requested.takeIf { citizenOrNull() == null }

internal fun MobileSessionState.citizenOrNull(): MobileUser? =
    (this as? MobileSessionState.Authenticated)?.user?.takeIf { it.isCiudadano }
