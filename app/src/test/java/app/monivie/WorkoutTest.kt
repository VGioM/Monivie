package app.monivie

import app.monivie.data.Sources
import app.monivie.data.Sport
import app.monivie.data.Withings
import app.monivie.data.Workout
import app.monivie.data.WorkoutEnergy
import app.monivie.data.WorkoutMerge
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class WorkoutTest {
    private val t0 = Instant.parse("2026-11-20T07:00:00Z")
    private fun run(min: Long, km: Double? = null, hr: Double? = null, kcal: Double? = null, sport: Sport = Sport.RUNNING, src: String = Sources.MANUAL, offsetMin: Long = 0) =
        Workout("$src:$offsetMin", src, sport, t0.plusSeconds(offsetMin * 60), t0.plusSeconds((offsetMin + min) * 60), km?.times(1000), kcal, hr)

    @Test fun measuredCaloriesWin() {
        val r = WorkoutEnergy.estimate(run(30, 5.0, 150.0, kcal = 321.0), 80.0, 35, "H", 1800.0)
        assertEquals(WorkoutEnergy.Method.MEASURED, r.method)
        assertEquals(321.0, r.activeKcal, 1e-9)
        assertEquals(321.0 + 1800.0 / 24 / 2, r.totalKcal, 1e-6)
    }

    @Test fun heartRateKeytel() {
        // 30 min à 150 bpm, homme 35 ans 80 kg : Keytel ≈ 14,9 kcal/min brut
        val perMin = WorkoutEnergy.keytelPerMin(150.0, 80.0, 35, "H")
        assertEquals(14.94, perMin, 0.01)
        val r = WorkoutEnergy.estimate(run(30, 5.0, 150.0), 80.0, 35, "H", 1800.0)
        assertEquals(WorkoutEnergy.Method.HEART_RATE, r.method)
        assertEquals(perMin * 30 - 37.5, r.activeKcal, 0.01)
    }

    @Test fun speedForRunningAndCycling() {
        // 10 km/h : VO₂ = 3,5 + 0,2 × 166,7 = 36,8 ml/kg/min → 10,5 MET
        assertEquals(10.52, WorkoutEnergy.metFromSpeed(Sport.RUNNING, 10.0)!!, 0.01)
        val r = WorkoutEnergy.estimate(run(60, 10.0), 70.0, 35, "H", null)
        assertEquals(WorkoutEnergy.Method.SPEED, r.method)
        assertEquals((10.52 - 1) * 70, r.activeKcal, 1.0)
        assertEquals(8.0, WorkoutEnergy.metFromSpeed(Sport.CYCLING, 20.0)!!, 1e-9)
        assertNull(WorkoutEnergy.metFromSpeed(Sport.YOGA, 5.0))
    }

    @Test fun activityTableAndLowHeartRateIgnored() {
        // Pouls trop bas pour un effort (et yoga sans distance) : table MET
        val r = WorkoutEnergy.estimate(run(60, sport = Sport.YOGA, hr = 75.0), 70.0, 35, "F", null)
        assertEquals(WorkoutEnergy.Method.ACTIVITY, r.method)
        assertEquals((2.8 - 1) * 70, r.activeKcal, 1e-6)
    }

    @Test fun sameWorkoutFromTwoSourcesIsMergedAndCompleted() {
        val rank = { s: String -> listOf(Sources.MANUAL, Sources.WITHINGS, Sources.HEALTH_CONNECT).indexOfFirst { s == it || s.startsWith("$it:") } }
        val withings = run(40, km = 7.0, kcal = 420.0, src = Sources.WITHINGS)
        val hc = run(41, hr = 148.0, src = "hc:com.withings.wiscale2", offsetMin = 0)
        val other = run(30, src = "hc:other", offsetMin = 300)
        val merged = WorkoutMerge.merge(listOf(hc, withings, other), rank)
        assertEquals(2, merged.size)
        val m = merged.first { it.start == t0 }
        assertEquals(Sources.WITHINGS, m.source)
        assertEquals(420.0, m.activeKcal!!, 1e-9)
        assertEquals(148.0, m.avgHr!!, 1e-9)
    }

    @Test fun withingsWorkoutsParsed() {
        val json = JSONArray("""[
          {"id": 9876, "category": 2, "startdate": 1763622000, "enddate": 1763624400, "date": "2026-11-20",
           "data": {"calories": 412.5, "distance": 7230, "hr_average": 151, "hr_max": 176, "steps": 7000}},
          {"category": 6, "startdate": 1763708400, "enddate": 1763712000,
           "data": {"manual_calories": 500, "manual_distance": 25000}},
          {"category": 999, "startdate": 1763800000, "enddate": 1763801800, "data": {}},
          {"category": 2, "startdate": 0, "enddate": 0}
        ]""")
        val w = Withings.parseWorkouts(json)
        assertEquals(3, w.size)
        assertEquals(Sport.RUNNING, w[0].sport)
        assertEquals("withings:9876", w[0].id)
        assertEquals(40.0, w[0].minutes, 1e-9)
        assertEquals(7230.0, w[0].distanceM!!, 1e-9)
        assertEquals(151.0, w[0].avgHr!!, 1e-9)
        assertEquals(Sport.CYCLING, w[1].sport)
        assertEquals(25.0, w[1].speedKmh!!, 1e-9)
        assertEquals(500.0, w[1].activeKcal!!, 1e-9)
        assertEquals(Sport.OTHER, w[2].sport)
        assertTrue(w[2].activeKcal == null && w[2].distanceM == null)
    }
}
