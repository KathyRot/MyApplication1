package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.data.MobileCitizenApi.HttpResponse
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileCitizenResult.Success
import com.ecosuma.app.mobile.domain.MobileDashboard
import com.ecosuma.app.mobile.domain.MobileDelivery
import com.ecosuma.app.mobile.domain.MobileDeliveryStatus
import com.ecosuma.app.mobile.domain.MobileEcoPoints
import com.ecosuma.app.mobile.domain.groupByReportedUnit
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

class MobileCitizenRepositoryTest {
    @Test
    fun readsConfirmedRoutesWithBearerAndUsesTheCitizenFromTheSession(): Unit = runBlocking {
        MobileCitizenFixture().use { fixture ->
            val session = fixture.signIn()
            val repo = fixture.repository
            val dashboard = assertIs<Success<*>>(repo.dashboard(session))
            val history = repo.history(session)
            val delivery = repo.delivery(session, DELIVERY_ID)
            val points = repo.points(session)

            assertEquals(
                listOf("/api/dashboard", "/api/reciclaje/usuario/$CITIZEN_ID", "/api/reciclaje/$DELIVERY_ID", "/api/reciclaje/usuario/$CITIZEN_ID/puntos"),
                fixture.requests.map { it.path }
            )
            assertTrue(fixture.requests.all {
                it.method == HttpMethod.Get && it.authorization == "Bearer ${session.token}" && it.accept == "application/json"
            })
            assertIs<MobileDashboard>(dashboard.value)
            assertIs<Success<*>>(history)
            assertIs<Success<*>>(delivery)
            assertIs<Success<*>>(points)
        }
    }

    @Test
    fun decodesNumericBalancesAndKeepsDeliveryDecimalsAndUnits() = runBlocking {
        MobileCitizenFixture().use { fixture ->
            val session = fixture.signIn()
            val dashboard = assertIs<Success<MobileDashboard>>(fixture.repository.dashboard(session)).value
            val details = assertIs<Success<MobileDelivery>>(fixture.repository.delivery(session, DELIVERY_ID)).value
            val points = assertIs<Success<MobileEcoPoints>>(fixture.repository.points(session)).value

            assertEquals(DASHBOARD_AVAILABLE.toBigDecimal(), dashboard.points.available)
            assertEquals(1.125, dashboard.kilograms)
            assertEquals(6L, dashboard.deliveries)
            assertEquals(2L, dashboard.redeemedBenefits)
            assertEquals("150.6250".toBigDecimal(), dashboard.months.last().points)
            assertEquals(setOf("kg", "pieza", "par"), dashboard.materials.groupByReportedUnit().keys)
            assertEquals("par", details.unit)
            assertEquals("2.000000000000000001".toBigDecimal(), details.quantity)
            assertEquals("6.1250".toBigDecimal(), details.points)
            assertEquals("2026-11-18T09:45:00-06:00", details.date)
            assertEquals(MobileDeliveryStatus.Validated, details.status)
            assertEquals("70.1250".toBigDecimal(), points.available)
            assertEquals("100.2500".toBigDecimal(), points.accumulated)
            assertEquals("35.1250".toBigDecimal(), points.redeemed)
            assertEquals("5.0000".toBigDecimal(), points.returned)
        }
    }

    @Test
    fun missingHistoricFieldsRemainUnknownAndEmptyHistoryIsSuccessful() = runBlocking {
        MobileCitizenFixture { request ->
            if (request.path.endsWith("/$DELIVERY_ID")) {
                HttpResponse(200, """{"id":$DELIVERY_ID,"usuarioId":$CITIZEN_ID,"materialId":42,"centroAcopioId":9,
                    "cantidad":2.125,"unidadMedida":null}""")
            } else HttpResponse(200, "[]")
        }.use { fixture ->
            val session = fixture.signIn()
            val history = assertIs<Success<List<*>>>(fixture.repository.history(session))
            assertTrue(history.value.isEmpty())
            val detail = assertIs<Success<MobileDelivery>>(
                fixture.repository.delivery(session, DELIVERY_ID)
            ).value
            assertEquals("2.125".toBigDecimal(), detail.quantity)
            assertNull(detail.unit)
            assertNull(detail.center)
            assertNull(detail.points)
            assertEquals(MobileDeliveryStatus.Unknown, detail.status)
        }
    }

