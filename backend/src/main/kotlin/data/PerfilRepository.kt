
package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PerfilRepository {

    suspend fun actualizarPerfil(
        usuarioId: Long,
        nombre: String,
        apellido: String,
        telefono: String?,
        colonia: String?
    ): Boolean = withContext(Dispatchers.IO) {

        val sql = """
            UPDATE public.usuarios
            SET nombre = ?,
                apellido = ?,
                telefono = ?,
                colonia = COALESCE(?, colonia)
            WHERE id_usuario = ?
              AND activo = TRUE
              AND rol = 'CIUDADANO'
        """.trimIndent()

        DatabaseFactory.getConnection().use { connection ->

            connection.prepareStatement(sql).use { statement ->

                statement.setString(1, nombre)
                statement.setString(2, apellido)
                statement.setString(3, telefono)
                statement.setString(4, colonia)
                statement.setLong(5, usuarioId)

                statement.executeUpdate() == 1
            }
        }
    }

    suspend fun actualizarPassword(
        usuarioId: Long,
        hashAnterior: String,
        nuevoHash: String
    ): Boolean = withContext(Dispatchers.IO) {

        val sql = """
            UPDATE public.usuarios
            SET password_hash = ?
            WHERE id_usuario = ?
              AND password_hash = ?
              AND activo = TRUE
              AND rol = 'CIUDADANO'
        """.trimIndent()

        DatabaseFactory.getConnection().use { connection ->

            connection.prepareStatement(sql).use { statement ->

                statement.setString(1, nuevoHash)
                statement.setLong(2, usuarioId)
                statement.setString(3, hashAnterior)

                statement.executeUpdate() == 1
            }
        }
    }
}
