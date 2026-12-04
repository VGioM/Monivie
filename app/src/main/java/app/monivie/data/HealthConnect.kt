package app.monivie.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.BoneMassRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * Lecture de Health Connect (intégré à Android 14+, donc présent sur GrapheneOS sans Google).
 * Moni-vie ne fait que lire : rien n'est jamais écrit ni supprimé dans Health Connect.
 */
class HealthConnect(private val context: Context) {

    enum class Status { AVAILABLE, UPDATE_REQUIRED, UNAVAILABLE }

    fun status(): Status = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> Status.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Status.UPDATE_REQUIRED
        else -> Status.UNAVAILABLE
    }

    private val client: HealthConnectClient? by lazy {
        if (status() == Status.AVAILABLE) HealthConnectClient.getOrCreate(context) else null
    }

    /** Types lus, avec le nom affiché dans l'écran des autorisations. */
    val types: List<Pair<KClass<out Record>, String>> = listOf(
        WeightRecord::class to "Poids",
        HeightRecord::class to "Taille",
        BodyFatRecord::class to "Masse grasse",
        LeanBodyMassRecord::class to "Masse maigre",
        BoneMassRecord::class to "Masse osseuse",
        BodyWaterMassRecord::class to "Eau corporelle",
        BasalMetabolicRateRecord::class to "Métabolisme de base",
        HeartRateRecord::class to "Fréquence cardiaque",
        RestingHeartRateRecord::class to "Fréquence cardiaque au repos",
        HeartRateVariabilityRmssdRecord::class to "Variabilité cardiaque",
        BloodPressureRecord::class to "Tension artérielle",
        OxygenSaturationRecord::class to "Saturation en oxygène",
        BodyTemperatureRecord::class to "Température corporelle",
        SkinTemperatureRecord::class to "Température cutanée",
        RespiratoryRateRecord::class to "Fréquence respiratoire",
        Vo2MaxRecord::class to "VO₂ max",
        BloodGlucoseRecord::class to "Glycémie",
        SleepSessionRecord::class to "Sommeil",
        StepsRecord::class to "Pas",
        DistanceRecord::class to "Distance",
        ActiveCaloriesBurnedRecord::class to "Calories actives",
        TotalCaloriesBurnedRecord::class to "Calories totales",
        FloorsClimbedRecord::class to "Étages montés",
        ExerciseSessionRecord::class to "Séances de sport",
        HydrationRecord::class to "Hydratation",
        NutritionRecord::class to "Nutrition (repas, calories)",
    )

    private fun permissionOf(type: KClass<out Record>) = HealthPermission.getReadPermission(type)

    /** Autorisations d'écriture d'une séance (demandées seulement si l'on choisit d'écrire dans Health Connect). */
    val workoutWritePermissions = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
    )

    /** Écrit une séance saisie dans Moni-vie (identifiée par son id pour pouvoir l'effacer ensuite). */
    suspend fun writeWorkout(w: Workout, zone: ZoneId) {
        val c = client ?: error("Health Connect indisponible")
        val so = zone.rules.getOffset(w.start); val eo = zone.rules.getOffset(w.end)
        fun meta(suffix: String) = androidx.health.connect.client.records.metadata.Metadata.manualEntry(clientRecordId = w.id + suffix)
        val records = mutableListOf<Record>(
            ExerciseSessionRecord(startTime = w.start, startZoneOffset = so, endTime = w.end, endZoneOffset = eo,
                exerciseType = typeOf(w.sport), title = w.title, metadata = meta(""))
        )
        w.distanceM?.let { records += DistanceRecord(w.start, so, w.end, eo, androidx.health.connect.client.units.Length.meters(it), meta(":d")) }
        w.activeKcal?.let { records += ActiveCaloriesBurnedRecord(w.start, so, w.end, eo, androidx.health.connect.client.units.Energy.kilocalories(it), meta(":k")) }
        c.insertRecords(records)
    }

    suspend fun deleteWorkout(id: String) {
        val c = client ?: return
        runCatching { c.deleteRecords(ExerciseSessionRecord::class, emptyList(), listOf(id)) }
        runCatching { c.deleteRecords(DistanceRecord::class, emptyList(), listOf("$id:d")) }
        runCatching { c.deleteRecords(ActiveCaloriesBurnedRecord::class, emptyList(), listOf("$id:k")) }
    }

    /** Jeton de suivi des changements (ajouts, modifications, suppressions) pour les types autorisés. */
    suspend fun changesToken(): String? {
        val c = client ?: return null
        val granted = grantedPermissions()
        val readable = types.map { it.first }.filter { permissionOf(it) in granted }.toSet()
        if (readable.isEmpty()) return null
        return runCatching { c.getChangesToken(androidx.health.connect.client.request.ChangesTokenRequest(readable)) }
            .onFailure { Log.w(TAG, "jeton de changements", it) }.getOrNull()
    }

    /**
     * Ce qui a changé dans Health Connect depuis le jeton : le plus ancien jour touché (une appli comme
     * Withings peut y recopier tout un historique d'un coup), et le jeton suivant.
     * [Changes.full] : jeton expiré (30 jours) ou suppression → tout relire.
     */
    data class Changes(val earliest: LocalDate?, val full: Boolean, val next: String?)

    suspend fun changesSince(token: String, zone: ZoneId): Changes {
        val c = client ?: return Changes(null, true, null)
        var t = token
        var earliest: Instant? = null
        var full = false
        try {
            while (true) {
                val r = c.getChanges(t)
                if (r.changesTokenExpired) return Changes(null, true, null)
                for (ch in r.changes) when (ch) {
                    is androidx.health.connect.client.changes.UpsertionChange -> {
                        val rec = ch.record
                        // Mesure ponctuelle (time) ou sur une durée (startTime)
                        val at = listOf("getTime", "getStartTime").firstNotNullOfOrNull { name ->
                            runCatching { rec.javaClass.getMethod(name).invoke(rec) as? Instant }.getOrNull()
                        }
                        if (at != null && (earliest == null || at < earliest)) earliest = at
                    }
                    is androidx.health.connect.client.changes.DeletionChange -> full = true
                }
                t = r.nextChangesToken
                if (!r.hasMore) break
            }
        } catch (e: Throwable) {
            Log.w(TAG, "changements", e)
            return Changes(null, true, null)
        }
        return Changes(earliest?.atZone(zone)?.toLocalDate(), full, t)
    }

    /** Autorisations demandées par Moni-vie (celles que ce Health Connect connaît). */
    suspend fun wantedPermissions(): Set<String> {
        val c = client ?: return emptySet()
        val out = mutableSetOf<String>()
        types.forEach { (type, _) ->
            if (type == SkinTemperatureRecord::class && !featureAvailable(c, HealthConnectFeatures.FEATURE_SKIN_TEMPERATURE)) return@forEach
            out += permissionOf(type)
        }
        if (featureAvailable(c, HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY)) {
            out += HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
        }
        // Lecture appli fermée (synchro toutes les 6 h)
        if (featureAvailable(c, HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND)) {
            out += HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
        }
        return out
    }

    /** Health Connect peut-il être lu appli fermée ? */
    suspend fun backgroundGranted(): Boolean = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in grantedPermissions()

    /** Ce Health Connect permet-il la lecture appli fermée ? */
    fun backgroundAvailable(): Boolean = client?.let { featureAvailable(it, HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) } ?: false

    private fun featureAvailable(c: HealthConnectClient, feature: Int): Boolean =
        runCatching { c.features.getFeatureStatus(feature) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE }.getOrDefault(false)

    suspend fun grantedPermissions(): Set<String> =
        client?.let { runCatching { it.permissionController.getGrantedPermissions() }.getOrNull() } ?: emptySet()

    /** Libellés des types autorisés / non autorisés. */
    suspend fun permissionSummary(): List<Pair<String, Boolean>> {
        val granted = grantedPermissions()
        val wanted = wantedPermissions()
        return types.filter { permissionOf(it.first) in wanted }.map { (type, label) -> label to (permissionOf(type) in granted) }
    }

    suspend fun historyGranted(): Boolean = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in grantedPermissions()

    /** Révoque toutes les autorisations de Moni-vie. */
    suspend fun revokeAll() {
        client?.let { runCatching { it.permissionController.revokeAllPermissions() } }
    }

    // ------------------------------------------------------------------ Lecture

    data class Result(val daily: List<Db.Daily>, val samples: List<Sample>, val heightCm: Double?, val errors: List<String>,
                      val workouts: List<Workout> = emptyList())

    /**
     * Lit les jours [from]..[to]. Les mesures ponctuelles sont gardées telles quelles ; les cumuls
     * (pas, calories…) sont agrégés par Health Connect, qui retire lui-même les doublons entre applis.
     */
    suspend fun read(from: LocalDate, to: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Result {
        val c = client ?: return Result(emptyList(), emptyList(), null, listOf("Health Connect indisponible"))
        val granted = grantedPermissions()
        val start = from.atStartOfDay(zone).toInstant()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant()
        val samples = mutableListOf<Sample>()
        val daily = mutableListOf<Db.Daily>()
        val errors = mutableListOf<String>()
        var height: Double? = null

        suspend fun <T : Record> each(type: KClass<T>, block: (T) -> Unit) {
            if (permissionOf(type) !in granted) return
            try {
                readAll(c, type, start, end).forEach(block)
            } catch (t: Throwable) {
                Log.w(TAG, "lecture ${type.simpleName}", t)
                errors += "${type.simpleName} : ${t.message ?: t.javaClass.simpleName}"
            }
        }

        fun src(r: Record) = Sources.HEALTH_CONNECT + ":" + r.metadata.dataOrigin.packageName
        fun ms(i: Instant) = i.toEpochMilli()

        each(WeightRecord::class) { samples += Sample(Metric.WEIGHT, ms(it.time), it.weight.inKilograms, src(it)) }
        each(HeightRecord::class) { height = it.height.inMeters * 100 }
        each(BodyFatRecord::class) { samples += Sample(Metric.FAT_RATIO, ms(it.time), it.percentage.value, src(it)) }
        each(LeanBodyMassRecord::class) { samples += Sample(Metric.LEAN_MASS, ms(it.time), it.mass.inKilograms, src(it)) }
        each(BoneMassRecord::class) { samples += Sample(Metric.BONE_MASS, ms(it.time), it.mass.inKilograms, src(it)) }
        each(BodyWaterMassRecord::class) { samples += Sample(Metric.WATER_MASS, ms(it.time), it.mass.inKilograms, src(it)) }
        each(BasalMetabolicRateRecord::class) { samples += Sample(Metric.BMR, ms(it.time), it.basalMetabolicRate.inKilocaloriesPerDay, src(it)) }
        each(RestingHeartRateRecord::class) { samples += Sample(Metric.HR_RESTING, ms(it.time), it.beatsPerMinute.toDouble(), src(it)) }
        each(HeartRateVariabilityRmssdRecord::class) { samples += Sample(Metric.HRV, ms(it.time), it.heartRateVariabilityMillis, src(it)) }
        each(BloodPressureRecord::class) {
            samples += Sample(Metric.SYSTOLIC, ms(it.time), it.systolic.inMillimetersOfMercury, src(it))
            samples += Sample(Metric.DIASTOLIC, ms(it.time), it.diastolic.inMillimetersOfMercury, src(it))
        }
        each(OxygenSaturationRecord::class) { samples += Sample(Metric.SPO2, ms(it.time), it.percentage.value, src(it)) }
        each(BodyTemperatureRecord::class) { samples += Sample(Metric.BODY_TEMP, ms(it.time), it.temperature.inCelsius, src(it)) }
        each(RespiratoryRateRecord::class) { samples += Sample(Metric.RESP_RATE, ms(it.time), it.rate, src(it)) }
        each(Vo2MaxRecord::class) { samples += Sample(Metric.VO2MAX, ms(it.time), it.vo2MillilitersPerMinuteKilogram, src(it)) }
        each(BloodGlucoseRecord::class) { samples += Sample(Metric.GLUCOSE, ms(it.time), it.level.inMillimolesPerLiter, src(it)) }
        each(SkinTemperatureRecord::class) { r ->
            if (r.deltas.isNotEmpty()) {
                samples += Sample(Metric.SKIN_TEMP_DELTA, ms(r.startTime), r.deltas.map { it.delta.inCelsius }.average(), src(r))
            }
        }

        // Sommeil : chaque nuit est comptée le jour du réveil
        val nights = mutableMapOf<Pair<LocalDate, String>, MutableList<SleepSessionRecord>>()
        each(SleepSessionRecord::class) { r ->
            nights.getOrPut(r.endTime.atZone(zone).toLocalDate() to src(r)) { mutableListOf() } += r
        }
        nights.forEach { (key, sessions) -> daily += sleepDaily(key.first, key.second, sessions) }

        daily += Db.dailyFromSamples(samples, zone)

        // Cumuls journaliers, dédoublonnés par Health Connect
        aggregateDaily(c, granted, from, to, zone, errors, daily)

        val workouts = try { readWorkouts(c, granted, start, end) } catch (t: Throwable) {
            Log.w(TAG, "séances", t); errors += "Séances : ${t.message ?: t.javaClass.simpleName}"; emptyList()
        }
        return Result(daily, samples, height, errors, workouts)
    }

    private suspend fun aggregateDaily(
        c: HealthConnectClient, granted: Set<String>, from: LocalDate, to: LocalDate, zone: ZoneId,
        errors: MutableList<String>, out: MutableList<Db.Daily>,
    ) {
        data class Agg(val type: KClass<out Record>, val metric: AggregateMetric<*>, val target: Metric, val convert: (Any) -> Double)

        val aggs = listOf(
            Agg(StepsRecord::class, StepsRecord.COUNT_TOTAL, Metric.STEPS) { (it as Long).toDouble() },
            Agg(DistanceRecord::class, DistanceRecord.DISTANCE_TOTAL, Metric.DISTANCE) { (it as androidx.health.connect.client.units.Length).inMeters },
            Agg(ActiveCaloriesBurnedRecord::class, ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL, Metric.ACTIVE_KCAL) { (it as androidx.health.connect.client.units.Energy).inKilocalories },
            Agg(FloorsClimbedRecord::class, FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL, Metric.FLOORS) { (it as Double) },
            Agg(HeartRateRecord::class, HeartRateRecord.BPM_AVG, Metric.HR_AVG) { (it as Long).toDouble() },
            Agg(HeartRateRecord::class, HeartRateRecord.BPM_MIN, Metric.HR_MIN) { (it as Long).toDouble() },
            Agg(HeartRateRecord::class, HeartRateRecord.BPM_MAX, Metric.HR_MAX) { (it as Long).toDouble() },
            Agg(HydrationRecord::class, HydrationRecord.VOLUME_TOTAL, Metric.HYDRATION) { (it as androidx.health.connect.client.units.Volume).inLiters },
            Agg(NutritionRecord::class, NutritionRecord.ENERGY_TOTAL, Metric.ENERGY_IN) { (it as androidx.health.connect.client.units.Energy).inKilocalories },
            Agg(NutritionRecord::class, NutritionRecord.PROTEIN_TOTAL, Metric.PROTEIN) { (it as androidx.health.connect.client.units.Mass).inGrams },
            Agg(NutritionRecord::class, NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL, Metric.CARBS) { (it as androidx.health.connect.client.units.Mass).inGrams },
            Agg(NutritionRecord::class, NutritionRecord.SUGAR_TOTAL, Metric.SUGAR) { (it as androidx.health.connect.client.units.Mass).inGrams },
            Agg(NutritionRecord::class, NutritionRecord.TOTAL_FAT_TOTAL, Metric.FAT) { (it as androidx.health.connect.client.units.Mass).inGrams },
            Agg(NutritionRecord::class, NutritionRecord.DIETARY_FIBER_TOTAL, Metric.FIBER) { (it as androidx.health.connect.client.units.Mass).inGrams },
        ).filter { permissionOf(it.type) in granted }
        if (aggs.isEmpty()) return
        val found = mutableMapOf<Metric, Int>()

        // Par tranches de 90 jours (limite du nombre de groupes par requête)
        var chunkStart = from
        while (!chunkStart.isAfter(to)) {
            val chunkEnd = minOf(chunkStart.plusDays(89), to)
            for ((type, group) in aggs.groupBy { it.type }) {
                try {
                    val result = c.aggregateGroupByPeriod(
                        AggregateGroupByPeriodRequest(
                            metrics = group.map { it.metric }.toSet(),
                            timeRangeFilter = TimeRangeFilter.between(chunkStart.atStartOfDay(), chunkEnd.plusDays(1).atStartOfDay()),
                            timeRangeSlicer = Period.ofDays(1),
                        )
                    )
                    for (g in result) {
                        val day = g.startTime.toLocalDate()
                        // Une seule appli ce jour-là : on la nomme (« Source : Ce téléphone », « Withings »…)
                        val source = g.result.dataOrigins.singleOrNull()?.packageName
                            ?.let { Sources.HEALTH_CONNECT + ":" + it } ?: Sources.HEALTH_CONNECT
                        for (a in group) {
                            val v = g.result[a.metric] ?: continue
                            val value = a.convert(v)
                            if (value > 0) {
                                out += Db.Daily(a.target, day, source, value)
                                found[a.target] = (found[a.target] ?: 0) + 1
                            }
                        }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "agrégat ${type.simpleName}", t)
                    errors += "${type.simpleName} : ${t.message ?: t.javaClass.simpleName}"
                }
            }
            chunkStart = chunkEnd.plusDays(1)
        }

        // Health Connect n'agrège que les applis de sa liste de priorité : une appli absente de
        // cette liste ne compte pas. Dans ce cas, on additionne ses enregistrements nous-mêmes,
        // appli par appli, en gardant la plus grande valeur du jour (jamais de double comptage).
        val start = from.atStartOfDay(zone).toInstant()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant()
        suspend fun <T : Record> fallback(type: KClass<T>, target: Metric, day: (T) -> Instant, force: Boolean = false, value: (T) -> Double) {
            if ((!force && (found[target] ?: 0) > 0) || permissionOf(type) !in granted) return
            try {
                val perDayOrigin = mutableMapOf<Pair<LocalDate, String>, Double>()
                readAll(c, type, start, end).forEach { r ->
                    val k = day(r).atZone(zone).toLocalDate() to r.metadata.dataOrigin.packageName
                    perDayOrigin[k] = (perDayOrigin[k] ?: 0.0) + value(r)
                }
                perDayOrigin.entries.groupBy { it.key.first }.forEach { (d, list) ->
                    val best = list.maxBy { it.value }
                    if (best.value > 0) out += Db.Daily(target, d, Sources.HEALTH_CONNECT + ":" + best.key.second, best.value)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "lecture ${type.simpleName}", t)
            }
        }
        fallback(StepsRecord::class, Metric.STEPS, { it.startTime }) { it.count.toDouble() }
        fallback(DistanceRecord::class, Metric.DISTANCE, { it.startTime }) { it.distance.inMeters }
        fallback(ActiveCaloriesBurnedRecord::class, Metric.ACTIVE_KCAL, { it.startTime }) { it.energy.inKilocalories }
        fallback(FloorsClimbedRecord::class, Metric.FLOORS, { it.startTime }) { it.floors }
        fallback(HydrationRecord::class, Metric.HYDRATION, { it.startTime }) { it.volume.inLiters }
        fallback(NutritionRecord::class, Metric.ENERGY_IN, { it.startTime }) { it.energy?.inKilocalories ?: 0.0 }
        fallback(NutritionRecord::class, Metric.PROTEIN, { it.startTime }) { it.protein?.inGrams ?: 0.0 }
        fallback(NutritionRecord::class, Metric.CARBS, { it.startTime }) { it.totalCarbohydrate?.inGrams ?: 0.0 }
        fallback(NutritionRecord::class, Metric.SUGAR, { it.startTime }) { it.sugar?.inGrams ?: 0.0 }
        fallback(NutritionRecord::class, Metric.FAT, { it.startTime }) { it.totalFat?.inGrams ?: 0.0 }
        fallback(NutritionRecord::class, Metric.FIBER, { it.startTime }) { it.dietaryFiber?.inGrams ?: 0.0 }

        // Calories totales : l'agrégat de Health Connect ajoute un métabolisme de base estimé
        // (~1 500 kcal) dès qu'il y a la moindre donnée, même sans montre. On ne lit donc que les
        // enregistrements réels d'une appli ou d'une montre qui les mesure.
        fallback(TotalCaloriesBurnedRecord::class, Metric.TOTAL_KCAL, { it.startTime }, force = true) { it.energy.inKilocalories }
    }

    /**
     * Séances de sport des autres applis (pas celles saisies dans Moni-vie), avec la distance
     * et les calories de la même appli, et le pouls pendant la séance (quelle que soit la source).
     */
    private suspend fun readWorkouts(c: HealthConnectClient, granted: Set<String>, start: Instant, end: Instant): List<Workout> {
        if (permissionOf(ExerciseSessionRecord::class) !in granted) return emptyList()
        // Les séances saisies dans Moni-vie (id « manuel:… ») sont déjà dans sa base : pas de doublon
        return readAll(c, ExerciseSessionRecord::class, start, end).filter { it.metadata.clientRecordId?.startsWith("manuel:") != true }.map { s ->
            val origin = setOf(s.metadata.dataOrigin)
            suspend fun <T : Record> inSession(type: KClass<T>, sameApp: Boolean): List<T> =
                if (permissionOf(type) !in granted) emptyList()
                else runCatching { readAll(c, type, s.startTime, s.endTime, if (sameApp) origin else emptySet()) }.getOrDefault(emptyList())
            val dist = inSession(DistanceRecord::class, true).sumOf { it.distance.inMeters }.takeIf { it > 0 }
            val kcal = inSession(ActiveCaloriesBurnedRecord::class, true).sumOf { it.energy.inKilocalories }.takeIf { it > 0 }
            val bpm = inSession(HeartRateRecord::class, false).flatMap { r -> r.samples.filter { it.time >= s.startTime && it.time <= s.endTime } }.map { it.beatsPerMinute.toDouble() }
            Workout(
                id = "hc:" + s.metadata.id, source = Sources.HEALTH_CONNECT + ":" + s.metadata.dataOrigin.packageName,
                sport = sportOf(s.exerciseType), start = s.startTime, end = s.endTime,
                distanceM = dist, activeKcal = kcal, avgHr = bpm.takeIf { it.isNotEmpty() }?.average(), maxHr = bpm.maxOrNull(),
                title = s.title?.takeIf { it.isNotBlank() },
            )
        }
    }

    private suspend fun <T : Record> readAll(c: HealthConnectClient, type: KClass<T>, start: Instant, end: Instant,
                                             origins: Set<androidx.health.connect.client.records.metadata.DataOrigin> = emptySet()): List<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        do {
            val resp = c.readRecords(
                ReadRecordsRequest(type, TimeRangeFilter.between(start, end), dataOriginFilter = origins, pageSize = 5000, pageToken = token)
            )
            out += resp.records
            token = resp.pageToken
        } while (!token.isNullOrEmpty())
        return out
    }

    // ------------------------------------------------------------------ Écrans de Health Connect

    /** Ouvre un écran de Health Connect ; renvoie false si aucun n'a pu s'ouvrir. */
    fun open(screen: Screen, packageName: String? = null): Boolean {
        val intents = when (screen) {
            Screen.HOME -> listOf(
                Intent(ACTION_HOME_SETTINGS),
                Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS),
            )
            Screen.DATA -> listOf(
                Intent(ACTION_MANAGE_DATA),
                Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS),
            )
            Screen.MY_PERMISSIONS -> listOf(
                HealthConnectClient.getHealthConnectManageDataIntent(context),
                Intent(ACTION_MANAGE_PERMISSIONS).putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName),
            )
            Screen.APP_PERMISSIONS -> listOf(
                Intent(ACTION_MANAGE_PERMISSIONS).putExtra(Intent.EXTRA_PACKAGE_NAME, packageName),
                Intent(ACTION_MANAGE_PERMISSIONS),
            )
            Screen.APP_INFO -> listOf(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
            )
        }
        for (i in intents) {
            try {
                context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        return false
    }

    enum class Screen { HOME, DATA, MY_PERMISSIONS, APP_PERMISSIONS, APP_INFO }

    /** Une appli installée qui demande l'accès à Health Connect. */
    data class ConnectedApp(val packageName: String, val label: String, val icon: Drawable?, val granted: Int, val requested: Int)

    /** Applis qui déclarent utiliser Health Connect, avec leurs autorisations accordées. */
    fun connectedApps(): List<ConnectedApp> {
        val pm = context.packageManager
        val packages = mutableSetOf<String>()
        val probes = listOf(
            Intent("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"),
            Intent("android.intent.action.VIEW_PERMISSION_USAGE").addCategory("android.intent.category.HEALTH_PERMISSIONS"),
        )
        for (p in probes) {
            runCatching {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(p, PackageManager.MATCH_ALL).forEach { packages += it.activityInfo.packageName }
            }
        }
        packages += WITHINGS_PACKAGE
        packages -= context.packageName
        return packages.mapNotNull { pkg ->
            val info: PackageInfo = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
            }.getOrNull() ?: return@mapNotNull null
            val perms = info.requestedPermissions ?: emptyArray()
            val flags = info.requestedPermissionsFlags ?: IntArray(0)
            var requested = 0
            var granted = 0
            perms.forEachIndexed { i, p ->
                if (p.startsWith("android.permission.health.")) {
                    requested++
                    if ((flags.getOrElse(i) { 0 } and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) granted++
                }
            }
            if (requested == 0) return@mapNotNull null
            val appInfo = info.applicationInfo ?: return@mapNotNull null
            ConnectedApp(pkg, pm.getApplicationLabel(appInfo).toString(), runCatching { pm.getApplicationIcon(appInfo) }.getOrNull(), granted, requested)
        }.sortedWith(compareByDescending<ConnectedApp> { it.packageName == WITHINGS_PACKAGE }.thenBy { it.label.lowercase() })
    }

    fun isInstalled(pkg: String): Boolean = runCatching {
        @Suppress("DEPRECATION") context.packageManager.getPackageInfo(pkg, 0); true
    }.getOrDefault(false)

    companion object {
        private const val TAG = "Monivie"
        const val WITHINGS_PACKAGE = "com.withings.wiscale2"

        /** Type de séance Health Connect → sport de Moni-vie (et inversement pour l'écriture). */
        private val SPORT_TYPES: Map<Int, Sport> = with(ExerciseSessionRecord) {
            mapOf(
                EXERCISE_TYPE_RUNNING to Sport.RUNNING, EXERCISE_TYPE_RUNNING_TREADMILL to Sport.TREADMILL,
                EXERCISE_TYPE_WALKING to Sport.WALKING, EXERCISE_TYPE_HIKING to Sport.HIKING,
                EXERCISE_TYPE_BIKING to Sport.CYCLING, EXERCISE_TYPE_BIKING_STATIONARY to Sport.INDOOR_CYCLING,
                EXERCISE_TYPE_SWIMMING_POOL to Sport.SWIMMING, EXERCISE_TYPE_SWIMMING_OPEN_WATER to Sport.SWIMMING,
                EXERCISE_TYPE_STRENGTH_TRAINING to Sport.STRENGTH, EXERCISE_TYPE_WEIGHTLIFTING to Sport.STRENGTH,
                EXERCISE_TYPE_CALISTHENICS to Sport.STRENGTH,
                EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING to Sport.HIIT, EXERCISE_TYPE_YOGA to Sport.YOGA,
                EXERCISE_TYPE_PILATES to Sport.PILATES, EXERCISE_TYPE_ELLIPTICAL to Sport.ELLIPTICAL,
                EXERCISE_TYPE_ROWING to Sport.ROWING, EXERCISE_TYPE_ROWING_MACHINE to Sport.ROWING,
                EXERCISE_TYPE_SOCCER to Sport.FOOTBALL, EXERCISE_TYPE_BASKETBALL to Sport.BASKETBALL,
                EXERCISE_TYPE_TENNIS to Sport.TENNIS, EXERCISE_TYPE_BADMINTON to Sport.BADMINTON,
                EXERCISE_TYPE_ROCK_CLIMBING to Sport.CLIMBING, EXERCISE_TYPE_BOXING to Sport.BOXING,
                EXERCISE_TYPE_MARTIAL_ARTS to Sport.BOXING, EXERCISE_TYPE_DANCING to Sport.DANCING,
                EXERCISE_TYPE_SKIING to Sport.SKIING,
            )
        }
        fun sportOf(type: Int): Sport = SPORT_TYPES[type] ?: Sport.OTHER
        fun typeOf(sport: Sport): Int = SPORT_TYPES.entries.firstOrNull { it.value == sport }?.key ?: ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        // Actions de l'écran système de Health Connect (Android 14+)
        const val ACTION_HOME_SETTINGS = "android.health.connect.action.HEALTH_HOME_SETTINGS"
        const val ACTION_MANAGE_DATA = "android.health.connect.action.MANAGE_HEALTH_DATA"
        const val ACTION_MANAGE_PERMISSIONS = "android.health.connect.action.MANAGE_HEALTH_PERMISSIONS"

        val supportedOnDevice: Boolean get() = Build.VERSION.SDK_INT >= 28

        /** Résumé d'une ou plusieurs sessions de sommeil le même jour. */
        fun sleepDaily(day: LocalDate, source: String, sessions: List<SleepSessionRecord>): List<Db.Daily> {
            var asleep = 0.0; var deep = 0.0; var rem = 0.0; var light = 0.0; var awake = 0.0; var inBed = 0.0
            var hasStages = false
            for (s in sessions) {
                inBed += Duration.between(s.startTime, s.endTime).seconds / 60.0
                if (s.stages.isEmpty()) {
                    asleep += Duration.between(s.startTime, s.endTime).seconds / 60.0
                    continue
                }
                hasStages = true
                for (st in s.stages) {
                    val m = Duration.between(st.startTime, st.endTime).seconds / 60.0
                    when (st.stage) {
                        SleepSessionRecord.STAGE_TYPE_DEEP -> { deep += m; asleep += m }
                        SleepSessionRecord.STAGE_TYPE_REM -> { rem += m; asleep += m }
                        SleepSessionRecord.STAGE_TYPE_LIGHT -> { light += m; asleep += m }
                        SleepSessionRecord.STAGE_TYPE_SLEEPING, SleepSessionRecord.STAGE_TYPE_UNKNOWN -> asleep += m
                        SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> awake += m
                        SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> inBed -= m
                    }
                }
            }
            val out = mutableListOf(
                Db.Daily(Metric.SLEEP_TOTAL, day, source, asleep),
                Db.Daily(Metric.SLEEP_IN_BED, day, source, inBed),
            )
            if (hasStages) {
                if (deep > 0) out += Db.Daily(Metric.SLEEP_DEEP, day, source, deep)
                if (rem > 0) out += Db.Daily(Metric.SLEEP_REM, day, source, rem)
                if (light > 0) out += Db.Daily(Metric.SLEEP_LIGHT, day, source, light)
                out += Db.Daily(Metric.SLEEP_AWAKE, day, source, awake)
                if (inBed > 0) out += Db.Daily(Metric.SLEEP_EFFICIENCY, day, source, (asleep / inBed * 100).coerceIn(0.0, 100.0))
            }
            return out
        }
    }
}
