package com.ecosuma.data

import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopping
import java.sql.SQLException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal suspend fun procesarLoteCampanas(repo: ProgramasAmbientalesRepository, errorSql: (String?) -> Unit) {
    for (candidato in repo.candidatos()) {
        currentCoroutineContext().ensureActive()
        try {
            repo.procesarRecordatorio(candidato)
        } catch (e: SQLException) {
            if (e.sqlState == "42501") throw e
            errorSql(e.sqlState)
        }
    }
}

internal fun Application.programarRecordatoriosCampanas() {
    val repo = ProgramasAmbientalesRepository()
    val log = environment.log
    val tarea = launch {
        while (isActive) {
            val inicio = System.nanoTime()
            try {
                procesarLoteCampanas(repo) { log.warn("Recordatorio de campaña revertido. SQLSTATE={}", it) }
            } catch (e: SQLException) {
                log.warn("No se pudo procesar el lote de campañas. SQLSTATE={}", e.sqlState)
            }
            val transcurrido = (System.nanoTime() - inicio) / 1_000_000
            delay((300_000L - transcurrido).coerceAtLeast(1))
        }
    }
    monitor.subscribe(ApplicationStopping) { tarea.cancel() }
}
