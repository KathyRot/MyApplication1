package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.models.CentroAcopio
import com.ecosuma.models.ActualizarCentroRequest
import java.sql.ResultSet

class CentroAcopioRepository {

    // Convertir los datos de PostgreSQL al modelo Kotlin
    internal fun convertirCentro(resultado: ResultSet): CentroAcopio {
        return CentroAcopio(
            id = resultado.getLong("id_centro"),
            nombre = resultado.getString("nombre"),
            direccion = resultado.getString("direccion"),
            latitud = resultado.getObject("latitud")?.let {
                (it as Number).toDouble()
            },
            longitud = resultado.getObject("longitud")?.let {
                (it as Number).toDouble()
            },
            horario = resultado.getString("horario") ?: "",
            telefono = resultado.getString("telefono") ?: "",
            activo = resultado.getBoolean("activo")
        )
    }

    // Obtener todos los centros activos con coordenadas
    fun obtenerTodos(soloActivos: Boolean = true): List<CentroAcopio> {

        val centros = mutableListOf<CentroAcopio>()

        val sql = """
            SELECT id_centro, nombre, direccion,
                   latitud, longitud, horario, telefono, activo
            FROM centros_acopio
            WHERE (NOT ? OR activo)
              
            ORDER BY id_centro
        """.trimIndent()

        DatabaseFactory.getConnection().use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.setBoolean(1, soloActivos)
                statement.executeQuery().use { resultado ->
                    while (resultado.next()) {
                        centros.add(convertirCentro(resultado))
                    }
                }
            }
        }

        return centros
    }

    fun crear(datos: ActualizarCentroRequest): CentroAcopio {
        val sql = """
            INSERT INTO centros_acopio (nombre, direccion, latitud, longitud, horario, telefono, activo)
            VALUES (?, ?, ?, ?, ?, ?, TRUE)
            RETURNING id_centro, nombre, direccion, latitud, longitud, horario, telefono, activo
        """.trimIndent()
        return DatabaseFactory.getConnection().use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.setString(1, datos.nombre.trim())
                statement.setString(2, datos.direccion.trim())
                statement.setObject(3, datos.latitud)
                statement.setObject(4, datos.longitud)
                statement.setString(5, datos.horario.trim())
                statement.setString(6, datos.telefono.trim())
                statement.executeQuery().use { result ->
                    check(result.next())
                    convertirCentro(result)
                }
            }
        }
    }

    // Buscar un centro activo por ID
    fun buscarPorId(id: Long): CentroAcopio? {

        val sql = """
            SELECT id_centro, nombre, direccion,
                   latitud, longitud, horario, telefono, activo
            FROM centros_acopio
            WHERE id_centro = ?
              AND activo = true
              
        """.trimIndent()

        DatabaseFactory.getConnection().use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.setLong(1, id)

                statement.executeQuery().use { resultado ->
                    if (resultado.next()) {
                        return convertirCentro(resultado)
                    }
                }
            }
        }

        return null
    }
}
