
package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.notifications.conexion007
import java.sql.Connection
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

class DashboardRepository(private val conectar: () -> Connection = DatabaseFactory::getConnection) {

    suspend fun obtenerDashboard(
        usuarioId: Long
    ): DashboardCiudadanoDto =
        conexion007(conectar) { connection ->
            connection.estadisticaLectura {

                val indicadoresSql = """
                    SELECT
                        s.disponibles, s.acumulados, s.canjeados_netos,
                        s.devueltos, s.beneficios_canjeados,

                        (
                            SELECT COALESCE(SUM(r.cantidad), 0)
                            FROM public.registros_reciclaje r
                            WHERE r.id_usuario = ?
                              AND r.estado = 'VALIDADO'
                              AND (to_jsonb(r)->>'unidad_medida_registro') = 'kg'
                        ) AS kg_reciclados,

                        (
                            SELECT COUNT(*)
                            FROM public.registros_reciclaje
                            WHERE id_usuario = ?
                              AND estado = 'VALIDADO'
                        ) AS entregas_realizadas
                    FROM public.consultar_saldo_ecopuntos(?, ?) s
                """.trimIndent()

                val indicadores = connection
                    .prepareStatement(indicadoresSql)
                    .use { statement ->

                        for (i in 1..4) {
                            statement.setLong(i, usuarioId)
                        }

                        statement.executeQuery().use { rs ->

                            check(rs.next())

                            IndicadoresDashboardDto(
                                puntosDisponibles = rs.getBigDecimal("disponibles").numeroEstadistico(),
                                puntosAcumulados = rs.getBigDecimal("acumulados").numeroEstadistico(),
                                puntosCanjeados = rs.getBigDecimal("canjeados_netos").numeroEstadistico(),
                                puntosDevueltos = rs.getBigDecimal("devueltos").numeroEstadistico(),

                                kgReciclados =
                                    rs.getBigDecimal(
                                        "kg_reciclados"
                                    ).numeroEstadistico(),

                                entregasRealizadas =
                                    rs.getLong(
                                        "entregas_realizadas"
                                    ),

                                beneficiosCanjeados =
                                    rs.getLong(
                                        "beneficios_canjeados"
                                    )
                            )
                        }
                    }

                val actividadSql = """
                    WITH meses AS (
                        SELECT generate_series(
                            date_trunc(
                                'month',
                                CURRENT_TIMESTAMP AT TIME ZONE
                                    'America/Mexico_City'
                            ) - INTERVAL '5 months',
                            date_trunc(
                                'month',
                                CURRENT_TIMESTAMP AT TIME ZONE
                                    'America/Mexico_City'
                            ),
                            INTERVAL '1 month'
                        ) AS mes
                    ),
                    actividad AS (
                        SELECT
                            date_trunc(
                                'month',
                                r.fecha_registro AT TIME ZONE
                                    'America/Mexico_City'
                            ) AS mes,

                            SUM(
                                CASE
                                    WHEN (to_jsonb(r)->>'unidad_medida_registro') = 'kg'
                                    THEN r.cantidad
                                    ELSE 0
                                END
                            ) AS kg,

                            COUNT(*) AS entregas,

                            SUM(r.puntos_obtenidos) AS puntos

                        FROM public.registros_reciclaje r

                        WHERE r.id_usuario = ?
                          AND r.estado = 'VALIDADO'

                        GROUP BY 1
                    )
                    SELECT
                        TO_CHAR(m.mes, 'YYYY-MM') AS periodo,
                        COALESCE(a.kg, 0) AS kg,
                        COALESCE(a.entregas, 0) AS entregas,
                        COALESCE(a.puntos, 0) AS puntos

                    FROM meses m
                    LEFT JOIN actividad a
                        ON a.mes = m.mes

                    ORDER BY m.mes
                """.trimIndent()

                val actividadMensual = connection
                    .prepareStatement(actividadSql)
                    .use { statement ->

                        statement.setLong(1, usuarioId)

                        statement.executeQuery().use { rs ->

                            buildList {

                                while (rs.next()) {

                                    add(
                                        ActividadMensualDto(
                                            periodo =
                                                rs.getString(
                                                    "periodo"
                                                ),

                                            kgReciclados =
                                                rs.getBigDecimal(
                                                    "kg"
                                                ).numeroEstadistico(),

                                            entregas =
                                                rs.getLong(
                                                    "entregas"
                                                ),

                                            puntos = rs.getBigDecimal("puntos").numeroEstadistico()
                                        )
                                    )
                                }
                            }
                        }
                    }

                val materialesSql = """
                    SELECT
                        m.id_material,
                        m.nombre,
                        (to_jsonb(r)->>'unidad_medida_registro') AS unidad_medida_registro,
                        SUM(r.cantidad) FILTER (WHERE to_jsonb(r)->>'unidad_medida_registro' IS NOT NULL) AS cantidad,
                        COUNT(*) AS entregas

                    FROM public.registros_reciclaje r

                    JOIN public.materiales m
                        ON m.id_material = r.id_material

                    WHERE r.id_usuario = ?
                      AND r.estado = 'VALIDADO'

                    GROUP BY
                        m.id_material,
                        m.nombre,
                        (to_jsonb(r)->>'unidad_medida_registro')

                    ORDER BY entregas DESC, m.nombre
                """.trimIndent()

                val materiales = connection
                    .prepareStatement(materialesSql)
                    .use { statement ->

                        statement.setLong(1, usuarioId)

                        statement.executeQuery().use { rs ->

                            buildList {

                                while (rs.next()) {

                                    add(
                                        MaterialDashboardDto(
                                            materialId =
                                                rs.getLong(
                                                    "id_material"
                                                ),

                                            material =
                                                rs.getString(
                                                    "nombre"
                                                ),

                                            cantidad =
                                                rs.getBigDecimal(
                                                    "cantidad"
                                                )?.numeroEstadistico(),

                                            unidadMedida =
                                                rs.getString(
                                                    "unidad_medida_registro"
                                                ),

                                            entregas =
                                                rs.getLong(
                                                    "entregas"
                                                )
                                        )
                                    )
                                }
                            }
                        }
                    }

                DashboardCiudadanoDto(
                    usuarioId = usuarioId,
                    indicadores = indicadores,
                    actividadMensual = actividadMensual,
                    materialesReciclados = materiales
                )
            }
        }
}
