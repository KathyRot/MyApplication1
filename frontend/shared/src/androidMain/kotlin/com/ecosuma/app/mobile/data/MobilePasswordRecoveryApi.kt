package com.ecosuma.app.mobile.data

import com.ecosuma.app.BASE_URL
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal sealed interface MobileRecoveryApiResult<out T> {
    class Http<T>(val status: Int, val body: T?) : MobileRecoveryApiResult<T>
    data object ConnectionFailure : MobileRecoveryApiResult<Nothing>
    data object ConnectionInterrupted : MobileRecoveryApiResult<Nothing>
    data object Timeout : MobileRecoveryApiResult<Nothing>
}

internal class MobilePasswordRecoveryApi(
    private val send: suspend (HttpRequestBuilder) -> HttpResponse,
    private val closeTransport: () -> Unit = {}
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
        closeTransport = client::close
    )

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun requestCode(request: MobileForgotPasswordRequest):
        MobileRecoveryApiResult<MobilePasswordRecoveryResponse> =
        post("/api/auth/forgot-password", request)

    suspend fun verifyCode(request: MobileVerifyCodeRequest):
        MobileRecoveryApiResult<MobileVerifyCodeResponse> =
        post("/api/auth/verify-code", request)

    suspend fun resetPassword(request: MobileResetPasswordRequest):
        MobileRecoveryApiResult<MobilePasswordRecoveryResponse> =
        post("/api/auth/reset-password", request)

    private suspend inline fun <reified Request, reified Response> post(
        path: String,
        payload: Request
    ): MobileRecoveryApiResult<Response> {
        val request = HttpRequestBuilder().apply {
            url("$BASE_URL$path")
            method = HttpMethod.Post
            expectSuccess = false
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(payload))
        }
        return try {
            val response = send(request)
            val body = if (response.status == 200) {
                response.body?.let {
                    try {
                        json.decodeFromString<Response>(it)
                    } catch (_: SerializationException) {
                        null
                    }
                }
            } else {
                null
            }
            MobileRecoveryApiResult.Http(response.status, body)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: ConnectTimeoutException) {
            MobileRecoveryApiResult.Timeout
        } catch (_: HttpRequestTimeoutException) {
            MobileRecoveryApiResult.Timeout
        } catch (_: SocketTimeoutException) {
            MobileRecoveryApiResult.Timeout
        } catch (_: UnknownHostException) {
            MobileRecoveryApiResult.ConnectionFailure
        } catch (_: ConnectException) {
            MobileRecoveryApiResult.ConnectionFailure
        } catch (_: IOException) {
            MobileRecoveryApiResult.ConnectionInterrupted
        }
    }

    override fun close() = closeTransport()

    private companion object {
        // Dedicated client. Ktor adds no retry, cookie, cache, auth, or logging plugins here.
        fun createClient(): HttpClient = HttpClient(Android) {
            followRedirects = false
            expectSuccess = false
            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 15_000
            }
        }
    }
}
