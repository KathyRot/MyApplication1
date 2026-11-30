
package com.ecosuma

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.exceptions.JWTVerificationException
import com.ecosuma.models.Role
import com.ecosuma.security.JwtService
import java.time.Instant
import java.util.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class JwtServiceTest {

    @Test
    fun ciudadanoPuedeUsarTokenMovil() {

        val token = JwtService.generateToken(
            1L,
            Role.CIUDADANO,
            0L
        )

        val decoded = JwtService.mobileVerifier()
            .verify(token)

        assertEquals("1", decoded.subject)

        assertEquals(
            "CIUDADANO",
            decoded.getClaim("role").asString()
        )
    }

    @Test
    fun administradorPuedeUsarTokenWeb() {

        val token = JwtService.generateToken(
            2L,
            Role.ADMINISTRADOR,
            0L
        )

        val decoded = JwtService.webVerifier()
            .verify(token)

        assertEquals(
            "ADMINISTRADOR",
            decoded.getClaim("role").asString()
        )
    }

    @Test
    fun acopioPuedeUsarTokenWeb() {

        val token = JwtService.generateToken(
            3L,
            Role.ACOPIO,
            0L
        )

        val decoded = JwtService.webVerifier()
            .verify(token)

        assertEquals(
            "ACOPIO",
            decoded.getClaim("role").asString()
        )
    }

    @Test
    fun ciudadanoNoPuedeUsarTokenWeb() {

        val token = JwtService.generateToken(
            1L,
            Role.CIUDADANO,
            0L
        )

        assertFailsWith<JWTVerificationException> {

            JwtService.webVerifier().verify(token)
        }
    }

    @Test
    fun administradorNoPuedeUsarTokenMovil() {

        val token = JwtService.generateToken(
            2L,
            Role.ADMINISTRADOR,
            0L
        )

        assertFailsWith<JWTVerificationException> {

            JwtService.mobileVerifier().verify(token)
        }
    }

    @Test
    fun acopioNoPuedeUsarTokenMovil() {

        val token = JwtService.generateToken(
            3L,
            Role.ACOPIO,
            0L
        )

        assertFailsWith<JWTVerificationException> {

            JwtService.mobileVerifier().verify(token)
        }
    }

    // PRUEBAS DE VERSION Y REVOCACION

    @Test
    fun tokenMovilContieneVersionCorrecta() {

        val token = JwtService.generateToken(
            1L,
            Role.CIUDADANO,
            5L
        )

        val decoded = JwtService.mobileVerifier()
            .verify(token)

        assertEquals(
            5L,
            decoded.getClaim(
                JwtService.TOKEN_VERSION_CLAIM
            ).asLong()
        )
    }

    @Test
    fun tokenWebContieneVersionCorrecta() {

        val token = JwtService.generateToken(
            2L,
            Role.ADMINISTRADOR,
            3L
        )

        val decoded = JwtService.webVerifier()
            .verify(token)

        assertEquals(
            3L,
            decoded.getClaim(
                JwtService.TOKEN_VERSION_CLAIM
            ).asLong()
        )
    }

    @Test
    fun versionesIgualesSonValidas() {

        assertTrue(
            JwtService.versionTokenValida(
                versionJwt = 0L,
                versionUsuario = 0L
            )
        )

        assertTrue(
            JwtService.versionTokenValida(
                versionJwt = 5L,
                versionUsuario = 5L
            )
        )
    }

    @Test
    fun versionAnteriorEsRechazada() {

        assertFalse(
            JwtService.versionTokenValida(
                versionJwt = 0L,
                versionUsuario = 1L
            )
        )
    }

    @Test
    fun versionSuperiorEsRechazada() {

        assertFalse(
            JwtService.versionTokenValida(
                versionJwt = 5L,
                versionUsuario = 3L
            )
        )
    }

    @Test
    fun versionNulaEsRechazada() {

        assertFalse(
            JwtService.versionTokenValida(
                versionJwt = null,
                versionUsuario = 0L
            )
        )
    }

    @Test
    fun versionNegativaEsRechazada() {

        assertFalse(
            JwtService.versionTokenValida(
                versionJwt = -1L,
                versionUsuario = -1L
            )
        )

        assertFailsWith<IllegalArgumentException> {

            JwtService.generateToken(
                1L,
                Role.CIUDADANO,
                -1L
            )
        }
    }

    @Test
    fun tokenMovilAnteriorSinVersionEsRechazado() {

        val token = generarTokenSinVersion(
            audiencia = "ecosuma-mobile",
            cliente = "MOBILE",
            rol = Role.CIUDADANO
        )

        assertFailsWith<JWTVerificationException> {

            JwtService.mobileVerifier().verify(token)
        }
    }

    @Test
    fun tokenWebAnteriorSinVersionEsRechazado() {

        val token = generarTokenSinVersion(
            audiencia = "ecosuma-web",
            cliente = "WEB",
            rol = Role.ADMINISTRADOR
        )

        assertFailsWith<JWTVerificationException> {

            JwtService.webVerifier().verify(token)
        }
    }

    @Test
    fun cambioDePasswordInvalidaVersionAnterior() {

        val tokenAnterior = JwtService.generateToken(
            1L,
            Role.CIUDADANO,
            0L
        )

        val tokenNuevo = JwtService.generateToken(
            1L,
            Role.CIUDADANO,
            1L
        )

        val versionAnterior = JwtService.mobileVerifier()
            .verify(tokenAnterior)
            .getClaim(JwtService.TOKEN_VERSION_CLAIM)
            .asLong()

        val versionNueva = JwtService.mobileVerifier()
            .verify(tokenNuevo)
            .getClaim(JwtService.TOKEN_VERSION_CLAIM)
            .asLong()

        // Simular el incremento realizado en PostgreSQL
        val versionActualUsuario = 1L

        assertFalse(
            JwtService.versionTokenValida(
                versionAnterior,
                versionActualUsuario
            )
        )

        assertTrue(
            JwtService.versionTokenValida(
                versionNueva,
                versionActualUsuario
            )
        )
    }

    // Generar un JWT anterior al mecanismo de revocacion
    private fun generarTokenSinVersion(
        audiencia: String,
        cliente: String,
        rol: Role
    ): String {

        val secret = System.getenv("ECOSUMA_JWT_SECRET")
            ?: error("Falta la clave JWT de pruebas")

        val now = Instant.now()

        return JWT.create()
            .withIssuer("ecosuma-api")
            .withAudience(audiencia)
            .withSubject("1")
            .withClaim("role", rol.name)
            .withClaim("client", cliente)
            .withIssuedAt(Date.from(now))
            .withExpiresAt(
                Date.from(now.plusSeconds(3600))
            )
            .sign(Algorithm.HMAC256(secret))
    }
}
