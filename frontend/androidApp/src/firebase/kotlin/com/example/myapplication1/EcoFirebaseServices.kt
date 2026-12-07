package com.example.myapplication1

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.ecosuma.app.mobile.MobileAndroidServices
import com.ecosuma.app.mobile.MobileGoogleCredential
import com.ecosuma.app.mobile.MobilePushEvents
import com.google.android.gms.tasks.Task
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun mobileAndroidServices(context: Context): MobileAndroidServices = EcoFirebaseServices(context.applicationContext)

private class EcoFirebaseServices(private val appContext: Context) : MobileAndroidServices {
    private val defaultApp get() = FirebaseApp.getApps(appContext).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
    private val clientId: String?
        get() {
            val resource = appContext.resources.getIdentifier("default_web_client_id", "string", appContext.packageName)
            return if (resource == 0) null else appContext.getString(resource).takeIf(String::isNotBlank)
        }

    override val googleAvailable get() = defaultApp != null && clientId != null
    override val messagingAvailable get() = defaultApp != null

    override suspend fun authenticateGoogle(context: Context): MobileGoogleCredential = authMutex.withLock {
        val app = defaultApp ?: return MobileGoogleCredential.Unavailable
        val client = clientId ?: return MobileGoogleCredential.Unavailable
        val auth = FirebaseAuth.getInstance(app)
        auth.signOut()
        try {
            val option = GetSignInWithGoogleOption.Builder(client).build()
            val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
            val credential = CredentialManager.create(context).getCredential(context, request).credential
            if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                return MobileGoogleCredential.Rejected
            }
            val google = GoogleIdTokenCredential.createFrom(credential.data)
            val result = withContext(NonCancellable) {
                auth.signInWithCredential(GoogleAuthProvider.getCredential(google.idToken, null)).awaitResult()
            }
            val token = result.user?.getIdToken(true)?.awaitResult()?.token
            return if (token.isNullOrBlank()) MobileGoogleCredential.Rejected
                else MobileGoogleCredential.FirebaseIdToken(token)
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            MobileGoogleCredential.Canceled
        } catch (_: FirebaseNetworkException) {
            MobileGoogleCredential.Connection
        } catch (_: Exception) {
            MobileGoogleCredential.Rejected
        } finally {
            auth.signOut()
        }
    }

    override suspend fun clearGoogle() {
        authMutex.withLock {
            defaultApp?.let { FirebaseAuth.getInstance(it).signOut() }
            if (googleAvailable) CredentialManager.create(appContext).clearCredentialState(ClearCredentialStateRequest())
        }
    }

    override suspend fun messagingToken(): String? =
        if (messagingAvailable) FirebaseMessaging.getInstance().token.awaitResult() else null

    companion object { private val authMutex = Mutex() }
}

class EcoFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) = MobilePushEvents.onToken(token)

    override fun onMessageReceived(message: RemoteMessage) {
        message.data[MobilePushEvents.PUBLIC_ID]?.let(MobilePushEvents::onDelivery)
    }
}

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        when {
            task.isCanceled -> continuation.cancel()
            task.isSuccessful -> continuation.resume(task.result)
            else -> continuation.resumeWithException(task.exception ?: IllegalStateException("Firebase task failed"))
        }
    }
}
