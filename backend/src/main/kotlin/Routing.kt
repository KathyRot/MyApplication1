
package com.ecosuma

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.routes.authRoutes
import com.ecosuma.routes.materialRoutes
import com.ecosuma.routes.centroAcopioRoutes
import com.ecosuma.routes.registroReciclajeRoutes
import com.ecosuma.security.JwtService
import io.ktor.server.application.Application
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import com.ecosuma.routes.perfilRoutes
import com.ecosuma.routes.dashboardRoutes
import com.ecosuma.routes.beneficioRoutes

fun Application.configureRouting() {

    val postgresEnabled =
        System.getenv("ECOSUMA_DB_ENABLED") == "true"

    if (postgresEnabled) {

        DatabaseFactory.init()

        if (DatabaseFactory.testConnection()) {

            println(
                "EcoSuma: PostgreSQL conectado correctamente"
            )

        } else {

            throw IllegalStateException(
                "EcoSuma: no se pudo comprobar " +
                        "la conexión con PostgreSQL"
            )
        }

        JwtService.verifier()
    }

    routing {

        // Catalogos existentes
        materialRoutes()
        centroAcopioRoutes()

        // Servicios que requieren PostgreSQL
        if (postgresEnabled) {

            authRoutes()
            registroReciclajeRoutes()
            perfilRoutes()
            dashboardRoutes()
            beneficioRoutes()
        }

        get("/") {

            call.respondText(
                "EcoSuma API activa - Prueba de SSH"
            )
        }
    }
}
