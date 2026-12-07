package com.ecosuma.app.mobile

import android.content.Context
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

interface MobileAndroidServices {
    val googleAvailable: Boolean
    val messagingAvailable: Boolean
    suspend fun authenticateGoogle(context: Context): MobileGoogleCredential
    suspend fun clearGoogle()
    suspend fun messagingToken(): String?

    companion object {
        val Unconfigured: MobileAndroidServices = object : MobileAndroidServices {
            override val googleAvailable = false
            override val messagingAvailable = false
            override suspend fun authenticateGoogle(context: Context) = MobileGoogleCredential.Unavailable
            override suspend fun clearGoogle() = Unit
            override suspend fun messagingToken(): String? = null
        }
    }
}

sealed interface MobileGoogleCredential {
    class FirebaseIdToken(internal val value: String) : MobileGoogleCredential
    data object Canceled : MobileGoogleCredential
    data object Unavailable : MobileGoogleCredential
    data object Connection : MobileGoogleCredential
    data object Rejected : MobileGoogleCredential
}

object MobilePushEvents {
    private val events = MutableSharedFlow<Event>(extraBufferCapacity = 32)
    internal val stream = events.asSharedFlow()
    internal sealed interface Event {
        class Token(val value: String) : Event
        class Delivery(val publicId: String) : Event
        class Open(val publicId: String) : Event
    }
    fun onToken(value: String) { events.tryEmit(Event.Token(value)) }
    fun onDelivery(publicId: String) { events.tryEmit(Event.Delivery(publicId)) }
    fun onOpen(publicId: String) { events.tryEmit(Event.Open(publicId)) }
    const val OPEN_ACTION = "com.ecosuma.app.OPEN_NOTIFICATION"
    const val PUBLIC_ID = "idPublico"
}
