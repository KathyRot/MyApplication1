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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.Serializable

internal const val MOBILE_PROGRAM_PAGE_SIZE = 20

@Serializable
private class MobileDonationConflictDto(val success: Boolean, val message: String, val codigo: String)

internal class MobileFeatureApi(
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

    // Beneficios
    suspend fun benefits(session: MobileSessionManager.Credentials) =
        get<List<MobileBenefitDto>>("/api/beneficios", session)

    suspend fun benefit(session: MobileSessionManager.Credentials, id: Long) =
        get<MobileBenefitDto>("/api/beneficios/$id", session)

    suspend fun createRedemption(
        session: MobileSessionManager.Credentials,
        requestDto: MobileCreateRedemptionRequestDto
    ) = post<MobileRedemptionDto, MobileCreateRedemptionRequestDto>("/api/canjes", session, requestDto)

    suspend fun redemptionsHistory(session: MobileSessionManager.Credentials) =
        get<List<MobileRedemptionDto>>("/api/canjes/historial", session)

    suspend fun redemption(session: MobileSessionManager.Credentials, id: Long) =
        get<MobileRedemptionDto>("/api/canjes/$id", session)

    suspend fun cancelRedemption(
        session: MobileSessionManager.Credentials,
        id: Long,
        reason: String
    ) = put<MobileRedemptionDto, MobileCancelRedemptionRequestDto>("/api/canjes/$id/cancelar", session, MobileCancelRedemptionRequestDto(reason))

    // Talleres
    suspend fun workshops(
        session: MobileSessionManager.Credentials,
        despuesDeInicio: String? = null,
        despuesDeId: Long? = null,
        limit: Int = MOBILE_PROGRAM_PAGE_SIZE
    ) = get<List<MobileWorkshopDto>>("/api/talleres", session) {
        require((despuesDeInicio == null) == (despuesDeId == null))
        require(limit in 1..100)
        parameter("limite", limit)
        if (despuesDeInicio != null && despuesDeId != null) {
            parameter("despuesDeInicio", despuesDeInicio)
            parameter("despuesDeId", despuesDeId)
        }
    }

    suspend fun workshop(session: MobileSessionManager.Credentials, id: Long) =
        get<MobileWorkshopDto>("/api/talleres/$id", session)

    // Campañas
    suspend fun campaigns(
        session: MobileSessionManager.Credentials,
        despuesDeInicio: String? = null,
        despuesDeId: Long? = null,
        limit: Int = MOBILE_PROGRAM_PAGE_SIZE
    ) = get<List<MobileCampaignDto>>("/api/campanas", session) {
        require((despuesDeInicio == null) == (despuesDeId == null))
        require(limit in 1..100)
        parameter("limite", limit)
        if (despuesDeInicio != null && despuesDeId != null) {
            parameter("despuesDeInicio", despuesDeInicio)
            parameter("despuesDeId", despuesDeId)
        }
    }

    suspend fun campaign(session: MobileSessionManager.Credentials, id: Long) =
        get<MobileCampaignDto>("/api/campanas/$id", session)

    suspend fun campaignCenters(session: MobileSessionManager.Credentials, id: Long) =
        get<List<MobileCampaignCenterDto>>("/api/campanas/$id/centros", session)

    // Donaciones
    suspend fun campaignDonationEligibility(session: MobileSessionManager.Credentials, campaign: Long, center: Long) =
        get<MobileDonationEligibilityDto>("/api/campanas/$campaign/elegibilidad-donacion", session) {
            parameter("idCentro", center)
        }

    suspend fun donations(session: MobileSessionManager.Credentials) =
        get<List<MobileDonationDto>>("/api/donaciones", session)

    suspend fun donation(session: MobileSessionManager.Credentials, id: Long) =
        get<MobileDonationDto>("/api/donaciones/$id", session)

    suspend fun donationTypes(session: MobileSessionManager.Credentials) =
        get<List<MobileDonationTypeDto>>("/api/donaciones/tipos", session)

    suspend fun createDonation(
        session: MobileSessionManager.Credentials,
        requestDto: MobileCreateDonationRequestDto
    ) = post<MobileDonationChangeDto, MobileCreateDonationRequestDto>(
        "/api/donaciones", session, requestDto, definitiveConflictCodes = setOf("P1001", "P1004")
    ) { status, response ->
        (status == 201 && response.aplicado) || (status == 200 && !response.aplicado)
    }

    suspend fun cancelDonation(
        session: MobileSessionManager.Credentials,
        id: Long,
        reason: String?
    ) = put<MobileDonationChangeDto, MobileCancelDonationRequestDto>("/api/donaciones/$id/cancelar", session, MobileCancelDonationRequestDto(reason))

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

    private suspend inline fun <reified T, reified B : Any> post(
        path: String,
        session: MobileSessionManager.Credentials,
        bodyData: B,
        definitiveConflictCodes: Set<String> = emptySet(),
        crossinline accepts: (Int, T) -> Boolean = { status, _ -> status == 200 }
    ): MobileCitizenResult<T> {
        val request = HttpRequestBuilder().apply {
            url("$BASE_URL$path")
            method = HttpMethod.Post
            expectSuccess = false
            bearerAuth(session.token)
            contentType(ContentType.Application.Json)
            accept(ContentType.Application.Json)
            setBody(json.encodeToString(bodyData))
        }
        return withContext(responseDispatcher) { readResponse<T>(request, accepts, definitiveConflictCodes) }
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

    private suspend inline fun <reified T> readResponse(
        request: HttpRequestBuilder,
        accepts: (Int, T) -> Boolean = { status, _ -> status == 200 },
        definitiveConflictCodes: Set<String> = emptySet()
    ): MobileCitizenResult<T> =
        try {
            val response = send(request)
            when (response.status) {
                200, 201 -> response.body?.let { json.decodeFromString<T>(it) }
                    ?.takeIf { accepts(response.status, it) }
                    ?.let { MobileCitizenResult.Success(it) }
                    ?: MobileCitizenResult.Failure.Incompatible
                401 -> MobileCitizenResult.Failure.Unauthorized
                403 -> MobileCitizenResult.Failure.Forbidden
                404 -> MobileCitizenResult.Failure.NotFound
                400 -> MobileCitizenResult.Failure.InvalidRequest
                409 -> {
                    val conflict = if (definitiveConflictCodes.isEmpty()) null else response.body?.let {
                        runCatching { json.decodeFromString<MobileDonationConflictDto>(it) }.getOrNull()
                    }
                    if (conflict?.success == false && conflict.codigo in definitiveConflictCodes) {
                        MobileCitizenResult.Failure.InvalidRequest
                    } else MobileCitizenResult.Failure.Conflict
                }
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
