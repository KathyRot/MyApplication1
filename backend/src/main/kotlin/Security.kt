
package com.ecosuma

import com.ecosuma.data.PostgresUserRepository
import com.ecosuma.models.AuthMessageResponse
import com.ecosuma.models.Role
import com.ecosuma.security.JwtService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.response.respond

fun Application.configureSecurity() {

    val postgresEnabled =
        System.getenv("ECOSUMA_DB_ENABLED") == "true"

    if (!postgresEnabled) {
        return
    }

    val userRepository = PostgresUserRepository()

    install(Authentication) {

        jwt("auth-jwt") {

            realm = JwtService.REALM

            verifier(JwtService.verifier())

            validate { credential ->

                val userId = credential.payload.subject
                    ?.toLongOrNull()

                val tokenRole = credential.payload
                    .getClaim("role")
                    .asString()

                if (userId == null ||
                    userId <= 0 ||
                    tokenRole != Role.CIUDADANO.name
                ) {

                    null

                } else {

                    val user = userRepository.findById(userId)

                    if (user != null &&
                        user.activo &&
                        user.role == Role.CIUDADANO
                    ) {

                        JWTPrincipal(credential.payload)

                    } else {

                        null
                    }
                }
            }

            challenge { _, _ ->

                call.respond(
                    HttpStatusCode.Unauthorized,
                    AuthMessageResponse(
                        success = false,
                        message = "Sesión inválida o expirada. " +
                                "Inicia sesión nuevamente."
                    )
                )
            }
        }
    }
}
