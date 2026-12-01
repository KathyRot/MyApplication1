package com.ecosuma.data

import com.ecosuma.database.DatabaseFactory
import com.ecosuma.models.Role
import java.sql.Connection
import java.sql.ResultSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

class UsuariosWebRepository {
    private val columnas = "id_usuario, nombre, apellido, rol, activo, id_centro_acopio"
    private val centros = CentroMaterialRepository()

    suspend fun consultar(
        rol: Role, id: Long?, nombre: String?, activos: Boolean, despuesDeId: Long?
    ): List<UsuarioWebDto> =
        withContext(Dispatchers.IO) {
            val sql = """
                SELECT $columnas FROM public.usuarios
                WHERE rol::text = ?
                  AND (NOT ? OR activo)
                  AND (CAST(? AS bigint) IS NULL OR id_usuario = ?)
                  AND (CAST(? AS text) IS NULL OR
                       strpos(lower(concat_ws(' ', nombre, apellido)), lower(?)) > 0)
                  AND (CAST(? AS bigint) IS NULL OR id_usuario > ?)
                ORDER BY id_usuario
                LIMIT 100
            """.trimIndent()
            DatabaseFactory.getConnection().use { connection ->
                connection.prepareStatement(sql).use { statement ->
                    statement.setString(1, rol.name)
                    statement.setBoolean(2, activos)
                    statement.setObject(3, id)
                    statement.setObject(4, id)
                    statement.setString(5, nombre)
                    statement.setString(6, nombre)
                    statement.setObject(7, despuesDeId)
                    statement.setObject(8, despuesDeId)
                    statement.executeQuery().use { result ->
                        buildList { while (result.next()) add(convertir(result)) }
                    }
                }
            }
        }

    suspend fun crear(
        datos: CrearUsuarioWebRequest,
        hash: String,
        rol: Role,
        idActor: Long
    ): UsuarioWebDto? = when (rol) {
        Role.ACOPIO -> withContext(Dispatchers.IO) {
            DatabaseFactory.getConnection().use { insertar(it, datos, hash, rol) }
        }
        Role.CIUDADANO -> centros.conCentroAsignado(idActor) { connection, _ ->
            checkNotNull(insertar(connection, datos, hash, rol))
        }
        Role.ADMINISTRADOR -> error("El alta web no crea administradores")
    }

    private fun insertar(
        connection: Connection, datos: CrearUsuarioWebRequest, hash: String, rol: Role
    ): UsuarioWebDto? {
        val origen = if (rol == Role.ACOPIO) """
            SELECT ?, ?, ?, ?, 'ACOPIO', TRUE, c.id_centro, CURRENT_TIMESTAMP
            FROM public.centros_acopio c WHERE c.id_centro = ? AND c.activo
            FOR SHARE OF c
        """ else """
            VALUES (?, ?, ?, ?, 'CIUDADANO', TRUE, NULL, CURRENT_TIMESTAMP)
        """
        val sql = """
            INSERT INTO public.usuarios
                (nombre, apellido, correo, password_hash, rol, activo, id_centro_acopio, fecha_registro)
            $origen
            RETURNING $columnas
        """.trimIndent()
        val correo = datos.correo.trim().lowercase()
        connection.prepareStatement("SELECT 1 FROM public.usuarios WHERE lower(correo) = ? LIMIT 1").use { statement ->
            statement.setString(1, correo)
            statement.executeQuery().use { result ->
                if (result.next()) throw CorreoWebDuplicado()
            }
        }
        return connection.prepareStatement(sql).use { statement ->
            statement.setString(1, datos.nombre.trim())
            statement.setString(2, datos.apellido.trim())
            statement.setString(3, correo)
            statement.setString(4, hash)
            if (rol == Role.ACOPIO) statement.setLong(5, requireNotNull(datos.idCentro))
            statement.executeQuery().use { result ->
                if (result.next()) convertir(result) else null
            }
        }
    }

    suspend fun asignarCentro(idUsuario: Long, idCentro: Long): UsuarioWebDto? = withContext(Dispatchers.IO) {
        val sql = """
            WITH personal AS MATERIALIZED (
                SELECT id_usuario FROM public.usuarios
                WHERE id_usuario = ? AND rol = 'ACOPIO' FOR UPDATE
            ), centro AS MATERIALIZED (
                SELECT c.id_centro, p.id_usuario
                FROM personal p CROSS JOIN public.centros_acopio c
                WHERE c.id_centro = ? AND c.activo FOR SHARE OF c
            )
            UPDATE public.usuarios u SET id_centro_acopio = centro.id_centro
            FROM centro WHERE u.id_usuario = centro.id_usuario
            RETURNING u.id_usuario, u.nombre, u.apellido, u.rol, u.activo, u.id_centro_acopio
        """.trimIndent()
        DatabaseFactory.getConnection().use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.setLong(1, idUsuario)
                statement.setLong(2, idCentro)
                statement.executeQuery().use { result ->
                    if (result.next()) convertir(result) else null
                }
            }
        }
    }

    private fun convertir(result: ResultSet) = UsuarioWebDto(
        id = result.getLong("id_usuario"),
        nombre = result.getString("nombre"),
        apellido = result.getString("apellido"),
        rol = Role.valueOf(result.getString("rol")),
        activo = result.getBoolean("activo"),
        idCentro = (result.getObject("id_centro_acopio") as Number?)?.toLong()
    )
}
