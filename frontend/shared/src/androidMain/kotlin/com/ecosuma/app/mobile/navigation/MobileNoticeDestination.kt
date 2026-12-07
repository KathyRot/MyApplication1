package com.ecosuma.app.mobile.navigation

import com.ecosuma.app.mobile.domain.MobileNotice
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page

internal fun MobileNotice.destination(): MobileCitizenRoute? {
    val id = reference?.takeIf { it > 0 }
    return when (module) {
        "historial" -> when (type) {
            "RECICLAJE_CONFIRMADO", "RECICLAJE_RECIBIDO", "RECICLAJE_RECHAZADO" -> id?.let { MobileCitizenRoute.Delivery(it) } ?: Page.History
            else -> null
        }
        "inicio" -> Page.Points.takeIf { type == "ECOPUNTOS_ACREDITADOS" }
        "beneficios" -> when (type) {
            "CANJE_REALIZADO", "CANJE_CANCELADO" -> id?.let { MobileCitizenRoute.Redemption(it) } ?: Page.Redemptions
            "NUEVO_BENEFICIO", "BENEFICIO_DISPONIBLE", "BENEFICIO_STOCK_BAJO", "BENEFICIO_PROXIMO_VENCER" ->
                id?.let { MobileCitizenRoute.Benefit(it) } ?: Page.Benefits
            else -> null
        }
        "centros_acopio" -> when (type) {
            "NUEVO_CENTRO", "HORARIO_CENTRO_MODIFICADO", "CENTRO_CIERRE_TEMPORAL" -> id?.let { MobileCitizenRoute.Center(it) } ?: Page.Centers
            else -> null
        }
        "materiales" -> if (type == "NUEVO_MATERIAL") id?.let { MobileCitizenRoute.Material(it) } ?: Page.Materials else null
        "talleres" -> when (type) {
            "NUEVO_TALLER", "TALLER_FECHA_MODIFICADA", "TALLER_CANCELADO" -> id?.let { MobileCitizenRoute.Workshop(it) } ?: Page.Workshops
            else -> null
        }
        "campanas" -> when (type) {
            "NUEVA_CAMPANA", "CAMPANA_PROXIMA_FINALIZAR", "CAMPANA_MODIFICADA_CANCELADA" -> id?.let { MobileCitizenRoute.Campaign(it) } ?: Page.Campaigns
            else -> null
        }
        "donaciones" -> when (type) {
            "DONACION_CONFIRMADA", "DONACION_RECHAZADA" -> id?.let { MobileCitizenRoute.Donation(it) } ?: Page.Donations
            else -> null
        }
        "perfil" -> Page.Profile.takeIf { type == "PASSWORD_CHANGED" || type == "NUEVO_INICIO_SESION" }
        "informacion" -> Page.Information.takeIf { type == "AVISO_IMPORTANTE" }
        else -> null
    }
}
