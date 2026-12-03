package app.monivie

import app.monivie.data.Db
import app.monivie.data.Fmt
import app.monivie.data.Metric
import app.monivie.data.Period
import app.monivie.data.PeriodStats
import app.monivie.data.Scores
import app.monivie.data.Sources
import app.monivie.data.Stats
import app.monivie.data.Withings
import app.monivie.ui.parseNumber
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class LogicTest {

    private val paris = ZoneId.of("Europe/Paris")

    @Test fun withingsMeasuresAreScaledAndMapped() {
        val body = JSONObject("""
            {"updatetime":1764700000,"timezone":"Europe/Paris","measuregrps":[
              {"grpid":1,"attrib":0,"date":1764660000,"created":1764660010,"category":1,"deviceid":"x","measures":[
                {"value":72350,"type":1,"unit":-3},{"value":1834,"type":6,"unit":-2},{"value":5612,"type":76,"unit":-2},
                {"value":178,"type":4,"unit":-2},{"value":99,"type":9999,"unit":0}]},
              {"grpid":2,"attrib":0,"date":1764670000,"created":1764670010,"category":1,"deviceid":"y","measures":[
                {"value":128,"type":10,"unit":0},{"value":82,"type":9,"unit":0},{"value":64,"type":11,"unit":0}]}
            ],"more":0,"offset":0}
        """)
        val (samples, height) = Withings.parseMeasures(body)
        assertEquals(178.0, height!!, 1e-9)
        val byMetric = samples.associateBy { it.metric }
        assertEquals(72.35, byMetric[Metric.WEIGHT]!!.value, 1e-9)
        assertEquals(18.34, byMetric[Metric.FAT_RATIO]!!.value, 1e-9)
        assertEquals(56.12, byMetric[Metric.MUSCLE_MASS]!!.value, 1e-9)
        assertEquals(128.0, byMetric[Metric.SYSTOLIC]!!.value, 1e-9)
        assertEquals(82.0, byMetric[Metric.DIASTOLIC]!!.value, 1e-9)
        assertEquals(64.0, byMetric[Metric.HR_SPOT]!!.value, 1e-9)
        assertEquals(1764660000_000L, byMetric[Metric.WEIGHT]!!.time)
        assertEquals(6, samples.size) // type inconnu et taille ignorés
        assertTrue(samples.all { it.source == Sources.WITHINGS })
    }

    @Test fun withingsSleepKeepsLongestNightAndSumsNaps() {
        // Nuit du 2 au 3 décembre (réveil le 3 à 7 h, heure de Paris) + sieste le 3 après-midi
        val night = LocalDate.of(2026, 12, 3).atTime(7, 0).atZone(paris).toEpochSecond()
        val nap = LocalDate.of(2026, 12, 3).atTime(15, 0).atZone(paris).toEpochSecond()
        val series = JSONArray("""[
          {"startdate":${night - 28800},"enddate":$night,"date":"2026-12-02","data":{
            "total_sleep_time":25200,"total_timeinbed":27000,"deepsleepduration":5400,"remsleepduration":6000,
            "lightsleepduration":13800,"waso":1200,"wakeupcount":2,"sleep_efficiency":0.93,"sleep_score":82,
            "hr_average":56,"hr_min":49,"rr_average":14,"apnea_hypopnea_index":3.5,"snoring":600,
            "rmssd_start_avg":40,"rmssd_end_avg":60,"core_body_temperature_avg":36.6}},
          {"startdate":${nap - 1800},"enddate":$nap,"date":"2026-12-03","data":{"total_sleep_time":1800,"sleep_score":40,"hr_average":70}}
        ]""")
        val daily = Withings.parseSleep(series, paris).associateBy { it.metric }
        val day = LocalDate.of(2026, 12, 3)
        assertTrue(daily.values.all { it.day == day })
        assertEquals(450.0, daily[Metric.SLEEP_TOTAL]!!.value, 1e-9) // 7 h + 30 min de sieste
        assertEquals(82.0, daily[Metric.SLEEP_SCORE]!!.value, 1e-9)  // score de la nuit, pas de la sieste
        assertEquals(56.0, daily[Metric.SLEEP_HR]!!.value, 1e-9)
        assertEquals(49.0, daily[Metric.HR_RESTING]!!.value, 1e-9)
        assertEquals(93.0, daily[Metric.SLEEP_EFFICIENCY]!!.value, 1e-9)
        assertEquals(90.0, daily[Metric.SLEEP_DEEP]!!.value, 1e-9)
        assertEquals(20.0, daily[Metric.SLEEP_AWAKE]!!.value, 1e-9)
        assertEquals(10.0, daily[Metric.SNORING]!!.value, 1e-9)
        assertEquals(50.0, daily[Metric.HRV]!!.value, 1e-9)
        assertEquals(3.5, daily[Metric.AHI]!!.value, 1e-9)
        assertEquals(36.6, daily[Metric.CORE_TEMP]!!.value, 1e-9)
    }

    @Test fun withingsSleepHandlesNullsAndPercentEfficiency() {
        val series = JSONArray("""[{"enddate":1764745200,"date":"2026-12-03","data":{"total_sleep_time":21600,"sleep_efficiency":88,"sleep_score":null}}]""")
        val daily = Withings.parseSleep(series, ZoneOffset.UTC).associateBy { it.metric }
        assertEquals(88.0, daily[Metric.SLEEP_EFFICIENCY]!!.value, 1e-9)
        assertNull(daily[Metric.SLEEP_SCORE])
        assertNull(daily[Metric.HRV])
    }

    @Test fun withingsActivity() {
        val a = JSONArray("""[{"date":"2026-12-01","steps":8432,"distance":6120.5,"elevation":7,"active":2700,"calories":412.3,"totalcalories":2380,"hr_average":0},
                               {"date":"2026-12-02","steps":0,"distance":0}]""")
        val daily = Withings.parseActivity(a)
        val d1 = daily.filter { it.day == LocalDate.of(2026, 12, 1) }.associateBy { it.metric }
        assertEquals(8432.0, d1[Metric.STEPS]!!.value, 1e-9)
        assertEquals(45.0, d1[Metric.ACTIVE_MIN]!!.value, 1e-9)
        assertNull(d1[Metric.HR_AVG]) // 0 = pas de mesure
        assertTrue(daily.none { it.day == LocalDate.of(2026, 12, 2) && it.metric == Metric.STEPS })
    }

    @Test fun periodsRanges() {
        val d = LocalDate.of(2026, 12, 3) // jeudi
        assertEquals(LocalDate.of(2026, 11, 30), Period.WEEK.range(d).start)
        assertEquals(LocalDate.of(2026, 12, 6), Period.WEEK.range(d).endInclusive)
        assertEquals(LocalDate.of(2026, 12, 31), Period.MONTH.range(d).endInclusive)
        assertEquals(LocalDate.of(2026, 1, 1), Period.YEAR.range(d).start)
        assertEquals(LocalDate.of(2026, 11, 3), Period.MONTH.shift(d, -1))
        assertEquals("Aujourd'hui", Period.DAY.title(d, d))
        assertEquals("Hier", Period.DAY.title(d.minusDays(1), d))
        assertEquals("Cette semaine", Period.WEEK.title(d, d))
        assertEquals("Décembre 2026", Period.MONTH.title(d, d))
    }

    @Test fun bucketsYearAveragesMonths() {
        val s = mapOf(LocalDate.of(2026, 1, 5) to 70.0, LocalDate.of(2026, 1, 20) to 72.0, LocalDate.of(2026, 3, 1) to 69.0)
        val b = Stats.buckets(s, Period.YEAR, LocalDate.of(2026, 6, 1))
        assertEquals(12, b.size)
        assertEquals(71.0, b[0].value!!, 1e-9)
        assertNull(b[1].value)
        assertEquals(69.0, b[2].value!!, 1e-9)
        val w = Stats.buckets(s, Period.WEEK, LocalDate.of(2026, 1, 7))
        assertEquals(7, w.size)
        assertEquals(70.0, w[0].value!!, 1e-9) // lundi 5 janvier
    }

    @Test fun periodStats() {
        val s = PeriodStats.of(listOf(60.0, 62.0, 64.0))
        assertEquals(62.0, s.mean!!, 1e-9)
        assertEquals(2.0, s.sd!!, 1e-9)
        assertEquals(186.0, s.total!!, 1e-9)
        assertEquals(PeriodStats.EMPTY, PeriodStats.of(emptyList()))
    }

    @Test fun formats() {
        assertEquals("7 h 05", Fmt.duration(425.0))
        assertEquals("45 min", Fmt.duration(45.0))
        assertEquals("72,4 kg", Fmt.value(Metric.WEIGHT, 72.35))
        assertEquals("8 432", Fmt.value(Metric.STEPS, 8432.0))
        assertEquals("6,1 km", Fmt.value(Metric.DISTANCE, 6120.0))
        assertEquals("3,5/h", Fmt.value(Metric.AHI, 3.5))
        assertEquals("—", Fmt.value(Metric.WEIGHT, null))
        assertEquals("−1,2 kg", Fmt.signedDiff(Metric.WEIGHT, -1.2))
        assertEquals("+12 %", Fmt.signedPct(12.4))
        assertEquals(72.5, parseNumber(" 72,5 ")!!, 1e-9)
        assertNull(parseNumber("abc"))
    }

    @Test fun metricConversions() {
        assertEquals(450.0, Metric.SLEEP_TOTAL.store(7.5), 1e-9)
        assertEquals(7.5, Metric.SLEEP_TOTAL.display(450.0), 1e-9)
        assertEquals(Metric.HRV, Metric.of("hrv"))
        assertEquals(Metric.entries.size, Metric.entries.map { it.key }.toSet().size) // clés uniques
    }

    private fun src(data: Map<Metric, Map<LocalDate, Double>>) = Scores.Source { m, f, t -> data[m].orEmpty().filterKeys { it in f..t } }

    @Test fun sleepScoreUsesWithingsThenEstimate() {
        val d = LocalDate.of(2026, 12, 3)
        assertEquals(77, Scores.sleep(src(mapOf(Metric.SLEEP_SCORE to mapOf(d to 77.0))), d).value)
        val good = Scores.sleep(src(mapOf(
            Metric.SLEEP_TOTAL to mapOf(d to 480.0), Metric.SLEEP_DEEP to mapOf(d to 100.0),
            Metric.SLEEP_REM to mapOf(d to 100.0), Metric.SLEEP_EFFICIENCY to mapOf(d to 95.0),
        )), d)
        assertEquals(100, good.value)
        val short = Scores.sleep(src(mapOf(Metric.SLEEP_TOTAL to mapOf(d to 300.0))), d)
        assertTrue(short.value!! in 50..70)
        assertNull(Scores.sleep(src(emptyMap()), d).value)
    }

    @Test fun recoveryNeedsBaselineAndReactsToHrv() {
        val d = LocalDate.of(2026, 12, 3)
        val base = (1..30).associate { d.minusDays(it.toLong()) to (50.0 + (it % 3)) }
        val rhr = (1..30).associate { d.minusDays(it.toLong()) to (55.0 + (it % 2)) }
        val high = Scores.recovery(src(mapOf(Metric.HRV to base + (d to 70.0), Metric.HR_RESTING to rhr + (d to 52.0))), d)
        val low = Scores.recovery(src(mapOf(Metric.HRV to base + (d to 35.0), Metric.HR_RESTING to rhr + (d to 62.0))), d)
        assertNotNull(high.value); assertNotNull(low.value)
        assertTrue("${high.value} > ${low.value}", high.value!! > 75 && low.value!! < 35)
        // Sans historique : pas de score
        assertNull(Scores.recovery(src(mapOf(Metric.HRV to mapOf(d to 60.0))), d).value)
    }

    @Test fun strainScale() {
        val d = LocalDate.of(2026, 12, 3)
        val base = (1..30).associate { d.minusDays(it.toLong()) to 8000.0 }
        val normal = Scores.strain(src(mapOf(Metric.STEPS to base + (d to 8000.0))), d).value!!
        val big = Scores.strain(src(mapOf(Metric.STEPS to base + (d to 20000.0))), d).value!!
        assertTrue(normal in 50..65)
        assertTrue(big > 85)
    }

    @Test fun dailyFromSamplesAverages() {
        val t0 = LocalDate.of(2026, 12, 3).atTime(8, 0).atZone(paris).toInstant().toEpochMilli()
        val list = listOf(
            app.monivie.data.Sample(Metric.WEIGHT, t0, 72.0, "withings"),
            app.monivie.data.Sample(Metric.WEIGHT, t0 + 3_600_000, 73.0, "withings"),
            app.monivie.data.Sample(Metric.WEIGHT, t0 + 20 * 3_600_000, 74.0, "withings"), // lendemain 4 h
        )
        val d = Db.dailyFromSamples(list, paris).sortedBy { it.day }
        assertEquals(2, d.size)
        assertEquals(72.5, d[0].value, 1e-9)
        assertEquals(LocalDate.of(2026, 12, 4), d[1].day)
    }
}
