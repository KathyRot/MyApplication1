package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.models.ActualizarCentroRequest
import com.ecosuma.models.CentroAcopio
import com.ecosuma.models.CentroMaterial
import java.sql.Connection
import java.sql.ResultSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

class CentroMaterialRepository {
    private val centros = CentroAcopioRepository()

    suspend fun materialesPublicos(idCentro: Long): List<CentroMaterial>? =
        withContext(Dispatchers.IO) {
            DatabaseFactory.getConnection().use { connection ->
                consultarMateriales(connection, idCentro, soloActivos = true)
            }
        }

    suspend fun centrosPublicos(idMaterial: Long): List<CentroAcopio>? =
        withContext(Dispatchers.IO) {
            val sql = """
                SELECT c.*
                FROM materiales m
                LEFT JOIN (
                    centro_materiales cm JOIN centros_acopio c
                        ON c.id_centro = cm.id_centro AND c.activo
                ) ON cm.id_material = m.id_material AND cm.activo
                WHERE m.id_material = ? AND m.activo
                ORDER BY c.id_centro
            """.trimIndent()
            DatabaseFactory.getConnection().use { connection ->
                connection.prepareStatement(sql).use { statement ->
                    statement.setLong(1, idMaterial)
                    statement.executeQuery().use { result ->
                        if (!result.next()) return@withContext null
                        buildList {
                            do {
                                if (result.getObject("id_centro") != null) {
                                    add(centros.convertirCentro(result))
                                }
                            } while (result.next())
                        }
                    }
                }
            }
        }

    suspend fun miCentro(idUsuario: Long): CentroAcopio? =
        conCentroAsignado(idUsuario) { _, centro -> centro }

    suspend fun materialesDeMiCentro(idUsuario: Long): List<CentroMaterial>? =
        conCentroAsignado(idUsuario) { connection, centro ->
            checkNotNull(consultarMateriales(connection, centro.id, soloActivos = false))
        }

    suspend fun actualizarCentro(idUsuario: Long, datos: ActualizarCentroRequest): CentroAcopio? =
        conCentroAsignado(idUsuario, editarCentro = true) { connection, centro ->
            val sql = """
                UPDATE centros_acopio
                SET nombre = ?, direccion = ?, latitud = ?, longitud = ?, horario = ?, telefono = ?
                WHERE id_centro = ?
                RETURNING *
            """.trimIndent()
            connection.prepareStatement(sql).use { statement ->
                statement.setString(1, datos.nombre.trim())
                statement.setString(2, datos.direccion.trim())
                statement.setObject(3, datos.latitud)
                statement.setObject(4, datos.longitud)
                statement.setString(5, datos.horario.trim())
                statement.setString(6, datos.telefono.trim())
                statement.setLong(7, centro.id)
                statement.executeQuery().use { result ->
                    check(result.next())
                    centros.convertirCentro(result)
                }
            }
        }

    enum class CambioMaterial { APLICADO, NO_ENCONTRADO, YA_ASIGNADO }

    suspend fun agregarMaterial(idUsuario: Long, idMaterial: Long): CambioMaterial? =
        conCentroAsignado(idUsuario) { connection, centro ->
            if (!materialActivo(connection, idMaterial)) {
                return@conCentroAsignado CambioMaterial.NO_ENCONTRADO
            }
            val sql = """
                INSERT INTO centro_materiales (id_centro, id_material, fecha_registro)
                VALUES (?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (id_centro, id_material) DO NOTHING
            """.trimIndent()
            connection.prepareStatement(sql).use { statement ->
                statement.setLong(1, centro.id)
                statement.setLong(2, idMaterial)
                if (statement.executeUpdate() == 1) CambioMaterial.APLICADO else CambioMaterial.YA_ASIGNADO
            }
        }

    suspend fun actualizarMaterial(idUsuario: Long, idMaterial: Long, activo: Boolean): CambioMaterial? =
        conCentroAsignado(idUsuario) { connection, centro ->
            if (activo && !materialActivo(connection, idMaterial)) {
                return@conCentroAsignado CambioMaterial.NO_ENCONTRADO
            }
            val sql = """
                UPDATE centro_materiales SET activo = ?
                WHERE id_centro = ? AND id_material = ?
            """.trimIndent()
            connection.prepareStatement(sql).use { statement ->
                statement.setBoolean(1, activo)
                statement.setLong(2, centro.id)
                statement.setLong(3, idMaterial)
                if (statement.executeUpdate() == 1) CambioMaterial.APLICADO else CambioMaterial.NO_ENCONTRADO
            }
        }

    private fun materialActivo(connection: Connection, idMaterial: Long): Boolean =
        connection.prepareStatement(
            "SELECT 1 FROM materiales WHERE id_material = ? AND activo FOR SHARE"
        ).use { statement ->
            statement.setLong(1, idMaterial)
            statement.executeQuery().use { it.next() }
        }

    private fun consultarMateriales(
        connection: Connection,
        idCentro: Long,
        soloActivos: Boolean
    ): List<CentroMaterial>? {
        val filtro = if (soloActivos) "AND c.activo" else ""
        val sql = """
            SELECT m.id_material, m.nombre, m.puntos_por_unidad, m.activo AS material_activo, cm.activo
            FROM centros_acopio c
            LEFT JOIN (
                centro_materiales cm JOIN materiales m ON m.id_material = cm.id_material
            ) ON cm.id_centro = c.id_centro AND (NOT ? OR (cm.activo AND m.activo))
            WHERE c.id_centro = ? $filtro
            ORDER BY m.id_material
        """.trimIndent()
        return connection.prepareStatement(sql).use { statement ->
            statement.setBoolean(1, soloActivos)
            statement.setLong(2, idCentro)
            statement.executeQuery().use { result ->
                if (!result.next()) return null
                buildList {
                    do {
                        if (result.getObject("id_material") != null) add(convertirMaterial(result))
                    } while (result.next())
                }
            }
        }
    }

    private fun convertirMaterial(result: ResultSet) = CentroMaterial(
        idMaterial = result.getLong("id_material"),
        nombre = result.getString("nombre"),
        puntosPorUnidad = JsonPrimitive(result.getBigDecimal("puntos_por_unidad")),
        activo = result.getBoolean("activo"),
        materialActivo = result.getBoolean("material_activo")
    )

    internal suspend fun <T> conCentroAsignado(
        idUsuario: Long,
        editarCentro: Boolean = false,
        operacion: (Connection, CentroAcopio) -> T
    ): T? = withContext(Dispatchers.IO) {
        DatabaseFactory.getConnection().use { connection ->
            connection.autoCommit = false
            try {
                val bloqueoCentro = if (editarCentro) "FOR NO KEY UPDATE OF c" else "FOR SHARE OF c"
                val sql = """
                    SELECT c.*
                    FROM usuarios u
                    JOIN centros_acopio c ON c.id_centro = u.id_centro_acopio
                    WHERE u.id_usuario = ? AND u.activo AND u.rol = 'ACOPIO' AND c.activo
                    FOR SHARE OF u $bloqueoCentro
                """.trimIndent()
                val centro = connection.prepareStatement(sql).use { statement ->
                    statement.setLong(1, idUsuario)
                    statement.executeQuery().use { result ->
                        if (result.next()) centros.convertirCentro(result) else null
                    }
                }
                val respuesta = centro?.let { operacion(connection, it) }
                connection.commit()
                respuesta
            } catch (error: Exception) {
                connection.rollback()
                throw error
            }
        }
    }
}
