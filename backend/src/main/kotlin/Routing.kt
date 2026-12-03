
package com.ecosuma

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.data.programarVencimientoCanjes
import com.ecosuma.data.programarRecordatoriosCampanas
import com.ecosuma.routes.programasAmbientalesRoutes
import com.ecosuma.email.RecoveryEmailQueue
import com.ecosuma.routes.authRoutes
import com.ecosuma.routes.donacionRoutes
import com.ecosuma.routes.materialRoutes
import com.ecosuma.routes.centroAcopioRoutes
import com.ecosuma.routes.miCentroRoutes
import com.ecosuma.routes.operacionesWebRoutes
import com.ecosuma.routes.registroReciclajeRoutes
import com.ecosuma.routes.perfilRoutes
import com.ecosuma.routes.dashboardRoutes
import com.ecosuma.routes.estadisticasRoutes
import com.ecosuma.data.EstadisticasRepository
import com.ecosuma.routes.beneficioRoutes
import com.ecosuma.routes.recoveryRoutes
import com.ecosuma.security.JwtService
import com.ecosuma.notifications.notificacionesHabilitadas
import com.ecosuma.notifications.programarNotificaciones
import com.ecosuma.routes.notificationRoutes
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing

fun Application.configureRouting() {

    val postgresEnabled =
        System.getenv("ECOSUMA_DB_ENABLED") == "true"

    val donacionesEnabled = System.getenv("ECOSUMA_DONACIONES_ENABLED") == "true"
    check(!donacionesEnabled || (postgresEnabled && notificacionesHabilitadas())) {
        "Donaciones requiere PostgreSQL y la integración de notificaciones 007"
    }
    val programasEnabled = System.getenv("ECOSUMA_PROGRAMAS_ENABLED") == "true"
    check(!programasEnabled || (postgresEnabled && notificacionesHabilitadas())) {
        "Los programas ambientales requieren PostgreSQL y la integración de notificaciones 007"
    }

    if (postgresEnabled) {

        DatabaseFactory.init()

        if (DatabaseFactory.testConnection()) {

            println(
                "EcoSuma: PostgreSQL conectado correctamente"
            )

        } else {

            throw IllegalStateException(
                "EcoSuma: no se pudo comprobar " +
                        "la conexion con PostgreSQL"
            )
        }

        JwtService.verifier()
        programarVencimientoCanjes()
        if (notificacionesHabilitadas()) programarNotificaciones()
        if (programasEnabled) programarRecordatoriosCampanas()
    }

    val estadisticas = if (postgresEnabled && System.getenv("ECOSUMA_ESTADISTICAS_ENABLED") == "true") {
        EstadisticasRepository().takeIf {
            it.disponible().also { disponible ->
                if (!disponible) environment.log.warn("Estadísticas deshabilitadas: faltan 011, 005c o 011a")
            }
        }
    } else null

    // CREAR COLA DE RECUPERACION

    val recoveryEmailQueue = if (postgresEnabled) {

        RecoveryEmailQueue(this).also { queue ->

            monitor.subscribe(ApplicationStopping) {

                queue.cerrar()
            }
        }

    } else {

        null
    }

    routing {

        // Catalogos existentes
        materialRoutes()
        centroAcopioRoutes()

        // Servicios que requieren PostgreSQL
        if (postgresEnabled) {

            authRoutes()
            if (notificacionesHabilitadas()) notificationRoutes()
            if (programasEnabled) programasAmbientalesRoutes()
            if (donacionesEnabled) donacionRoutes()
            miCentroRoutes()
            operacionesWebRoutes()
            registroReciclajeRoutes()
            perfilRoutes()
            dashboardRoutes()
            estadisticas?.let { estadisticasRoutes(it) }
            beneficioRoutes()

            // Recuperacion de contrasena

            recoveryRoutes(
                requireNotNull(recoveryEmailQueue)
            )
        }

        get("/") {

            call.respondText(
                "EcoSuma API activa - Prueba de SSH"
            )
        }
    }
}
