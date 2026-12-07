package com.ecosuma.app.mobile.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ecosuma.app.mobile.data.CITIZEN_ID
import com.ecosuma.app.mobile.data.DASHBOARD_AVAILABLE
import com.ecosuma.app.mobile.data.DELIVERY_ID
import com.ecosuma.app.mobile.data.MobileCitizenApi.HttpResponse
import com.ecosuma.app.mobile.data.MobileCitizenFixture
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.citizenDashboardJson
import com.ecosuma.app.mobile.data.citizenDeliveryJson
import com.ecosuma.app.mobile.data.defaultCitizenResponse
import com.ecosuma.app.mobile.domain.MobileCitizenActivityUseCase
import com.ecosuma.app.mobile.domain.MobileDeliveryStatus
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page
import com.ecosuma.app.mobile.screens.citizenDate
import com.ecosuma.app.mobile.screens.citizenNumber
import com.ecosuma.app.mobile.screens.materialChartProportions
import java.io.IOException
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation

class MobileCitizenViewModelTest {
    @Test
    fun displaysExactDecimalAmountsWithoutRoundingThemToWholePoints() {
        assertEquals("9,007,199,254,740,993.125", DASHBOARD_AVAILABLE.toBigDecimal().citizenNumber())
        assertEquals("2.000000000000000001", "2.000000000000000001".toBigDecimal().citizenNumber())
    }

    @Test
    fun materialChartProportionsGuardedAgainstBlankUnitAndNonFiniteQuantities() {
        assertTrue(materialChartProportions("", listOf(10.0, 20.0)).isEmpty())
        assertTrue(materialChartProportions("kg", listOf(Double.NaN, Double.POSITIVE_INFINITY, -3.0, 0.0)).isEmpty())
        val valid = materialChartProportions("kg", listOf(3.0, 1.0, Double.NaN))
        assertEquals(3, valid.size)
        assertEquals(270f, valid[0], 0.01f)
        assertEquals(90f, valid[1], 0.01f)
        assertEquals(0f, valid[2], 0.01f)
        assertEquals("texto-no-fecha", "texto-no-fecha".citizenDate())
    }

    @Test
    fun initialLoadAndRefreshKeepOneRequestPerResourceAndReuseCachedResults() {
        val dashboard = CompletableDeferred<HttpResponse>()
        MobileCitizenFixture { request ->
            if (request.path == "/api/dashboard") dashboard.await() else defaultCitizenResponse(request.path)
        }.use { fixture ->
            ViewModelStore().useStore { store ->
                val vm = store.open(fixture, fixture.signIn())
                assertTrue(vm.state.value.dashboard.loading)
                assertNotNull(vm.state.value.history.content)
                vm.open(Page.History)
                assertEquals(2, fixture.requests.size)
                vm.back()
                dashboard.complete(HttpResponse(200, citizenDashboardJson()))
                assertFalse(vm.state.value.dashboard.loading)
                assertEquals(DASHBOARD_AVAILABLE.toBigDecimal(), vm.state.value.dashboard.content?.points?.available)
                vm.open(Page.Points)
                vm.back()
                vm.open(Page.Points)
                assertEquals(3, fixture.requests.size)
                assertEquals("70.1250".toBigDecimal(), vm.state.value.points.content?.available)
                vm.refresh()
                assertEquals(4, fixture.requests.size)
            }
        }
    }

    @Test
    fun onlyOpensKnownDeliveriesAndReusesTheirDetails() {
        MobileCitizenFixture().use { fixture ->
            ViewModelStore().useStore { store ->
                val vm = store.open(fixture, fixture.signIn())
                vm.open(Page.History)
                val entry = assertNotNull(vm.state.value.history.content).single()
                vm.openDelivery(entry.copy(id = 99))
                assertEquals(Page.History, vm.state.value.navigation.current)
                vm.openDelivery(entry)
                assertEquals(MobileCitizenRoute.Delivery(DELIVERY_ID), vm.state.value.navigation.current)
                assertEquals("par", vm.state.value.details[DELIVERY_ID]?.content?.unit)
                vm.back()
                vm.openDelivery(entry)
                assertEquals(1, fixture.requests.count { it.path == "/api/reciclaje/$DELIVERY_ID" })
            }
        }
    }

    @Test
    fun filtersLoadedHistoryLocallyByStatusAndAccentInsensitiveSearch() {
        val pendingId = DELIVERY_ID + 1
        val rejectedId = DELIVERY_ID + 2
        MobileCitizenFixture { request ->
            if (request.path == "/api/reciclaje/usuario/$CITIZEN_ID") {
                HttpResponse(200, "[${citizenDeliveryJson()},${citizenDeliveryJson(id = pendingId, status = "PENDIENTE")}," +
                    "${citizenDeliveryJson(id = rejectedId, status = "RECHAZADO")}]")
            } else defaultCitizenResponse(request.path)
        }.use { fixture ->
            ViewModelStore().useStore { store ->
                val vm = store.open(fixture, fixture.signIn())
                vm.open(Page.History)
                vm.onFilterChange(MobileDeliveryStatus.Pending)
                vm.onQueryChange(" estacion NORTE ")
                val state = vm.state.value
                val entries = assertNotNull(state.history.content)
                assertEquals(listOf(pendingId), entries.filterMobileDeliveries(state.query, state.statusFilter).map { it.id })
                assertEquals(listOf(rejectedId), entries.filterMobileDeliveries("Calzado", MobileDeliveryStatus.Rejected).map { it.id })
                assertTrue(entries.filterMobileDeliveries("vidrio", null).isEmpty())
                assertEquals(2, fixture.requests.size)
            }
        }
    }

