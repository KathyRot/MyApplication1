
package com.ecosuma.routes

import com.ecosuma.data.DashboardRepository
import com.ecosuma.models.Role
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

fun Route.dashboardRoutes() {

    val repository = DashboardRepository()

    authenticate("auth-jwt") {

        get("/api/dashboard") {

            call.operacionWeb(Role.CIUDADANO) { usuarioId ->
                respond(repository.obtenerDashboard(usuarioId))
            }
        }
    }
}
