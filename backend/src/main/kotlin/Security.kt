
package com.ecosuma

import com.ecosuma.data.PostgresUserRepository
import com.ecosuma.data.PostgresUser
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

    configureSecurity(PostgresUserRepository()::findById)
}

internal fun Application.configureSecurity(buscarUsuario: suspend (Long) -> PostgresUser?) {
    install(Authentication) {

        // AUTENTICACION DE LA APLICACION MOVIL

        jwt("auth-jwt") {

            realm = JwtService.REALM

            verifier(JwtService.mobileVerifier())

            validate { credential ->

                val userId = credential.payload.subject
                    ?.toLongOrNull()

                val tokenRole = credential.payload
                    .getClaim("role")
                    .asString()

                val versionJwt = credential.payload
                    .getClaim(JwtService.TOKEN_VERSION_CLAIM)
                    .asLong()

                if (userId == null ||
                    userId <= 0 ||
                    tokenRole != Role.CIUDADANO.name ||
                    versionJwt == null ||
                    versionJwt < 0
                ) {

                    null

                } else {

                    val user = buscarUsuario(userId)

                    if (user != null &&
                        user.activo &&
                        user.role == Role.CIUDADANO &&
                        JwtService.versionTokenValida(
                            versionJwt = versionJwt,
                            versionUsuario = user.versionToken
                        )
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

        // AUTENTICACION DE LA APLICACION WEB

        jwt("auth-web-jwt") {

            realm = JwtService.REALM

            verifier(JwtService.webVerifier())

            validate { credential ->

                val userId = credential.payload.subject
                    ?.toLongOrNull()

                val tokenRole = credential.payload
                    .getClaim("role")
                    .asString()

                val versionJwt = credential.payload
                    .getClaim(JwtService.TOKEN_VERSION_CLAIM)
                    .asLong()

                val rolesPermitidos = setOf(
                    Role.ADMINISTRADOR.name,
                    Role.ACOPIO.name
                )

                if (userId == null ||
                    userId <= 0 ||
                    tokenRole !in rolesPermitidos ||
                    versionJwt == null ||
                    versionJwt < 0
                ) {

                    null

                } else {

                    val user = buscarUsuario(userId)

                    if (user != null &&
                        user.activo &&
                        user.role.name == tokenRole &&
                        user.role.name in rolesPermitidos &&
                        JwtService.versionTokenValida(
                            versionJwt = versionJwt,
                            versionUsuario = user.versionToken
                        )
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
                        message = "Sesión web inválida o expirada. " +
                                "Inicia sesión nuevamente."
                    )
                )
            }
        }
    }
}
