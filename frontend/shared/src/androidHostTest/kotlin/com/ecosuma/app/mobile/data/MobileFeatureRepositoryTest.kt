package com.ecosuma.app.mobile.data

import com.ecosuma.app.BASE_URL
import com.ecosuma.app.mobile.data.MobileFeatureApi.HttpResponse
import com.ecosuma.app.mobile.domain.MobileDonationStatus
import com.ecosuma.app.mobile.domain.MobileDonationUnit
import com.ecosuma.app.mobile.domain.MobileRedemptionStatus
import com.ecosuma.app.mobile.domain.MobileUser
import com.ecosuma.app.mobile.domain.MobileWorkshopStatus
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import java.math.BigDecimal
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.createTempDirectory
import kotlin.test.assertFalse
import kotlin.test.assertIs
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

internal class MobileFeatureFixture(
    private val respond: suspend (Request) -> HttpResponse = { defaultFeatureResponse(it.path, it.method) }
) : AutoCloseable {
    data class Request(
        val path: String,
        val authorization: String?,
        val method: HttpMethod,
        val accept: String?,
        val query: Map<String, List<String>>,
        val body: String?
    )

    var now = 1_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val sessions = MobileSessionManager(scope) { now }
    val requests = mutableListOf<Request>()
    private val directory = createTempDirectory("ecosuma-feature").toFile()
    fun pending() = MobilePendingOperations(directory, { SecretKeySpec(ByteArray(32) { 1 }, "AES") })
    private val api = MobileFeatureApi(send = { builder ->
        val request = Request(
            builder.url.build().toString().removePrefix(BASE_URL).substringBefore('?'),
            builder.headers[HttpHeaders.Authorization],
            builder.method,
            builder.headers[HttpHeaders.Accept],
            builder.url.parameters.entries().associate { it.key to it.value },
            builder.body as? String
        )
        requests.add(request)
        respond(request)
    })
    val repository = MobileFeatureRepository(api, sessions)

    fun signIn(id: Long = CITIZEN_ID, marker: String = "first"): MobileSessionManager.Credentials {
        val user = MobileUser(id, "Ciudadana Prueba", "citizen@example.invalid", "CIUDADANO", "Ciudadana", "Prueba")
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":3600}""".encodeToByteArray())
        assertTrue(sessions.startSession(MobileLoginResult.Success(user, "test.$payload.$marker")))
        return assertNotNull(sessions.credentialsForRequest())
    }

    override fun close() {
        sessions.signOut()
        scope.cancel()
        api.close()
        directory.deleteRecursively()
    }
}

internal const val FEATURE_DATE = "2026-12-06T14:00:00Z"
internal const val REDEMPTION_KEY = "ffed28de-1c9b-4fcb-8dd8-298344f1d93c"
internal const val DONATION_KEY = "88378af1-52aa-4e9d-b2e0-4f202660de27"

internal fun benefitJson(id: Long = 10, name: String = "Bolsa Ecológica", stock: Int = 5, points: String = "50.25") = """
    {"id":$id,"nombre":"$name","descripcion":"Bolsa de tela de algodón","puntosRequeridos":$points,
    "stock":$stock,"disponible":${stock > 0},"fechaRegistro":"$FEATURE_DATE","activo":true}
""".trimIndent()

internal fun redemptionJson(owner: Long = CITIZEN_ID, status: String = "CONFIRMADO") = """
    {"id":101,"beneficioId":10,"beneficio":"Bolsa Ecológica","puntosUtilizados":50.25,"estado":"$status",
    "usuarioId":$owner,"fechaCanje":"$FEATURE_DATE","fechaVencimiento":"2026-12-31T14:00:00Z",
    "fechaConfirmacion":${if (status == "CONFIRMADO") "\"$FEATURE_DATE\"" else "null"},
    "fechaCancelacion":${if (status == "CANCELADO") "\"$FEATURE_DATE\"" else "null"},
    "motivoCancelacion":${if (status == "CANCELADO") "\"Error de solicitud\"" else "null"},
    "origenCancelacion":null}
""".trimIndent()

internal fun workshopJson(id: Long = 1, date: String = FEATURE_DATE, status: String = "PROXIMO") = """
    {"idTaller":$id,"titulo":"Composta Casera","descripcion":"Aprende a hacer composta","imagenUrl":null,
    "modalidad":"PRESENCIAL","ubicacion":"Centro Norte","fechaInicio":"$date","fechaFin":null,
    "capacidadInformativa":30,"urlInscripcion":"https://forms.gle/abc","vigencia":"$status"}
""".trimIndent()

