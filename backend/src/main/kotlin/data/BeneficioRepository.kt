package com.ecosuma.data

import com.ecosuma.database.SecurityJdbc
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class BeneficioDto(
    val id: Long,
    val nombre: String,
    val descripcion: String?,
    val puntosRequeridos: JsonPrimitive,
    val stock: Int,
    val disponible: Boolean,
    val fechaRegistro: String,
    val activo: Boolean
)

@Serializable
data class CanjeCiudadanoDto(
    val id: Long,
    val beneficioId: Long,
    val beneficio: String,
    val puntosUtilizados: JsonPrimitive,
    val fechaCanje: String,
    val estado: String,
    val usuarioId: Long,
    val fechaVencimiento: String?,
    val fechaConfirmacion: String?,
    val fechaCancelacion: String?,
    val motivoCancelacion: String?,
    val origenCancelacion: String?
)

@Serializable
internal data class SaldoCanjeDto(
    val acumulados: JsonPrimitive, val descontados: JsonPrimitive, val devueltos: JsonPrimitive,
    val disponibles: JsonPrimitive, val canjeadosNetos: JsonPrimitive, val beneficiosCanjeados: Long
)

@Serializable
internal data class MovimientoEcoPuntosDto(
    val idMovimiento: Long, val idRegistro: Long?, val idCanje: Long?,
    val tipo: String, val puntos: JsonPrimitive, val fechaMovimiento: String
)

