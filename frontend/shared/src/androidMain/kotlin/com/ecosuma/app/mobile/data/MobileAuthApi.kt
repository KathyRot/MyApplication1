package com.ecosuma.app.mobile.data

import com.ecosuma.app.BASE_URL
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal sealed interface MobileAuthApiResult {
    class Http(val statusCode: Int, val body: Body) : MobileAuthApiResult
    data object ConnectionFailure : MobileAuthApiResult
    data object Timeout : MobileAuthApiResult

    sealed interface Body {
        class Decoded(val value: MobileLoginResponseDto) : Body
        data object Empty : Body
        data object Incompatible : Body
    }
}

internal class MobileAuthApi : AutoCloseable {
    private val authJson = Json { ignoreUnknownKeys = true }

    // Cliente exclusivo para autenticación, sin el plugin de registro HTTP.
    private val client = HttpClient(Android) {
        followRedirects = false
        install(ContentNegotiation) { json(authJson) }
        install(HttpTimeout) {
            requestTimeoutMillis = 15_000
            connectTimeoutMillis = 10_000
            socketTimeoutMillis = 15_000
        }
    }

    suspend fun login(request: MobileLoginRequestDto): MobileAuthApiResult {
        return try {
            val response = client.post("$BASE_URL/api/auth/login") {
                expectSuccess = false
                contentType(ContentType.Application.Json)
                setBody(request)
            }
            val statusCode = response.status.value
            val text = response.bodyAsText()
            val body = if (text.isBlank()) {
                MobileAuthApiResult.Body.Empty
            } else {
                try {
                    MobileAuthApiResult.Body.Decoded(authJson.decodeFromString<MobileLoginResponseDto>(text))
                } catch (_: SerializationException) {
                    MobileAuthApiResult.Body.Incompatible
                }
            }
            MobileAuthApiResult.Http(statusCode, body)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: HttpRequestTimeoutException) {
            MobileAuthApiResult.Timeout
        } catch (_: ConnectTimeoutException) {
            MobileAuthApiResult.Timeout
        } catch (_: SocketTimeoutException) {
            MobileAuthApiResult.Timeout
        } catch (_: IOException) {
            MobileAuthApiResult.ConnectionFailure
        }
    }

    override fun close() {
        client.close()
    }
}
