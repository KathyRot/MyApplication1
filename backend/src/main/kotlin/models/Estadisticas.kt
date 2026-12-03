package com.ecosuma.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
internal data class ReciclajeEstadistica(
    val dimension: String,
    val idCentro: Long?,
    val idMaterial: Long?,
    val material: String?,
    val unidadCatalogo: String?,
    val coloniaRegistro: String?,
    val coloniaSinDato: Boolean?,
    val etiquetaColonia: String?,
    val total: Long,
    val pendientes: Long,
    val validadas: Long,
    val rechazadas: Long,
    val validadasSinFecha: Long,
    val participantes: Long,
    val kg: JsonPrimitive,
    val piezas: JsonPrimitive,
    val validadasSinTarifa: Long
)

@Serializable
internal data class DonacionesEstadistica(
    val dimension: String,
    val idCentro: Long?,
    val idTipo: Long?,
    val tipo: String?,
    val idCampana: Long?,
    val unidadHistorica: String?,
    val estadoGrupo: String?,
    val total: Long,
    val pendientes: Long,
    val confirmadas: Long,
    val rechazadas: Long,
    val canceladas: Long,
    val kgRecibidos: JsonPrimitive,
    val piezasRecibidas: JsonPrimitive,
    val paresRecibidos: JsonPrimitive,
    val kgDeclarados: JsonPrimitive,
    val piezasDeclaradas: JsonPrimitive,
    val paresDeclarados: JsonPrimitive
)

@Serializable
internal data class EcoPuntosEstadistica(
    val ambito: String,
    val disponibles: JsonPrimitive?,
    val acumulados: JsonPrimitive,
    val utilizadosBrutos: JsonPrimitive,
    val utilizadosNetos: JsonPrimitive,
    val devueltos: JsonPrimitive,
    val variacion: JsonPrimitive?
)

@Serializable
internal data class CanjesEstadistica(
    val idBeneficio: Long?,
    val beneficio: String?,
    val total: Long,
    val pendientes: Long,
    val confirmados: Long,
    val cancelados: Long,
    val pendientesVencidos: Long,
    val canceladosPorVencimiento: Long,
    val confirmadosSinFecha: Long
)

@Serializable
internal data class CatalogosEstadistica(
    val indicador: String,
    val valor: Long
)

@Serializable
internal data class MaterialesEstadistica(
    val idCentro: Long,
    val centroActivo: Boolean,
    val idMaterial: Long,
    val material: String,
    val unidadCatalogo: String
)

@Serializable
internal data class PublicacionesEstadistica(
    val estado: String,
    val vigencia: String,
    val total: Long
)

@Serializable
internal data class CampanasEstadistica(
    val idCampana: Long,
    val titulo: String,
    val idCentro: Long,
    val participacionActiva: Boolean,
    val estado: String,
    val vigencia: String,
    val fechaInicio: String?,
    val fechaFin: String?
)

@Serializable
internal data class SerieEstadistica(
    val periodoInicio: String,
    val periodoFin: String,
    val indicador: String,
    val unidad: String,
    val valor: JsonPrimitive
)

@Serializable
internal data class UnidadDesconocidaEstadistica(
    val idRegistro: Long,
    val idMaterial: Long,
    val estado: String,
    val fechaRegistro: String,
    val fechaResolucion: String?,
    val cantidad: JsonPrimitive
)

@Serializable
internal data class DashboardEstadisticas(
    val desde: String,
    val hasta: String,
    val reciclaje: List<ReciclajeEstadistica>,
    val donaciones: List<DonacionesEstadistica>,
    val series: Map<String, List<SerieEstadistica>>,
    val ecoPuntos: List<EcoPuntosEstadistica>? = null,
    val canjes: List<CanjesEstadistica>? = null,
    val catalogos: List<CatalogosEstadistica>? = null,
    val materiales: List<MaterialesEstadistica>? = null,
    val talleres: List<PublicacionesEstadistica>? = null,
    val campanas: List<PublicacionesEstadistica>? = null
)
