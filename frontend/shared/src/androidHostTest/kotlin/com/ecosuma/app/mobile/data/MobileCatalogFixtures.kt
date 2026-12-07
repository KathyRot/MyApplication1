package com.ecosuma.app.mobile.data

import com.ecosuma.app.BASE_URL
import com.ecosuma.app.mobile.data.MobileCatalogApi.HttpResponse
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

internal const val MATERIAL_ID = 40L
internal const val CENTER_ID = 9L

internal class MobileCatalogFixture(
    private val respond: suspend (Request) -> HttpResponse = { defaultCatalogResponse(it.path) }
) : AutoCloseable {
    data class Request(
        val path: String,
        val fullUrl: String,
        val queryParameters: Map<String, List<String>>,
        val authorization: String?,
        val method: HttpMethod,
        val accept: String?
    )

    var now = 1_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val sessions = MobileSessionManager(scope) { now }
    val requests = mutableListOf<Request>()
    private val api = MobileCatalogApi(send = { builder ->
        val builtUrl = builder.url.build()
        val params = builtUrl.parameters.names().associateWith { builtUrl.parameters.getAll(it).orEmpty() }
        val request = Request(
            path = builtUrl.encodedPath,
            fullUrl = builtUrl.toString().removePrefix(BASE_URL),
            queryParameters = params,
            authorization = builder.headers[HttpHeaders.Authorization],
            method = builder.method,
            accept = builder.headers[HttpHeaders.Accept]
        )
        requests.add(request)
        respond(request)
    })
    val repository = MobileCatalogRepository(api, sessions)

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

internal fun defaultCatalogResponse(path: String): HttpResponse = when (path) {
    "/api/materiales" -> HttpResponse(200, "[${materialJson()},${materialJson(id = 41, name = "Cartón reciclado", category = "Papel y Cartón", points = "8.75", active = true)}]")
    "/api/materiales/$MATERIAL_ID" -> HttpResponse(200, materialJson())
    "/api/centros-acopio" -> HttpResponse(200, "[${centerJson()},${centerJson(id = 10, name = "Centro Sur", address = "Av. Sur 45", lat = null, lon = null)}]")
    "/api/centros-acopio/$CENTER_ID" -> HttpResponse(200, centerJson())
    "/api/centros-acopio/cercanos" -> HttpResponse(200, "[${nearbyCenterJson(id = 10, name = "Centro Cercano", distanceKm = 1.25)},${nearbyCenterJson(id = CENTER_ID, name = "Estación Norte", distanceKm = 3.8)}]")
    else -> error("Ruta inesperada en el transporte simulado del catálogo: $path")
}

internal fun materialJson(
    id: Long = MATERIAL_ID,
    name: String = "Botellas PET",
    category: String? = "Plásticos",
    points: String? = "12.500",
    active: Boolean = true
) = """
    {"id":$id,"nombre":"$name","categoria":${category?.let { "\"$it\"" } ?: "null"},"puntosPorKg":${points ?: "null"},"activo":$active}
""".trimIndent()

internal fun centerJson(
    id: Long = CENTER_ID,
    name: String = "Estación Norte",
    address: String = "Calle Roble 123",
    lat: Double? = 20.1011,
    lon: Double? = -98.7591,
    schedule: String? = "Lun-Vie 9:00-17:00",
    phone: String? = "7711234567",
    active: Boolean = true
) = """
    {"id":$id,"nombre":"$name","direccion":"$address","latitud":${lat ?: "null"},"longitud":${lon ?: "null"},"horario":${schedule?.let { "\"$it\"" } ?: "null"},"telefono":${phone?.let { "\"$it\"" } ?: "null"},"activo":$active}
""".trimIndent()

internal fun nearbyCenterJson(
    id: Long = CENTER_ID,
    name: String = "Estación Norte",
    address: String = "Calle Roble 123",
    lat: Double = 20.1011,
    lon: Double = -98.7591,
    schedule: String? = "Lun-Vie 9:00-17:00",
    phone: String? = "7711234567",
    distanceKm: Double = 1.25
) = """
    {"id":$id,"nombre":"$name","direccion":"$address","latitud":$lat,"longitud":$lon,"horario":${schedule?.let { "\"$it\"" } ?: "null"},"telefono":${phone?.let { "\"$it\"" } ?: "null"},"distanciaKm":$distanceKm}
""".trimIndent()
