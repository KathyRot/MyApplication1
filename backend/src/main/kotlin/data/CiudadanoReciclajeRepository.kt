
package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

class CiudadanoReciclajeRepository {

    private val consultaBase = """
        SELECT
            r.id_registro,
            r.id_usuario,
            r.id_centro,
            r.id_material,
            r.cantidad,
            r.puntos_obtenidos,
            r.fecha_registro,
            r.estado,
            m.nombre AS material,
            to_jsonb(r)->>'unidad_medida_registro' AS unidad_medida_registro,
            c.nombre AS centro
        FROM public.registros_reciclaje r
        INNER JOIN public.materiales m
            ON m.id_material = r.id_material
        INNER JOIN public.centros_acopio c
            ON c.id_centro = r.id_centro
    """.trimIndent()

    // Obtener exclusivamente las entregas del ciudadano
    suspend fun obtenerHistorial(
        usuarioId: Long
    ): List<EntregaCiudadanoDto> =
        withContext(Dispatchers.IO) {

            val sql = """
                $consultaBase
                WHERE r.id_usuario = ?
                ORDER BY r.fecha_registro DESC,
                         r.id_registro DESC
            """.trimIndent()

            DatabaseFactory.getConnection().use { connection ->

                connection.prepareStatement(sql).use { statement ->

                    statement.setLong(1, usuarioId)

                    statement.executeQuery().use { rs ->

                        buildList {
                            while (rs.next()) {
                                add(convertirEntrega(rs))
                            }
                        }
                    }
                }
            }
        }

    // Consultar una entrega verificando su propietario
    suspend fun buscarEntrega(
        registroId: Long,
        usuarioId: Long
    ): EntregaCiudadanoDto? =
        withContext(Dispatchers.IO) {

            val sql = """
                $consultaBase
                WHERE r.id_registro = ?
                  AND r.id_usuario = ?
            """.trimIndent()

            DatabaseFactory.getConnection().use { connection ->

                connection.prepareStatement(sql).use { statement ->

                    statement.setLong(1, registroId)
                    statement.setLong(2, usuarioId)

                    statement.executeQuery().use { rs ->

                        if (rs.next()) {
                            convertirEntrega(rs)
                        } else {
                            null
                        }
                    }
                }
            }
        }

    // Consultar saldo y movimientos de EcoPuntos
    suspend fun obtenerPuntos(
        usuarioId: Long
    ): EcoPuntosCiudadanoDto =
        withContext(Dispatchers.IO) {

            val sql = """
                SELECT acumulados, disponibles, canjeados_netos, devueltos
                FROM public.consultar_saldo_ecopuntos(?, ?)
            """.trimIndent()

            DatabaseFactory.getConnection().use { connection ->

                connection.prepareStatement(sql).use { statement ->

                    statement.setLong(1, usuarioId)
                    statement.setLong(2, usuarioId)

                    statement.executeQuery().use { rs ->

                        check(rs.next()) {
                            "No se pudo consultar el saldo"
                        }

                        EcoPuntosCiudadanoDto(
                            usuarioId = usuarioId,
                            puntosDisponibles = JsonPrimitive(rs.getBigDecimal("disponibles")),
                            puntosAcumulados = JsonPrimitive(rs.getBigDecimal("acumulados")),
                            puntosCanjeados = JsonPrimitive(rs.getBigDecimal("canjeados_netos")),
                            puntosDevueltos = JsonPrimitive(rs.getBigDecimal("devueltos"))
                        )
                    }
                }
            }
        }

    private fun convertirEntrega(
        rs: ResultSet
    ): EntregaCiudadanoDto {

        return EntregaCiudadanoDto(
            id = rs.getLong("id_registro"),
            usuarioId = rs.getLong("id_usuario"),
            centroAcopioId = rs.getLong("id_centro"),
            materialId = rs.getLong("id_material"),
            material = rs.getString("material"),
            centroAcopio = rs.getString("centro"),
            cantidad = JsonPrimitive(rs.getBigDecimal("cantidad")),
            unidadMedida = rs.getString("unidad_medida_registro"),
            puntosObtenidos =
                JsonPrimitive(rs.getBigDecimal("puntos_obtenidos")),
            fecha = rs.getObject(
                "fecha_registro",
                OffsetDateTime::class.java
            ).toString(),
            estado = rs.getString("estado")
        )
    }
}
