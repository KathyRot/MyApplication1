package com.ecosuma

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.email.RecoveryEmailQueue
import com.ecosuma.routes.authRoutes
import com.ecosuma.routes.centroAcopioRoutes
import com.ecosuma.routes.materialRoutes
import com.ecosuma.routes.miCentroRoutes
import com.ecosuma.routes.operacionesWebRoutes
import com.ecosuma.routes.perfilRoutes
import com.ecosuma.routes.recoveryRoutes
import com.ecosuma.routes.registroReciclajeRoutes
import com.ecosuma.security.JwtService
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing

fun Application.configureRouting() {
    val postgresEnabled = System.getenv("ECOSUMA_DB_ENABLED") == "true"

    val recoveryEmailQueue = if (postgresEnabled) {
        JwtService.verifier()
        DatabaseFactory.init()
        monitor.subscribe(ApplicationStopped) { DatabaseFactory.close() }
        RecoveryEmailQueue(this).also { queue ->
            monitor.subscribe(ApplicationStopping) { queue.cerrar() }
        }
    } else null

    routing {
        if (recoveryEmailQueue != null) {
            authRoutes()
            perfilRoutes()
            recoveryRoutes(recoveryEmailQueue)
            centroAcopioRoutes()
            materialRoutes()
            miCentroRoutes()
            operacionesWebRoutes()
            registroReciclajeRoutes()
        }

        get("/") {
            call.respondText("EcoSuma API activa - Prueba de SSH")
        }
    }
}
