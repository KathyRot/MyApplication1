package com.ecosuma.data

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.database.fila

internal class PerfilRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun consultar(usuarioId: Long, version: Long): PostgresUser? = jdbc.run(JdbcPool.API) {
        it.fila("SELECT * FROM ecosuma_api.consultar_perfil_propio(?, ?)", usuarioId, version) { row ->
            mapUser(row, passwordHash = "")
        }
    }

    suspend fun actualizarPerfil(
        usuarioId: Long, version: Long, nombre: String, apellido: String, telefono: String?, colonia: String?
    ): Boolean = jdbc.run(JdbcPool.API) {
        it.fila("SELECT ecosuma_api.actualizar_perfil_propio(?, ?, ?, ?, ?, ?)",
            usuarioId, version, nombre, apellido, telefono, colonia) { row -> row.getBoolean(1) } == true
    }

    suspend fun contextoPassword(usuarioId: Long, version: Long): String? = jdbc.run(JdbcPool.API) {
        it.fila("SELECT * FROM ecosuma_api.contexto_password_propia(?, ?)", usuarioId, version) { row ->
            row.getString("password_hash")
        }
    }

    suspend fun actualizarPassword(usuarioId: Long, version: Long, hashAnterior: String, nuevoHash: String): Boolean =
        jdbc.run(JdbcPool.API) {
            it.fila("SELECT ecosuma_api.cambiar_password_propia(?, ?, ?, ?)",
                usuarioId, version, hashAnterior, nuevoHash) { row ->
                row.getLong(1)
                !row.wasNull()
            } == true
        }
}
