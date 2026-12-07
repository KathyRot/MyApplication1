package com.ecosuma.app.mobile.di

import android.app.Activity
import android.content.Context
import com.ecosuma.app.mobile.MobileAndroidServices
import com.ecosuma.app.mobile.data.AndroidMobilePushPublisher
import com.ecosuma.app.mobile.data.MobileDeviceCoordinator
import com.ecosuma.app.mobile.data.MobileGoogleApi
import com.ecosuma.app.mobile.data.MobileGoogleUseCase
import com.ecosuma.app.mobile.data.MobileInstallationStore
import com.ecosuma.app.mobile.data.MobileNoticeTransport
import com.ecosuma.app.mobile.data.MobileNotificationApi
import com.ecosuma.app.mobile.data.MobileNotificationRepository
import com.ecosuma.app.mobile.domain.MobileNotificationUseCase
import com.ecosuma.app.mobile.data.MobilePendingOperations

import com.ecosuma.app.mobile.data.MobileAuthApi
import com.ecosuma.app.mobile.data.MobileAuthRepository
import com.ecosuma.app.mobile.data.MobileCatalogApi
import com.ecosuma.app.mobile.data.MobileCatalogRepository
import com.ecosuma.app.mobile.data.MobileCitizenApi
import com.ecosuma.app.mobile.data.MobileCitizenRepository
import com.ecosuma.app.mobile.data.MobileFeatureApi
import com.ecosuma.app.mobile.data.MobileFeatureRepository
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryApi
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryRepository
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.MobileProfileApi
import com.ecosuma.app.mobile.data.MobileProfileRepository
import com.ecosuma.app.mobile.domain.MobileProfileUseCase
import com.ecosuma.app.mobile.domain.MobileCatalogUseCase
import com.ecosuma.app.mobile.domain.MobileCitizenActivityUseCase
import com.ecosuma.app.mobile.domain.MobileFeatureUseCase
import com.ecosuma.app.mobile.domain.MobileLoginUseCase
import com.ecosuma.app.mobile.domain.MobilePasswordRecoveryUseCase
import com.ecosuma.app.mobile.ui.MobilePasswordRecoveryTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Dependencias asociadas al propietario de MobileApp. */
internal class MobileAppContainer(
    context: Context, services: MobileAndroidServices = MobileAndroidServices.Unconfigured,
    notificationActivity: Class<out Activity>? = null
) : AutoCloseable {
    val pendingOperations = MobilePendingOperations.forApplication(context)
    private val authApi = MobileAuthApi()
    private val recoveryApi = MobilePasswordRecoveryApi()
    private val citizenApi = MobileCitizenApi()
    private val catalogApi = MobileCatalogApi()
    private val featureApi = MobileFeatureApi()
    private val profileApi = MobileProfileApi()
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val sessionManager = MobileSessionManager(sessionScope)
    private val citizenRepository = MobileCitizenRepository(citizenApi, sessionManager)
    private val catalogRepository = MobileCatalogRepository(catalogApi, sessionManager)
    private val featureRepository = MobileFeatureRepository(featureApi, sessionManager)
    private val profileRepository = MobileProfileRepository(profileApi, sessionManager)
    private val notificationTransport = MobileNoticeTransport()
    private val notificationRepository = MobileNotificationRepository(MobileNotificationApi(notificationTransport), sessionManager)
    private val publisher = AndroidMobilePushPublisher(context, notificationActivity)
    val devices = MobileDeviceCoordinator(services, MobileInstallationStore.forApp(context), notificationRepository,
        sessionManager, sessionScope, publisher::allowed, publisher)
    val google = MobileGoogleUseCase(services, MobileGoogleApi(notificationTransport), sessionManager)
    val loginUseCase = MobileLoginUseCase(MobileAuthRepository(authApi), sessionManager, devices::prepareLogin)
    fun pushAllowed() = publisher.allowed()

    fun notices(session: MobileSessionManager.Credentials) =
        MobileNotificationUseCase(notificationRepository, session)
    val passwordRecoveryUseCase = MobilePasswordRecoveryUseCase(MobilePasswordRecoveryRepository(recoveryApi))
    val passwordRecoveryTimer = MobilePasswordRecoveryTimer()

    fun citizenActivity(session: MobileSessionManager.Credentials) =
        MobileCitizenActivityUseCase(citizenRepository, session)

    fun catalog(session: MobileSessionManager.Credentials) =
        MobileCatalogUseCase(catalogRepository, session)

    fun feature(session: MobileSessionManager.Credentials) =
        MobileFeatureUseCase(featureRepository, session)

    fun profile(session: MobileSessionManager.Credentials) = MobileProfileUseCase(profileRepository, session)

    override fun close() {
        sessionManager.signOut()
        sessionScope.cancel()
        authApi.close()
        recoveryApi.close()
        citizenApi.close()
        catalogApi.close()
        featureApi.close()
        profileApi.close()
        notificationTransport.close()
        publisher.clear()
    }
}
