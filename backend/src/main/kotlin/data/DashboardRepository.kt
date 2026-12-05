
package com.ecosuma.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class IndicadoresDashboardDto(
    val puntosDisponibles: JsonPrimitive,
    val puntosAcumulados: JsonPrimitive,
    val kgReciclados: JsonPrimitive,
    val entregasRealizadas: Long,
    val beneficiosCanjeados: Long,
    val puntosCanjeados: JsonPrimitive,
    val puntosDevueltos: JsonPrimitive
)

@Serializable
data class ActividadMensualDto(
    val periodo: String,
    val kgReciclados: JsonPrimitive,
    val entregas: Long,
    val puntos: JsonPrimitive
)

@Serializable
data class MaterialDashboardDto(
    val materialId: Long,
    val material: String,
    val cantidad: JsonPrimitive?,
    val unidadMedida: String?,
    val entregas: Long
)

@Serializable
data class DashboardCiudadanoDto(
    val usuarioId: Long,
    val indicadores: IndicadoresDashboardDto,
    val actividadMensual: List<ActividadMensualDto>,
    val materialesReciclados: List<MaterialDashboardDto>
)

internal class DashboardRepository(private val estadisticas: EstadisticasRepository = EstadisticasRepository()) {
    suspend fun obtenerDashboard(actor: ActorOperacion): DashboardCiudadanoDto = estadisticas.leer(actor) {
        val periodoMensual = periodo(FiltrosEstadisticos(), seisMeses = true)
        val saldo = puntos(periodoMensual).single { it.ambito == "ACTUAL" }
        val validadas = FiltrosEstadisticos(estado = "VALIDADO")
        val historial = PeriodoEstadistico()
        val total = reciclaje(historial, validadas, "REGISTRO", "TOTAL").single()
        val confirmados = canjes(historial, FiltrosEstadisticos(estado = "CONFIRMADO"), "SOLICITUD", false)
            .single().confirmados
        val materiales = reciclaje(historial, validadas, "REGISTRO", "MATERIAL").map { material ->
            MaterialDashboardDto(
                materialId = requireNotNull(material.idMaterial),
                material = requireNotNull(material.material),
                cantidad = when (material.unidadCatalogo) {
                    "kg" -> material.kg
                    "pieza" -> material.piezas
                    else -> null
                },
                unidadMedida = material.unidadCatalogo,
                entregas = material.validadas
            )
        }.sortedWith(compareByDescending<MaterialDashboardDto> { it.entregas }.thenBy { it.material }
            .thenBy { it.unidadMedida == null }.thenBy { it.unidadMedida })
        DashboardCiudadanoDto(
            usuarioId = actor.id,
            indicadores = IndicadoresDashboardDto(
                puntosDisponibles = requireNotNull(saldo.disponibles),
                puntosAcumulados = saldo.acumulados,
                kgReciclados = total.kg,
                entregasRealizadas = total.validadas,
                beneficiosCanjeados = confirmados,
                puntosCanjeados = saldo.utilizadosNetos,
                puntosDevueltos = saldo.devueltos
            ),
            actividadMensual = actividadLegada(periodoMensual),
            materialesReciclados = materiales
        )
    }
}
