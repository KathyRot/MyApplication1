package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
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
    val estado: String
)

@Serializable
data class CrearEntregaWebRequest(
    val idCiudadano: Long,
    val idMaterial: Long,
    val cantidad: JsonPrimitive
)

data class FiltrosEntregasWeb(
    val idCentro: Long?,
    val idCiudadano: Long?,
    val estado: EstadoEntrega?,
    val desde: OffsetDateTime?,
    val hasta: OffsetDateTime?,
    val antesDeId: Long?
)

internal class ErrorEntregaWeb(val motivo: Motivo) : RuntimeException() {
    enum class Motivo { CIUDADANO, MATERIAL, CANTIDAD, NO_ENCONTRADA, ESTADO }
}

class EntregasWebRepository {
    private val centros = CentroMaterialRepository()
    private val columnas = "id_registro, id_usuario, id_material, id_centro, cantidad, puntos_obtenidos, fecha_registro, estado"

    suspend fun consultar(filtros: FiltrosEntregasWeb, idTrabajador: Long?): List<EntregaWebDto>? =
        if (idTrabajador == null) {
            withContext(Dispatchers.IO) {
                DatabaseFactory.getConnection().use { consultar(it, filtros) }
            }
        } else {
            centros.conCentroAsignado(idTrabajador) { connection, centro ->
                consultar(connection, filtros.copy(idCentro = centro.id))
            }
        }

    private fun consultar(connection: Connection, filtros: FiltrosEntregasWeb): List<EntregaWebDto> {
        val sql = """
            SELECT $columnas FROM public.registros_reciclaje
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
                buildList { while (result.next()) add(convertir(result)) }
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
            INSERT INTO public.registros_reciclaje
                (id_usuario, id_material, id_centro, cantidad, puntos_obtenidos, estado)
            VALUES (?, ?, ?, ?, 0, 'PENDIENTE')
            RETURNING $columnas
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.setLong(1, datos.idCiudadano)
            statement.setLong(2, datos.idMaterial)
            statement.setLong(3, centro.id)
            statement.setBigDecimal(4, cantidad)
            statement.executeQuery().use { result ->
                check(result.next())
                if (result.getBigDecimal("cantidad").compareTo(cantidad) != 0) {
                    throw ErrorEntregaWeb(ErrorEntregaWeb.Motivo.CANTIDAD)
                }
                convertir(result)
            }
        }
    }

    suspend fun rechazar(idTrabajador: Long, idEntrega: Long): EntregaWebDto? =
        centros.conCentroAsignado(idTrabajador) { connection, centro ->
            val bloquear = """
                SELECT estado FROM public.registros_reciclaje
                WHERE id_registro = ? AND id_centro = ? FOR UPDATE
            """.trimIndent()
            connection.prepareStatement(bloquear).use { statement ->
                statement.setLong(1, idEntrega)
                statement.setLong(2, centro.id)
                statement.executeQuery().use { result ->
                    if (!result.next()) throw ErrorEntregaWeb(ErrorEntregaWeb.Motivo.NO_ENCONTRADA)
                    if (result.getString("estado") != EstadoEntrega.PENDIENTE.name) {
                        throw ErrorEntregaWeb(ErrorEntregaWeb.Motivo.ESTADO)
                    }
                }
            }

            val sql = """
                UPDATE public.registros_reciclaje SET estado = 'RECHAZADO', puntos_obtenidos = 0
                WHERE id_registro = ? AND id_centro = ? AND estado = 'PENDIENTE'
                RETURNING $columnas
            """.trimIndent()
            connection.prepareStatement(sql).use { statement ->
                statement.setLong(1, idEntrega)
                statement.setLong(2, centro.id)
                statement.executeQuery().use { result ->
                    check(result.next())
                    convertir(result)
                }
            }
        }

    private fun convertir(result: ResultSet) = EntregaWebDto(
        id = result.getLong("id_registro"),
        idCiudadano = result.getLong("id_usuario"),
        idCentro = result.getLong("id_centro"),
        idMaterial = result.getLong("id_material"),
        cantidad = JsonPrimitive(result.getBigDecimal("cantidad")),
        puntosObtenidos = JsonPrimitive(result.getBigDecimal("puntos_obtenidos")),
        fechaRegistro = result.getObject("fecha_registro", OffsetDateTime::class.java).toString(),
        estado = result.getString("estado")
    )
}
