package com.ecosuma.app.mobile.ui

import com.ecosuma.app.mobile.data.CITIZEN_ID
import com.ecosuma.app.mobile.data.FEATURE_DATE
import com.ecosuma.app.mobile.data.MobileFeatureApi.HttpResponse
import com.ecosuma.app.mobile.data.MobileFeatureFixture
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.campaignJson
import com.ecosuma.app.mobile.data.defaultFeatureResponse
import com.ecosuma.app.mobile.data.redemptionJson
import com.ecosuma.app.mobile.data.workshopJson
import com.ecosuma.app.mobile.domain.MobileCampaignStatus
import com.ecosuma.app.mobile.domain.MobileFeatureUseCase
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page
import io.ktor.http.HttpMethod
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MobileFeatureViewModelTest {
    private fun MobileFeatureFixture.model(
        session: MobileSessionManager.Credentials,
        onPoints: () -> Unit = {}
    ) = MobileFeatureViewModel(
        MobileFeatureUseCase(repository, session), sessions, session, pending(), onPoints,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), storageDispatcher = Dispatchers.Unconfined
    )

    @Test
    fun loadsDataForVisibleRoutes(): Unit = runBlocking {
        MobileFeatureFixture().use { fixture ->
            val vm = fixture.model(fixture.signIn())
            vm.onRouteVisible(Page.Benefits)
            assertEquals(2, assertNotNull(vm.state.value.benefits.content).size)
            vm.onRouteVisible(Page.Workshops)
            assertNotNull(vm.state.value.workshops.content)
            vm.onRouteVisible(Page.Campaigns)
            assertNotNull(vm.state.value.campaigns.content)
            vm.onRouteVisible(Page.Donations)
            assertNotNull(vm.state.value.donations.content)
        }
    }

    @Test
    fun preparesAndPreservesIdempotencyKeyOnConnectionError(): Unit = runBlocking {
        MobileFeatureFixture {
            if (it.method == HttpMethod.Post) throw IOException()
            defaultFeatureResponse(it.path, it.method)
        }.use { fixture ->
            val session = fixture.signIn()
            var pointsRefreshed = false
            val vm = fixture.model(session) { pointsRefreshed = true }
            vm.submitRedemption(10)
            val firstRedemption = fixture.requests.single { it.method == HttpMethod.Post }.body
            assertNotNull(vm.state.value.redemptionError)
            assertTrue(10L in vm.state.value.pendingRedemptions)
            assertNotNull(fixture.pending().redemption(CITIZEN_ID, 10))
            assertFalse(pointsRefreshed)

            vm.onRouteVisible(Page.Donations)
            vm.submitDonation(1, 9, null, "Camisetas", "5")
            val firstDonation = fixture.requests.last { it.method == HttpMethod.Post }.body
            assertNotNull(vm.state.value.donationError)
            assertEquals("Camisetas", assertNotNull(vm.state.value.pendingDonation).descripcion)

            val recreated = fixture.model(session)
            recreated.onRouteVisible(MobileCitizenRoute.Benefit(10))
            recreated.onRouteVisible(Page.Donations)
            assertEquals(2, fixture.requests.count { it.method == HttpMethod.Post })
            assertTrue(10L in recreated.state.value.pendingRedemptions)
            assertEquals(vm.state.value.pendingDonation, recreated.state.value.pendingDonation)
            recreated.submitRedemption(10)
            recreated.retryDonation()
            assertEquals(listOf(firstRedemption, firstDonation, firstRedemption, firstDonation),
                fixture.requests.filter { it.method == HttpMethod.Post }.map { it.body })
        }
    }

    @Test
    fun submitsRedemptionSuccessfullyAndTriggersPointsUpdate(): Unit = runBlocking {
        MobileFeatureFixture().use { fixture ->
            var pointsRefreshed = false
            val vm = fixture.model(fixture.signIn()) { pointsRefreshed = true }
            vm.submitRedemption(10)
            assertTrue(pointsRefreshed)
            assertFalse(10L in vm.state.value.pendingRedemptions)
            assertNull(fixture.pending().redemption(CITIZEN_ID, 10))
            assertTrue("Canje confirmado #101" in assertNotNull(vm.state.value.redemptionMessage))
        }
    }

    @Test
    fun validatesQuantityAndSubmitsDonationSuccessfully(): Unit = runBlocking {
        MobileFeatureFixture().use { fixture ->
            val vm = fixture.model(fixture.signIn())
            vm.onRouteVisible(Page.Donations)
            vm.submitDonation(1, 9, null, "Camisetas", "5.5")
            assertNotNull(vm.state.value.donationError)
            assertFalse(vm.state.value.donationSuccess)
            assertFalse(fixture.requests.any { it.method == HttpMethod.Post })

            vm.clearDonationFeedback()
            vm.submitDonation(1, 9, null, "Camisetas", "5")
            assertTrue(vm.state.value.donationSuccess)
            assertNull(vm.state.value.donationError)
            assertNull(vm.state.value.pendingDonation)
            assertNull(fixture.pending().donation(CITIZEN_ID))
        }
    }

    @Test
    fun requiresReasonToCancelRedemption(): Unit = runBlocking {
        MobileFeatureFixture {
            if (it.path == "/api/canjes/101" && it.method == HttpMethod.Get) {
                HttpResponse(200, redemptionJson(status = "PENDIENTE"))
            } else defaultFeatureResponse(it.path, it.method)
        }.use { fixture ->
            val vm = fixture.model(fixture.signIn())
            vm.onRouteVisible(MobileCitizenRoute.Redemption(101))
            vm.cancelRedemption(101, "   ")
            assertNotNull(vm.state.value.cancelRedemptionError)
            assertFalse(fixture.requests.any { it.method == HttpMethod.Put })
            vm.cancelRedemption(101, "Motivo válido de cancelación")
            assertNull(vm.state.value.cancelRedemptionError)
            assertTrue(fixture.requests.single { it.method == HttpMethod.Put }.body.orEmpty().contains("Motivo válido"))
        }
    }

    @Test
    fun appendsPagesWithPairedCursorAndDeduplicates(): Unit = runBlocking {
        MobileFeatureFixture { request ->
            val cursor = request.query["despuesDeId"]?.single()
            if (request.path == "/api/talleres" || request.path == "/api/campanas") {
                val ids = if (cursor == null) (1L..20L) else (20L..22L)
                val json = ids.joinToString(",", "[", "]") {
                    if (request.path.endsWith("talleres")) workshopJson(it)
                    else campaignJson(it, status = if (it == 21L) "CANCELADA" else "VIGENTE")
                }
                HttpResponse(200, json)
            } else defaultFeatureResponse(request.path, request.method)
        }.use { fixture ->
            val vm = fixture.model(fixture.signIn())
            vm.onRouteVisible(Page.Workshops)
            vm.loadMoreWorkshops()
            vm.onRouteVisible(Page.Campaigns)
            vm.loadMoreCampaigns()
            assertEquals((1L..22L).toList(), vm.state.value.workshops.content?.map { it.id })
            assertEquals((1L..22L).toList(), vm.state.value.campaigns.content?.map { it.id })
            assertEquals(MobileCampaignStatus.Canceled, vm.state.value.campaigns.content?.get(20)?.status)
            assertNull(vm.state.value.workshopsCursor)
            assertNull(vm.state.value.campaignsCursor)
            assertEquals(4, fixture.requests.size)
            for (request in fixture.requests.filterIndexed { index, _ -> index % 2 == 1 }) {
                assertEquals(listOf("20"), request.query["limite"])
                assertEquals(listOf("20"), request.query["despuesDeId"])
                assertEquals(listOf(FEATURE_DATE), request.query["despuesDeInicio"])
            }
        }
    }

    @Test
    fun keepsUnknownDonationPersistedAndPreventsSendingDifferentContent(): Unit = runBlocking {
        MobileFeatureFixture {
            if (it.method == HttpMethod.Post) HttpResponse(201, """{"aplicado":true}""")
            else defaultFeatureResponse(it.path, it.method)
        }.use { fixture ->
            val session = fixture.signIn()
            val vm = fixture.model(session)
            vm.onRouteVisible(Page.Donations)
            vm.submitDonation(2, 9, null, "Contenido original", "1.20")
            assertNotNull(vm.state.value.pendingDonation)
            vm.submitDonation(2, 9, null, "Contenido distinto", "2.00")
            val sent = fixture.requests.single { it.method == HttpMethod.Post }
            assertTrue(sent.body.orEmpty().contains(""""cantidad":1.20"""))
            assertFalse(vm.state.value.donationSuccess)
            assertEquals("1.20", fixture.pending().donation(CITIZEN_ID)?.cantidad?.toPlainString())
            val other = fixture.model(fixture.signIn(CITIZEN_ID + 1))
            other.onRouteVisible(Page.Donations)
            assertNull(vm.state.value.pendingDonation)
            assertNull(other.state.value.pendingDonation)
        }
    }

    @Test
    fun workshopDoesNotOpenWhenCurrentEligibilityCannotBeConfirmed(): Unit = runBlocking {
        var failed = false
        MobileFeatureFixture {
            if (it.path == "/api/talleres/1") {
                if (failed) HttpResponse(503) else HttpResponse(200, workshopJson(date = "2099-12-01T00:00:00Z"))
            } else defaultFeatureResponse(it.path, it.method)
        }.use { fixture ->
            val vm = fixture.model(fixture.signIn())
            vm.onRouteVisible(MobileCitizenRoute.Workshop(1))
            failed = true
            var opened = false
            vm.verifyWorkshopRegistration(1) { opened = true }
            assertFalse(opened)
            assertNotNull(vm.state.value.workshopDetails[1]?.failure)
            assertNotNull(vm.state.value.workshopDetails[1]?.content)
        }
    }
}
