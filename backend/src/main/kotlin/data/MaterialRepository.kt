package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.models.Material
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class MaterialWebDto(
    val id: Long,
    val nombre: String,
    val unidadMedida: String,
    val puntosPorUnidad: JsonPrimitive,
    val activo: Boolean
)

class MaterialRepository {

    fun consultarParaAdministracion(): List<MaterialWebDto> {
        val sql = """
            SELECT id_material, nombre, unidad_medida, puntos_por_unidad, activo
            FROM public.materiales ORDER BY id_material
        """.trimIndent()
        return DatabaseFactory.getConnection().use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) {
                            add(MaterialWebDto(
                                id = result.getLong("id_material"),
                                nombre = result.getString("nombre"),
                                unidadMedida = result.getString("unidad_medida"),
                                puntosPorUnidad = JsonPrimitive(result.getBigDecimal("puntos_por_unidad")),
                                activo = result.getBoolean("activo")
                            ))
                        }
                    }
                }
            }
        }
    }

    // Consultar materiales activos desde PostgreSQL
    fun obtenerTodos(): List<Material> {

        val materiales = mutableListOf<Material>()

        val sql = """
            SELECT
                id_material,
                nombre,
                puntos_por_unidad,
                activo
            FROM materiales
            WHERE activo = true
            ORDER BY id_material
        """.trimIndent()

        DatabaseFactory.getConnection().use { connection ->

            connection.prepareStatement(sql).use { statement ->

                statement.executeQuery().use { resultado ->

                    while (resultado.next()) {

                        materiales.add(
                            Material(
                                id = resultado.getInt("id_material"),
                                nombre = resultado.getString("nombre"),
                                categoria = "Sin categoría",
                                puntosPorKg = resultado
                                    .getBigDecimal("puntos_por_unidad")
                                    .toInt(),
                                activo = resultado.getBoolean("activo")
                            )
                        )
                    }
                }
            }
        }

        return materiales
    }

    // Buscar un material activo por ID
    fun buscarPorId(id: Int): Material? {

        val sql = """
            SELECT
                id_material,
                nombre,
                puntos_por_unidad,
                activo
            FROM materiales
            WHERE id_material = ?
              AND activo = true
        """.trimIndent()

        DatabaseFactory.getConnection().use { connection ->

            connection.prepareStatement(sql).use { statement ->

                statement.setInt(1, id)

                statement.executeQuery().use { resultado ->

                    if (resultado.next()) {

                        return Material(
                            id = resultado.getInt("id_material"),
                            nombre = resultado.getString("nombre"),
                            categoria = "Sin categoría",
                            puntosPorKg = resultado
                                .getBigDecimal("puntos_por_unidad")
                                .toInt(),
                            activo = resultado.getBoolean("activo")
                        )
                    }
                }
            }
        }

        return null
    }
}
