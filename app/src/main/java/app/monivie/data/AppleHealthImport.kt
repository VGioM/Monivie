package app.monivie.data

import android.content.Context
import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream

/**
 * Import de l'export d'Apple Santé (iPhone : Santé › photo de profil › « Exporter toutes les
 * données de santé »). Apple n'offre aucun accès en ligne : ce fichier est le seul moyen de
 * récupérer l'historique de l'iPhone et de l'Apple Watch.
 *
 * Le fichier (export.zip ou export.xml, parfois plus d'1 Go) est lu en continu, sans être chargé
 * en mémoire. Un nouvel import remplace le précédent.
 */
class AppleHealthImport(private val context: Context, private val db: Db, private val prefs: Prefs,
                        /** Après l'import : recalculs (IMC, énergie, minutes de sport) et rafraîchissement. */
                        private val onImported: () -> Unit = {}) {

    sealed interface State {
        data object Idle : State
        data class Running(val records: Long) : State
        data class Done(val records: Long, val days: Int, val from: LocalDate?, val to: LocalDate?) : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    suspend fun import(uri: Uri, zone: ZoneId = ZoneId.systemDefault()) = withContext(Dispatchers.IO) {
        _state.value = State.Running(0)
        try {
            val result = context.contentResolver.openInputStream(uri)?.use { raw ->
                val input = BufferedInputStream(raw, 1 shl 16)
                input.mark(4)
                val head = ByteArray(2).also { input.read(it) }
                input.reset()
                val isZip = head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
                if (isZip) {
                    val zip = ZipInputStream(input)
                    var found: Parsed? = null
                    while (true) {
                        val e = zip.nextEntry ?: break
                        // export.xml (pas export_cda.xml)
                        if (!e.isDirectory && e.name.substringAfterLast('/') == "export.xml") {
                            found = parse(zip, zone) { n -> _state.value = State.Running(n) }
                            break
                        }
                    }
                    found ?: error("export.xml introuvable dans l'archive")
                } else parse(input, zone) { n -> _state.value = State.Running(n) }
            } ?: error("Fichier illisible")
            db.deleteSource(Sources.APPLE)
            db.putSamples(result.samples)
            db.putDaily(result.daily)
            db.putWorkouts(result.workouts)
            onImported()
            result.heightCm?.let { if (!prefs.heightManual && prefs.heightCm <= 0) prefs.heightCm = it }
            val days = result.daily.map { it.day }.toSet()
            _state.value = State.Done(result.records, days.size, days.minOrNull(), days.maxOrNull())
        } catch (t: Throwable) {
            _state.value = State.Error(t.message ?: t.javaClass.simpleName)
        }
    }

    class Parsed(val samples: List<Sample>, val daily: List<Db.Daily>, val heightCm: Double?, val records: Long,
                 val workouts: List<Workout> = emptyList())

    companion object {
        private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z")

        /** Mesures ponctuelles gardées telles quelles. */
        private fun distanceM(v: Double, unit: String?) = when (unit) { "km" -> v * 1000; "mi" -> v * 1609.344; "yd" -> v * 0.9144; else -> v }
        private fun kcal(v: Double, unit: String?) = when (unit) { "kJ" -> v / 4.184; else -> v }

        private val APPLE_SPORTS = mapOf(
            "HKWorkoutActivityTypeRunning" to Sport.RUNNING, "HKWorkoutActivityTypeWalking" to Sport.WALKING,
            "HKWorkoutActivityTypeHiking" to Sport.HIKING, "HKWorkoutActivityTypeCycling" to Sport.CYCLING,
            "HKWorkoutActivityTypeSwimming" to Sport.SWIMMING,
            "HKWorkoutActivityTypeTraditionalStrengthTraining" to Sport.STRENGTH, "HKWorkoutActivityTypeFunctionalStrengthTraining" to Sport.STRENGTH,
            "HKWorkoutActivityTypeHighIntensityIntervalTraining" to Sport.HIIT, "HKWorkoutActivityTypeYoga" to Sport.YOGA,
            "HKWorkoutActivityTypePilates" to Sport.PILATES, "HKWorkoutActivityTypeElliptical" to Sport.ELLIPTICAL,
            "HKWorkoutActivityTypeRowing" to Sport.ROWING, "HKWorkoutActivityTypeSoccer" to Sport.FOOTBALL,
            "HKWorkoutActivityTypeBasketball" to Sport.BASKETBALL, "HKWorkoutActivityTypeTennis" to Sport.TENNIS,
            "HKWorkoutActivityTypeBadminton" to Sport.BADMINTON, "HKWorkoutActivityTypeClimbing" to Sport.CLIMBING,
            "HKWorkoutActivityTypeBoxing" to Sport.BOXING, "HKWorkoutActivityTypeMartialArts" to Sport.BOXING,
            "HKWorkoutActivityTypeKickboxing" to Sport.BOXING, "HKWorkoutActivityTypeDance" to Sport.DANCING,
            "HKWorkoutActivityTypeSocialDance" to Sport.DANCING, "HKWorkoutActivityTypeCardioDance" to Sport.DANCING,
            "HKWorkoutActivityTypeDownhillSkiing" to Sport.SKIING, "HKWorkoutActivityTypeCrossCountrySkiing" to Sport.SKIING,
        )

        private val POINT = mapOf(
            "HKQuantityTypeIdentifierBodyMass" to Metric.WEIGHT,
            "HKQuantityTypeIdentifierBodyFatPercentage" to Metric.FAT_RATIO,
            "HKQuantityTypeIdentifierLeanBodyMass" to Metric.LEAN_MASS,
            "HKQuantityTypeIdentifierBloodPressureSystolic" to Metric.SYSTOLIC,
            "HKQuantityTypeIdentifierBloodPressureDiastolic" to Metric.DIASTOLIC,
            "HKQuantityTypeIdentifierBodyTemperature" to Metric.BODY_TEMP,
            "HKQuantityTypeIdentifierBloodGlucose" to Metric.GLUCOSE,
            "HKQuantityTypeIdentifierVO2Max" to Metric.VO2MAX,
        )

        /** Mesures fréquentes : moyenne du jour seulement. */
        private val DENSE = mapOf(
            "HKQuantityTypeIdentifierRestingHeartRate" to Metric.HR_RESTING,
            "HKQuantityTypeIdentifierHeartRateVariabilitySDNN" to Metric.HRV_SDNN,
            "HKQuantityTypeIdentifierOxygenSaturation" to Metric.SPO2,
            "HKQuantityTypeIdentifierRespiratoryRate" to Metric.RESP_RATE,
            "HKQuantityTypeIdentifierAppleSleepingWristTemperature" to Metric.SKIN_TEMP,
        )

        /** Cumuls : somme du jour par appareil, puis l'appareil le plus complet (iPhone et montre se recoupent). */
        private val CUMULATIVE = mapOf(
            "HKQuantityTypeIdentifierStepCount" to Metric.STEPS,
            "HKQuantityTypeIdentifierDistanceWalkingRunning" to Metric.DISTANCE,
            "HKQuantityTypeIdentifierActiveEnergyBurned" to Metric.ACTIVE_KCAL,
            "HKQuantityTypeIdentifierFlightsClimbed" to Metric.FLOORS,
            "HKQuantityTypeIdentifierAppleExerciseTime" to Metric.ACTIVE_MIN,
            "HKQuantityTypeIdentifierDietaryEnergyConsumed" to Metric.ENERGY_IN,
            "HKQuantityTypeIdentifierDietaryProtein" to Metric.PROTEIN,
            "HKQuantityTypeIdentifierDietaryCarbohydrates" to Metric.CARBS,
            "HKQuantityTypeIdentifierDietarySugar" to Metric.SUGAR,
            "HKQuantityTypeIdentifierDietaryFatTotal" to Metric.FAT,
            "HKQuantityTypeIdentifierDietaryFiber" to Metric.FIBER,
            "HKQuantityTypeIdentifierDietaryWater" to Metric.HYDRATION,
        )
        private const val BASAL = "HKQuantityTypeIdentifierBasalEnergyBurned"
        private const val HEART_RATE = "HKQuantityTypeIdentifierHeartRate"
        private const val HEIGHT = "HKQuantityTypeIdentifierHeight"
        private const val SLEEP = "HKCategoryTypeIdentifierSleepAnalysis"

        /** Convertit dans l'unité de stockage de Moni-vie ; null si l'unité est inconnue. */
        fun convert(metric: Metric?, unit: String, v: Double): Double? = when (unit) {
            "kg", "count", "count/min", "ms", "mmHg", "degC", "min", "kcal", "Cal", "g", "mL/min·kg", "ml/(kg*min)", "mL/(kg·min)" -> v
            "lb" -> v * 0.45359237
            "%" -> if (metric == Metric.SPO2 || metric == Metric.FAT_RATIO) v * 100 else v
            "degF" -> (v - 32) / 1.8
            "km" -> v * 1000
            "m" -> v
            "mi" -> v * 1609.344
            "kJ" -> v / 4.184
            "mL" -> v / 1000
            "L" -> v
            "mg/dL" -> v / 18.016
            "mmol<180.1558800000541>/L", "mmol/L" -> v
            "cm" -> v
            else -> if (unit.startsWith("mL/") || unit.startsWith("ml/")) v else null
        }

        /** Lecture en continu de export.xml. */
        fun parse(input: InputStream, zone: ZoneId, progress: (Long) -> Unit = {}): Parsed {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(input, "UTF-8")
            return parse(parser, zone, progress)
        }

        fun parse(parser: XmlPullParser, zone: ZoneId, progress: (Long) -> Unit = {}): Parsed {
            val samples = mutableListOf<Sample>()
            class Acc { var sum = 0.0; var n = 0; var min = Double.MAX_VALUE; var max = -Double.MAX_VALUE
                fun add(v: Double) { sum += v; n++; if (v < min) min = v; if (v > max) max = v } }
            val dense = HashMap<Pair<Metric, LocalDate>, Acc>()
            val heart = HashMap<LocalDate, Acc>()
            // (mesure, jour, appareil) → somme
            val cumul = HashMap<Triple<Metric, LocalDate, String>, Double>()
            val basal = HashMap<Pair<LocalDate, String>, Double>()
            // Sommeil : (jour du réveil, appareil) → minutes par phase
            val sleep = HashMap<Pair<LocalDate, String>, DoubleArray>() // profond, paradoxal, léger, indéterminé, éveil, au lit
            val workoutList = mutableListOf<Workout>()
            var cur: Workout? = null
            var height: Double? = null
            var count = 0L

            fun time(s: String?) = s?.let { runCatching { OffsetDateTime.parse(it, DATE) }.getOrNull() }

            while (true) {
                val ev = parser.next()
                if (ev == XmlPullParser.END_DOCUMENT) break
                if (ev == XmlPullParser.END_TAG && parser.name == "Workout") { cur?.let { workoutList += it }; cur = null; continue }
                if (ev != XmlPullParser.START_TAG) continue
                when (parser.name) {
                    "Record" -> {
                        count++
                        if (count % 20_000 == 0L) progress(count)
                        val type = parser.getAttributeValue(null, "type") ?: continue
                        val start = time(parser.getAttributeValue(null, "startDate")) ?: continue
                        val source = parser.getAttributeValue(null, "sourceName") ?: "?"
                        val raw = parser.getAttributeValue(null, "value")
                        val unit = parser.getAttributeValue(null, "unit") ?: ""
                        val day = start.atZoneSameInstant(zone).toLocalDate()
                        if (type == SLEEP) {
                            val end = time(parser.getAttributeValue(null, "endDate")) ?: continue
                            val min = java.time.Duration.between(start, end).seconds / 60.0
                            val wake = end.atZoneSameInstant(zone).toLocalDate()
                            val a = sleep.getOrPut(wake to source) { DoubleArray(6) }
                            when (raw) {
                                "HKCategoryValueSleepAnalysisAsleepDeep" -> a[0] += min
                                "HKCategoryValueSleepAnalysisAsleepREM" -> a[1] += min
                                "HKCategoryValueSleepAnalysisAsleepCore" -> a[2] += min
                                "HKCategoryValueSleepAnalysisAsleepUnspecified", "HKCategoryValueSleepAnalysisAsleep" -> a[3] += min
                                "HKCategoryValueSleepAnalysisAwake" -> a[4] += min
                                "HKCategoryValueSleepAnalysisInBed" -> a[5] += min
                            }
                            continue
                        }
                        val v = raw?.toDoubleOrNull() ?: continue
                        when {
                            type == HEART_RATE -> heart.getOrPut(day) { Acc() }.add(v)
                            type == HEIGHT -> height = when (unit) { "m" -> v * 100; "ft" -> v * 30.48; "in" -> v * 2.54; else -> v }
                            type == BASAL -> convert(null, unit, v)?.let { basal[day to source] = (basal[day to source] ?: 0.0) + it }
                            type in POINT -> {
                                val m = POINT.getValue(type)
                                convert(m, unit, v)?.let { samples += Sample(m, start.toInstant().toEpochMilli(), it, Sources.APPLE) }
                            }
                            type in DENSE -> {
                                val m = DENSE.getValue(type)
                                convert(m, unit, v)?.let { dense.getOrPut(m to day) { Acc() }.add(it) }
                            }
                            type in CUMULATIVE -> {
                                val m = CUMULATIVE.getValue(type)
                                convert(m, unit, v)?.let { val k = Triple(m, day, source); cumul[k] = (cumul[k] ?: 0.0) + it }
                            }
                        }
                    }
                    "Workout" -> {
                        val start = time(parser.getAttributeValue(null, "startDate")) ?: continue
                        val end = time(parser.getAttributeValue(null, "endDate")) ?: continue
                        // Anciens exports : distance et énergie en attributs ; récents : <WorkoutStatistics> à l'intérieur
                        fun attr(n: String) = parser.getAttributeValue(null, n)?.toDoubleOrNull()
                        cur = Workout(
                            id = "apple:" + start.toInstant().toEpochMilli(), source = Sources.APPLE,
                            sport = APPLE_SPORTS[parser.getAttributeValue(null, "workoutActivityType")] ?: Sport.OTHER,
                            start = start.toInstant(), end = end.toInstant(),
                            distanceM = attr("totalDistance")?.let { distanceM(it, parser.getAttributeValue(null, "totalDistanceUnit")) },
                            activeKcal = attr("totalEnergyBurned")?.let { kcal(it, parser.getAttributeValue(null, "totalEnergyBurnedUnit")) },
                        )
                    }
                    "WorkoutStatistics" -> {
                        val w = cur ?: continue
                        val type = parser.getAttributeValue(null, "type") ?: continue
                        val unit = parser.getAttributeValue(null, "unit")
                        fun attr(n: String) = parser.getAttributeValue(null, n)?.toDoubleOrNull()
                        cur = when (type) {
                            "HKQuantityTypeIdentifierActiveEnergyBurned" -> attr("sum")?.let { w.copy(activeKcal = kcal(it, unit)) } ?: w
                            "HKQuantityTypeIdentifierDistanceWalkingRunning", "HKQuantityTypeIdentifierDistanceCycling",
                            "HKQuantityTypeIdentifierDistanceSwimming", "HKQuantityTypeIdentifierDistanceDownhillSnowSports" ->
                                attr("sum")?.let { w.copy(distanceM = distanceM(it, unit)) } ?: w
                            "HKQuantityTypeIdentifierHeartRate" -> w.copy(avgHr = attr("average") ?: w.avgHr, maxHr = attr("maximum") ?: w.maxHr)
                            else -> w
                        }
                    }
                }
            }
            progress(count)

            val daily = mutableListOf<Db.Daily>()
            fun put(m: Metric, d: LocalDate, v: Double) { if (v.isFinite()) daily += Db.Daily(m, d, Sources.APPLE, v) }
            daily += Db.dailyFromSamples(samples, zone)
            dense.forEach { (k, a) -> put(k.first, k.second, a.sum / a.n) }
            heart.forEach { (d, a) -> put(Metric.HR_AVG, d, a.sum / a.n); put(Metric.HR_MIN, d, a.min); put(Metric.HR_MAX, d, a.max) }
            // Cumuls : l'appareil qui a la plus grande valeur du jour
            val bestCumul = cumul.entries.groupBy { it.key.first to it.key.second }.mapValues { (_, l) -> l.maxBy { it.value } }
            bestCumul.forEach { (k, e) -> if (e.value > 0) put(k.first, k.second, e.value) }
            // Calories totales = actives + base, du même appareil
            bestCumul.filterKeys { it.first == Metric.ACTIVE_KCAL }.forEach { (k, e) ->
                val b = basal[k.second to e.key.third] ?: return@forEach
                put(Metric.TOTAL_KCAL, k.second, e.value + b)
            }
            // Sommeil : l'appareil qui a enregistré le plus de sommeil cette nuit-là
            sleep.entries.groupBy { it.key.first }.forEach { (d, l) ->
                val best = l.maxBy { it.value[0] + it.value[1] + it.value[2] + it.value[3] }.value
                val asleep = best[0] + best[1] + best[2] + best[3]
                if (asleep <= 0) return@forEach
                put(Metric.SLEEP_TOTAL, d, asleep)
                val hasStages = best[0] + best[1] + best[2] > 0
                if (hasStages) {
                    put(Metric.SLEEP_DEEP, d, best[0]); put(Metric.SLEEP_REM, d, best[1]); put(Metric.SLEEP_LIGHT, d, best[2])
                    put(Metric.SLEEP_AWAKE, d, best[4])
                }
                val inBed = if (best[5] > 0) maxOf(best[5], asleep) else asleep + best[4]
                put(Metric.SLEEP_IN_BED, d, inBed)
                if (inBed > 0 && (best[5] > 0 || best[4] > 0)) put(Metric.SLEEP_EFFICIENCY, d, (asleep / inBed * 100).coerceAtMost(100.0))
            }
            return Parsed(samples, daily, height, count, workoutList)
        }
    }
}
