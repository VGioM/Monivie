package app.monivie

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.monivie.data.Db
import app.monivie.data.Metric
import app.monivie.data.Prefs
import app.monivie.data.Withings
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URLDecoder
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

/** Synchronisation Withings complète contre un faux serveur Withings (jetons, pagination, erreurs). */
@RunWith(AndroidJUnit4::class)
class WithingsSyncTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 12, 3)
    private lateinit var server: MockWebServer
    private lateinit var prefs: Prefs
    private lateinit var db: Db
    private val calls = CopyOnWriteArrayList<Pair<String, Map<String, String>>>()
    @Volatile private var refreshFails = false
    @Volatile private var measure401Once = false

    @Before fun setUp() {
        ctx.getSharedPreferences("test_withings", 0).edit().clear().commit()
        prefs = Prefs(ctx, "test_withings")
        db = Db(ctx, null)
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val form = (request.body?.utf8() ?: "").split("&").filter { it.contains("=") }.associate {
                    val (k, v) = it.split("=", limit = 2); k to URLDecoder.decode(v, "UTF-8")
                }
                val path = request.url.encodedPath
                calls += path to form
                val auth = request.headers["Authorization"]
                fun ok(body: String) = MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body("""{"status":0,"body":$body}""").build()
                return when (path) {
                    "/v2/oauth2" -> if (refreshFails) MockResponse.Builder().code(200).body("""{"status":503,"error":"Invalid Params: invalid refresh_token"}""").build()
                    else ok("""{"userid":"123","access_token":"A2","refresh_token":"R2","expires_in":10800,"scope":"user.metrics","token_type":"Bearer"}""")
                    "/measure" -> {
                        if (measure401Once) { measure401Once = false; return MockResponse.Builder().code(200).body("""{"status":401,"error":"invalid_token"}""").build() }
                        check(auth == "Bearer A2") { "jeton $auth" }
                        val t1 = today.minusDays(2).atTime(7, 30).atZone(zone).toEpochSecond()
                        val t2 = today.minusDays(1).atTime(7, 40).atZone(zone).toEpochSecond()
                        if (form["offset"] == null) ok("""{"measuregrps":[{"grpid":1,"date":$t1,"category":1,"measures":[
                            {"value":80100,"type":1,"unit":-3},{"value":2210,"type":6,"unit":-2},{"value":180,"type":4,"unit":-2},
                            {"value":73,"type":91,"unit":-1}]}],"more":1,"offset":1}""")
                        else ok("""{"measuregrps":[{"grpid":2,"date":$t2,"category":1,"measures":[
                            {"value":79700,"type":1,"unit":-3},{"value":131,"type":10,"unit":0},{"value":84,"type":9,"unit":0},{"value":66,"type":11,"unit":0}]}],"more":0,"offset":0}""")
                    }
                    "/v2/sleep" -> {
                        val from = LocalDate.parse(form["startdateymd"]); val to = LocalDate.parse(form["enddateymd"])
                        val night = today.minusDays(1)
                        if (night in from..to) {
                            val end = night.atTime(7, 0).atZone(zone).toEpochSecond()
                            ok("""{"series":[{"startdate":${end - 27000},"enddate":$end,"date":"${night.minusDays(1)}","data":{
                                "total_sleep_time":25200,"total_timeinbed":27000,"deepsleepduration":5400,"remsleepduration":6600,"lightsleepduration":13200,
                                "sleep_score":84,"hr_average":55,"hr_min":48,"rr_average":13,"apnea_hypopnea_index":6.2,"breathing_disturbances_intensity":12,
                                "rmssd_start_avg":52,"rmssd_end_avg":58,"core_body_temperature_avg":36.7,"sleep_efficiency":0.93,"wakeupcount":1}}],"more":false,"offset":0}""")
                        } else ok("""{"series":[],"more":false,"offset":0}""")
                    }
                    "/v2/measure" -> {
                        val from = LocalDate.parse(form["startdateymd"]); val to = LocalDate.parse(form["enddateymd"])
                        val days = generateSequence(today.minusDays(6)) { it.plusDays(1) }.takeWhile { it <= today }.filter { it in from..to }
                        ok("""{"activities":[${days.joinToString(",") { """{"date":"$it","steps":${7000 + it.dayOfMonth * 10},"distance":5000,"calories":350,"totalcalories":2300,"active":1800}""" }}],"more":false,"offset":0}""")
                    }
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        prefs.withingsClientId = "cid"
        prefs.withingsSecret = "secret"
        prefs.withingsAccess = "OLD"
        prefs.withingsRefresh = "R1"
        prefs.withingsExpires = 0 // expiré : renouvellement attendu
    }

    @After fun tearDown() { server.close(); db.close() }

    private fun withings() = Withings(prefs, db, OkHttpClient(), apiBase = server.url("/").toString().trimEnd('/'),
        zone = { zone }, today = { today })

    private fun repoValue(m: Metric, d: LocalDate) = db.daily(m, d, d)[d]?.get("withings")

    @Test fun fullSync() = runBlocking {
        val errors = withings().sync()
        assertTrue("erreurs $errors", errors.isEmpty())
        // Jeton renouvelé avec le bon refresh_token
        val refresh = calls.first { it.first == "/v2/oauth2" }.second
        assertEquals("refresh_token", refresh["grant_type"]); assertEquals("R1", refresh["refresh_token"]); assertEquals("secret", refresh["client_secret"])
        assertEquals("A2", prefs.withingsAccess); assertEquals("R2", prefs.withingsRefresh)
        // Mesures (2 pages)
        assertEquals(2, calls.count { it.first == "/measure" })
        assertEquals(80.1, repoValue(Metric.WEIGHT, today.minusDays(2))!!, 1e-9)
        assertEquals(79.7, repoValue(Metric.WEIGHT, today.minusDays(1))!!, 1e-9)
        assertEquals(22.1, repoValue(Metric.FAT_RATIO, today.minusDays(2))!!, 1e-9)
        assertEquals(7.3, repoValue(Metric.PWV, today.minusDays(2))!!, 1e-9)
        assertEquals(131.0, repoValue(Metric.SYSTOLIC, today.minusDays(1))!!, 1e-9)
        assertEquals(66.0, repoValue(Metric.HR_SPOT, today.minusDays(1))!!, 1e-9)
        assertEquals(180.0, prefs.heightCm, 1e-9)
        // Sommeil : nuit comptée le jour du réveil
        val night = today.minusDays(1)
        assertEquals(84.0, repoValue(Metric.SLEEP_SCORE, night)!!, 1e-9)
        assertEquals(420.0, repoValue(Metric.SLEEP_TOTAL, night)!!, 1e-9)
        assertEquals(55.0, repoValue(Metric.HRV, night)!!, 1e-9)
        assertEquals(6.2, repoValue(Metric.AHI, night)!!, 1e-9)
        // Activité
        assertEquals(7030.0, repoValue(Metric.STEPS, today)!!, 1e-9)
        assertEquals(30.0, repoValue(Metric.ACTIVE_MIN, today)!!, 1e-9)
        // Première fois : 5 ans en tranches de 180 jours max
        val sleepCalls = calls.filter { it.first == "/v2/sleep" }.map { LocalDate.parse(it.second["startdateymd"]) to LocalDate.parse(it.second["enddateymd"]) }
        assertEquals(today.minusYears(5), sleepCalls.first().first)
        assertEquals(today, sleepCalls.last().second)
        assertTrue(sleepCalls.all { java.time.temporal.ChronoUnit.DAYS.between(it.first, it.second) <= 179 })
        assertEquals(today, prefs.withingsSyncedUntil)
        assertTrue(prefs.withingsMeasSince > 0)

        // Deuxième synchro : incrémentale (lastupdate, 7 derniers jours) et sans doublon
        calls.clear()
        val again = withings().sync()
        assertTrue(again.isEmpty())
        assertNotNull(calls.first { it.first == "/measure" }.second["lastupdate"])
        assertEquals(1, calls.count { it.first == "/v2/sleep" })
        assertEquals(today.minusDays(7).toString(), calls.first { it.first == "/v2/sleep" }.second["startdateymd"])
        assertEquals(1, db.daily(Metric.SLEEP_SCORE, today.minusDays(10), today).size)
        assertEquals(1, db.samples(Metric.WEIGHT, 0, Long.MAX_VALUE).count { kotlin.math.abs(it.value - 80.1) < 1e-6 })
    }

    @Test fun expiredTokenMidSyncIsRenewed() = runBlocking {
        prefs.withingsAccess = "A2"; prefs.withingsExpires = System.currentTimeMillis() + 3_600_000
        measure401Once = true
        val errors = withings().sync()
        assertTrue("erreurs $errors", errors.isEmpty())
        assertEquals(1, calls.count { it.first == "/v2/oauth2" })
        assertNotNull(repoValue(Metric.WEIGHT, today.minusDays(1)))
    }

    @Test fun revokedRefreshTokenAsksToReconnect() = runBlocking {
        refreshFails = true
        val errors = withings().sync()
        assertEquals(1, errors.size)
        assertTrue(errors[0], errors[0].contains("reconnectez"))
        assertFalse(prefs.withingsConnected)
        assertTrue(calls.none { it.first == "/measure" })
    }
}
