package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.notifications.TipoNotificacion
import com.ecosuma.notifications.consultar007
import com.ecosuma.notifications.notificacionesHabilitadas
import com.ecosuma.notifications.notificarEvento007
import com.ecosuma.notifications.transaccion007
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

class BeneficioRepository {
    suspend fun obtenerBeneficios(actor: Long, disponibles: Boolean, despues: Long?, limite: Int) =
        consultar("SELECT * FROM public.listar_beneficios(?, ?, ?, ?)",
            listOf(actor, disponibles, despues, limite), ::beneficio)

    suspend fun buscarBeneficio(actor: Long, id: Long) =
        consultar("SELECT * FROM public.obtener_beneficio(?, ?)", listOf(actor, id), ::beneficio).single()

    suspend fun crear(actor: Long, nombre: String, descripcion: String?, costo: BigDecimal, stock: Int) =
        consultar("SELECT * FROM public.crear_beneficio(?, ?, ?, ?, ?)",
            listOf(actor, nombre, descripcion, costo, stock), ::beneficio).single()

    suspend fun editar(actor: Long, id: Long, nombre: String, descripcion: String?, costo: BigDecimal, motivo: String) =
        consultar("SELECT * FROM public.editar_beneficio(?, ?, ?, ?, ?, ?)",
            listOf(actor, id, nombre, descripcion, costo, motivo), ::beneficio).single()

    suspend fun desactivar(actor: Long, id: Long, motivo: String) =
        consultar("SELECT * FROM public.desactivar_beneficio(?, ?, ?)", listOf(actor, id, motivo), ::beneficio).single()

    suspend fun ajustarStock(actor: Long, id: Long, variacion: Int, motivo: String) =
        consultar("SELECT * FROM public.ajustar_stock_beneficio(?, ?, ?, ?)",
            listOf(actor, id, variacion, motivo), ::beneficio).single()

    suspend fun solicitar(actor: Long, id: Long, clave: UUID) =
        consultarCanjes("public.solicitar_canje(?, ?, ?)", listOf(actor, id, clave)).single()

    suspend fun confirmar(actor: Long, id: Long) =
        resolverCanje("public.confirmar_canje(?, ?)", listOf(actor, id), TipoNotificacion.CANJE_REALIZADO)

    suspend fun cancelar(actor: Long, id: Long, motivo: String) =
        resolverCanje("public.cancelar_canje(?, ?, ?)", listOf(actor, id, motivo), TipoNotificacion.CANJE_CANCELADO)

    suspend fun obtenerHistorialCanjes(
        actor: Long, usuario: Long, estado: String?, fecha: OffsetDateTime?, antes: Long?, limite: Int
    ) = consultarCanjes("public.listar_historial_canjes(?, ?, ?, ?, ?, ?)",
        listOf(actor, usuario, estado, fecha, antes, limite), "ORDER BY c.fecha_canje DESC, c.id_canje DESC")

    // La 006 no define función de detalle. La consulta reproduce el ámbito del historial.
    suspend fun buscarCanje(actor: Long, id: Long): CanjeCiudadanoDto? = consultar(
        """
        WITH actor AS MATERIALIZED (SELECT public.rol_actor_canje(?) AS rol)
        SELECT c.*, b.nombre AS beneficio
        FROM public.canjes c JOIN public.beneficios b USING (id_beneficio)
        CROSS JOIN actor a
        WHERE c.id_canje = ? AND (a.rol = 'ADMINISTRADOR' OR (a.rol = 'CIUDADANO' AND c.id_usuario = ?))
        """.trimIndent(), listOf(actor, id, actor), ::canje
    ).singleOrNull()

    suspend fun vencidos(): List<Long> = consultar(
        "SELECT id_canje FROM public.listar_canjes_vencidos(?)", listOf(100)
    ) { it.getLong("id_canje") }

    suspend fun procesarVencido(id: Long): Boolean = withContext(Dispatchers.IO) {
        DatabaseFactory.getConnection().use { c ->
            c.transaccion007 {
                val procesado = c.consultar007("SELECT procesado FROM public.procesar_canje_vencido(?)", id) {
                    it.getBoolean("procesado")
                }.single()
                if (procesado && notificacionesHabilitadas()) {
                    val (usuario, fecha) = c.consultar007(
                        "SELECT id_usuario, fecha_cancelacion FROM public.canjes WHERE id_canje = ?", id
                    ) { it.getLong(1) to it.getObject(2, OffsetDateTime::class.java) }.single()
                    c.notificarEvento007(usuario, TipoNotificacion.CANJE_CANCELADO, id, "CANJE_CANCELADO:$id", fecha)
                }
                procesado
            }
        }
    }

    private suspend fun resolverCanje(origen: String, args: List<Any?>, tipo: TipoNotificacion): CanjeCiudadanoDto =
        withContext(Dispatchers.IO) {
            DatabaseFactory.getConnection().use { c ->
                c.transaccion007 {
                    c.consultar007(sqlCanjes(origen), *args.toTypedArray(), mapear = ::canje).single().also {
                        val fecha = if (tipo == TipoNotificacion.CANJE_REALIZADO) it.fechaConfirmacion else it.fechaCancelacion
                        c.notificarEvento007(it.usuarioId, tipo, it.id, "${tipo.name}:${it.id}",
                            OffsetDateTime.parse(requireNotNull(fecha)))
                    }
                }
            }
        }

    private fun sqlCanjes(origen: String, orden: String = "") =
        "SELECT c.*, (SELECT b.nombre FROM public.beneficios b WHERE b.id_beneficio = c.id_beneficio) AS beneficio FROM $origen c $orden"

    private suspend fun consultarCanjes(origen: String, parametros: List<Any?>, orden: String = "") =
        consultar(sqlCanjes(origen, orden), parametros, ::canje)

    private suspend fun <T> consultar(sql: String, parametros: List<Any?>, convertir: (ResultSet) -> T): List<T> =
        withContext(Dispatchers.IO) {
            DatabaseFactory.getConnection().use { connection ->
                connection.prepareStatement(sql).use { statement ->
                    parametros.forEachIndexed { index, valor -> statement.setObject(index + 1, valor) }
                    statement.executeQuery().use { result ->
                        buildList { while (result.next()) add(convertir(result)) }
                    }
                }
            }
        }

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
        rs.getLong("id_canje"), rs.getLong("id_beneficio"), rs.getString("beneficio"),
        JsonPrimitive(rs.getBigDecimal("puntos_utilizados")), requireNotNull(rs.fecha("fecha_canje")),
        rs.getString("estado"), rs.getLong("id_usuario"), rs.fecha("fecha_vencimiento"),
        rs.fecha("fecha_confirmacion"), rs.fecha("fecha_cancelacion"), rs.getString("motivo_cancelacion"),
        rs.getString("origen_cancelacion")
    )

    private fun ResultSet.fecha(columna: String): String? =
        getObject(columna, OffsetDateTime::class.java)?.toString()
}
