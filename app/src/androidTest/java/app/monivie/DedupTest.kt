package app.monivie

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.monivie.data.Db
import app.monivie.data.HealthConnect
import app.monivie.data.Metric
import app.monivie.data.Prefs
import app.monivie.data.Repo
import app.monivie.data.Sample
import app.monivie.data.Sources
import app.monivie.data.Withings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** Mêmes mesures arrivées par plusieurs chemins : jamais de doublon ni de double comptage. */
@RunWith(AndroidJUnit4::class)
class DedupTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.systemDefault()

    private fun repo(): Pair<Repo, Db> {
        ctx.getSharedPreferences("test_dedup", 0).edit().clear().commit()
        val prefs = Prefs(ctx, "test_dedup")
        val db = Db(ctx, null)
        return Repo(prefs, db, HealthConnect(ctx), Withings(prefs, db, OkHttpClient()), CoroutineScope(Dispatchers.IO)) to db
    }

    @Test fun withingsApiAndHealthConnectGiveOneWeighing() {
        val (repo, db) = repo()
        val d = LocalDate.now(zone).minusDays(1)
        val t = d.atTime(7, 30).atZone(zone).toInstant().toEpochMilli()
        // La même pesée : par l'API Withings, et recopiée par l'appli Withings dans Health Connect
        db.putSamples(listOf(
            Sample(Metric.WEIGHT, t, 76.4, Sources.WITHINGS),
            Sample(Metric.WEIGHT, t + 2000, 76.4, "hc:com.withings.wiscale2"),
            Sample(Metric.SYSTOLIC, t, 128.0, Sources.WITHINGS),
            Sample(Metric.SYSTOLIC, t + 1000, 128.0, "hc:com.withings.wiscale2"),
        ))
        db.putDaily(listOf(Db.Daily(Metric.WEIGHT, d, Sources.WITHINGS, 76.4), Db.Daily(Metric.WEIGHT, d, "hc:com.withings.wiscale2", 76.4)))
        assertEquals(listOf(Sources.WITHINGS), repo.samples(Metric.WEIGHT, d, d).map { it.source })
        assertEquals(1, repo.samples(Metric.SYSTOLIC, d, d).size)
        assertEquals(76.4, repo.value(Metric.WEIGHT, d)!!, 1e-9)
        // Un jour où seule l'appli Withings (via Health Connect) a la mesure : elle est gardée
        val d2 = d.minusDays(1)
        db.putSamples(listOf(Sample(Metric.WEIGHT, d2.atTime(8, 0).atZone(zone).toInstant().toEpochMilli(), 76.8, "hc:com.withings.wiscale2")))
        assertEquals(1, repo.samples(Metric.WEIGHT, d2, d2).size)
        // Une saisie manuelle passe avant le reste ce jour-là
        repo.addManual(listOf(Metric.WEIGHT to 77.0), d.atTime(20, 0).atZone(zone).toInstant())
        assertEquals(listOf(Sources.MANUAL), repo.samples(Metric.WEIGHT, d, d).map { it.source })
    }

    @Test fun stepsFromPhoneAndWatchAreNotAveraged() {
        val (repo, db) = repo()
        val d = LocalDate.now(zone).minusDays(1)
        db.putDaily(listOf(
            Db.Daily(Metric.STEPS, d, "hc:android", 6200.0),
            Db.Daily(Metric.STEPS, d, "hc:com.withings.wiscale2", 8400.0),
            Db.Daily(Metric.RESP_RATE, d, "hc:a", 14.0),
            Db.Daily(Metric.RESP_RATE, d, "hc:b", 16.0),
        ))
        assertEquals(8400.0, repo.value(Metric.STEPS, d)!!, 1e-9)   // cumul : le plus complet
        assertEquals(15.0, repo.value(Metric.RESP_RATE, d)!!, 1e-9) // moyenne : moyenne
    }
}
