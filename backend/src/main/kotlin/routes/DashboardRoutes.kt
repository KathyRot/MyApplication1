
package com.ecosuma.routes

import com.ecosuma.data.DashboardRepository
import com.ecosuma.models.Role
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

internal fun Route.dashboardRoutes(repository: DashboardRepository = DashboardRepository()) {
    authenticate("auth-jwt") {

        get("/api/dashboard") {

            call.operacionAutenticada(Role.CIUDADANO) { actor ->
                respond(repository.obtenerDashboard(actor))
            }
        }
    }
}
