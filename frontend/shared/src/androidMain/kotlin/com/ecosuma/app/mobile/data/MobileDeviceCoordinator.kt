package com.ecosuma.app.mobile.data

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.ecosuma.app.mobile.MobileAndroidServices
import com.ecosuma.app.mobile.MobilePushEvents
import com.ecosuma.app.mobile.domain.MobileNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class MobileDeviceCoordinator(
    private val services: MobileAndroidServices,
    private val store: MobileInstallationStore,
    private val repository: MobileNotificationRepository,
    private val sessions: MobileSessionManager,
    private val scope: CoroutineScope,
    private val permission: () -> Boolean,
    private val push: MobilePushPublisher
) {
    private val storage = Mutex()
    private var local: MobileInstallation? = null
    private var refreshedToken: String? = null
    private var signingOut: MobileSessionManager.Credentials? = null
    private var syncedSession: MobileSessionManager.Credentials? = null
    private var pushGeneration = 0
    private val shown = LinkedHashSet<String>()
    private val receiving = mutableSetOf<String>()
    private val mutableOpen = MutableStateFlow<String?>(null)
    val open = mutableOpen.asStateFlow()
    private val mutableStatus = MutableStateFlow<String?>(null)
    val status = mutableStatus.asStateFlow()
    private val mutableTransfer = MutableStateFlow(false)
    val transferAvailable = mutableTransfer.asStateFlow()
    private val mutableIncoming = MutableStateFlow(0L)
    val incoming = mutableIncoming.asStateFlow()
    val available get() = services.messagingAvailable

    init {
        scope.launch {
            sessions.activeCredentials.collect { session ->
                clearPush()
                syncedSession = null
                mutableStatus.value = null
                signingOut = null
                if (session == null) scope.launch {
                    safely { services.clearGoogle() }
                    if (available) storage.withLock {
                        if (sessions.credentialsForRequest() == null) mutableTransfer.value = load()?.binding != null
                    }
                } else scope.launch { sync(session, fromLogin = true) }
            }
        }
        scope.launch {
            MobilePushEvents.stream.collect { event ->
                when (event) {
                    is MobilePushEvents.Event.Token -> if (validFcmToken(event.value)) {
                        refreshedToken = event.value
                        refresh()
                    }
                    is MobilePushEvents.Event.Delivery -> receive(event.publicId)
                    is MobilePushEvents.Event.Open -> openNotice(event.publicId)
                }
            }
        }
    }

    suspend fun prepareLogin(transfer: Boolean): MobileInstallationRequest? {
        if (!available || !permission()) return null
        val token = token() ?: return null
        return storage.withLock {
            val installation = load() ?: return@withLock null
            if (installation.binding != null && !transfer) return@withLock null
            installation.request(token, transfer)
        }
    }

    fun refresh() {
        val session = sessions.credentialsForRequest() ?: return
        scope.launch { sync(session) }
    }

    fun consumeOpen() { mutableOpen.value = null }

    fun signOut(session: MobileSessionManager.Credentials) {
        if (sessions.credentialsForRequest() !== session) return
        signingOut = session
        if (available) scope.launch(start = CoroutineStart.UNDISPATCHED) {
            storage.withLock {
                val installation = load() ?: return@withLock
                val active = sessions.credentialsForRequest()
                if ((active != null && active !== session) || !sessions.isUnexpired(session)) return@withLock
                val stored = installation.binding?.takeIf { it.owner == session.user.id }
                val observed = session.inlineBinding()
                val latest = if (observed != null && (stored == null || stored.id != observed.id ||
                        stored.version < observed.version)
                ) installation.withBinding(observed) else installation
                val binding = latest.binding?.takeIf { it.owner == session.user.id } ?: return@withLock
                val result = withTimeoutOrNull(3_000) {
                    repository.unlink(session, binding.id, MobileUnlinkDeviceRequest(latest.credential, binding.version))
                }
                if (result is MobileCitizenResult.Success) {
                    persist(latest.withBinding(null))
                } else if (latest !== installation) {
                    persist(latest)
                }
            }
        }
        clearPush()
        sessions.invalidateIfCurrent(session)
    }

    private fun MobileSessionManager.Credentials.inlineBinding(): MobileStoredBinding? {
        val binding = deviceBinding?.takeIf(MobileDeviceBindingDto::valid) ?: return null
        val token = deviceToken ?: return null
        return MobileStoredBinding(user.id, binding.idDispositivo, binding.versionVinculacion, token)
    }

    private suspend fun sync(session: MobileSessionManager.Credentials, fromLogin: Boolean = false) {
        if (!available) return
        storage.withLock {
            if (!repository.current(session) || signingOut === session) return@withLock
            var installation = load() ?: run {
                mutableStatus.value = "No se pudo acceder a la identidad de instalación."
                return@withLock
            }
            val inline = session.inlineBinding().takeIf { fromLogin && syncedSession !== session }
            if (inline != null) {
                installation = installation.withBinding(inline)
                if (!persist(installation)) return@withLock
                if (repository.current(session)) syncedSession = session
            }
            if (!permission()) return@withLock
            val desired = token() ?: run {
                mutableStatus.value = "No se pudo obtener el token de avisos."
                return@withLock
            }
            if (!repository.current(session) || signingOut === session) return@withLock
            val binding = installation.binding
            if (binding != null && binding.owner != session.user.id) {
                mutableStatus.value = "Para trasladar los avisos, inicia sesión con contraseña y confirma el cambio de cuenta."
                return@withLock
            }
            if (binding?.token == desired && syncedSession === session) return@withLock
            val result = if (binding == null || binding.token == desired) {
                repository.register(session, installation.request(desired, false))
            } else {
                val rotated = repository.rotate(
                    session, binding.id, MobileRotateDeviceRequest(installation.credential, binding.version, desired)
                )
                if (rotated == MobileCitizenResult.Failure.Conflict && repository.current(session) && signingOut !== session) {
                    // A rotation can commit even if its response never reached the app.
                    repository.register(session, installation.request(desired, false))
                } else rotated
            }
            if (result is MobileCitizenResult.Success) {
                val update = result.value
                // A completed write can still need unlinking after the local session ends.
                val saved = persist(installation.withBinding(MobileStoredBinding(
                    session.user.id, update.idDispositivo, update.versionVinculacion, desired
                )))
                if (saved && repository.current(session) && signingOut !== session) {
                    syncedSession = session
                    mutableStatus.value = null
                }
            } else if (repository.current(session) && signingOut !== session) {
                mutableStatus.value = if (result == MobileCitizenResult.Failure.Conflict) {
                    "La versión de la vinculación cambió en el servidor."
                } else "No se pudo sincronizar este dispositivo."
            }
        }
    }

    private fun openNotice(raw: String) {
        val id = noticeUuid(raw) ?: return
        val session = sessions.credentialsForRequest()?.takeUnless { it === signingOut } ?: return
        val generation = pushGeneration
        scope.launch {
            val result = repository.detail(session, id)
            if (result is MobileCitizenResult.Success && repository.current(session) && generation == pushGeneration) {
                mutableOpen.value = id
            }
        }
    }

    private fun receive(raw: String) {
        val id = noticeUuid(raw) ?: return
        val session = sessions.credentialsForRequest()?.takeUnless { it === signingOut } ?: return
        val generation = pushGeneration
        if (id in shown || !receiving.add(id)) return
        scope.launch {
            try {
                val result = repository.detail(session, id)
                if (result is MobileCitizenResult.Success && repository.current(session) && generation == pushGeneration) {
                    shown.add(id)
                    if (shown.size > 200) shown.remove(shown.first())
                    mutableIncoming.value++
                    if (permission() && result.value.readAt == null && result.value.type != "NUEVO_INICIO_SESION") {
                        push.post(result.value)
                    }
                }
            } finally {
                if (generation == pushGeneration) receiving.remove(id)
            }
        }
    }

    private fun clearPush() {
        pushGeneration++
        push.clear()
        shown.clear()
        receiving.clear()
        mutableOpen.value = null
        mutableIncoming.value = 0L
    }

    private suspend fun load() =
        local ?: safely { withContext(Dispatchers.IO) { store.load() } }?.also { local = it }

    private suspend fun persist(installation: MobileInstallation): Boolean {
        local = installation
        val saved = safely { withContext(Dispatchers.IO) { store.save(installation) }; true } == true
        if (!saved) mutableStatus.value = "No se pudo conservar la vinculación."
        return saved
    }

    private suspend fun token() =
        refreshedToken ?: withTimeoutOrNull(4_000) { safely { services.messagingToken() } }?.takeIf(::validFcmToken)

    private suspend fun <T> safely(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

internal interface MobilePushPublisher {
    fun post(notice: MobileNotice): Boolean
    fun clear()
}

internal class AndroidMobilePushPublisher(private val context: Context, private val activity: Class<out Activity>?) :
    MobilePushPublisher {
    private val manager by lazy { context.getSystemService(NotificationManager::class.java) }

    fun allowed(): Boolean {
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannels(channels.values.distinctBy { it.first }.map { (id, name) ->
                NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { lockscreenVisibility = Notification.VISIBILITY_SECRET }
            })
        }
        return manager.areNotificationsEnabled() && (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }

    override fun post(notice: MobileNotice): Boolean {
        val target = activity ?: return false
        if (!allowed()) return false
        val channel = channels[notice.module] ?: channels.getValue("informacion")
        val intent = Intent(context, target).apply {
            action = MobilePushEvents.OPEN_ACTION
            data = Uri.parse("ecosuma://notification/${notice.publicId}")
            putExtra(MobilePushEvents.PUBLIC_ID, notice.publicId)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(context, channel.first)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        return try {
            manager.notify(notice.publicId, 1, builder
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("EcoSuma")
                .setContentText("Tienes un aviso. Abre EcoSuma para consultarlo.")
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build())
            true
        } catch (_: SecurityException) { false }
    }

    override fun clear() = manager.cancelAll()

    private companion object {
        val channels = mapOf(
            "historial" to ("ecosuma_reciclaje" to "Reciclaje y EcoPuntos"),
            "inicio" to ("ecosuma_reciclaje" to "Reciclaje y EcoPuntos"),
            "beneficios" to ("ecosuma_beneficios" to "Beneficios y canjes"),
            "centros_acopio" to ("ecosuma_centros" to "Centros y materiales"),
            "materiales" to ("ecosuma_centros" to "Centros y materiales"),
            "talleres" to ("ecosuma_eventos" to "Talleres y campañas"),
            "campanas" to ("ecosuma_eventos" to "Talleres y campañas"),
            "perfil" to ("ecosuma_seguridad" to "Seguridad"),
            "informacion" to ("ecosuma_general" to "Información general")
        )
    }
}
