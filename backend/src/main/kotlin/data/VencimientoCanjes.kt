package com.ecosuma.data

import com.ecosuma.database.SecurityJdbc
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopping
import java.sql.SQLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class VencimientoCanjesRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun vencidos(): List<Long> =
        jdbc.trabajo("SELECT id_canje FROM ecosuma_worker.listar_canjes_vencidos(?)", 100) {
            it.getLong("id_canje")
        }

    suspend fun procesar(id: Long): Boolean =
        jdbc.trabajo("SELECT procesado FROM ecosuma_worker.procesar_canje_vencido(?)", id) {
            it.getBoolean("procesado")
        }.single()
}

internal fun Application.programarVencimientoCanjes() {
    val repo = VencimientoCanjesRepository()
    val log = environment.log
    val tarea = launch {
        while (isActive) {
            try {
                for (id in repo.vencidos()) {
                    if (!isActive) break
                    try {
                        repo.procesar(id)
                    } catch (e: SQLException) {
                        if (e.sqlState == "42501") throw e
                        log.warn("No se pudo procesar un canje vencido. SQLSTATE={}", e.sqlState)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SQLException) {
                log.warn("No se pudo ejecutar el lote de canjes vencidos. SQLSTATE={}", e.sqlState)
            }
            delay(5 * 60 * 1000L)
        }
    }
    monitor.subscribe(ApplicationStopping) { tarea.cancel() }
}
