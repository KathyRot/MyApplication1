
package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.models.Role
import com.ecosuma.security.PasswordService
import java.sql.ResultSet
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Representacion interna de un usuario de PostgreSQL
data class PostgresUser(
    val id: Long,
    val nombre: String,
    val apellido: String,
    val email: String,
    val passwordHash: String,
    val role: Role,
    val telefono: String?,
    val fechaRegistro: OffsetDateTime,
    val activo: Boolean,
    val versionToken: Long,
    val colonia: String? = null,
    val avatarUrl: String? = null,
    val fechaActualizacion: OffsetDateTime? = null
) {
    val fullName: String
        get() = "$nombre $apellido".trim()
}

class PostgresUserRepository {

    private val baseQuery = """
        SELECT
            id_usuario,
            nombre,
            apellido,
            correo,
            password_hash,
            rol,
            telefono,
            fecha_registro,
            activo,
            version_token,
            colonia,
            avatar_url,
            fecha_actualizacion
        FROM public.usuarios
    """.trimIndent()

    // Buscar un usuario por correo electronico
    suspend fun findByEmail(email: String): PostgresUser? =
        withContext(Dispatchers.IO) {

            val sql = """
                $baseQuery
                WHERE LOWER(correo) = LOWER(?)
                LIMIT 1
            """.trimIndent()

            DatabaseFactory.getConnection().use { connection ->

                connection.prepareStatement(sql).use { statement ->

                    statement.setString(1, email.trim())

                    statement.executeQuery().use { result ->

                        if (result.next()) {
                            mapUser(result)
                        } else {
                            null
                        }
                    }
                }
            }
        }

    // Buscar un usuario por su identificador
    suspend fun findById(id: Long): PostgresUser? =
        withContext(Dispatchers.IO) {

            val sql = """
                $baseQuery
                WHERE id_usuario = ?
                LIMIT 1
            """.trimIndent()

            DatabaseFactory.getConnection().use { connection ->

                connection.prepareStatement(sql).use { statement ->

                    statement.setLong(1, id)

                    statement.executeQuery().use { result ->

                        if (result.next()) {
                            mapUser(result)
                        } else {
                            null
                        }
                    }
                }
            }
        }

    // Autenticar mediante correo y contrasena
    suspend fun authenticate(
        email: String,
        password: String
    ): PostgresUser? {

        if (email.isBlank() || password.isBlank()) {
            return null
        }

        val user = findByEmail(email) ?: return null

        if (!user.activo) {
            return null
        }

        val validPassword = withContext(Dispatchers.Default) {
            PasswordService.verify(
                password,
                user.passwordHash
            )
        }

        return if (validPassword) user else null
    }

    // Convertir un registro de PostgreSQL a Kotlin
    private fun mapUser(result: ResultSet): PostgresUser {

        val versionToken = result.getLong("version_token")

        check(!result.wasNull() && versionToken >= 0) {
            "La version del token almacenada no es valida"
        }

        return PostgresUser(
            id = result.getLong("id_usuario"),
            nombre = result.getString("nombre"),
            apellido = result.getString("apellido"),
            email = result.getString("correo"),
            passwordHash = result.getString("password_hash"),
            role = Role.valueOf(result.getString("rol")),
            telefono = result.getString("telefono"),
            fechaRegistro = result.getObject(
                "fecha_registro",
                OffsetDateTime::class.java
            ),
            activo = result.getBoolean("activo"),
            versionToken = versionToken,
            colonia = result.getString("colonia"),
            avatarUrl = result.getString("avatar_url"),
            fechaActualizacion = result.getObject(
                "fecha_actualizacion",
                OffsetDateTime::class.java
            )
        )
    }
}
