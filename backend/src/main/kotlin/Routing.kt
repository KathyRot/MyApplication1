package com.ecosuma

import com.ecosuma.data.EstadisticasRepository
import com.ecosuma.data.programarVencimientoCanjes
import com.ecosuma.data.programarRecordatoriosCampanas
import com.ecosuma.database.DatabaseFactory
import com.ecosuma.email.RecoveryEmailQueue
import com.ecosuma.notifications.notificacionesHabilitadas
import com.ecosuma.notifications.programarNotificaciones
import com.ecosuma.routes.authRoutes
import com.ecosuma.routes.beneficioRoutes
import com.ecosuma.routes.centroAcopioRoutes
import com.ecosuma.routes.dashboardRoutes
import com.ecosuma.routes.donacionRoutes
import com.ecosuma.routes.estadisticasRoutes
import com.ecosuma.routes.materialRoutes
import com.ecosuma.routes.miCentroRoutes
import com.ecosuma.routes.notificationRoutes
import com.ecosuma.routes.operacionesWebRoutes
import com.ecosuma.routes.perfilRoutes
import com.ecosuma.routes.programasAmbientalesRoutes
import com.ecosuma.routes.recoveryRoutes
import com.ecosuma.routes.registroReciclajeRoutes
import com.ecosuma.security.JwtService
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking

fun Application.configureRouting() {
    val postgresEnabled = System.getenv("ECOSUMA_DB_ENABLED") == "true"
    val notificaciones = postgresEnabled && notificacionesHabilitadas()
    val programas = System.getenv("ECOSUMA_PROGRAMAS_ENABLED") == "true"
    val donaciones = System.getenv("ECOSUMA_DONACIONES_ENABLED") == "true"
    check(!(programas || donaciones) || notificaciones) {
        "Los programas ambientales y las donaciones requieren PostgreSQL y notificaciones"
    }

    val recoveryEmailQueue = if (postgresEnabled) {
        JwtService.verifier()
        DatabaseFactory.init()
        monitor.subscribe(ApplicationStopped) { DatabaseFactory.close() }
        programarVencimientoCanjes()
        if (notificaciones) programarNotificaciones()
        if (programas) programarRecordatoriosCampanas()
        RecoveryEmailQueue(this).also { queue ->
            monitor.subscribe(ApplicationStopping) { queue.cerrar() }
        }
    } else null
    val estadisticas = if (postgresEnabled && System.getenv("ECOSUMA_ESTADISTICAS_ENABLED") == "true") {
        val repo = EstadisticasRepository()
        if (runBlocking { repo.disponible() }) repo else {
            environment.log.warn("Estadísticas deshabilitadas por incompatibilidad SQL")
            null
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
            beneficioRoutes()
            dashboardRoutes()
            estadisticas?.let { estadisticasRoutes(it) }
            if (notificaciones) notificationRoutes()
            if (programas) programasAmbientalesRoutes()
            if (donaciones) donacionRoutes()
        }

        get("/") {
            call.respondText("EcoSuma API activa - Prueba de SSH")
        }
    }
}
