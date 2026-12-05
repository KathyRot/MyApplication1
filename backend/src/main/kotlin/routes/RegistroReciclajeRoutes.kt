
package com.ecosuma.routes

import com.ecosuma.data.CiudadanoReciclajeRepository
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.AuthMessageResponse
import com.ecosuma.models.Role
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route

internal fun Route.registroReciclajeRoutes(jdbc: SecurityJdbc = SecurityJdbc()) {

    val repository = CiudadanoReciclajeRepository(jdbc)

    authenticate("auth-jwt") {

        route("/api/reciclaje") {

            // Consultar historial personal
            get("/usuario/{usuarioId}") {

                val usuarioAutenticado =
                    call.principal<JWTPrincipal>()
                        ?.payload?.subject?.toLongOrNull()

                val usuarioSolicitado =
                    call.parameters["usuarioId"]
                        ?.toLongOrNull()

                if (usuarioAutenticado == null) {

                    call.respond(
                        HttpStatusCode.Unauthorized,
                        AuthMessageResponse(
                            false,
                            "Sesión inválida"
                        )
                    )

                    return@get
                }

                if (usuarioSolicitado == null ||
                    usuarioSolicitado <= 0
                ) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            false,
                            "Identificador de usuario inválido"
                        )
                    )

                    return@get
                }

                if (usuarioAutenticado != usuarioSolicitado) {

                    call.respond(
                        HttpStatusCode.Forbidden,
                        AuthMessageResponse(
                            false,
                            "No puedes consultar información " +
                                    "de otro ciudadano"
                        )
                    )

                    return@get
                }

                call.operacionAutenticada(Role.CIUDADANO) { actor ->
                    val query = request.queryParameters
                    respond(repository.obtenerHistorial(actor, estadoEntrega(query["estado"]),
                        idPositivo(query["antesDeId"]), limitePagina(query["limite"])))
                }
            }

            // Consultar EcoPuntos personales
            get("/usuario/{usuarioId}/puntos") {

                val usuarioAutenticado =
                    call.principal<JWTPrincipal>()
                        ?.payload?.subject?.toLongOrNull()

                val usuarioSolicitado =
                    call.parameters["usuarioId"]
                        ?.toLongOrNull()

                if (usuarioAutenticado == null) {

                    call.respond(
                        HttpStatusCode.Unauthorized,
                        AuthMessageResponse(
                            false,
                            "Sesión inválida"
                        )
                    )

                    return@get
                }

                if (usuarioSolicitado == null ||
                    usuarioSolicitado <= 0
                ) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            false,
                            "Identificador de usuario inválido"
                        )
                    )

                    return@get
                }

                if (usuarioAutenticado != usuarioSolicitado) {

                    call.respond(
                        HttpStatusCode.Forbidden,
                        AuthMessageResponse(
                            false,
                            "No puedes consultar los EcoPuntos " +
                                    "de otro ciudadano"
                        )
                    )

                    return@get
                }

                call.operacionAutenticada(Role.CIUDADANO) { actor ->
                    respond(repository.obtenerPuntos(actor))
                }
            }

            // Consultar una entrega personal
            get("/{id}") {

                val usuarioAutenticado =
                    call.principal<JWTPrincipal>()
                        ?.payload?.subject?.toLongOrNull()

                val registroId =
                    call.parameters["id"]?.toLongOrNull()

                if (usuarioAutenticado == null) {

                    call.respond(
                        HttpStatusCode.Unauthorized,
                        AuthMessageResponse(
                            false,
                            "Sesión inválida"
                        )
                    )

                    return@get
                }

                if (registroId == null || registroId <= 0) {

                    call.respond(
                        HttpStatusCode.BadRequest,
                        AuthMessageResponse(
                            false,
                            "Identificador de entrega inválido"
                        )
                    )

                    return@get
                }

                call.operacionAutenticada(Role.CIUDADANO) { actor ->
                    val entrega = repository.buscarEntrega(actor, registroId)
                    if (entrega == null) {
                        respond(HttpStatusCode.NotFound, AuthMessageResponse(false, "Entrega no encontrada"))
                    } else {
                        respond(HttpStatusCode.OK, entrega)
                    }
                }
            }
        }
    }
}
