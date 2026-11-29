
package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.sql.ResultSet
import java.time.OffsetDateTime

@Serializable
data class BeneficioDto(
    val id: Long,
    val nombre: String,
    val descripcion: String?,
    val puntosRequeridos: Double,
    val stock: Int,
    val disponible: Boolean,
    val fechaRegistro: String
)

@Serializable
data class CanjeCiudadanoDto(
    val id: Long,
    val beneficioId: Long,
    val beneficio: String,
    val puntosUtilizados: Double,
    val fechaCanje: String,
    val estado: String
)

class BeneficioRepository {

    private val consultaBase = """
        SELECT
            id_beneficio,
            nombre,
            descripcion,
            puntos_requeridos,
            stock,
            fecha_registro
        FROM public.beneficios
        WHERE activo = TRUE
    """.trimIndent()

    // Consultar los beneficios activos
    suspend fun obtenerBeneficios(): List<BeneficioDto> =
        withContext(Dispatchers.IO) {

            val sql = """
                $consultaBase
                ORDER BY
                    CASE WHEN stock > 0 THEN 0 ELSE 1 END,
                    puntos_requeridos,
                    nombre
            """.trimIndent()

            DatabaseFactory.getConnection().use { connection ->

                connection.prepareStatement(sql).use { statement ->

                    statement.executeQuery().use { rs ->

                        buildList {

                            while (rs.next()) {

                                add(convertirBeneficio(rs))
                            }
                        }
                    }
                }
            }
        }

    // Consultar un beneficio por su identificador
    suspend fun buscarBeneficio(
        beneficioId: Long
    ): BeneficioDto? =
        withContext(Dispatchers.IO) {

            val sql = """
                $consultaBase
                AND id_beneficio = ?
            """.trimIndent()

            DatabaseFactory.getConnection().use { connection ->

                connection.prepareStatement(sql).use { statement ->

                    statement.setLong(1, beneficioId)

                    statement.executeQuery().use { rs ->

                        if (rs.next()) {

                            convertirBeneficio(rs)

                        } else {

                            null
                        }
                    }
                }
            }
        }

    // Consultar el historial personal de canjes
    suspend fun obtenerHistorialCanjes(
        usuarioId: Long
    ): List<CanjeCiudadanoDto> =
        withContext(Dispatchers.IO) {

            val sql = """
                SELECT
                    c.id_canje,
                    c.id_beneficio,
                    b.nombre AS beneficio,
                    c.puntos_utilizados,
                    c.fecha_canje,
                    c.estado

                FROM public.canjes c

                INNER JOIN public.beneficios b
                    ON b.id_beneficio = c.id_beneficio

                WHERE c.id_usuario = ?

                ORDER BY
                    c.fecha_canje DESC,
                    c.id_canje DESC
            """.trimIndent()

            DatabaseFactory.getConnection().use { connection ->

                connection.prepareStatement(sql).use { statement ->

                    statement.setLong(1, usuarioId)

                    statement.executeQuery().use { rs ->

                        buildList {

                            while (rs.next()) {

                                add(
                                    CanjeCiudadanoDto(
                                        id = rs.getLong(
                                            "id_canje"
                                        ),

                                        beneficioId = rs.getLong(
                                            "id_beneficio"
                                        ),

                                        beneficio = rs.getString(
                                            "beneficio"
                                        ),

                                        puntosUtilizados =
                                            rs.getBigDecimal(
                                                "puntos_utilizados"
                                            ).toDouble(),

                                        fechaCanje = rs.getObject(
                                            "fecha_canje",
                                            OffsetDateTime::class.java
                                        ).toString(),

                                        estado = rs.getString(
                                            "estado"
                                        )
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

    private fun convertirBeneficio(
        rs: ResultSet
    ): BeneficioDto {

        val stock = rs.getInt("stock")

        return BeneficioDto(
            id = rs.getLong("id_beneficio"),

            nombre = rs.getString("nombre"),

            descripcion = rs.getString("descripcion"),

            puntosRequeridos =
                rs.getBigDecimal(
                    "puntos_requeridos"
                ).toDouble(),

            stock = stock,

            disponible = stock > 0,

            fechaRegistro = rs.getObject(
                "fecha_registro",
                OffsetDateTime::class.java
            ).toString()
        )
    }
}
