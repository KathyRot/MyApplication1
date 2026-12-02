package com.ecosuma.notifications

import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopping
import java.sql.SQLException
import java.util.UUID
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class ReservaEnvio(val id: Long, val reserva: UUID)

internal class DestinoEnvio(val token: String, val idPublico: UUID, val canal: String)

internal interface ColaNotificaciones {
    suspend fun reclamar(limite: Int): List<ReservaEnvio>
    suspend fun iniciar(reserva: ReservaEnvio): DestinoEnvio?
    suspend fun resolver(reserva: ReservaEnvio, resultado: ResultadoEnvioDispositivo)
    suspend fun recuperar()
    suspend fun purgar()
}

internal class ColaPostgres : ColaNotificaciones {
    override suspend fun reclamar(limite: Int) = conexion007 { c ->
        c.consultar007("SELECT * FROM public.reclamar_envios_notificacion(?)", limite) {
            ReservaEnvio(it.getLong("id_envio"), it.getObject("id_reserva", UUID::class.java))
        }
    }

    override suspend fun iniciar(reserva: ReservaEnvio) = conexion007 { c ->
        c.consultar007("SELECT * FROM public.iniciar_intento_envio(?, ?)", reserva.id, reserva.reserva) {
            if (it.getString("estado") == "OMITIDO") null
            else DestinoEnvio(it.getString("token_fcm"),
                it.getObject("id_publico", UUID::class.java), it.getString("canal_android"))
        }.single()
    }

    override suspend fun resolver(reserva: ReservaEnvio, resultado: ResultadoEnvioDispositivo) {
        conexion007 { c ->
            c.consultar007("SELECT * FROM public.registrar_resultado_envio(?, ?, ?, ?, ?, ?, ?)",
                reserva.id, reserva.reserva, resultado.estado.name, resultado.mensajeId,
                resultado.codigoError, null, resultado.noReintentarAntes) { Unit }.single()
        }
    }

    override suspend fun recuperar() {
        conexion007 { c ->
            c.consultar007("SELECT * FROM public.recuperar_reservas_envio_vencidas(?)", 50) { Unit }.single()
        }
    }

    override suspend fun purgar() {
        // Acotar cada transacción y continuar mientras se elimine un lote completo.
        do {
            val mas = conexion007 { c ->
                c.consultar007("SELECT * FROM public.purgar_notificaciones_vencidas(?)", 1000) {
                    maxOf(it.getInt(1), it.getInt(2), it.getInt(3)) >= 1000
                }.single()
            }
        } while (mas)
    }
}

internal suspend fun procesarLote007(
    cola: ColaNotificaciones,
    enviar: suspend (ReservaEnvio, DestinoEnvio) -> ResultadoEnvioDispositivo = NotificationProcessor::procesarReserva,
    errorSql: (String?) -> Unit
) = coroutineScope {
    // Tres envíos en paralelo dejan conexiones disponibles para el resto del backend.
    for (reserva in cola.reclamar(3)) launch {
        try {
            val destino = cola.iniciar(reserva) ?: return@launch
            cola.resolver(reserva, enviar(reserva, destino))
        } catch (e: SQLException) {
            if (e.sqlState != "P0704" && e.sqlState != "P0002") errorSql(e.sqlState)
        }
    }
}

internal fun Application.programarNotificaciones() {
    val cola = ColaPostgres()
    val log = environment.log
    fun programar(intervalo: Long, tarea: suspend () -> Unit) {
        val job = launch {
            while (isActive) {
                val inicio = System.nanoTime()
                try {
                    tarea()
                } catch (e: SQLException) {
                    log.warn("Operación de cola 007 fallida. SQLSTATE={}", e.sqlState)
                }
                val transcurrido = (System.nanoTime() - inicio) / 1_000_000
                delay((intervalo - transcurrido).coerceAtLeast(1))
            }
        }
        monitor.subscribe(ApplicationStopping) { job.cancel() }
    }
    if (FirebaseService.estaHabilitado()) {
        programar(30_000) {
            val disponible = try {
                FirebaseService.inicializar()
            } catch (_: Exception) {
                log.warn("Inicialización de Firebase no disponible")
                false
            }
            if (disponible) procesarLote007(cola) { log.warn("Envío 007 pendiente de recuperación. SQLSTATE={}", it) }
        }
    }
    programar(60_000, cola::recuperar)
    programar(86_400_000, cola::purgar)
}
