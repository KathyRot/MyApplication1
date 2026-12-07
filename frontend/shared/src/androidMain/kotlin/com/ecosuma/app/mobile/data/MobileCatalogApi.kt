package com.ecosuma.app.mobile.data

import com.ecosuma.app.BASE_URL
import com.ecosuma.app.mobile.domain.MobileGeoPoint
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
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal class MobileCatalogApi(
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
                HttpResponse(status, if (status == 200) response.bodyAsText() else null)
            }
        },
        closeTransport = client::close,
        responseDispatcher = Dispatchers.Default
    )

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun materials(session: MobileSessionManager.Credentials) =
        get<List<MobileMaterialDto>>("/api/materiales", session)

    suspend fun material(session: MobileSessionManager.Credentials, id: Long) =
        get<MobileMaterialDto>("/api/materiales/$id", session)

    suspend fun centers(session: MobileSessionManager.Credentials) =
        get<List<MobileCollectionCenterDto>>("/api/centros-acopio", session)

    suspend fun center(session: MobileSessionManager.Credentials, id: Long) =
        get<MobileCollectionCenterDto>("/api/centros-acopio/$id", session)

    suspend fun nearbyCenters(
        session: MobileSessionManager.Credentials,
        location: MobileGeoPoint
    ) = get<List<MobileNearbyCenterDto>>("/api/centros-acopio/cercanos", session) {
        parameter("latitud", location.latitude)
        parameter("longitud", location.longitude)
    }

    private suspend inline fun <reified T> get(
        path: String,
        session: MobileSessionManager.Credentials,
        crossinline configure: HttpRequestBuilder.() -> Unit = {}
    ): MobileCitizenResult<T> {
        val request = HttpRequestBuilder().apply {
            url("$BASE_URL$path")
            method = HttpMethod.Get
            expectSuccess = false
            bearerAuth(session.token)
            accept(ContentType.Application.Json)
            configure()
        }
        return withContext(responseDispatcher) { readResponse<T>(request) }
    }

    private suspend inline fun <reified T> readResponse(request: HttpRequestBuilder): MobileCitizenResult<T> =
        try {
            val response = send(request)
            when (response.status) {
                200 -> response.body?.let { MobileCitizenResult.Success(json.decodeFromString<T>(it)) }
                    ?: MobileCitizenResult.Failure.Incompatible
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
