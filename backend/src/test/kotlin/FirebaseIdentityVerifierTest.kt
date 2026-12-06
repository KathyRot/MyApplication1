package com.ecosuma

import com.ecosuma.routes.authRoutes
import com.ecosuma.security.FirebaseIdentityVerifier
import com.ecosuma.security.ResultadoIdentidadFirebase
import com.google.firebase.ErrorCode
import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuthException
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FirebaseIdentityVerifierTest {
    private val proyecto = "ecosuma-prueba"
    private val ahora = Instant.parse("2026-10-10T13:00:00Z")
    private val reloj = Clock.fixed(ahora, ZoneOffset.UTC)
    private val token = "firebase-token-de-prueba"

    @Test
    fun proyectaSoloIdentidadGoogleConRevocacionActivada() = runBlocking {
        val verificador = FirebaseIdentityVerifier(proyecto, reloj) { recibido, comprobarRevocacion ->
            assertEquals(token, recibido)
            assertTrue(comprobarRevocacion)
            claims() + mapOf("role" to "ADMINISTRADOR", "version_token" to 99L)
        }

        val identidad = assertIs<ResultadoIdentidadFirebase.Verificada>(verificador.verificar(token)).identidad
        assertEquals(proyecto, identidad.proyecto)
        assertEquals("firebase-uid", identidad.uidFirebase)
        assertEquals("1234567890", identidad.subGoogle)
        assertEquals("ciudadano@example.invalid", identidad.correoVerificado)
        assertEquals(ahora.minusSeconds(30), identidad.autenticadaEn)
    }

    @Test
    fun rechazaClaimsAjenosIncompletosOAmbiguos() = runBlocking {
        val casos = listOf(
            "otro emisor" to ("iss" to "https://accounts.google.com"),
            "otra audiencia" to ("aud" to "otro-proyecto"),
            "expiración en el límite" to ("exp" to ahora.epochSecond),
            "expiración ausente" to ("exp" to null),
            "expiración mal tipada" to ("exp" to ahora.plusSeconds(900).epochSecond.toString()),
            "autenticación futura" to ("auth_time" to ahora.plusSeconds(1).epochSecond),
            "uid inválido" to ("sub" to " "),
            "correo ausente" to ("email" to null),
            "correo no verificado" to ("email_verified" to false),
            "correo verificado mal tipado" to ("email_verified" to "true"),
            "proveedor distinto con Google vinculado" to ("firebase" to proveedor("password")),
            "identidad Google ausente" to ("firebase" to proveedor(ids = emptyList())),
            "identidad Google ambigua" to ("firebase" to proveedor(ids = listOf("uno", "dos"))),
            "tenant no configurado" to ("firebase" to (proveedor() + ("tenant" to "otro")))
        )
        for ((caso, claim) in casos) {
            val verificador = FirebaseIdentityVerifier(proyecto, reloj) { _, _ -> claims() + claim }
            assertSame(ResultadoIdentidadFirebase.TokenInvalido, verificador.verificar(token), caso)
        }
    }

    @Test
    fun conservaLaDistincionEntreInvalidacionYFalloDelServicio() = runBlocking {
        for (codigo in listOf(AuthErrorCode.INVALID_ID_TOKEN, AuthErrorCode.EXPIRED_ID_TOKEN,
            AuthErrorCode.REVOKED_ID_TOKEN, AuthErrorCode.USER_DISABLED, AuthErrorCode.USER_NOT_FOUND)) {
            val verificador = FirebaseIdentityVerifier(proyecto, reloj) { _, _ ->
                throw FirebaseAuthException(ErrorCode.INVALID_ARGUMENT, "detalle del SDK", null, null, codigo)
            }
            assertSame(ResultadoIdentidadFirebase.TokenInvalido, verificador.verificar(token), codigo.name)
        }
        val sinPermiso = FirebaseIdentityVerifier(proyecto, reloj) { _, _ ->
            throw FirebaseAuthException(ErrorCode.PERMISSION_DENIED, "detalle del SDK", null, null, null)
        }
        assertSame(ResultadoIdentidadFirebase.NoDisponible, sinPermiso.verificar(token))

        val sinProyecto = FirebaseIdentityVerifier(null, reloj) { _, _ -> error("No debe usar el SDK") }
        assertSame(ResultadoIdentidadFirebase.NoDisponible, sinProyecto.verificar(token))
        assertSame(ResultadoIdentidadFirebase.TokenInvalido, sinProyecto.verificar(" "))
        assertSame(ResultadoIdentidadFirebase.TokenInvalido, sinProyecto.verificar("a".repeat(16_385)))

        val cancelado = FirebaseIdentityVerifier(proyecto, reloj) { _, _ -> throw CancellationException() }
        assertFailsWith<CancellationException> { cancelado.verificar(token) }
        Unit
    }

    @Test
    fun lasRutasGoogleAunNoSePublican() = testApplication {
        environment { config = MapApplicationConfig() }
        application { routing { authRoutes() } }

        for (ruta in listOf("/api/auth/google/login", "/api/auth/google/registro", "/api/auth/google/vincular")) {
            assertEquals(HttpStatusCode.NotFound, client.post(ruta).status)
        }
    }

    private fun claims(): Map<String, Any?> = mapOf(
        "iss" to "https://securetoken.google.com/$proyecto",
        "aud" to proyecto,
        "sub" to "firebase-uid",
        "exp" to ahora.plusSeconds(600).epochSecond,
        "auth_time" to ahora.minusSeconds(30).epochSecond,
        "email" to "ciudadano@example.invalid",
        "email_verified" to true,
        "firebase" to proveedor()
    )

    private fun proveedor(nombre: String = "google.com", ids: List<String> = listOf("1234567890")) = mapOf(
        "sign_in_provider" to nombre,
        "identities" to mapOf("google.com" to ids)
    )
}
