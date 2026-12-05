package com.ecosuma.data

import com.ecosuma.database.SecurityJdbc
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import java.sql.ResultSet
import java.time.OffsetDateTime

@Serializable
data class EntregaCiudadanoDto(
    val id: Long,
    val usuarioId: Long,
    val centroAcopioId: Long,
    val materialId: Long,
    val material: String,
    val centroAcopio: String,
    val cantidad: JsonPrimitive,
    val unidadMedida: String?,
    val puntosObtenidos: JsonPrimitive,
    val fecha: String,
    val estado: String
)

@Serializable
data class EcoPuntosCiudadanoDto(
    val usuarioId: Long,
    val puntosDisponibles: JsonPrimitive,
    val puntosAcumulados: JsonPrimitive,
    val puntosCanjeados: JsonPrimitive,
    val puntosDevueltos: JsonPrimitive
)

internal class CiudadanoReciclajeRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun obtenerHistorial(
        actor: ActorOperacion, estado: EstadoEntrega?, antesDeId: Long?, limite: Int
    ): List<EntregaCiudadanoDto> =
        historial(actor, null, estado, antesDeId, limite)

    suspend fun buscarEntrega(actor: ActorOperacion, registroId: Long): EntregaCiudadanoDto? =
        historial(actor, registroId, null, null, 1).singleOrNull()

    private suspend fun historial(actor: ActorOperacion, registro: Long?, estado: EstadoEntrega?, antes: Long?, limite: Int) =
        jdbc.operacion("SELECT * FROM ecosuma_estadisticas.historial_reciclaje_propio(?, ?, ?::bigint, ?::text, ?::bigint, ?)",
            actor.id, actor.version, registro, estado?.name, antes, limite, convertir = ::convertirEntrega)

    suspend fun obtenerPuntos(actor: ActorOperacion): EcoPuntosCiudadanoDto =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.consultar_saldo_propio(?, ?)", actor.id, actor.version) { fila ->
            EcoPuntosCiudadanoDto(
                usuarioId = actor.id,
                puntosDisponibles = JsonPrimitive(fila.getBigDecimal("disponibles")),
                puntosAcumulados = JsonPrimitive(fila.getBigDecimal("acumulados")),
                puntosCanjeados = JsonPrimitive(fila.getBigDecimal("canjeados_netos")),
                puntosDevueltos = JsonPrimitive(fila.getBigDecimal("devueltos"))
            )
        }.single()

    private fun convertirEntrega(fila: ResultSet) = EntregaCiudadanoDto(
        id = fila.getLong("id_registro"),
        usuarioId = fila.getLong("id_usuario"),
        centroAcopioId = fila.getLong("id_centro"),
        materialId = fila.getLong("id_material"),
        material = fila.getString("nombre_material"),
        centroAcopio = fila.getString("nombre_centro"),
        cantidad = JsonPrimitive(fila.getBigDecimal("cantidad")),
        unidadMedida = fila.getString("unidad_medida_registro"),
        puntosObtenidos = JsonPrimitive(fila.getBigDecimal("puntos_obtenidos")),
        fecha = fila.getObject("fecha_registro", OffsetDateTime::class.java).toString(),
        estado = fila.getString("estado")
    )
}
