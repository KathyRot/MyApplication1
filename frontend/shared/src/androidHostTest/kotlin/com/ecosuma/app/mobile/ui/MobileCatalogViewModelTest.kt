package com.ecosuma.app.mobile.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ecosuma.app.mobile.data.CENTER_ID
import com.ecosuma.app.mobile.data.CITIZEN_ID
import com.ecosuma.app.mobile.data.MATERIAL_ID
import com.ecosuma.app.mobile.data.MobileCatalogApi.HttpResponse
import com.ecosuma.app.mobile.data.MobileCatalogFixture
import com.ecosuma.app.mobile.data.MobileLocationFailure
import com.ecosuma.app.mobile.data.MobileLocationOutcome
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.centerJson
import com.ecosuma.app.mobile.data.defaultCatalogResponse
import com.ecosuma.app.mobile.data.materialJson
import com.ecosuma.app.mobile.domain.MobileCatalogUseCase
import com.ecosuma.app.mobile.domain.MobileGeoPoint
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation

class MobileCatalogViewModelTest {
    @Test
    fun loadsAndCachesMaterialsAndDetailsAndFiltersBySearchAndCategory() {
        MobileCatalogFixture().use { fixture ->
            ViewModelStore().useStore { store ->
                val vm = store.open(fixture, fixture.signIn())
                vm.onRouteVisible(Page.Materials)
                vm.onRouteVisible(Page.Materials)
                assertEquals(1, fixture.requests.count { it.path == "/api/materiales" })

                val items = assertNotNull(vm.state.value.materials.content)
                assertEquals(listOf("Papel y Cartón", "Plásticos"), items.availableCategories())

                vm.onCategoryChange("plasticos")
                vm.onMaterialQueryChange(" botellas ")
                assertEquals(listOf(MATERIAL_ID), items.filterMobileMaterials(vm.state.value.materialQuery, vm.state.value.selectedCategory).map { it.id })

                vm.onRouteVisible(MobileCitizenRoute.Material(MATERIAL_ID))
                vm.onRouteVisible(MobileCitizenRoute.Material(MATERIAL_ID))
                assertEquals(1, fixture.requests.count { it.path == "/api/materiales/$MATERIAL_ID" })
                assertEquals("Botellas PET", vm.state.value.materialDetails[MATERIAL_ID]?.content?.name)

                vm.refresh(Page.Materials)
                assertEquals(2, fixture.requests.count { it.path == "/api/materiales" })
            }
        }
    }

    @Test
    fun nearbyCentersRequestUsesLocationAndSupportsSwitchingBackToAllCenters() {
        MobileCatalogFixture().use { fixture ->
            ViewModelStore().useStore { store ->
                val vm = store.open(
                    fixture,
                    fixture.signIn(),
                    fetchLocation = { MobileLocationOutcome.Success(20.1011, -98.7591) }
                )
                vm.onRouteVisible(Page.Centers)
                assertEquals(2, assertNotNull(vm.state.value.centers.content).size)

                vm.searchNearbyCenters()
                assertTrue(vm.state.value.showingNearby)
                val loc = assertIs<MobileLocationState.Available>(vm.state.value.locationState)
                assertEquals(MobileGeoPoint(20.1011, -98.7591), loc.point)
                assertEquals(listOf(10L, CENTER_ID), assertNotNull(vm.state.value.nearbyCenters.content).map { it.id })
                assertEquals(listOf(10L), vm.state.value.nearbyCenters.content.orEmpty().filterMobileCenters("cercano").map { it.id })

                vm.showAllCenters()
                assertFalse(vm.state.value.showingNearby)
            }
        }
    }

    @Test
    fun locationFailuresKeepGeneralCatalogAvailableWithoutMakingNearbyRequests() {
        val failures = listOf(
            MobileLocationFailure.PermissionDenied,
            MobileLocationFailure.GpsDisabled,
            MobileLocationFailure.Unavailable,
            MobileLocationFailure.Unsupported
        )
        for (reason in failures) {
            MobileCatalogFixture().use { fixture ->
                ViewModelStore().useStore { store ->
                    val vm = store.open(
                        fixture,
                        fixture.signIn(),
                        fetchLocation = { MobileLocationOutcome.Failure(reason) }
                    )
                    vm.onRouteVisible(Page.Centers)
                    vm.searchNearbyCenters()
                    val failed = assertIs<MobileLocationState.Failed>(vm.state.value.locationState)
                    assertEquals(reason, failed.reason)
                    assertFalse(vm.state.value.showingNearby)
                    assertEquals(0, fixture.requests.count { it.path == "/api/centros-acopio/cercanos" })
                    assertEquals(2, assertNotNull(vm.state.value.centers.content).size)
                }
            }
        }
    }

