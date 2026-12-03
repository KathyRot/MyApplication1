package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.notifications.TipoNotificacion
import com.ecosuma.notifications.notificarEvento007
import com.ecosuma.notifications.transaccion007
import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val antesDeId: Long?
)

internal class ErrorEntregaWeb(val motivo: Motivo) : RuntimeException() {
    enum class Motivo { CIUDADANO, MATERIAL, CANTIDAD }
}

class EntregasWebRepository(
    private val conectar: () -> Connection = DatabaseFactory::getConnection
) {
    private val centros = CentroMaterialRepository()
    private val columnas = """
        id_registro, id_usuario, id_material, id_centro, cantidad, puntos_obtenidos, fecha_registro, estado,
        puntos_por_unidad_registro, fecha_resolucion, motivo_rechazo,
        to_jsonb(r)->>'unidad_medida_registro' AS unidad_medida_registro
    """.trimIndent()

    suspend fun consultar(filtros: FiltrosEntregasWeb, idTrabajador: Long?): List<EntregaWebDto>? =
        if (idTrabajador == null) {
            withContext(Dispatchers.IO) {
                conectar().use { consultar(it, filtros, incluirColonia = true) }
            }
        } else {
            centros.conCentroAsignado(idTrabajador) { connection, centro ->
                consultar(connection, filtros.copy(idCentro = centro.id))
            }
        }

    private fun consultar(
        connection: Connection, filtros: FiltrosEntregasWeb, incluirColonia: Boolean = false
    ): List<EntregaWebDto> {
        // Si aún no se aplicó la 005b, la clave ausente también da NULL.
        val colonia = if (incluirColonia) ", to_jsonb(r)->>'colonia_registro' AS colonia_registro" else ""
        val sql = """
            SELECT $columnas$colonia FROM public.registros_reciclaje r
            WHERE (CAST(? AS bigint) IS NULL OR id_centro = ?)
              AND (CAST(? AS bigint) IS NULL OR id_usuario = ?)
              AND (CAST(? AS text) IS NULL OR estado::text = ?)
              AND (CAST(? AS timestamptz) IS NULL OR fecha_registro >= ?)
              AND (CAST(? AS timestamptz) IS NULL OR fecha_registro < ?)
              AND (CAST(? AS bigint) IS NULL OR id_registro < ?)
            ORDER BY id_registro DESC
            LIMIT 100
        """.trimIndent()
        return connection.prepareStatement(sql).use { statement ->
            val valores = listOf(filtros.idCentro, filtros.idCiudadano, filtros.estado?.name,
                filtros.desde, filtros.hasta, filtros.antesDeId)
            valores.forEachIndexed { index, valor ->
                statement.setObject(index * 2 + 1, valor)
                statement.setObject(index * 2 + 2, valor)
            }
            statement.executeQuery().use { result ->
                buildList { while (result.next()) add(convertir(result, incluirColonia)) }
            }
        }
    }

    suspend fun registrar(
        idTrabajador: Long,
        datos: CrearEntregaWebRequest,
        cantidad: BigDecimal
    ): EntregaWebDto? = centros.conCentroAsignado(idTrabajador) { connection, centro ->
        val ciudadano = """
            SELECT 1 FROM public.usuarios
            WHERE id_usuario = ? AND rol = 'CIUDADANO' AND activo FOR SHARE
        """.trimIndent()
        connection.prepareStatement(ciudadano).use { statement ->
            statement.setLong(1, datos.idCiudadano)
            statement.executeQuery().use { result ->
                if (!result.next()) throw ErrorEntregaWeb(ErrorEntregaWeb.Motivo.CIUDADANO)
            }
        }

        val material = """
            SELECT 1 FROM public.materiales m
            JOIN public.centro_materiales cm ON cm.id_material = m.id_material
            WHERE m.id_material = ? AND cm.id_centro = ? AND m.activo AND cm.activo
            FOR SHARE OF m, cm
        """.trimIndent()
        connection.prepareStatement(material).use { statement ->
            statement.setLong(1, datos.idMaterial)
            statement.setLong(2, centro.id)
            statement.executeQuery().use { result ->
                if (!result.next()) throw ErrorEntregaWeb(ErrorEntregaWeb.Motivo.MATERIAL)
            }
        }

        val sql = """
            SELECT $columnas FROM public.registrar_entrega_reciclaje(?, ?, ?, ?) r
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.setLong(1, datos.idCiudadano)
            statement.setLong(2, centro.id)
            statement.setLong(3, datos.idMaterial)
            statement.setBigDecimal(4, cantidad)
            statement.executeQuery().use { result ->
                check(result.next())
                if (result.getBigDecimal("cantidad").compareTo(cantidad) != 0) {
                    throw ErrorEntregaWeb(ErrorEntregaWeb.Motivo.CANTIDAD)
                }
                convertir(result)
            }
        }.also { notificarEntrega(connection, it, TipoNotificacion.RECICLAJE_RECIBIDO, it.fechaRegistro) }
    }

    suspend fun resolver(idTrabajador: Long, idEntrega: Long, motivo: String? = null): EntregaWebDto =
        withContext(Dispatchers.IO) {
            // La función bloquea primero la entrega y verifica la asignación del actor.
            val funcion = if (motivo == null) "validar_entrega_reciclaje(?, ?)"
                else "rechazar_entrega_reciclaje(?, ?, ?)"
            conectar().use { connection ->
                connection.transaccion007 {
                    connection.prepareStatement("SELECT $columnas FROM public.$funcion r").use { statement ->
                        statement.setLong(1, idEntrega)
                        statement.setLong(2, idTrabajador)
                        if (motivo != null) statement.setString(3, motivo)
                        statement.executeQuery().use { result ->
                            check(result.next())
                            convertir(result)
                        }
                    }.also {
                        val tipo = if (motivo == null) TipoNotificacion.RECICLAJE_CONFIRMADO
                            else TipoNotificacion.RECICLAJE_RECHAZADO
                        notificarEntrega(connection, it, tipo, requireNotNull(it.fechaResolucion))
                    }
                }
            }
        }

    private fun notificarEntrega(connection: Connection, entrega: EntregaWebDto, tipo: TipoNotificacion, fecha: String) {
        // La 005/005a acredita el mismo valor devuelto por la resolución, en esta transacción.
        val mensaje = if (tipo == TipoNotificacion.RECICLAJE_CONFIRMADO) {
            val puntos = entrega.puntosObtenidos.content.toBigDecimal().toPlainString()
            "Tu entrega fue validada correctamente. EcoPuntos acreditados: $puntos."
        } else null
        connection.notificarEvento007(entrega.idCiudadano, tipo, entrega.id,
            "${tipo.name}:${entrega.id}", OffsetDateTime.parse(fecha), mensajePrivado = mensaje)
    }

    private fun convertir(result: ResultSet, incluirColonia: Boolean = false) = EntregaWebDto(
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
