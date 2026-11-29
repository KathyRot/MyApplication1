
package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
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
    val cantidad: Double,
    val unidadMedida: String,
    val puntosObtenidos: Double,
    val fecha: String,
    val estado: String
)

@Serializable
data class EcoPuntosCiudadanoDto(
    val usuarioId: Long,
    val puntosDisponibles: Double,
    val puntosAcumulados: Double,
    val puntosCanjeados: Double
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
            m.unidad_medida,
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
                SELECT
                    COALESCE(SUM(
                        CASE
                            WHEN tipo = 'GANADO'
                            THEN puntos
                            ELSE 0
                        END
                    ), 0) AS acumulados,

                    COALESCE(SUM(
                        CASE
                            WHEN tipo = 'CANJEADO'
                            THEN puntos
                            ELSE 0
                        END
                    ), 0) AS canjeados

                FROM public.movimientos_ecopuntos
                WHERE id_usuario = ?
            """.trimIndent()

            DatabaseFactory.getConnection().use { connection ->

                connection.prepareStatement(sql).use { statement ->

                    statement.setLong(1, usuarioId)

                    statement.executeQuery().use { rs ->

                        check(rs.next()) {
                            "No se pudo consultar el saldo"
                        }

                        val acumulados =
                            rs.getBigDecimal("acumulados")

                        val canjeados =
                            rs.getBigDecimal("canjeados")

                        EcoPuntosCiudadanoDto(
                            usuarioId = usuarioId,
                            puntosDisponibles =
                                acumulados.subtract(canjeados)
                                    .toDouble(),
                            puntosAcumulados =
                                acumulados.toDouble(),
                            puntosCanjeados =
                                canjeados.toDouble()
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
            cantidad = rs.getBigDecimal("cantidad").toDouble(),
            unidadMedida = rs.getString("unidad_medida"),
            puntosObtenidos =
                rs.getBigDecimal("puntos_obtenidos").toDouble(),
            fecha = rs.getObject(
                "fecha_registro",
                OffsetDateTime::class.java
            ).toString(),
            estado = rs.getString("estado")
        )
    }
}
