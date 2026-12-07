package com.ecosuma.app.mobile.data

import com.ecosuma.app.BASE_URL
import com.ecosuma.app.mobile.data.MobileCitizenApi.HttpResponse
import com.ecosuma.app.mobile.domain.MobileUser
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

internal const val CITIZEN_ID = 4_500_000_007L
internal const val DELIVERY_ID = 6_500_000_001L
internal const val DASHBOARD_AVAILABLE = "9007199254740993.1250"

internal class MobileCitizenFixture(
    private val respond: suspend (Request) -> HttpResponse = { defaultCitizenResponse(it.path) }
) : AutoCloseable {
    data class Request(val path: String, val authorization: String?, val method: HttpMethod, val accept: String?)

    var now = 1_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val sessions = MobileSessionManager(scope) { now }
    val requests = mutableListOf<Request>()
    private val api = MobileCitizenApi(send = { builder ->
        val request = Request(
            builder.url.build().toString().removePrefix(BASE_URL),
            builder.headers[HttpHeaders.Authorization],
            builder.method,
            builder.headers[HttpHeaders.Accept]
        )
        requests.add(request)
        respond(request)
    })
    val repository = MobileCitizenRepository(api, sessions)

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
    }
}

internal fun defaultCitizenResponse(path: String): HttpResponse = when (path) {
    "/api/dashboard" -> HttpResponse(200, citizenDashboardJson())
    "/api/reciclaje/usuario/$CITIZEN_ID" -> HttpResponse(200, "[${citizenDeliveryJson()}]")
    "/api/reciclaje/usuario/$CITIZEN_ID/puntos" -> HttpResponse(200, citizenPointsJson())
    "/api/reciclaje/$DELIVERY_ID" -> HttpResponse(200, citizenDeliveryJson())
    else -> error("Ruta inesperada en el transporte simulado")
}

internal fun citizenDashboardJson(user: Long = CITIZEN_ID, balance: String = DASHBOARD_AVAILABLE) = """
    {
      "usuarioId":$user,
      "indicadores":{
        "puntosDisponibles":$balance, "puntosAcumulados":150.6250,
        "puntosCanjeados":20.1250, "puntosDevueltos":9.0020,
        "kgReciclados":1.125, "entregasRealizadas":6, "beneficiosCanjeados":2
      },
      "actividadMensual":[
        {"periodo":"2026-10","kgReciclados":0.0,"entregas":0,"puntos":0.0000},
        {"periodo":"2026-11","kgReciclados":1.125,"entregas":6,"puntos":150.6250}
      ],
      "materialesReciclados":[
        {"materialId":40,"material":"Papel","cantidad":1.125,"unidadMedida":"kg","entregas":1},
        {"materialId":41,"material":"Latas","cantidad":4.0,"unidadMedida":"pieza","entregas":3},
        {"materialId":42,"material":"Zapatos","cantidad":2.0,"unidadMedida":"par","entregas":2}
      ]
    }
""".trimIndent()

internal fun citizenPointsJson(user: Long = CITIZEN_ID, available: String = "70.1250") = """
    {"usuarioId":$user,"puntosDisponibles":$available,"puntosAcumulados":100.2500,
     "puntosCanjeados":35.1250,"puntosDevueltos":5.0000}
""".trimIndent()

internal fun citizenDeliveryJson(
    user: Long = CITIZEN_ID,
    id: Long = DELIVERY_ID,
    unit: String = "par",
    status: String = "VALIDADO"
) = """
    {"id":$id,"usuarioId":$user,"materialId":42,"centroAcopioId":9,
     "material":"Calzado","centroAcopio":"Estación Norte",
     "cantidad":2.000000000000000001,"unidadMedida":"$unit","puntosObtenidos":6.1250,
     "fecha":"2026-11-18T09:45:00-06:00","estado":"$status"}
""".trimIndent()
