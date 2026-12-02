
package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.notifications.notificarPassword007
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PerfilRepository {

    // ACTUALIZAR DATOS DEL PERFIL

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

    // ACTUALIZAR CONTRASENA E INVALIDAR RECUPERACIONES

    suspend fun actualizarPassword(
        usuarioId: Long,
        hashAnterior: String,
        nuevoHash: String
    ): Boolean = withContext(Dispatchers.IO) {

        val sqlActualizarPassword = """
            UPDATE public.usuarios
            SET password_hash = ?
            WHERE id_usuario = ?
              AND password_hash = ?
              AND activo = TRUE
              AND rol = 'CIUDADANO'
        """.trimIndent()

        val sqlInvalidarRecuperaciones = """
            UPDATE public.recuperacion_password
            SET invalidado = TRUE
            WHERE id_usuario = ?
              AND utilizado = FALSE
              AND invalidado = FALSE
        """.trimIndent()

        DatabaseFactory.getConnection().use { connection ->

            // INICIAR TRANSACCION

            connection.autoCommit = false

            try {

                // ACTUALIZAR CONTRASENA DEL USUARIO

                val actualizado = connection
                    .prepareStatement(sqlActualizarPassword)
                    .use { statement ->

                        statement.setString(1, nuevoHash)
                        statement.setLong(2, usuarioId)
                        statement.setString(3, hashAnterior)

                        statement.executeUpdate() == 1
                    }

                if (!actualizado) {

                    connection.rollback()

                    false

                } else {

                    // INVALIDAR CODIGOS Y TOKENS
                    // DE RECUPERACION ANTERIORES

                    connection
                        .prepareStatement(
                            sqlInvalidarRecuperaciones
                        )
                        .use { statement ->

                            statement.setLong(1, usuarioId)

                            statement.executeUpdate()
                        }

                    // CONFIRMAR TODAS LAS OPERACIONES

                    connection.notificarPassword007(usuarioId)
                    connection.commit()

                    true
                }

            } catch (error: Throwable) {

                // REVERTIR CAMBIOS SI OCURRE UN ERROR

                try {

                    connection.rollback()

                } catch (rollbackError: Throwable) {

                    error.addSuppressed(rollbackError)
                }

                throw error
            }
        }
    }
}