internal class BeneficioRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun obtenerBeneficios(actor: ActorOperacion, disponibles: Boolean, despues: Long?, limite: Int) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_beneficios(?, ?, ?::bigint, ?, ?)",
            actor.id, disponibles, despues, limite, actor.version, convertir = ::beneficio)

    suspend fun buscarBeneficio(actor: ActorOperacion, id: Long) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.obtener_beneficio(?, ?, ?)",
            actor.id, id, actor.version, convertir = ::beneficio).single()

    suspend fun crear(actor: ActorOperacion, nombre: String, descripcion: String?, costo: BigDecimal, stock: Int) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.crear_beneficio(?, ?, ?::text, ?, ?, ?)",
            actor.id, nombre, descripcion, costo, stock, actor.version, convertir = ::beneficio).single()

    suspend fun editar(actor: ActorOperacion, id: Long, nombre: String, descripcion: String?, costo: BigDecimal, motivo: String) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.editar_beneficio(?, ?, ?, ?::text, ?, ?, ?)",
            actor.id, id, nombre, descripcion, costo, motivo, actor.version, convertir = ::beneficio).single()

    suspend fun desactivar(actor: ActorOperacion, id: Long, motivo: String) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.desactivar_beneficio(?, ?, ?, ?)",
            actor.id, id, motivo, actor.version, convertir = ::beneficio).single()

    suspend fun reactivar(actor: ActorOperacion, id: Long, motivo: String) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.reactivar_beneficio(?, ?, ?, ?)",
            actor.id, actor.version, id, motivo, convertir = ::beneficio).single()

    suspend fun ajustarStock(actor: ActorOperacion, id: Long, variacion: Int, motivo: String) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.ajustar_stock_beneficio(?, ?, ?, ?, ?)",
            actor.id, id, variacion, motivo, actor.version, convertir = ::beneficio).single()

    suspend fun solicitar(actor: ActorOperacion, id: Long, clave: UUID) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.solicitar_canje(?, ?, ?, ?)",
            actor.id, id, clave, actor.version, convertir = ::canje).single()

    suspend fun confirmar(actor: ActorOperacion, id: Long) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.confirmar_canje(?, ?, ?)",
            actor.id, id, actor.version, convertir = ::canje).single()

    suspend fun cancelar(actor: ActorOperacion, id: Long, motivo: String) =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.cancelar_canje(?, ?, ?, ?)",
            actor.id, id, motivo, actor.version, convertir = ::canje).single()

    suspend fun obtenerHistorialCanjes(
        actor: ActorOperacion, usuario: Long?, estado: String?, fecha: OffsetDateTime?, antes: Long?, limite: Int
    ) = if (usuario == null) {
        jdbc.operacion("SELECT * FROM ecosuma_estadisticas.historial_canjes_propio(?, ?, ?::text, ?::timestamptz, ?::bigint, ?)",
            actor.id, actor.version, estado, fecha, antes, limite, convertir = ::canje)
    } else {
        jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_canjes(?, ?, ?, ?::text, ?::timestamptz, ?::bigint, ?)",
            actor.id, actor.version, usuario, estado, fecha, antes, limite, convertir = ::canje)
    }

    suspend fun buscarCanje(actor: ActorOperacion, id: Long): CanjeCiudadanoDto? =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.obtener_canje(?, ?, ?)",
            actor.id, actor.version, id, convertir = ::canje).singleOrNull()

    suspend fun saldo(actor: ActorOperacion, titular: Long): SaldoCanjeDto =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.consultar_saldo_canje(?, ?, ?)",
            actor.id, actor.version, titular) {
            SaldoCanjeDto(
                JsonPrimitive(it.getBigDecimal("acumulados")), JsonPrimitive(it.getBigDecimal("descontados")),
                JsonPrimitive(it.getBigDecimal("devueltos")), JsonPrimitive(it.getBigDecimal("disponibles")),
                JsonPrimitive(it.getBigDecimal("canjeados_netos")), it.getLong("beneficios_canjeados")
            )
        }.single()

    suspend fun movimientos(actor: ActorOperacion, titular: Long?, fecha: OffsetDateTime?, antes: Long?, limite: Int) =
        if (titular == null) {
            jdbc.operacion("SELECT * FROM ecosuma_estadisticas.movimientos_ecopuntos_propios(?, ?, ?::timestamptz, ?::bigint, ?)",
                actor.id, actor.version, fecha, antes, limite, convertir = ::movimiento)
        } else {
            jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_movimientos_ecopuntos(?, ?, ?, ?::timestamptz, ?::bigint, ?)",
                actor.id, actor.version, titular, fecha, antes, limite, convertir = ::movimiento)
        }

    private fun movimiento(rs: ResultSet) = MovimientoEcoPuntosDto(
        rs.getLong("id_movimiento"), (rs.getObject("id_registro") as Number?)?.toLong(),
        (rs.getObject("id_canje") as Number?)?.toLong(), rs.getString("tipo"),
        JsonPrimitive(rs.getBigDecimal("puntos")), requireNotNull(rs.fecha("fecha_movimiento"))
    )

    private fun beneficio(rs: ResultSet): BeneficioDto {
        val activo = rs.getBoolean("activo")
        val stock = rs.getInt("stock")
        return BeneficioDto(
            rs.getLong("id_beneficio"), rs.getString("nombre"), rs.getString("descripcion"),
            JsonPrimitive(rs.getBigDecimal("puntos_requeridos")), stock, activo && stock > 0,
            requireNotNull(rs.fecha("fecha_registro")), activo
        )
    }

    private fun canje(rs: ResultSet) = CanjeCiudadanoDto(
        rs.getLong("id_canje"), rs.getLong("id_beneficio"), rs.getString("nombre_beneficio"),
        JsonPrimitive(rs.getBigDecimal("puntos_utilizados")), requireNotNull(rs.fecha("fecha_canje")),
        rs.getString("estado"), rs.getLong("id_usuario"), rs.fecha("fecha_vencimiento"),
        rs.fecha("fecha_confirmacion"), rs.fecha("fecha_cancelacion"), rs.getString("motivo_cancelacion"),
        rs.getString("origen_cancelacion")
    )

    private fun ResultSet.fecha(columna: String): String? =
        getObject(columna, OffsetDateTime::class.java)?.toString()
}
