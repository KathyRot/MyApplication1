package com.ecosuma.app.mobile.navigation

import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MobileCitizenNavigationTest {
    @Test
    fun drawerHasAllCitizenEntriesAndSelectionReplacesTheCurrentBranch() {
        assertEquals(
            listOf("Inicio", "Materiales", "Centros de acopio", "Beneficios", "Donaciones",
                "Talleres", "Campañas", "Información", "Mi perfil"),
            mobileDrawerPages.map { it.title }
        )
        val navigation = MobileCitizenNavigation().open(Page.History).open(MobileCitizenRoute.Delivery(7))
        val campaigns = navigation.selectDrawer(Page.Campaigns)
        assertEquals(Page.Campaigns, campaigns.current)
        assertEquals(Page.Campaigns, campaigns.selectedDrawerPage)
        assertTrue(campaigns.isDrawerRoot)
        assertEquals(Page.Home, campaigns.back().current)
        assertFalse(campaigns.selectDrawer(Page.Home).canGoBack)
    }

    @Test
    fun detailAndBenefitsBackReturnToTheirActualParent() {
        val home = MobileCitizenNavigation()
        val route = MobileCitizenRoute.Delivery(7)
        assertEquals(Page.Home, home.open(route).back().current)
        val history = home.open(Page.History)
        assertEquals(Page.History, history.open(route).back().current)
        assertEquals(Page.Home, history.selectedDrawerPage)
        val benefits = home.open(Page.Points).open(Page.Benefits)
        assertFalse(benefits.isDrawerRoot)
        assertEquals(Page.Points, benefits.back().current)
        assertSame(home, home.back())
    }

    @Test
    fun catalogDetailAndMapRoutesTrackDrawerSelectionAndBackStack() {
        val materials = MobileCitizenNavigation().selectDrawer(Page.Materials)
        val materialDetail = materials.open(MobileCitizenRoute.Material(12L))
        assertEquals(Page.Materials, materialDetail.selectedDrawerPage)
        assertFalse(materialDetail.isDrawerRoot)
        assertEquals(Page.Materials, materialDetail.back().current)

        val centers = MobileCitizenNavigation().selectDrawer(Page.Centers)
        val map = centers.open(MobileCitizenRoute.CentersMap)
        assertEquals(Page.Centers, map.selectedDrawerPage)
        assertFalse(map.isDrawerRoot)

        val centerDetail = map.open(MobileCitizenRoute.Center(5L))
        assertEquals(Page.Centers, centerDetail.selectedDrawerPage)
        assertFalse(centerDetail.isDrawerRoot)
        assertEquals(MobileCitizenRoute.CentersMap, centerDetail.back().current)
        assertEquals(Page.Centers, centerDetail.back().back().current)
    }

    @Test
    fun featureDetailAndCreateRoutesTrackDrawerSelectionAndBackStack() {
        val benefits = MobileCitizenNavigation().selectDrawer(Page.Benefits)
        val benefitDetail = benefits.open(MobileCitizenRoute.Benefit(10L))
        assertEquals(Page.Benefits, benefitDetail.selectedDrawerPage)
        assertEquals(Page.Benefits, benefitDetail.back().current)

        val redemptionDetail = benefits.open(MobileCitizenRoute.Redemption(101L))
        assertEquals(Page.Benefits, redemptionDetail.selectedDrawerPage)

        val workshops = MobileCitizenNavigation().selectDrawer(Page.Workshops)
        val workshopDetail = workshops.open(MobileCitizenRoute.Workshop(1L))
        assertEquals(Page.Workshops, workshopDetail.selectedDrawerPage)

        val campaigns = MobileCitizenNavigation().selectDrawer(Page.Campaigns)
        val campaignDetail = campaigns.open(MobileCitizenRoute.Campaign(5L))
        assertEquals(Page.Campaigns, campaignDetail.selectedDrawerPage)

        val donations = MobileCitizenNavigation().selectDrawer(Page.Donations)
        val createDonation = donations.open(MobileCitizenRoute.CreateDonation(campaignId = 5L))
        assertEquals(Page.Donations, createDonation.selectedDrawerPage)
        assertEquals(Page.Donations, createDonation.back().current)
    }

    @Test
    fun profileSubroutesStayInProfileAndReturnToTheirActualParent() {
        val profile = MobileCitizenNavigation().selectDrawer(Page.Profile)
        for (page in listOf(Page.EditProfile, Page.ChangePassword, Page.EcoPersonaje, Page.Appearance)) {
            val subroute = profile.open(page)
            assertEquals(Page.Profile, subroute.selectedDrawerPage)
            assertEquals(Page.Profile, subroute.back().current)
            assertFalse(subroute.isDrawerRoot)
            assertFalse(page in mobileDrawerPages)
        }
        val wardrobe = profile.open(Page.EcoPersonaje).open(Page.Wardrobe)
        assertEquals(Page.Profile, wardrobe.selectedDrawerPage)
        assertEquals(Page.EcoPersonaje, wardrobe.back().current)
        assertEquals(Page.Benefits, profile.open(Page.Redemptions).selectedDrawerPage)
    }
}
