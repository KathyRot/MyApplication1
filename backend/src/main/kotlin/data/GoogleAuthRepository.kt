package com.ecosuma.data

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.database.fila
import com.ecosuma.models.Role
import com.ecosuma.security.IdentidadGoogleFirebase
import java.sql.SQLException

internal class GoogleAuthRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun iniciar(identidad: IdentidadGoogleFirebase): PostgresUser = autenticar(
        "SELECT * FROM ecosuma_api.iniciar_sesion_google(?, ?)",
        identidad.subGoogle, identidad.correoVerificado
    )

    suspend fun registrar(
        identidad: IdentidadGoogleFirebase, nombre: String, apellido: String, hash: String
    ): PostgresUser = autenticar(
        "SELECT * FROM ecosuma_api.registrar_ciudadano_google(?, ?, ?, ?, ?)",
        identidad.subGoogle, identidad.correoVerificado, nombre, apellido, hash
    )

    suspend fun vincular(actor: ActorOperacion, identidad: IdentidadGoogleFirebase): PostgresUser = autenticar(
        "SELECT * FROM ecosuma_api.vincular_google(?, ?, ?, ?)",
        actor.id, identidad.subGoogle, identidad.correoVerificado, actor.version
    )

    private suspend fun autenticar(sql: String, vararg parametros: Any?): PostgresUser =
        jdbc.run(JdbcPool.API, transaction = true) { conexion ->
            val sesion = checkNotNull(conexion.fila(sql, *parametros) { fila ->
                val id = fila.getLong("id_usuario")
                check(id > 0)
                if (fila.getString("rol") != Role.CIUDADANO.name) throw SQLException("Rol no permitido", "P1406")
                val version = fila.getLong("version_token")
                check(!fila.wasNull() && version >= 0)
                ActorOperacion(id, version)
            })
            checkNotNull(conexion.fila(
                "SELECT * FROM ecosuma_api.consultar_perfil_propio(?, ?)", sesion.id, sesion.version
            ) { mapUser(it, passwordHash = "") }).also { usuario ->
                check(usuario.activo && usuario.role == Role.CIUDADANO &&
                    usuario.id == sesion.id && usuario.versionToken == sesion.version)
            }
        }
}
