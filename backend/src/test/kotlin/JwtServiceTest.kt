
package com.ecosuma

import com.auth0.jwt.exceptions.JWTVerificationException
import com.ecosuma.models.Role
import com.ecosuma.security.JwtService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JwtServiceTest {

    @Test
    fun ciudadanoPuedeUsarTokenMovil() {

        val token = JwtService.generateToken(
            1L,
            Role.CIUDADANO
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
            Role.ADMINISTRADOR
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
            Role.ACOPIO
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
            Role.CIUDADANO
        )

        assertFailsWith<JWTVerificationException> {

            JwtService.webVerifier().verify(token)
        }
    }

    @Test
    fun administradorNoPuedeUsarTokenMovil() {

        val token = JwtService.generateToken(
            2L,
            Role.ADMINISTRADOR
        )

        assertFailsWith<JWTVerificationException> {

            JwtService.mobileVerifier().verify(token)
        }
    }

    @Test
    fun acopioNoPuedeUsarTokenMovil() {

        val token = JwtService.generateToken(
            3L,
            Role.ACOPIO
        )

        assertFailsWith<JWTVerificationException> {

            JwtService.mobileVerifier().verify(token)
        }
    }
}