    @Test
    fun cancelingLocationRequestResetsStateAndMapCenterSelectionUpdatesState() {
        val deferredLocation = CompletableDeferred<MobileLocationOutcome>()
        MobileCatalogFixture().use { fixture ->
            ViewModelStore().useStore { store ->
                val vm = store.open(
                    fixture,
                    fixture.signIn(),
                    fetchLocation = { deferredLocation.await() }
                )
                vm.onRouteVisible(MobileCitizenRoute.CentersMap)
                vm.centerMapOnUser()
                assertIs<MobileLocationState.Requesting>(vm.state.value.locationState)
                vm.cancelLocationRequest()
                assertIs<MobileLocationState.Idle>(vm.state.value.locationState)

                vm.selectMapCenter(CENTER_ID)
                assertEquals(CENTER_ID, vm.state.value.selectedMapCenterId)
            }
        }
    }

    @Test
    fun signOutClearsCatalogAndCancelsLocationAndNetworkRequests() {
        var netCancelled = false
        var locCancelled = false
        MobileCatalogFixture { request ->
            if (request.path == "/api/centros-acopio") {
                try {
                    awaitCancellation()
                } finally {
                    netCancelled = true
                }
            } else defaultCatalogResponse(request.path)
        }.use { fixture ->
            ViewModelStore().useStore { store ->
                val vm = store.open(
                    fixture,
                    fixture.signIn(),
                    fetchLocation = {
                        try {
                            awaitCancellation()
                        } finally {
                            locCancelled = true
                        }
                    }
                )
                vm.onRouteVisible(Page.Centers)
                vm.searchNearbyCenters()
                vm.onMaterialQueryChange("pet")
                fixture.sessions.signOut()

                assertTrue(netCancelled)
                assertTrue(locCancelled)
                assertNull(vm.state.value.centers.content)
                assertEquals("", vm.state.value.materialQuery)
                assertIs<MobileLocationState.Idle>(vm.state.value.locationState)
            }
        }
    }

    @Test
    fun delayedCatalogResponseCannotPopulateOldOrNewViewModelAfterSessionChange() {
        lateinit var delayed: Continuation<HttpResponse>
        MobileCatalogFixture { request ->
            when {
                request.path == "/api/materiales" && request.authorization.orEmpty().endsWith(".first") ->
                    suspendCoroutine { delayed = it }
                request.path == "/api/materiales" ->
                    HttpResponse(200, "[${materialJson(id = 99, name = "Vidrio claro")}]")
                request.path == "/api/centros-acopio/$CENTER_ID" ->
                    HttpResponse(200, centerJson())
                else -> HttpResponse(200, "[]")
            }
        }.use { fixture ->
            ViewModelStore().useStore { store ->
                val oldVm = store.open(fixture, fixture.signIn(), key = "old")
                oldVm.onRouteVisible(Page.Materials)
                val newSession = fixture.signIn(CITIZEN_ID + 1, "second")
                val newVm = store.open(fixture, newSession, key = "new")
                newVm.onRouteVisible(Page.Materials)

                delayed.resume(HttpResponse(200, "[${materialJson()}]"))
                assertNull(oldVm.state.value.materials.content)
                assertEquals("Vidrio claro", newVm.state.value.materials.content?.single()?.name)
                assertNull(oldVm.state.value.materials.failure)
            }
        }
    }

    private fun ViewModelStore.open(
        fixture: MobileCatalogFixture,
        session: MobileSessionManager.Credentials,
        fetchLocation: suspend () -> MobileLocationOutcome = { MobileLocationOutcome.Failure(MobileLocationFailure.Unsupported) },
        key: String = "catalog"
    ): MobileCatalogViewModel {
        val factory = viewModelFactory {
            initializer {
                MobileCatalogViewModel(
                    MobileCatalogUseCase(fixture.repository, session),
                    fixture.sessions,
                    session,
                    fetchLocation,
                    CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
                )
            }
        }
        return ViewModelProvider.create(this, factory)[key, MobileCatalogViewModel::class]
    }

    private inline fun ViewModelStore.useStore(test: (ViewModelStore) -> Unit) {
        try {
            test(this)
        } finally {
            clear()
        }
    }
}
