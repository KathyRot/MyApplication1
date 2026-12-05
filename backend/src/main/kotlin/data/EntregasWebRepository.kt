package com.ecosuma.data

import com.ecosuma.database.SecurityJdbc
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.OffsetDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
enum class EstadoEntrega { PENDIENTE, VALIDADO, RECHAZADO }

@Serializable
data class EntregaWebDto(
    val id: Long,
    val idCiudadano: Long,
    val idCentro: Long,
    val idMaterial: Long,
    val cantidad: JsonPrimitive,
    val puntosObtenidos: JsonPrimitive,
    val fechaRegistro: String,
    val estado: String,
    val puntosPorUnidadRegistro: JsonPrimitive?,
    val fechaResolucion: String?,
    val motivoRechazo: String?,
    val coloniaRegistro: String? = null,
    val unidadMedidaRegistro: String?
)

@Serializable
data class CrearEntregaWebRequest(
    val idCiudadano: Long,
    val idMaterial: Long,
    val cantidad: JsonPrimitive
)

@Serializable
data class RechazarEntregaRequest(val motivo: String)

data class FiltrosEntregasWeb(
    val idCentro: Long?,
    val idCiudadano: Long?,
    val estado: EstadoEntrega?,
    val desde: OffsetDateTime?,
    val hasta: OffsetDateTime?,
    val antesDeId: Long?,
    val limite: Int = 100
)

internal class EntregasWebRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun consultar(actor: ActorOperacion, filtros: FiltrosEntregasWeb, incluirColonia: Boolean): List<EntregaWebDto> =
        jdbc.listarEntregas(actor, filtros = filtros) { convertir(it, incluirColonia) }

    suspend fun registrar(actor: ActorOperacion, datos: CrearEntregaWebRequest, cantidad: BigDecimal): EntregaWebDto =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.registrar_entrega_acopio(?, ?, ?, ?, ?)",
            actor.id, actor.version, datos.idCiudadano, datos.idMaterial, cantidad, convertir = ::convertir).single()

    suspend fun resolver(actor: ActorOperacion, idEntrega: Long, motivo: String? = null): EntregaWebDto =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.resolver_entrega_acopio(?, ?, ?, ?, ?::text)",
            actor.id, actor.version, idEntrega, motivo == null, motivo, convertir = ::convertir).single()

    private fun convertir(result: ResultSet) = convertir(result, incluirColonia = false)

    private fun convertir(result: ResultSet, incluirColonia: Boolean) = EntregaWebDto(
        id = result.getLong("id_registro"),
        idCiudadano = result.getLong("id_usuario"),
        idCentro = result.getLong("id_centro"),
        idMaterial = result.getLong("id_material"),
        cantidad = JsonPrimitive(result.getBigDecimal("cantidad")),
        puntosObtenidos = JsonPrimitive(result.getBigDecimal("puntos_obtenidos")),
        fechaRegistro = result.getObject("fecha_registro", OffsetDateTime::class.java).toString(),
        estado = result.getString("estado"),
        puntosPorUnidadRegistro = result.getBigDecimal("puntos_por_unidad_registro")?.let(::JsonPrimitive),
        fechaResolucion = result.getObject("fecha_resolucion", OffsetDateTime::class.java)?.toString(),
        motivoRechazo = result.getString("motivo_rechazo"),
        coloniaRegistro = if (incluirColonia) result.getString("colonia_registro") else null,
        unidadMedidaRegistro = result.getString("unidad_medida_registro")
    )
}

internal suspend fun <T> SecurityJdbc.listarEntregas(
    actor: ActorOperacion, idRegistro: Long? = null, filtros: FiltrosEntregasWeb, convertir: (ResultSet) -> T
): List<T> = operacion(
    """
        SELECT * FROM ecosuma_operacion.listar_entregas(
            ?, ?, ?::bigint, ?::bigint, ?::bigint, ?::text,
            ?::timestamptz, ?::timestamptz, ?::bigint, ?
        )
    """.trimIndent(),
    actor.id, actor.version, idRegistro, filtros.idCiudadano, filtros.idCentro, filtros.estado?.name,
    filtros.desde, filtros.hasta, filtros.antesDeId, filtros.limite, convertir = convertir
)
