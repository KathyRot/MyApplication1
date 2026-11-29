
package com.ecosuma.routes

import com.ecosuma.data.BeneficioRepository
import com.ecosuma.models.AuthMessageResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route

fun Route.beneficioRoutes() {

    val repository = BeneficioRepository()

    authenticate("auth-jwt") {

        route("/api/beneficios") {

            // Consultar catálogo de beneficios
            get {

                val beneficios =
                    repository.obtenerBeneficios()

                call.respond(
                    HttpStatusCode.OK,
                    beneficios
                )
            }

            // Consultar detalles de un beneficio
            get("/{id}") {

                val beneficioId =
                    call.parameters["id"]?.toLongOrNull()

                if (beneficioId == null || beneficioId <= 0) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            success = false,
                            message = "Identificador de beneficio inválido"
                        )
                    )

                    return@get
                }

                val beneficio =
                    repository.buscarBeneficio(beneficioId)

                if (beneficio == null) {

                    call.respond(
                        HttpStatusCode.NotFound,
                        AuthMessageResponse(
                            success = false,
                            message = "Beneficio no encontrado"
                        )
                    )

                    return@get
                }

                call.respond(
                    HttpStatusCode.OK,
                    beneficio
                )
            }
        }

        // Consultar historial personal de canjes
        get("/api/canjes/historial") {

            val usuarioId =
                call.principal<JWTPrincipal>()
                    ?.payload?.subject?.toLongOrNull()

            if (usuarioId == null || usuarioId <= 0) {

                call.respond(
                    HttpStatusCode.Unauthorized,
                    AuthMessageResponse(
                        success = false,
                        message = "Sesión inválida"
                    )
                )

                return@get
            }

            val historial =
                repository.obtenerHistorialCanjes(usuarioId)

            call.respond(
                HttpStatusCode.OK,
                historial
            )
        }
    }
}
