package com.ecosuma

import com.ecosuma.models.Role
import com.ecosuma.routes.centroAcopioRoutes
import com.ecosuma.routes.materialRoutes
import com.ecosuma.routes.miCentroRoutes
import com.ecosuma.security.JwtService
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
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
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class CentroMaterialRoutesTest {
    @Test
    fun `todas las operaciones web requieren un JWT web de acopio`() = testApplication {
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            install(Authentication) {
                jwt("auth-web-jwt") {
                    verifier(JwtService.webVerifier())
                    // La prueba usa JWT firmados sin consultar usuarios de PostgreSQL.
                    validate { JWTPrincipal(it.payload) }
                }
            }
            routing { miCentroRoutes() }
        }

        val operaciones = listOf(
            HttpMethod.Get to "",
            HttpMethod.Put to "",
            HttpMethod.Get to "/materiales",
            HttpMethod.Post to "/materiales",
            HttpMethod.Put to "/materiales/2"
        )
        val administrador = JwtService.generateToken(1, Role.ADMINISTRADOR, 0)
        val ciudadano = JwtService.generateToken(2, Role.CIUDADANO, 0)
        for ((metodo, ruta) in operaciones) {
            val url = "/api/web/acopio/mi-centro$ruta"
            assertEquals(HttpStatusCode.Unauthorized, client.request(url) { method = metodo }.status)
            assertEquals(HttpStatusCode.Unauthorized, client.request(url) {
                method = metodo
                bearerAuth(ciudadano)
            }.status)
            assertEquals(HttpStatusCode.Forbidden, client.request(url) {
                method = metodo
                bearerAuth(administrador)
            }.status)
        }

        val acopio = JwtService.generateToken(3, Role.ACOPIO, 0)
        val centro = client.request("/api/web/acopio/mi-centro") {
            method = HttpMethod.Put
            bearerAuth(acopio)
            contentType(ContentType.Application.Json)
            setBody("""{"nombre":"Centro","direccion":"Calle","latitud":19,"horario":"","telefono":""}""")
        }
        assertEquals(HttpStatusCode.BadRequest, centro.status)
        val material = client.request("/api/web/acopio/mi-centro/materiales") {
            method = HttpMethod.Post
            bearerAuth(acopio)
            contentType(ContentType.Application.Json)
            setBody("""{"idMaterial":0}""")
        }
        assertEquals(HttpStatusCode.BadRequest, material.status)
        val asignacion = client.request("/api/web/acopio/mi-centro/materiales/-1") {
            method = HttpMethod.Put
            bearerAuth(acopio)
        }
        assertEquals(HttpStatusCode.BadRequest, asignacion.status)
    }

    @Test
    fun `las relaciones publicas rechazan identificadores invalidos`() = testApplication {
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            routing {
                centroAcopioRoutes()
                materialRoutes()
            }
        }
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/centros-acopio/0/materiales").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/materiales/no-valido/centros-acopio").status)
    }
}
