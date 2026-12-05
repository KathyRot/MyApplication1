package com.ecosuma.data

import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.Material
import java.math.BigDecimal
import java.sql.ResultSet
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class MaterialWebDto(
    val id: Long,
    val nombre: String,
    val unidadMedida: String,
    val puntosPorUnidad: JsonPrimitive,
    val activo: Boolean
)

@Serializable
internal data class GuardarMaterialRequest(
    val nombre: String,
    val descripcion: String? = null,
    val unidadMedida: String,
    val puntosPorUnidad: JsonPrimitive,
    val activo: Boolean = true
)

internal class MaterialRepository(private val jdbc: SecurityJdbc = SecurityJdbc()) {
    private val listarActivos = "SELECT * FROM ecosuma_operacion.listar_materiales_activos(?::bigint)"

    suspend fun obtenerTodos(): List<Material> = jdbc.operacion(listarActivos, null, convertir = ::materialPublico)

    suspend fun buscarPorId(id: Int): Material? =
        jdbc.operacion(listarActivos, id.toLong(), convertir = ::materialPublico).singleOrNull()

    suspend fun existeActivo(id: Long): Boolean = jdbc.operacion(listarActivos, id) { true }.isNotEmpty()

    suspend fun consultarParaAdministracion(actor: ActorOperacion): List<MaterialWebDto> =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.listar_materiales_gestion(?, ?)",
            actor.id, actor.version, convertir = ::materialWeb)

    suspend fun guardar(actor: ActorOperacion, id: Long?, datos: GuardarMaterialRequest, tarifa: BigDecimal): MaterialWebDto =
        jdbc.operacion("SELECT * FROM ecosuma_operacion.guardar_material(?, ?, ?::bigint, ?, ?::text, ?, ?, ?)",
            actor.id, actor.version, id, datos.nombre.trim(), datos.descripcion?.trim(),
            datos.unidadMedida.trim(), tarifa, datos.activo, convertir = ::materialWeb).single()

    private fun materialPublico(fila: ResultSet) = Material(
        id = fila.getInt("id_material"),
        nombre = fila.getString("nombre"),
        categoria = "Sin categoría",
        puntosPorKg = fila.getBigDecimal("puntos_por_unidad").toInt(),
        activo = fila.getBoolean("activo")
    )

    private fun materialWeb(fila: ResultSet) = MaterialWebDto(
        id = fila.getLong("id_material"),
        nombre = fila.getString("nombre"),
        unidadMedida = fila.getString("unidad_medida"),
        puntosPorUnidad = JsonPrimitive(fila.getBigDecimal("puntos_por_unidad")),
        activo = fila.getBoolean("activo")
    )
}
