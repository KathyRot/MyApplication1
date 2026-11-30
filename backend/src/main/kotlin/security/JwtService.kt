
package com.ecosuma.security

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import com.ecosuma.models.Role
import java.time.Instant
import java.util.Date
import java.util.UUID

object JwtService {

    private const val ISSUER = "ecosuma-api"

    private const val AUDIENCE_MOBILE = "ecosuma-mobile"
    private const val AUDIENCE_WEB = "ecosuma-web"

    private const val EXPIRATION_SECONDS = 3600L

    const val REALM = "EcoSuma"

    const val TOKEN_VERSION_CLAIM = "version_token"

    private val algorithm: Algorithm by lazy {

        val secret = System.getenv("ECOSUMA_JWT_SECRET")
            ?: error("Falta configurar ECOSUMA_JWT_SECRET")

        require(secret.toByteArray(Charsets.UTF_8).size >= 32) {
            "La clave JWT debe tener al menos 32 bytes"
        }

        Algorithm.HMAC256(secret)
    }

    // Generar token segun el rol y la version de sesion
    fun generateToken(
        userId: Long,
        role: Role,
        versionToken: Long
    ): String {

        require(userId > 0) {
            "El identificador del usuario debe ser valido"
        }

        require(versionToken >= 0) {
            "La version del token no puede ser negativa"
        }

        val now = Instant.now()

        val audience = when (role) {

            Role.CIUDADANO -> AUDIENCE_MOBILE

            Role.ADMINISTRADOR,
            Role.ACOPIO -> AUDIENCE_WEB
        }

        val client = when (role) {

            Role.CIUDADANO -> "MOBILE"

            Role.ADMINISTRADOR,
            Role.ACOPIO -> "WEB"
        }

        return JWT.create()
            .withIssuer(ISSUER)
            .withAudience(audience)
            .withSubject(userId.toString())
            .withClaim("role", role.name)
            .withClaim("client", client)
            .withClaim(TOKEN_VERSION_CLAIM, versionToken)
            .withJWTId(UUID.randomUUID().toString())
            .withIssuedAt(Date.from(now))
            .withExpiresAt(
                Date.from(
                    now.plusSeconds(EXPIRATION_SECONDS)
                )
            )
            .sign(algorithm)
    }

    // Verificador exclusivo para la aplicacion movil
    fun mobileVerifier(): JWTVerifier {

        return JWT.require(algorithm)
            .withIssuer(ISSUER)
            .withAudience(AUDIENCE_MOBILE)
            .withClaim("client", "MOBILE")
            .withClaim("role", Role.CIUDADANO.name)
            .withClaimPresence("sub")
            .withClaimPresence("exp")
            .withClaimPresence(TOKEN_VERSION_CLAIM)
            .build()
    }

    // Verificador exclusivo para la aplicacion web
    fun webVerifier(): JWTVerifier {

        return JWT.require(algorithm)
            .withIssuer(ISSUER)
            .withAudience(AUDIENCE_WEB)
            .withClaim("client", "WEB")
            .withClaimPresence("role")
            .withClaimPresence("sub")
            .withClaimPresence("exp")
            .withClaimPresence(TOKEN_VERSION_CLAIM)
            .build()
    }

    // Comprobar que la version del JWT siga vigente
    fun versionTokenValida(
        versionJwt: Long?,
        versionUsuario: Long
    ): Boolean {

        return versionJwt != null &&
                versionJwt >= 0 &&
                versionUsuario >= 0 &&
                versionJwt == versionUsuario
    }

    // Mantener compatibilidad con las rutas existentes
    fun verifier(): JWTVerifier {

        return mobileVerifier()
    }
}
