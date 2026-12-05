package com.ecosuma

import com.ecosuma.models.Role
import com.ecosuma.routes.cantidadEntrega
import com.ecosuma.routes.beneficioRoutes
import com.ecosuma.routes.claveCanje
import com.ecosuma.routes.costoBeneficio
import com.ecosuma.routes.operacionesWebRoutes
import com.ecosuma.routes.operacionWeb
import com.ecosuma.routes.registroReciclajeRoutes
import com.ecosuma.security.JwtService
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.routing.get
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertFails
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
            HttpMethod.Get to "ciudadanos",
            HttpMethod.Post to "ciudadanos",
            HttpMethod.Get to "entregas",
            HttpMethod.Post to "entregas",
            HttpMethod.Put to "entregas/1/confirmar",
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
        assertEquals(HttpStatusCode.Forbidden, client.request("/api/web/acopio/beneficios") {
            bearerAuth(administrador)
        }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.request("/api/web/acopio/beneficios") {
            bearerAuth(movil)
        }.status)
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
    fun `administracion y canjes moviles conservan roles distintos`() = testApplication {
        configurar()
        for ((metodo, url) in listOf(
            HttpMethod.Post to "/api/web/admin/beneficios",
            HttpMethod.Put to "/api/web/admin/beneficios/1",
            HttpMethod.Put to "/api/web/admin/beneficios/1/desactivar",
            HttpMethod.Put to "/api/web/admin/beneficios/1/stock",
            HttpMethod.Get to "/api/web/admin/canjes?idUsuario=1",
            HttpMethod.Get to "/api/web/admin/canjes/1",
            HttpMethod.Put to "/api/web/admin/canjes/1/cancelar",
            HttpMethod.Put to "/api/web/admin/canjes/1/confirmar"
        )) {
            assertEquals(HttpStatusCode.Forbidden, client.request(url) {
                method = metodo
                bearerAuth(token(Role.ACOPIO))
            }.status, url)
            assertEquals(HttpStatusCode.Unauthorized, client.request(url) {
                method = metodo
                bearerAuth(token(Role.CIUDADANO))
            }.status, url)
        }
        for ((metodo, url) in listOf(
            HttpMethod.Post to "/api/canjes",
            HttpMethod.Get to "/api/canjes/1",
            HttpMethod.Put to "/api/canjes/1/cancelar"
        )) {
            assertEquals(HttpStatusCode.Unauthorized, client.request(url) {
                method = metodo
                bearerAuth(token(Role.ADMINISTRADOR))
            }.status, url)
        }
    }

    @Test
    fun `canjes y rechazo validan filtros y cuerpos antes de acceder a PostgreSQL`() = testApplication {
        configurar()
        val movil = token(Role.CIUDADANO)
        assertEquals(HttpStatusCode.BadRequest, client.request("/api/canjes") {
            method = HttpMethod.Post
            bearerAuth(movil)
            contentType(ContentType.Application.Json)
            setBody("""{"idBeneficio":1,"claveIdempotencia":"1-1-1-1-1"}""")
        }.status)
        assertEquals(HttpStatusCode.BadRequest, client.request("/api/canjes/historial?antesDeId=8") {
            bearerAuth(movil)
        }.status)
        assertEquals(HttpStatusCode.BadRequest, client.request("/api/beneficios?limite=101") {
            bearerAuth(movil)
        }.status)
        assertEquals(HttpStatusCode.BadRequest, client.request("/api/web/acopio/entregas/1/rechazar") {
            method = HttpMethod.Put
            bearerAuth(token(Role.ACOPIO))
            contentType(ContentType.Application.Json)
            setBody("""{"motivo":"   "}""")
        }.status)
    }

    @Test
    fun `el costo de beneficio conserva decimales y la clave exige UUID canonico`() {
        assertEquals(BigDecimal("12345.67"), costoBeneficio(Json.parseToJsonElement("12345.67") as JsonPrimitive))
        assertFails { costoBeneficio(Json.parseToJsonElement("1.001") as JsonPrimitive) }
        val clave = "e9fd9fa0-07e4-4f37-bc40-9e7eef9328ee"
        assertEquals(clave, claveCanje(clave).toString())
        assertFails { claveCanje("1-1-1-1-1") }
    }

    @Test
    fun `los SQLSTATE de la integracion se traducen sin exponer el error interno`() = testApplication {
        configurar()
        val codigos = mapOf(
            "42501" to HttpStatusCode.Forbidden,
            "P0002" to HttpStatusCode.NotFound,
            "P0501" to HttpStatusCode.Conflict,
            "55000" to HttpStatusCode.Conflict,
            "P0601" to HttpStatusCode.Conflict,
            "P0602" to HttpStatusCode.Conflict,
            "P0603" to HttpStatusCode.Conflict,
            "P0604" to HttpStatusCode.Conflict,
            "P0605" to HttpStatusCode.Conflict,
            "P0606" to HttpStatusCode.Conflict,
            "22023" to HttpStatusCode.BadRequest
        )
        application {
            routing {
                authenticate("auth-web-jwt") {
                    get("/prueba-sqlstate/{estado}") {
                        val estado = call.parameters["estado"]
                        call.operacionWeb(Role.ADMINISTRADOR) {
                            throw SQLException("detalle PostgreSQL ficticio", estado)
                        }
                    }
                }
            }
        }
        for ((estado, esperado) in codigos) {
            val respuesta = client.request("/prueba-sqlstate/$estado") {
                bearerAuth(token(Role.ADMINISTRADOR))
            }
            assertEquals(esperado, respuesta.status, estado)
            assertFalse(respuesta.bodyAsText().contains("detalle PostgreSQL ficticio"))
        }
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
                beneficioRoutes()
                registroReciclajeRoutes()
            }
        }
    }
}
