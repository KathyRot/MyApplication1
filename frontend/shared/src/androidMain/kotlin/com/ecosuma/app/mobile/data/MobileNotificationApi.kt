package com.ecosuma.app.mobile.data

import com.ecosuma.app.BASE_URL
import com.ecosuma.app.mobile.domain.AnnouncementCursor
import com.ecosuma.app.mobile.domain.MOBILE_NOTICE_PAGE_SIZE
import com.ecosuma.app.mobile.domain.NoticeCursor
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal class MobileNoticeTransport(
    private val send: suspend (HttpRequestBuilder) -> Reply,
    private val release: () -> Unit = {}
) : AutoCloseable {
    class Reply(val status: Int, val body: String? = null)

    constructor() : this(HttpClient(Android) {
        followRedirects = false
        install(HttpTimeout) {
            requestTimeoutMillis = 12_000
            connectTimeoutMillis = 7_000
            socketTimeoutMillis = 12_000
        }
    })

    private constructor(client: HttpClient) : this(
        { request ->
            client.prepareRequest(request).execute {
                val code = it.status.value
                Reply(code, if (code in 200..203) it.bodyAsText() else null)
            }
        },
        client::close
    )

    suspend fun request(
        path: String,
        method: HttpMethod,
        token: String?,
        body: String?,
        query: Map<String, Any?> = emptyMap()
    ): MobileCitizenResult<Reply> = try {
        MobileCitizenResult.Success(send(HttpRequestBuilder().apply {
            url("$BASE_URL$path")
            this.method = method
            expectSuccess = false
            token?.let { bearerAuth(it) }
            accept(ContentType.Application.Json)
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            query.forEach { (key, value) -> if (value != null) parameter(key, value) }
        }))
    } catch (e: CancellationException) {
        throw e
    } catch (_: HttpRequestTimeoutException) {
        MobileCitizenResult.Failure.Connection
    } catch (_: ConnectTimeoutException) {
        MobileCitizenResult.Failure.Connection
    } catch (_: IOException) {
        MobileCitizenResult.Failure.Connection
    }

    override fun close() = release()

    companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

internal fun noticeHttpFailure(status: Int): MobileCitizenResult.Failure = when (status) {
    400 -> MobileCitizenResult.Failure.InvalidRequest
    401 -> MobileCitizenResult.Failure.Unauthorized
    403 -> MobileCitizenResult.Failure.Forbidden
    404 -> MobileCitizenResult.Failure.NotFound
    409 -> MobileCitizenResult.Failure.Conflict
    429, in 500..599 -> MobileCitizenResult.Failure.Server
    else -> MobileCitizenResult.Failure.Incompatible
}

internal inline fun <reified T : Any> MobileCitizenResult<MobileNoticeTransport.Reply>.decodeNotice(
    successStatus: Int = 200
): MobileCitizenResult<T> = when (this) {
    is MobileCitizenResult.Failure -> this
    is MobileCitizenResult.Success -> if (value.status != successStatus) {
        noticeHttpFailure(value.status)
    } else try {
        val body = value.body ?: throw SerializationException("Falta la respuesta")
        MobileCitizenResult.Success(MobileNoticeTransport.json.decodeFromString<T>(body))
    } catch (_: SerializationException) {
        MobileCitizenResult.Failure.Incompatible
    }
}

internal class MobileNotificationApi(private val transport: MobileNoticeTransport) {
    suspend fun notices(session: MobileSessionManager.Credentials, unread: Boolean, cursor: NoticeCursor?) =
        call<List<MobileNoticeDto>>("/api/notificaciones", session, query = mapOf(
            "limite" to MOBILE_NOTICE_PAGE_SIZE, "soloNoLeidas" to unread,
            "antesDeFecha" to cursor?.date, "antesDeId" to cursor?.id
        ))

    suspend fun unread(session: MobileSessionManager.Credentials) =
        call<MobileUnreadDto>("/api/notificaciones/no-leidas", session)

    suspend fun detail(session: MobileSessionManager.Credentials, id: String) =
        call<MobileNoticeDto>("/api/notificaciones/$id", session)

    suspend fun read(session: MobileSessionManager.Credentials, id: String) =
        call<MobileNoticeReadDto>("/api/notificaciones/$id/leida", session, HttpMethod.Put)

    suspend fun announcements(session: MobileSessionManager.Credentials, includeConfirmed: Boolean, cursor: AnnouncementCursor?) =
        call<List<MobileHighlightedAnnouncementDto>>("/api/anuncios-destacados", session, query = mapOf(
            "limite" to MOBILE_NOTICE_PAGE_SIZE, "incluirConfirmados" to includeConfirmed,
            "antesDePrioridad" to cursor?.priority, "antesDeInicio" to cursor?.startsAt, "antesDeId" to cursor?.id
        ))

    suspend fun confirm(session: MobileSessionManager.Credentials, id: Long, version: Long) =
        call<MobileAnnouncementConfirmedDto>("/api/anuncios-destacados/$id/confirmacion", session, HttpMethod.Put,
            MobileNoticeTransport.json.encodeToString(MobileConfirmAnnouncementRequest(version)))

    suspend fun preferences(session: MobileSessionManager.Credentials) =
        call<List<MobileNoticePreferenceDto>>("/api/notificaciones/preferencias", session)

    suspend fun updatePreference(session: MobileSessionManager.Credentials, category: String, enabled: Boolean, revision: Long) =
        call<MobileNoticePreferenceDto>("/api/notificaciones/preferencias/$category", session, HttpMethod.Put,
            MobileNoticeTransport.json.encodeToString(MobileNoticePreferenceRequest(enabled, revision)))

    suspend fun register(session: MobileSessionManager.Credentials, request: MobileInstallationRequest) =
        call<MobileDeviceBindingDto>("/api/dispositivos", session, HttpMethod.Post,
            MobileNoticeTransport.json.encodeToString(request))

    suspend fun rotate(session: MobileSessionManager.Credentials, id: Long, request: MobileRotateDeviceRequest) =
        call<MobileDeviceBindingDto>("/api/dispositivos/$id/token", session, HttpMethod.Put,
            MobileNoticeTransport.json.encodeToString(request))

    suspend fun unlink(session: MobileSessionManager.Credentials, id: Long, request: MobileUnlinkDeviceRequest): MobileCitizenResult<Unit> =
        when (val result = transport.request("/api/dispositivos/$id/desvincular", HttpMethod.Post, session.token,
            MobileNoticeTransport.json.encodeToString(request))) {
            is MobileCitizenResult.Success -> if (result.value.status == 204) MobileCitizenResult.Success(Unit)
                else noticeHttpFailure(result.value.status)
            is MobileCitizenResult.Failure -> result
        }

    private suspend inline fun <reified T : Any> call(
        path: String, session: MobileSessionManager.Credentials, method: HttpMethod = HttpMethod.Get,
        body: String? = null, query: Map<String, Any?> = emptyMap()
    ): MobileCitizenResult<T> = transport.request(path, method, session.token, body, query).decodeNotice()
}
