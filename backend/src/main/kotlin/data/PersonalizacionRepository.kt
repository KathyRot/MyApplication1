package com.ecosuma.data

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.database.fila
import com.ecosuma.models.ActualizarPersonalizacionRequest
import com.ecosuma.models.Personalizacion
import com.ecosuma.models.Role
import java.sql.Connection
import java.sql.ResultSet

internal class PersonalizacionRepository(private val jdbc: SecurityJdbc) {
    suspend fun obtener(actor: ActorOperacion, rol: Role): Personalizacion =
        jdbc.run(JdbcPool.API, transaction = true) { conexion ->
            val actual = checkNotNull(conexion.fila(
                "SELECT * FROM ecosuma_api.obtener_personalizacion(?, ?)", actor.id, actor.version, read = ::personalizacion
            ))
            conexion.autorizar(actor, rol)
            actual
        }

    suspend fun actualizar(actor: ActorOperacion, rol: Role, datos: ActualizarPersonalizacionRequest): Personalizacion =
        jdbc.run(JdbcPool.API, transaction = true) { conexion ->
            val ids = conexion.createArrayOf("text", datos.equipadoIds.toTypedArray())
            val actualizada = try {
                checkNotNull(conexion.fila(
                    "SELECT * FROM ecosuma_api.actualizar_personalizacion(?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    actor.id, actor.version, datos.personajeId, datos.nombre, datos.tonoId, datos.fondoId,
                    ids, datos.conjuntoId, datos.revisionEsperada, read = ::personalizacion
                ))
            } finally {
                ids.free()
            }
            // 015 ya bloqueó al actor. Revalidar el alcance aquí permite revertir si cambió desde la validación JWT.
            conexion.autorizar(actor, rol)
            actualizada
        }

    private fun Connection.autorizar(actor: ActorOperacion, rol: Role) {
        if (!verificarSesion(actor.id, rol.name, actor.version)) throw SesionPersonalizacionInvalida()
        if (rol == Role.ACOPIO && fila(
                "SELECT id_centro FROM ecosuma_operacion.obtener_mi_centro(?, ?)", actor.id, actor.version
            ) { true } != true
        ) throw CentroPersonalizacionInactivo()
    }

    private fun personalizacion(fila: ResultSet): Personalizacion {
        val ids = fila.getArray("equipado_ids")
        val equipado = try {
            (ids.array as Array<*>).map { it as String }
        } finally {
            ids.free()
        }
        return Personalizacion(
            fila.getString("personaje_id"), fila.getString("nombre"),
            fila.getString("tono_id"), fila.getString("fondo_id"),
            equipado, fila.getString("conjunto_id"), fila.getLong("revision")
        )
    }
}

internal class CentroPersonalizacionInactivo : RuntimeException()
internal class SesionPersonalizacionInvalida : RuntimeException()
