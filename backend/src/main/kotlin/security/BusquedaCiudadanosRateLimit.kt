package com.ecosuma.security

import java.util.ArrayDeque
import java.util.concurrent.TimeUnit

internal class BusquedaCiudadanosRateLimit(
    private val limite: Int,
    private val ahora: () -> Long = System::nanoTime
) {
    private val minuto = TimeUnit.MINUTES.toNanos(1)
    private val porActor = mutableMapOf<Long, ArrayDeque<Long>>()
    private var ultimaLimpieza = ahora()

    init {
        require(limite > 0) { "El límite de búsqueda por minuto debe ser positivo" }
    }

    @Synchronized
    fun segundosParaReintentar(idActor: Long): Long? {
        val instante = ahora()
        if (instante - ultimaLimpieza >= minuto) {
            porActor.values.removeIf { instante - it.last >= minuto }
            ultimaLimpieza = instante
        }

        val solicitudes = porActor.getOrPut(idActor) { ArrayDeque() }
        while (solicitudes.isNotEmpty() && instante - solicitudes.first >= minuto) {
            solicitudes.removeFirst()
        }
        if (solicitudes.size >= limite) {
            val restante = minuto - (instante - solicitudes.first)
            return (restante - 1) / TimeUnit.SECONDS.toNanos(1) + 1
        }
        solicitudes.addLast(instante)
        return null
    }
}
