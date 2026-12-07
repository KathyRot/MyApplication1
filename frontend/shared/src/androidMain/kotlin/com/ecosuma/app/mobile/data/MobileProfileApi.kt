package com.ecosuma.app.mobile.data

import com.ecosuma.app.BASE_URL
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class MobileProfileApi(
    private val send: suspend (HttpRequestBuilder) -> HttpResponse,
    private val closeTransport: () -> Unit = {},
    private val responseDispatcher: CoroutineDispatcher = Dispatchers.Unconfined
) : AutoCloseable {
    class HttpResponse(val status: Int, val body: String? = null)

    constructor() : this(createClient())

    private constructor(client: HttpClient) : this(
        send = { request ->
            client.prepareRequest(request).execute { response ->
                val status = response.status.value
                HttpResponse(status, if (status in 200..299 || status == 409) response.bodyAsText() else null)
            }
        },
        closeTransport = client::close,
        responseDispatcher = Dispatchers.Default
    )

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun getProfile(session: MobileSessionManager.Credentials) =
        get<MobileProfileDto>("/api/perfil", session)

    suspend fun updateProfile(
        session: MobileSessionManager.Credentials,
        requestDto: MobileUpdateProfileRequestDto
    ) = put<MobileProfileMessageDto, MobileUpdateProfileRequestDto>("/api/perfil", session, requestDto)

    suspend fun changePassword(
        session: MobileSessionManager.Credentials,
        requestDto: MobileChangePasswordRequestDto
    ) = put<MobileProfileMessageDto, MobileChangePasswordRequestDto>("/api/perfil/password", session, requestDto)

    suspend fun getCustomization(session: MobileSessionManager.Credentials) =
        get<MobileCustomizationDto>("/api/perfil/personalizacion", session)

    suspend fun updateCustomization(
        session: MobileSessionManager.Credentials,
        requestDto: MobileUpdateCustomizationRequestDto
    ) = put<MobileCustomizationDto, MobileUpdateCustomizationRequestDto>("/api/perfil/personalizacion", session, requestDto)

    private suspend inline fun <reified T> get(
        path: String,
        session: MobileSessionManager.Credentials
    ): MobileCitizenResult<T> {
        val request = HttpRequestBuilder().apply {
            url("$BASE_URL$path")
            method = HttpMethod.Get
            expectSuccess = false
            bearerAuth(session.token)
            accept(ContentType.Application.Json)
        }
        return withContext(responseDispatcher) { readResponse<T>(request) }
    }

    private suspend inline fun <reified T, reified B : Any> put(
        path: String,
        session: MobileSessionManager.Credentials,
        bodyData: B
    ): MobileCitizenResult<T> {
        val request = HttpRequestBuilder().apply {
            url("$BASE_URL$path")
            method = HttpMethod.Put
            expectSuccess = false
            bearerAuth(session.token)
            contentType(ContentType.Application.Json)
            accept(ContentType.Application.Json)
            setBody(json.encodeToString(bodyData))
        }
        return withContext(responseDispatcher) { readResponse<T>(request) }
    }

    private suspend inline fun <reified T> readResponse(request: HttpRequestBuilder): MobileCitizenResult<T> =
        try {
            val response = send(request)
            when (response.status) {
                200 -> response.body?.let { MobileCitizenResult.Success(json.decodeFromString<T>(it)) }
                    ?: MobileCitizenResult.Failure.Incompatible
                409 -> MobileCitizenResult.Failure.Conflict
                401 -> MobileCitizenResult.Failure.Unauthorized
                403 -> MobileCitizenResult.Failure.Forbidden
                404 -> MobileCitizenResult.Failure.NotFound
                400 -> MobileCitizenResult.Failure.Incompatible
                in 500..599, 429 -> MobileCitizenResult.Failure.Server
                else -> MobileCitizenResult.Failure.Incompatible
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SerializationException) {
            MobileCitizenResult.Failure.Incompatible
        } catch (_: HttpRequestTimeoutException) {
            MobileCitizenResult.Failure.Connection
        } catch (_: ConnectTimeoutException) {
            MobileCitizenResult.Failure.Connection
        } catch (_: IOException) {
            MobileCitizenResult.Failure.Connection
        }

    override fun close() = closeTransport()

    private companion object {
        fun createClient() = HttpClient(Android) {
            followRedirects = false
            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 15_000
            }
        }
    }
}