internal fun campaignJson(id: Long = 5, date: String = FEATURE_DATE, status: String = "VIGENTE") = """
    {"idCampana":$id,"titulo":"Reforestación","descripcion":"Planta árboles","objetivoAmbiental":"Plantar 1000 árboles",
    "imagenUrl":"https://ecosuma.example.invalid/foto.jpg","ubicacion":"Centro Norte","fechaInicio":"$date",
    "fechaFin":null,"admiteDonaciones":true,"condicionesParticipacion":null,"vigencia":"$status"}
""".trimIndent()

internal fun typeJson(id: Long, name: String, unit: String) = """
    {"idTipoDonacion":$id,"codigo":"TIPO$id","nombre":"$name","unidadMedida":"$unit","activo":true,
    "revision":1,"fechaCreacion":"$FEATURE_DATE","fechaActualizacion":"$FEATURE_DATE","fechaDesactivacion":null}
""".trimIndent()

internal fun donationJson(
    owner: Long = CITIZEN_ID, status: String = "PENDIENTE", id: Long = 30, type: Long = 1,
    unit: String = "PIEZA", quantity: String = "5.00"
) = """
    {"idDonacion":$id,"idCiudadano":$owner,"idTipoDonacion":$type,"idCentro":9,"idCampana":null,
    "descripcion":"Donación de camisetas","cantidad":$quantity,"unidadMedida":"$unit","estado":"$status",
    "fechaRegistro":"$FEATURE_DATE","fechaResolucion":null,"motivoResolucion":null}
""".trimIndent()

internal fun defaultFeatureResponse(path: String, method: HttpMethod): HttpResponse = when {
    path == "/api/beneficios" && method == HttpMethod.Get ->
        HttpResponse(200, "[${benefitJson()},${benefitJson(11, "Termo Reutilizable", 0, "100")}]")
    path == "/api/beneficios/10" && method == HttpMethod.Get -> HttpResponse(200, benefitJson())
    path == "/api/canjes" && method == HttpMethod.Post -> HttpResponse(200, redemptionJson())
    path == "/api/canjes/historial" && method == HttpMethod.Get -> HttpResponse(200, "[${redemptionJson()}]")
    path == "/api/canjes/101" && method == HttpMethod.Get -> HttpResponse(200, redemptionJson())
    path == "/api/canjes/101/cancelar" && method == HttpMethod.Put -> HttpResponse(200, redemptionJson(status = "CANCELADO"))
    path == "/api/talleres" && method == HttpMethod.Get -> HttpResponse(200, "[${workshopJson()}]")
    path == "/api/talleres/1" && method == HttpMethod.Get -> HttpResponse(200, workshopJson())
    path == "/api/campanas" && method == HttpMethod.Get -> HttpResponse(200, "[${campaignJson()}]")
    path == "/api/campanas/5" && method == HttpMethod.Get -> HttpResponse(200, campaignJson())
    path == "/api/campanas/5/centros" && method == HttpMethod.Get ->
        HttpResponse(200, """[{"idCentro":9,"nombre":"Estación Norte","participacionActiva":true,"centroActivo":true}]""")
    path == "/api/campanas/5/elegibilidad-donacion" && method == HttpMethod.Get ->
        HttpResponse(200, """{"elegible":true,"motivo":null}""")
    path == "/api/donaciones/tipos" && method == HttpMethod.Get ->
        HttpResponse(200, "[${typeJson(1, "Ropa", "PIEZA")},${typeJson(2, "Materiales", "KG")}]")
    path == "/api/donaciones" && method == HttpMethod.Get -> HttpResponse(200, "[${donationJson()}]")
    path == "/api/donaciones/30" && method == HttpMethod.Get -> HttpResponse(200, donationJson())
    path == "/api/donaciones" && method == HttpMethod.Post ->
        HttpResponse(201, """{"donacion":${donationJson()},"aplicado":true}""")
    path == "/api/donaciones/30/cancelar" && method == HttpMethod.Put ->
        HttpResponse(200, """{"donacion":${donationJson(status = "CANCELADA")},"aplicado":true}""")
    else -> HttpResponse(404, null)
}

class MobileFeatureRepositoryTest {

    @Test
    fun fetchesBenefitsListAndDetails(): Unit = runBlocking {
        MobileFeatureFixture().use { fixture ->
            val credentials = fixture.signIn()
            val result = fixture.repository.benefits(credentials)
            assertTrue(result is MobileCitizenResult.Success)
            assertEquals(2, result.value.size)
            assertEquals("Bolsa Ecológica", result.value[0].name)
            assertTrue(result.value[0].available)

            val detail = fixture.repository.benefit(credentials, 10L)
            assertTrue(detail is MobileCitizenResult.Success)
            assertEquals(10L, detail.value.id)
        }
    }

