
package com.ecosuma.data

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.database.fila
import com.ecosuma.models.Role
import com.ecosuma.security.PasswordService
import java.sql.Connection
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

internal enum class LoginChannel { MOBILE, WEB }

internal class PostgresUserRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun authenticate(email: String, password: String, channel: LoginChannel): PostgresUser? {
        val user = jdbc.run(JdbcPool.API) {
            it.fila("SELECT * FROM ecosuma_api.buscar_identidad_login(?, ?)", email.trim(), channel.name) { row ->
                mapUser(row, row.getString("password_hash"))
            }
        } ?: return null

        if (!user.activo) return null
        return withContext(Dispatchers.Default) {
            user.takeIf { PasswordService.verify(password, it.passwordHash) }
        }
    }

    suspend fun consultarIdentidad(id: Long): IdentidadJwt? = jdbc.run(JdbcPool.API) {
        it.fila("SELECT * FROM ecosuma_api.consultar_identidad_jwt(?)", id) { row ->
            IdentidadJwt(row.getString("rol"), row.getBoolean("activo"), row.getLong("version_token"))
        }
    }

    suspend fun verificarSesion(id: Long, role: String, version: Long): Boolean = jdbc.run(JdbcPool.API) {
        it.verificarSesion(id, role, version)
    }
}

internal fun Connection.verificarSesion(id: Long, rol: String, version: Long): Boolean =
    fila("SELECT ecosuma_api.verificar_sesion(?, ?, ?)", id, rol, version) { it.getBoolean(1) } == true

internal data class IdentidadJwt(val role: String, val activo: Boolean, val version: Long)

internal fun mapUser(result: ResultSet, passwordHash: String): PostgresUser {

    val versionToken = result.getLong("version_token")

    check(!result.wasNull() && versionToken >= 0) {
        "La version del token almacenada no es valida"
    }

    return PostgresUser(
        id = result.getLong("id_usuario"),
        nombre = result.getString("nombre"),
        apellido = result.getString("apellido"),
        email = result.getString("correo"),
        passwordHash = passwordHash,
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
