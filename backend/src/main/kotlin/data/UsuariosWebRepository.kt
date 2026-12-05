package com.ecosuma.data

import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.Role
import java.sql.ResultSet
import java.sql.SQLException
import kotlinx.serialization.Serializable

@Serializable
data class UsuarioWebDto(
    val id: Long,
    val nombre: String,
    val apellido: String,
    val rol: Role,
    val activo: Boolean,
    val idCentro: Long?
)

@Serializable
data class CiudadanoBusquedaDto(val id: Long, val nombre: String, val apellido: String)

internal class CorreoWebDuplicado : RuntimeException()

@Serializable
data class CrearUsuarioWebRequest(
    val nombre: String,
    val apellido: String,
    val correo: String,
    val password: String,
    val idCentro: Long? = null
)

@Serializable
data class AsignarCentroRequest(val idCentro: Long)

internal class UsuariosWebRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun consultar(
        actor: ActorOperacion, rol: Role, id: Long?, nombre: String?, despuesDeId: Long?, limite: Int
    ): List<UsuarioWebDto> {
        // El contrato administrativo admite un solo texto. Con ID, la primera fila posible es ese usuario.
        val cursor = if (id == null) despuesDeId else maxOf(despuesDeId ?: 0, id - 1)
        val filas = jdbc.operacion(
            "SELECT * FROM ecosuma_operacion.listar_usuarios_web(?, ?, ?, NULL::boolean, ?::text, ?::bigint, ?)",
            actor.id, actor.version, rol.name, nombre ?: id?.toString(), cursor, if (id == null) limite else 1,
            convertir = ::convertir
        )
        return if (id == null) filas else filas.filter { it.id == id }
    }

    suspend fun buscarCiudadanos(
        actor: ActorOperacion, id: Long?, texto: String?, despuesDeId: Long?, limite: Int
    ): List<CiudadanoBusquedaDto> =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.buscar_ciudadanos_acopio(?, ?, ?::bigint, ?::text, ?::bigint, ?)",
            actor.id, actor.version, id, texto, despuesDeId, limite) {
            CiudadanoBusquedaDto(it.getLong("id_usuario"), it.getString("nombre"), it.getString("apellido"))
        }

    suspend fun crear(actor: ActorOperacion, datos: CrearUsuarioWebRequest, hash: String, rol: Role): UsuarioWebDto =
        try {
            jdbc.operacion(
                "SELECT * FROM ecosuma_operacion.crear_usuario_web(?, ?, ?, ?, ?, ?, ?, ?::bigint)",
                actor.id, actor.version, rol.name, datos.nombre.trim(), datos.apellido.trim(), datos.correo.trim(),
                hash, datos.idCentro, convertir = ::convertir
            ).single()
        } catch (error: SQLException) {
            if (error.sqlState == "23505") throw CorreoWebDuplicado()
            throw error
        }

    suspend fun asignarCentro(actor: ActorOperacion, idUsuario: Long, idCentro: Long): UsuarioWebDto =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.asignar_centro_personal(?, ?, ?, ?)",
            actor.id, actor.version, idUsuario, idCentro, convertir = ::convertir).single()

    private fun convertir(fila: ResultSet) = UsuarioWebDto(
        id = fila.getLong("id_usuario"),
        nombre = fila.getString("nombre"),
        apellido = fila.getString("apellido"),
        rol = Role.valueOf(fila.getString("rol")),
        activo = fila.getBoolean("activo"),
        idCentro = (fila.getObject("id_centro_acopio") as Number?)?.toLong()
    )
}