    @Test
    fun createsAndCancelsRedemptionWithIdempotency(): Unit = runBlocking {
        MobileFeatureFixture().use { fixture ->
            val credentials = fixture.signIn()
            val createResult = fixture.repository.createRedemption(credentials, benefitId = 10L, idempotencyKey = REDEMPTION_KEY)
            assertTrue(createResult is MobileCitizenResult.Success)
            assertEquals(101L, createResult.value.id)
            assertEquals(MobileRedemptionStatus.Confirmed, createResult.value.status)

            assertTrue(fixture.requests.single().body.orEmpty().contains(REDEMPTION_KEY))
            val cancelResult = fixture.repository.cancelRedemption(credentials, id = 101L, reason = "Error de solicitud")
            assertTrue(cancelResult is MobileCitizenResult.Success)
            assertEquals(MobileRedemptionStatus.Canceled, cancelResult.value.status)
        }
    }

    @Test
    fun fetchesWorkshopsAndCampaignsWithCenters(): Unit = runBlocking {
        MobileFeatureFixture().use { fixture ->
            val credentials = fixture.signIn()
            val workshops = fixture.repository.workshops(credentials)
            assertTrue(workshops is MobileCitizenResult.Success)
            assertEquals(1, workshops.value.size)
            assertEquals(MobileWorkshopStatus.Upcoming, workshops.value[0].status)

            val campaigns = fixture.repository.campaigns(credentials)
            assertTrue(campaigns is MobileCitizenResult.Success)
            assertEquals(1, campaigns.value.size)
            assertTrue(campaigns.value[0].allowsDonations)

            val centers = fixture.repository.campaignCenters(credentials, 5L)
            assertTrue(centers is MobileCitizenResult.Success)
            assertEquals(1, centers.value.size)
            assertEquals("Estación Norte", centers.value[0].name)
        }
    }

    @Test
    fun createsAndCancelsDonation(): Unit = runBlocking {
        MobileFeatureFixture().use { fixture ->
            val credentials = fixture.signIn()
            val createResult = fixture.repository.createDonation(
                session = credentials,
                typeId = 1L,
                centerId = 9L,
                campaignId = null,
                description = "Donación de camisetas",
                quantity = BigDecimal("5"),
                idempotencyKey = DONATION_KEY
            )
            assertTrue(createResult is MobileCitizenResult.Success)
            assertEquals(30L, createResult.value.id)
            assertEquals(MobileDonationUnit.Piece, createResult.value.unit)

            assertEquals(true, createResult.value.applied)
            assertTrue(fixture.requests.single().body.orEmpty().contains(DONATION_KEY))
            val cancelResult = fixture.repository.cancelDonation(credentials, 30L, "Ya no dispongo del material")
            assertTrue(cancelResult is MobileCitizenResult.Success)
            assertEquals(MobileDonationStatus.Canceled, cancelResult.value.status)
        }
    }

    @Test
    fun rejectsResponsesWithDifferentCitizen() = runBlocking {
        MobileFeatureFixture().use { fixture ->
            val credentials = fixture.signIn(CITIZEN_ID + 1)
            val repository = fixture.repository
            assertEquals(MobileCitizenResult.Failure.Incompatible, repository.redemption(credentials, 101))
            assertEquals(MobileCitizenResult.Failure.Incompatible, repository.redemptionsHistory(credentials))
            assertEquals(MobileCitizenResult.Failure.Incompatible, repository.donation(credentials, 30))
            assertEquals(MobileCitizenResult.Failure.Incompatible, repository.donations(credentials))
            assertEquals(MobileCitizenResult.Failure.Incompatible,
                repository.cancelDonation(credentials, 30, null))
        }
    }

    @Test
    fun verifiesDonationEnvelopeAndStatusForReplays() = runBlocking {
        var response = HttpResponse(200, """{"donacion":${donationJson()},"aplicado":false}""")
        MobileFeatureFixture { response }.use { fixture ->
            val session = fixture.signIn()
            suspend fun submit() = fixture.repository.createDonation(session, 1, 9, null, "Ropa", BigDecimal(5), DONATION_KEY)
            assertFalse(assertIs<MobileCitizenResult.Success<*>>(submit()).value.let {
                assertIs<com.ecosuma.app.mobile.domain.MobileDonation>(it).applied ?: true
            })
            response = HttpResponse(201, response.body)
            assertEquals(MobileCitizenResult.Failure.Incompatible, submit())
            response = HttpResponse(200, donationJson())
            assertEquals(MobileCitizenResult.Failure.Incompatible, submit())
        }
    }

    @Test
    fun handlesHttpErrorCodesGracefully(): Unit = runBlocking {
        MobileFeatureFixture { HttpResponse(500, null) }.use { fixture ->
            val credentials = fixture.signIn()
            val result = fixture.repository.benefits(credentials)
            assertEquals(MobileCitizenResult.Failure.Server, result)
        }
    }
}
