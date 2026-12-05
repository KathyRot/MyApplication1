package com.ecosuma.data

import com.ecosuma.database.SecurityJdbc
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopping
import java.sql.SQLException
import java.time.OffsetDateTime
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class CandidatoRecordatorio(val idCampana: Long, val fechaFin: OffsetDateTime)

internal class RecordatoriosCampanasRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun candidatos(): List<CandidatoRecordatorio> =
        jdbc.trabajo("SELECT id_campana, fecha_fin FROM ecosuma_worker.listar_recordatorios_campana_pendientes(?)", 50) {
            CandidatoRecordatorio(it.getLong("id_campana"), it.getObject("fecha_fin", OffsetDateTime::class.java))
        }

    suspend fun procesarRecordatorio(candidato: CandidatoRecordatorio): Boolean =
        jdbc.trabajo("SELECT aplicado FROM ecosuma_worker.procesar_recordatorio_campana(?, ?)",
            candidato.idCampana, candidato.fechaFin) { it.getBoolean("aplicado") }.single()
}

internal suspend fun procesarLoteCampanas(repo: RecordatoriosCampanasRepository, errorSql: (String?) -> Unit) {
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
    val repo = RecordatoriosCampanasRepository()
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
