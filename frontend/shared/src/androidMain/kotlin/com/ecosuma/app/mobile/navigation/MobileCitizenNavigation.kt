package com.ecosuma.app.mobile.navigation

import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page

internal sealed interface MobileCitizenRoute {
    enum class Page(val title: String) : MobileCitizenRoute {
        Home("Inicio"),
        Materials("Materiales"),
        Centers("Centros de acopio"),
        Benefits("Beneficios"),
        Redemptions("Mis canjes"),
        Donations("Donaciones"),
        Workshops("Talleres"),
        Campaigns("Campañas"),
        Information("Información"),
        Profile("Mi perfil"),
        EditProfile("Editar perfil"),
        ChangePassword("Cambiar contraseña"),
        EcoPersonaje("Mi EcoPersonaje"),
        Wardrobe("Vestidor"),
        Appearance("Apariencia"),
        Notifications("Notificaciones"),
        NotificationPreferences("Preferencias de avisos"),
        LinkGoogle("Vincular Google"),
        Points("EcoPuntos"),
        History("Historial de reciclaje"),
        Announcements("Anuncios"),
        Tips("Consejos ambientales")
    }

    data class Notice(val publicId: String) : MobileCitizenRoute
    data class Announcement(val id: Long) : MobileCitizenRoute
    data class Delivery(val id: Long) : MobileCitizenRoute
    data class Material(val id: Long) : MobileCitizenRoute
    data class Center(val id: Long) : MobileCitizenRoute
    data object CentersMap : MobileCitizenRoute
    data class Benefit(val id: Long) : MobileCitizenRoute
    data class Redemption(val id: Long) : MobileCitizenRoute
    data class Workshop(val id: Long) : MobileCitizenRoute
    data class Campaign(val id: Long) : MobileCitizenRoute
    data class Donation(val id: Long) : MobileCitizenRoute
    data class CreateDonation(val campaignId: Long? = null, val centerId: Long? = null) : MobileCitizenRoute
}

internal val mobileDrawerPages = listOf(
    Page.Home, Page.Materials, Page.Centers, Page.Benefits, Page.Donations,
    Page.Workshops, Page.Campaigns, Page.Information, Page.Profile
)

internal class MobileCitizenNavigation private constructor(private val stack: List<MobileCitizenRoute>) {
    constructor() : this(listOf(Page.Home))

    val current: MobileCitizenRoute get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1
    val isDrawerRoot: Boolean get() = stack.size <= 2 && current in mobileDrawerPages
    val selectedDrawerPage: Page
        get() = when (val route = current) {
            Page.Announcements, Page.Tips, is MobileCitizenRoute.Announcement -> Page.Information
            Page.NotificationPreferences, Page.LinkGoogle -> Page.Profile
            Page.Notifications, is MobileCitizenRoute.Notice -> Page.Home
            Page.Redemptions -> Page.Benefits
            Page.EditProfile, Page.ChangePassword, Page.EcoPersonaje, Page.Wardrobe, Page.Appearance -> Page.Profile
            is MobileCitizenRoute.Material -> Page.Materials
            is MobileCitizenRoute.Center, MobileCitizenRoute.CentersMap -> Page.Centers
            is MobileCitizenRoute.Benefit, is MobileCitizenRoute.Redemption -> Page.Benefits
            is MobileCitizenRoute.Workshop -> Page.Workshops
            is MobileCitizenRoute.Campaign -> Page.Campaigns
            is MobileCitizenRoute.Donation, is MobileCitizenRoute.CreateDonation -> Page.Donations
            is Page -> if (route in mobileDrawerPages) route else Page.Home
            is MobileCitizenRoute.Delivery -> Page.Home
        }

    fun selectDrawer(page: Page): MobileCitizenNavigation {
        require(page in mobileDrawerPages)
        return if (page == Page.Home) MobileCitizenNavigation()
        else MobileCitizenNavigation(listOf(Page.Home, page))
    }

    fun open(route: MobileCitizenRoute): MobileCitizenNavigation =
        if (current == route) this else MobileCitizenNavigation(stack + route)

    fun back(): MobileCitizenNavigation =
        if (canGoBack) MobileCitizenNavigation(stack.dropLast(1)) else this
}