    @Test
    fun rejectsForeignRecordsWrongDetailsAndDuplicateIds() = runBlocking {
        MobileCitizenFixture { request ->
            when (request.path) {
                "/api/dashboard" -> HttpResponse(200, citizenDashboardJson(user = 7))
                "/api/reciclaje/usuario/$CITIZEN_ID" ->
                    HttpResponse(200, "[${citizenDeliveryJson()},${citizenDeliveryJson()}]")
                "/api/reciclaje/usuario/$CITIZEN_ID/puntos" -> HttpResponse(200, citizenPointsJson(user = 7))
                else -> HttpResponse(200, citizenDeliveryJson(id = 7))
            }
        }.use { fixture ->
            val session = fixture.signIn()
            assertEquals(Failure.Incompatible, fixture.repository.dashboard(session))
            assertEquals(Failure.Incompatible, fixture.repository.history(session))
            assertEquals(Failure.Incompatible, fixture.repository.points(session))
            assertEquals(Failure.Incompatible, fixture.repository.delivery(session, DELIVERY_ID))
        }
        MobileCitizenFixture { HttpResponse(200, "[${citizenDeliveryJson(user = 7)}]") }.use { fixture ->
            assertEquals(Failure.Incompatible, fixture.repository.history(fixture.signIn()))
        }
    }

    @Test
    fun classifiesTransportHttpAndMalformedPayloads() = runBlocking {
        val responses = listOf(
            HttpResponse(200, "[]") to Failure.Incompatible,
            HttpResponse(200, citizenPointsJson(available = "\"93.10\"")) to Failure.Incompatible,
            HttpResponse(200, """{"usuarioId":$CITIZEN_ID,"puntosAcumulados":10}""") to Failure.Incompatible,
            HttpResponse(403) to Failure.Forbidden,
            HttpResponse(404) to Failure.NotFound,
            HttpResponse(503) to Failure.Server
        )
        for ((response, failure) in responses) {
            MobileCitizenFixture { response }.use { fixture ->
                val session = fixture.signIn()
                assertEquals(failure, fixture.repository.points(session))
                assertSame(session, fixture.sessions.credentialsForRequest())
            }
        }
        MobileCitizenFixture { throw IOException() }.use { fixture ->
            assertEquals(Failure.Connection, fixture.repository.points(fixture.signIn()))
        }
    }

    @Test
    fun expiresSessionBeforeReadingAndInvalidatesOnlyCurrent401() = runBlocking {
        MobileCitizenFixture { HttpResponse(401) }.use { fixture ->
            val session = fixture.signIn()
            assertEquals(Failure.SessionEnded, fixture.repository.dashboard(session))
            assertNull(fixture.sessions.credentialsForRequest())
            assertEquals(MobileSessionState.SignedOut, fixture.sessions.state.value)
        }
        MobileCitizenFixture().use { fixture ->
            val session = fixture.signIn()
            fixture.now = 3_600_000
            assertEquals(Failure.SessionEnded, fixture.repository.dashboard(session))
            assertTrue(fixture.requests.isEmpty())
        }
    }

    @Test
    fun ignoresOldSuccessAndUnauthorizedAfterCredentialsChange() = runBlocking {
        for (response in listOf(HttpResponse(401), HttpResponse(200, citizenDashboardJson()))) {
            val release = CompletableDeferred<HttpResponse>()
            MobileCitizenFixture { release.await() }.use { fixture ->
                val previous = fixture.signIn()
                val result = async(start = CoroutineStart.UNDISPATCHED) { fixture.repository.dashboard(previous) }
                val current = fixture.signIn(marker = "renewed")
                release.complete(response)
                assertEquals(Failure.SessionEnded, result.await())
                assertSame(current, fixture.sessions.credentialsForRequest())
            }
        }
    }

    @Test
    fun cancellationPropagatesToTransportWithoutRetry() = runBlocking {
        var cancelled = false
        MobileCitizenFixture {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }.use { fixture ->
            val session = fixture.signIn()
            val work = launch(start = CoroutineStart.UNDISPATCHED) { fixture.repository.dashboard(session) }
            work.cancelAndJoin()
            assertTrue(cancelled)
            assertEquals(1, fixture.requests.size)
        }
    }
}
