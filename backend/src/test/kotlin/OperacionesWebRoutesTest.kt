package com.ecosuma

import com.ecosuma.models.Role
import com.ecosuma.routes.cantidadEntrega
import com.ecosuma.routes.operacionesWebRoutes
import com.ecosuma.routes.registroReciclajeRoutes
import com.ecosuma.security.JwtService
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OperacionesWebRoutesTest {
    @Test
    fun `cada operacion exige JWT web con el rol correspondiente`() = testApplication {
        configurar()
        val administrador = token(Role.ADMINISTRADOR)
        val acopio = token(Role.ACOPIO)
        val movil = token(Role.CIUDADANO)
        val rutasAdmin = listOf(
            HttpMethod.Get to "centros-acopio",
            HttpMethod.Post to "centros-acopio",
            HttpMethod.Get to "materiales",
            HttpMethod.Get to "ciudadanos",
            HttpMethod.Get to "personal-acopio",
            HttpMethod.Post to "personal-acopio",
            HttpMethod.Put to "personal-acopio/1/centro",
            HttpMethod.Get to "entregas"
        )
        val rutasAcopio = listOf(
            HttpMethod.Get to "centros-acopio",
            HttpMethod.Get to "beneficios",
            HttpMethod.Get to "ciudadanos",
            HttpMethod.Post to "ciudadanos",
            HttpMethod.Get to "entregas",
            HttpMethod.Post to "entregas",
            HttpMethod.Put to "entregas/1/rechazar"
        )

        for ((prefijo, rutas, rolIncorrecto) in listOf(
            Triple("admin", rutasAdmin, acopio),
            Triple("acopio", rutasAcopio, administrador)
        )) {
            for ((metodo, ruta) in rutas) {
                val url = "/api/web/$prefijo/$ruta"
                assertEquals(HttpStatusCode.Unauthorized, client.request(url) { method = metodo }.status, url)
                assertEquals(HttpStatusCode.Unauthorized, client.request(url) {
                    method = metodo
                    bearerAuth(movil)
                }.status, url)
                assertEquals(HttpStatusCode.Forbidden, client.request(url) {
                    method = metodo
                    bearerAuth(rolIncorrecto)
                }.status, url)
            }
        }
    }

    @Test
    fun `validaciones de entregas y ciudadanos se aplican antes de abrir PostgreSQL`() = testApplication {
        configurar()
        val acopio = token(Role.ACOPIO)
        val admin = token(Role.ADMINISTRADOR)
        val consultasInvalidas = listOf(
            "/api/web/acopio/entregas?idCentro=2" to acopio,
            "/api/web/acopio/ciudadanos" to acopio,
            "/api/web/acopio/ciudadanos?id=0" to acopio,
            "/api/web/admin/entregas?idCiudadano=-1" to admin,
            "/api/web/admin/entregas?estado=CONFIRMADO" to admin,
            "/api/web/admin/entregas?desde=2026-11-01" to admin,
            "/api/web/admin/entregas?desde=2026-11-02T00:00:00Z&hasta=2026-11-01T00:00:00Z" to admin
        )
        for ((url, jwt) in consultasInvalidas) {
            assertEquals(HttpStatusCode.BadRequest, client.request(url) { bearerAuth(jwt) }.status, url)
        }
        val entregasInvalidas = listOf(
            """{"idCiudadano":1,"idMaterial":0,"cantidad":2.5}""",
            """{"idCiudadano":1,"idMaterial":3,"cantidad":0}""",
            """{"idCiudadano":1,"idMaterial":3,"cantidad":"1.50"}""",
            """{"idCiudadano":1,"idMaterial":3,"cantidad":1e100000}"""
        )
        for (datos in entregasInvalidas) {
            val respuesta = client.request("/api/web/acopio/entregas") {
                method = HttpMethod.Post
                bearerAuth(acopio)
                contentType(ContentType.Application.Json)
                setBody(datos)
            }
            assertEquals(HttpStatusCode.BadRequest, respuesta.status)
        }
        assertEquals(HttpStatusCode.BadRequest, client.request("/api/web/acopio/entregas/0/rechazar") {
            method = HttpMethod.Put
            bearerAuth(acopio)
        }.status)
    }

    @Test
    fun `el historial movil conserva su autorizacion propia`() = testApplication {
        configurar()
        val url = "/api/reciclaje/usuario/2"
        assertEquals(HttpStatusCode.Unauthorized, client.request(url) { bearerAuth(token(Role.ACOPIO)) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.request(url) { bearerAuth(token(Role.CIUDADANO)) }.status)
    }

    @Test
    fun `las cantidades decimales conservan la precision del JSON`() {
        val valor = Json.parseToJsonElement("14.000000000000000000007") as JsonPrimitive
        assertEquals(BigDecimal("14.000000000000000000007"), cantidadEntrega(valor))
        assertNull(cantidadEntrega(JsonPrimitive(-1)))
        assertNull(cantidadEntrega(JsonPrimitive(true)))
    }

    private fun token(rol: Role) = JwtService.generateToken(1, rol, 0)

    private fun ApplicationTestBuilder.configurar() {
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            configureStatusPages()
            install(Authentication) {
                jwt("auth-web-jwt") {
                    verifier(JwtService.webVerifier())
                    validate { JWTPrincipal(it.payload) }
                }
                jwt("auth-jwt") {
                    verifier(JwtService.mobileVerifier())
                    validate { JWTPrincipal(it.payload) }
                }
            }
            routing {
                operacionesWebRoutes()
                registroReciclajeRoutes()
            }
        }
    }
}
