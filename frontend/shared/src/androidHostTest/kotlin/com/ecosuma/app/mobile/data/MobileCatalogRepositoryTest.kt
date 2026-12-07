package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.data.MobileCatalogApi.HttpResponse
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileCitizenResult.Success
import com.ecosuma.app.mobile.domain.MobileCollectionCenter
import com.ecosuma.app.mobile.domain.MobileGeoPoint
import com.ecosuma.app.mobile.domain.MobileMaterial
import io.ktor.http.HttpMethod
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class MobileCatalogRepositoryTest {
    @Test
    fun readsConfirmedCatalogEndpointsWithBearerAndQueryParams() = runBlocking {
        MobileCatalogFixture().use { fixture ->
            val session = fixture.signIn()
            val repo = fixture.repository
            val point = MobileGeoPoint(20.1011, -98.7591)

            val materials = assertIs<Success<List<MobileMaterial>>>(repo.materials(session)).value
            val material = assertIs<Success<MobileMaterial>>(repo.material(session, MATERIAL_ID)).value
            val centers = assertIs<Success<List<MobileCollectionCenter>>>(repo.centers(session)).value
            val center = assertIs<Success<MobileCollectionCenter>>(repo.center(session, CENTER_ID)).value
            val nearby = assertIs<Success<List<MobileCollectionCenter>>>(repo.nearbyCenters(session, point)).value

            assertEquals(
                listOf(
                    "/api/materiales",
                    "/api/materiales/$MATERIAL_ID",
                    "/api/centros-acopio",
                    "/api/centros-acopio/$CENTER_ID",
                    "/api/centros-acopio/cercanos"
                ),
                fixture.requests.map { it.path }
            )
            assertEquals(listOf("20.1011"), fixture.requests.last().queryParameters["latitud"])
            assertEquals(listOf("-98.7591"), fixture.requests.last().queryParameters["longitud"])
            assertTrue(fixture.requests.all {
                it.method == HttpMethod.Get &&
                    it.authorization == "Bearer ${session.token}" &&
                    it.accept == "application/json"
            })
            assertEquals(2, materials.size)
            assertEquals("12.500".toBigDecimal(), material.pointsPerUnit)
            assertNull(material.unit)
            assertNull(material.description)
            assertEquals(2, centers.size)
            assertNull(centers[1].location)
            assertEquals(MobileGeoPoint(20.1011, -98.7591), center.location)
            assertEquals(listOf(10L, CENTER_ID), nearby.map { it.id })
            assertEquals(1.25, nearby.first().distanceKm)
        }
    }

    @Test
    fun filtersInactiveItemsAndHandlesNullCoordinatesWithoutInventingFields() = runBlocking {
        MobileCatalogFixture { request ->
            when (request.path) {
                "/api/materiales" -> HttpResponse(
                    200,
                    "[${materialJson(id = 1, active = true, points = null)},${materialJson(id = 2, active = false)}]"
                )
                "/api/materiales/2" -> HttpResponse(200, materialJson(id = 2, active = false))
                "/api/centros-acopio" -> HttpResponse(
                    200,
                    "[${centerJson(id = 5, lat = 200.0, lon = -98.0, active = true)},${centerJson(id = 6, active = false)}]"
                )
                "/api/centros-acopio/6" -> HttpResponse(200, centerJson(id = 6, active = false))
                else -> HttpResponse(200, "[]")
            }
        }.use { fixture ->
            val session = fixture.signIn()
            val materials = assertIs<Success<List<MobileMaterial>>>(fixture.repository.materials(session)).value
            assertEquals(listOf(1L), materials.map { it.id })
            assertNull(materials.single().pointsPerUnit)
            assertEquals(Failure.NotFound, fixture.repository.material(session, 2L))

            val centers = assertIs<Success<List<MobileCollectionCenter>>>(fixture.repository.centers(session)).value
            assertEquals(listOf(5L), centers.map { it.id })
            assertNull(centers.single().location)
            assertEquals(Failure.NotFound, fixture.repository.center(session, 6L))

            val nearby = assertIs<Success<List<MobileCollectionCenter>>>(
                fixture.repository.nearbyCenters(session, MobileGeoPoint(20.1, -98.7))
            ).value
            assertTrue(nearby.isEmpty())
        }
    }

    @Test
    fun rejectsDuplicateIdsInvalidNearbyCoordsAndWrongIds() = runBlocking {
        MobileCatalogFixture { request ->
            when (request.path) {
                "/api/materiales" -> HttpResponse(200, "[${materialJson()},${materialJson()}]")
                "/api/materiales/$MATERIAL_ID" -> HttpResponse(200, materialJson(id = 999))
                "/api/centros-acopio" -> HttpResponse(200, "[${centerJson(name = "   ")}]")
                "/api/centros-acopio/$CENTER_ID" -> HttpResponse(200, centerJson(id = 999))
                "/api/centros-acopio/cercanos" -> HttpResponse(200, "[${nearbyCenterJson(lat = 95.0, lon = -98.0)}]")
                else -> HttpResponse(200, "[]")
            }
        }.use { fixture ->
            val session = fixture.signIn()
            assertEquals(Failure.Incompatible, fixture.repository.materials(session))
            assertEquals(Failure.Incompatible, fixture.repository.material(session, MATERIAL_ID))
            assertEquals(Failure.Incompatible, fixture.repository.centers(session))
            assertEquals(Failure.Incompatible, fixture.repository.center(session, CENTER_ID))
            assertEquals(Failure.Incompatible, fixture.repository.nearbyCenters(session, MobileGeoPoint(20.1, -98.7)))
        }
    }

    @Test
    fun classifiesHttpConnectionAndMalformedResponses() = runBlocking {
        val cases = listOf(
            HttpResponse(400) to Failure.Incompatible,
            HttpResponse(403) to Failure.Forbidden,
            HttpResponse(404) to Failure.NotFound,
            HttpResponse(503) to Failure.Server,
            HttpResponse(200, "{bad-json") to Failure.Incompatible
        )
        for ((response, expected) in cases) {
            MobileCatalogFixture { response }.use { fixture ->
                val session = fixture.signIn()
                assertEquals(expected, fixture.repository.materials(session))
                assertSame(session, fixture.sessions.credentialsForRequest())
            }
        }
        MobileCatalogFixture { throw IOException() }.use { fixture ->
            assertEquals(Failure.Connection, fixture.repository.centers(fixture.signIn()))
        }
    }

    @Test
    fun expiresSessionAndInvalidatesCurrentOn401AndIgnoresStaleResponses() = runBlocking {
        MobileCatalogFixture { HttpResponse(401) }.use { fixture ->
            val session = fixture.signIn()
            assertEquals(Failure.SessionEnded, fixture.repository.materials(session))
            assertNull(fixture.sessions.credentialsForRequest())
        }

        MobileCatalogFixture().use { fixture ->
            val session = fixture.signIn()
            fixture.now = 3_600_000
            assertEquals(Failure.SessionEnded, fixture.repository.centers(session))
            assertTrue(fixture.requests.isEmpty())
        }

        val gate = CompletableDeferred<HttpResponse>()
        MobileCatalogFixture { gate.await() }.use { fixture ->
            val oldSession = fixture.signIn()
            val pending = async(start = CoroutineStart.UNDISPATCHED) { fixture.repository.materials(oldSession) }
            val currentSession = fixture.signIn(marker = "new")
            gate.complete(HttpResponse(200, "[${materialJson()}]"))
            assertEquals(Failure.SessionEnded, pending.await())
            assertSame(currentSession, fixture.sessions.credentialsForRequest())
        }
    }

    @Test
    fun cancellationPropagatesToTransportWithoutRetry() = runBlocking {
        var cancelled = false
        MobileCatalogFixture {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }.use { fixture ->
            val session = fixture.signIn()
            val job = launch(start = CoroutineStart.UNDISPATCHED) { fixture.repository.centers(session) }
            job.cancelAndJoin()
            assertTrue(cancelled)
            assertEquals(1, fixture.requests.size)
        }
    }
}
