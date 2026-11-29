
package com.ecosuma.routes

import com.ecosuma.data.DashboardRepository
import com.ecosuma.models.AuthMessageResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

fun Route.dashboardRoutes() {

    val repository = DashboardRepository()

    authenticate("auth-jwt") {

        get("/api/dashboard") {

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

            val dashboard =
                repository.obtenerDashboard(usuarioId)

            call.respond(
                HttpStatusCode.OK,
                dashboard
            )
        }
    }
}