    @Test
    fun emptyHistoryIsCachedAndOfflineRefreshKeepsSuccessfulDashboard() {
        var fail = false
        MobileCitizenFixture { request ->
            when {
                request.path.startsWith("/api/reciclaje/usuario/") -> HttpResponse(200, "[]")
                fail -> throw IOException()
                else -> defaultCitizenResponse(request.path)
            }
        }.use { fixture ->
            ViewModelStore().useStore { store ->
                val vm = store.open(fixture, fixture.signIn())
                val dashboard = assertNotNull(vm.state.value.dashboard.content)
                vm.open(Page.History)
                assertEquals(emptyList(), vm.state.value.history.content)
                assertEquals(2, fixture.requests.size)
                vm.back()
                fail = true
                vm.refresh()
                assertEquals(dashboard, vm.state.value.dashboard.content)
                assertEquals(Failure.Connection, vm.state.value.dashboard.failure)
                fail = false
                vm.refresh()
                assertNull(vm.state.value.dashboard.failure)
            }
        }
    }

    @Test
    fun signOutClearsPrivateNavigationAndCancelsInFlightLoads() {
        var cancelled = false
        MobileCitizenFixture { request ->
            if (request.path == "/api/dashboard") {
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            } else defaultCitizenResponse(request.path)
        }.use { fixture ->
            ViewModelStore().useStore { store ->
                val vm = store.open(fixture, fixture.signIn())
                vm.open(Page.History)
                vm.onQueryChange("calzado")
                fixture.sessions.signOut()
                assertTrue(cancelled)
                assertFalse(vm.state.value.dashboard.loading)
                assertNull(vm.state.value.history.content)
                assertEquals("", vm.state.value.query)
                assertEquals(Page.Home, vm.state.value.navigation.current)
                assertFalse(vm.state.value.navigation.canGoBack)
                vm.open(Page.Points)
                assertEquals(2, fixture.requests.size)
            }
        }
    }

    @Test
    fun unauthorizedDashboardCancelsTheSessionBeforeStartingHistory() {
        MobileCitizenFixture { HttpResponse(401) }.use { fixture ->
            ViewModelStore().useStore { store ->
                val vm = store.open(fixture, fixture.signIn())
                assertNull(fixture.sessions.credentialsForRequest())
                assertFalse(vm.state.value.history.loading)
                assertFalse(vm.state.value.dashboard.loading)
                assertEquals(listOf("/api/dashboard"), fixture.requests.map { it.path })
            }
        }
    }

    @Test
    fun aDelayedResponseCannotRepopulateAnOldOrNewCitizenViewModel() {
        val nextCitizenId = CITIZEN_ID + 1
        lateinit var oldResponse: Continuation<HttpResponse>
        MobileCitizenFixture { request ->
            when {
                request.path == "/api/dashboard" && request.authorization.orEmpty().endsWith(".first") ->
                    suspendCoroutine { oldResponse = it }
                request.path == "/api/dashboard" -> HttpResponse(200, citizenDashboardJson(nextCitizenId, "2.1250"))
                else -> HttpResponse(200, "[]")
            }
        }.use { fixture ->
            ViewModelStore().useStore { store ->
                val old = store.open(fixture, fixture.signIn())
                val newSession = fixture.signIn(nextCitizenId, "next")
                val current = store.open(fixture, newSession, "new")
                oldResponse.resume(HttpResponse(200, citizenDashboardJson()))
                assertNull(old.state.value.dashboard.content)
                assertEquals("2.1250".toBigDecimal(), current.state.value.dashboard.content?.points?.available)
                assertEquals(newSession, fixture.sessions.credentialsForRequest())
            }
        }
    }

    private fun ViewModelStore.open(
        fixture: MobileCitizenFixture,
        session: MobileSessionManager.Credentials,
        key: String = "initial"
    ): MobileCitizenViewModel {
        val factory = viewModelFactory {
            initializer {
                MobileCitizenViewModel(
                    MobileCitizenActivityUseCase(fixture.repository, session),
                    fixture.sessions,
                    session,
                    CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
                )
            }
        }
        return ViewModelProvider.create(this, factory)[key, MobileCitizenViewModel::class]
    }

    private inline fun ViewModelStore.useStore(test: (ViewModelStore) -> Unit) {
        try {
            test(this)
        } finally {
            clear()
        }
    }
}
