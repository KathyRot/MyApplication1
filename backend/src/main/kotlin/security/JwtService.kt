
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
    private const val AUDIENCE = "ecosuma-client"
    private const val EXPIRATION_SECONDS = 3600L

    const val REALM = "EcoSuma"

    private val algorithm: Algorithm by lazy {

        val secret = System.getenv("ECOSUMA_JWT_SECRET")
            ?: error("Falta configurar ECOSUMA_JWT_SECRET")

        require(secret.toByteArray(Charsets.UTF_8).size >= 32) {
            "La clave JWT debe tener al menos 32 bytes"
        }

        Algorithm.HMAC256(secret)
    }

    // Generar token de autenticacion
    fun generateToken(userId: Long, role: Role): String {

        val now = Instant.now()

        return JWT.create()
            .withIssuer(ISSUER)
            .withAudience(AUDIENCE)
            .withSubject(userId.toString())
            .withClaim("role", role.name)
            .withJWTId(UUID.randomUUID().toString())
            .withIssuedAt(Date.from(now))
            .withExpiresAt(
                Date.from(now.plusSeconds(EXPIRATION_SECONDS))
            )
            .sign(algorithm)
    }

    // Verificar firma, emisor, destinatario y expiracion
    fun verifier(): JWTVerifier {

        return JWT.require(algorithm)
            .withIssuer(ISSUER)
            .withAudience(AUDIENCE)
            .withClaimPresence("sub")
            .withClaimPresence("role")
            .withClaimPresence("exp")
            .build()
    }
}
