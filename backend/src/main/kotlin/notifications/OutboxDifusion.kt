package com.ecosuma.notifications

import com.ecosuma.data.trabajo
import com.ecosuma.database.SecurityJdbc
import java.sql.SQLException
import java.util.UUID
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal class OutboxDifusion(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    private data class Reserva(val evento: Long, val id: UUID)

    suspend fun procesarLote(errorSql: (String?) -> Unit) = coroutineScope {
        // Reclamamos solo los eventos que podemos iniciar en paralelo antes de que venza la reserva.
        val reservas = jdbc.trabajo("SELECT * FROM ecosuma_worker.reclamar_eventos_outbox(?)", 3) {
            Reserva(it.getLong("id_evento"), it.getObject("id_reserva", UUID::class.java))
        }
        for (reserva in reservas) launch { procesar(reserva, errorSql) }
    }

    private suspend fun procesar(reserva: Reserva, errorSql: (String?) -> Unit) {
        try {
            do {
                // Cada lote queda confirmado antes de que la cola push pueda ver sus envíos.
                val quedanDestinatarios = jdbc.trabajo(
                    "SELECT * FROM ecosuma_worker.procesar_evento_outbox(?, ?, ?)",
                    reserva.evento, reserva.id, 500, retryAborted = false
                ) {
                    when (it.getString("estado")) {
                        "PROCESANDO" -> true
                        "COMPLETADO" -> false
                        else -> throw SQLException("Estado de outbox inesperado")
                    }
                }.single()
            } while (quedanDestinatarios)
        } catch (error: SQLException) {
            val codigo = error.sqlState
            if (codigo == "P1302") return
            if (codigo == "08007") {
                errorSql(codigo)
                return
            }
            // trabajo ya revirtió y cerró la conexión. PostgreSQL decide el siguiente estado.
            try {
                jdbc.trabajo(
                    "SELECT ecosuma_worker.registrar_error_evento_outbox(?, ?, ?, ?, ?)",
                    reserva.evento, reserva.id, codigo ?: "JDBC", "Error al materializar el evento",
                    codigo?.take(2) in setOf("22", "23")
                ) { Unit }.single()
            } catch (registro: SQLException) {
                if (registro.sqlState != "P1302") errorSql(registro.sqlState)
            }
        }
    }

    suspend fun recuperar(evento: Long, motivo: String) {
        jdbc.trabajo("SELECT ecosuma_worker.recuperar_evento_outbox(?, ?)", evento, motivo) { Unit }.single()
    }

    suspend fun purgar() {
        val limite = 1000
        do {
            val eliminados = jdbc.trabajo("SELECT ecosuma_worker.purgar_outbox_completado(?)", limite) {
                it.getInt(1)
            }.single()
        } while (eliminados == limite)
    }
}
