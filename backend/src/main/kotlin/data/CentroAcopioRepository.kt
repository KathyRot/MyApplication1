package com.ecosuma.data

import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.ActualizarCentroRequest
import com.ecosuma.models.CentroAcopio
import java.sql.ResultSet

internal class CentroAcopioRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    suspend fun obtenerTodos(id: Long? = null, idMaterial: Long? = null): List<CentroAcopio> =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_centros_activos(?::bigint, ?::bigint)",
            id, idMaterial, convertir = ::convertirCentro)

    suspend fun buscarPorId(id: Long): CentroAcopio? = obtenerTodos(id = id).singleOrNull()

    suspend fun consultarParaAdministracion(actor: ActorOperacion): List<CentroAcopio> =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_centros_gestion(?, ?)",
            actor.id, actor.version, convertir = ::convertirCentro)

    suspend fun crear(actor: ActorOperacion, datos: ActualizarCentroRequest): CentroAcopio =
        guardarCentro(
            "SELECT * FROM ecosuma_operacion.crear_centro(?, ?, ?, ?, ?::numeric, ?::numeric, ?, ?)", actor, datos
        )

    suspend fun miCentro(actor: ActorOperacion): CentroAcopio? =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.obtener_mi_centro(?, ?)",
            actor.id, actor.version, convertir = ::convertirCentro).singleOrNull()

    suspend fun actualizarMiCentro(actor: ActorOperacion, datos: ActualizarCentroRequest): CentroAcopio =
        guardarCentro(
            "SELECT * FROM ecosuma_operacion.actualizar_mi_centro(?, ?, ?, ?, ?::numeric, ?::numeric, ?, ?)",
            actor, datos
        )

    private suspend fun guardarCentro(sql: String, actor: ActorOperacion, datos: ActualizarCentroRequest) =
        jdbc.operacion(sql, actor.id, actor.version, datos.nombre.trim(), datos.direccion.trim(),
            datos.latitud?.toBigDecimal(), datos.longitud?.toBigDecimal(), datos.horario.trim(), datos.telefono.trim(),
            convertir = ::convertirCentro).single()

    private fun convertirCentro(fila: ResultSet) = CentroAcopio(
        id = fila.getLong("id_centro"),
        nombre = fila.getString("nombre"),
        direccion = fila.getString("direccion"),
        latitud = fila.getBigDecimal("latitud")?.toDouble(),
        longitud = fila.getBigDecimal("longitud")?.toDouble(),
        horario = fila.getString("horario") ?: "",
        telefono = fila.getString("telefono") ?: "",
        activo = fila.getBoolean("activo")
    )
}
