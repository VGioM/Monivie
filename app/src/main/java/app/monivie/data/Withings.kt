package app.monivie.data

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.pow

/**
 * API publique de Withings (compte développeur gratuit de l'utilisateur) :
 * mesures (balance, tensiomètre, thermomètre, montre…), sommeil (Sleep Analyzer, montres) et activité.
 *
 * Tout passe directement du téléphone à Withings ; aucun serveur intermédiaire.
 */
class Withings(
    private val prefs: Prefs,
    private val db: Db,
    private val http: OkHttpClient,
    private val apiBase: String = "https://wbsapi.withings.net",
    private val authBase: String = "https://account.withings.com",
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val today: () -> LocalDate = { LocalDate.now() },
) {

    class AuthException(message: String) : IOException(message)

    val configured: Boolean get() = prefs.withingsClientId.isNotBlank() && prefs.withingsSecret.isNotBlank()

    fun authorizeUrl(state: String): String = Uri.parse("$authBase/oauth2_user/authorize2").buildUpon()
        .appendQueryParameter("response_type", "code")
        .appendQueryParameter("client_id", prefs.withingsClientId)
        .appendQueryParameter("scope", "user.info,user.metrics,user.activity")
        .appendQueryParameter("redirect_uri", prefs.withingsRedirect)
        .appendQueryParameter("state", state)
        .build().toString()

    /** Échange le code reçu après la connexion contre les jetons d'accès. */
    suspend fun exchangeCode(code: String) = withContext(Dispatchers.IO) {
        val body = call("v2/oauth2", mapOf(
            "action" to "requesttoken",
            "grant_type" to "authorization_code",
            "client_id" to prefs.withingsClientId,
            "client_secret" to prefs.withingsSecret,
            "code" to code,
            "redirect_uri" to prefs.withingsRedirect,
        ), auth = false)
        saveTokens(body)
    }

    private fun saveTokens(body: JSONObject) {
        prefs.withingsAccess = body.getString("access_token")
        prefs.withingsRefresh = body.getString("refresh_token")
        prefs.withingsExpires = System.currentTimeMillis() + body.optLong("expires_in", 10800) * 1000
        body.opt("userid")?.let { prefs.withingsUser = it.toString() }
    }

    private fun refresh() {
        if (prefs.withingsRefresh.isBlank()) throw AuthException("Non connecté à Withings")
        val body = try {
            call("v2/oauth2", mapOf(
                "action" to "requesttoken",
                "grant_type" to "refresh_token",
                "client_id" to prefs.withingsClientId,
                "client_secret" to prefs.withingsSecret,
                "refresh_token" to prefs.withingsRefresh,
            ), auth = false)
        } catch (e: ApiException) {
            // Jeton de renouvellement refusé : il faut se reconnecter
            prefs.clearWithingsSession()
            throw AuthException("Connexion Withings expirée : reconnectez-vous (${e.message})")
        }
        saveTokens(body)
    }

    class ApiException(val status: Int, message: String) : IOException(message)

    /** Appel POST ; renvoie `body`. Renouvelle le jeton une fois si besoin. */
    private fun call(path: String, params: Map<String, String>, auth: Boolean = true): JSONObject {
        if (auth && System.currentTimeMillis() > prefs.withingsExpires - 60_000) refresh()
        fun once(): JSONObject {
            val form = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
            val req = Request.Builder().url("$apiBase/$path").post(form).apply {
                if (auth) header("Authorization", "Bearer ${prefs.withingsAccess}")
            }.build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw IOException("Withings : HTTP ${r.code}")
                return JSONObject(r.body.string())
            }
        }
        var json = once()
        var status = json.optInt("status", -1)
        if (auth && status == 401) {
            refresh()
            json = once()
            status = json.optInt("status", -1)
        }
        if (status != 0) throw ApiException(status, json.optString("error").ifBlank { "statut $status" })
        return json.optJSONObject("body") ?: JSONObject()
    }

    // ------------------------------------------------------------------ Synchronisation

    /** Lit ce qui est nouveau depuis la dernière fois ; renvoie les erreurs rencontrées (vide = tout va bien). */
    suspend fun sync(): List<String> = withContext(Dispatchers.IO) {
        if (!configured || !prefs.withingsConnected) return@withContext emptyList()
        val errors = mutableListOf<String>()
        val z = zone()
        try {
            syncMeasures(z)
        } catch (e: AuthException) {
            return@withContext listOf(e.message ?: "Connexion Withings refusée")
        } catch (t: Throwable) {
            Log.w(TAG, "mesures Withings", t); errors += "Mesures : ${t.message}"
        }
        if (!prefs.withingsConnected) return@withContext errors
        // Sommeil et activité : par tranches de dates ; la première fois, 5 ans en arrière
        val end = today()
        val start = prefs.withingsSyncedUntil?.minusDays(7) ?: end.minusYears(5)
        var ok = true
        try {
            val daily = mutableListOf<Db.Daily>()
            var from = start
            while (!from.isAfter(end)) {
                val to = minOf(from.plusDays(179), end)
                daily += fetchSleep(from, to, z)
                daily += fetchActivity(from, to)
                from = to.plusDays(1)
            }
            db.deleteRange(Sources.WITHINGS, start, end, SLEEP_ACTIVITY_METRICS, z)
            db.putDaily(daily)
        } catch (e: AuthException) {
            ok = false; errors += e.message ?: "Connexion Withings refusée"
        } catch (t: Throwable) {
            ok = false; Log.w(TAG, "sommeil/activité Withings", t); errors += "Sommeil et activité : ${t.message}"
        }
        // Séances de sport (montre, ou ajoutées dans l'appli Withings)
        try {
            val list = mutableListOf<Workout>()
            var from = start
            while (!from.isAfter(end)) {
                val to = minOf(from.plusDays(179), end)
                list += fetchWorkouts(from, to)
                from = to.plusDays(1)
            }
            db.deleteWorkouts(Sources.WITHINGS, start.atStartOfDay(z).toInstant().toEpochMilli(), end.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli())
            db.putWorkouts(list)
        } catch (e: AuthException) {
            ok = false; errors += e.message ?: "Connexion Withings refusée"
        } catch (t: Throwable) {
            Log.w(TAG, "séances Withings", t); errors += "Séances : ${t.message}"
        }
        if (ok) prefs.withingsSyncedUntil = end
        errors
    }

    private fun syncMeasures(z: ZoneId) {
        val since = prefs.withingsMeasSince
        val startedAt = System.currentTimeMillis() / 1000
        var offset = 0
        val samples = mutableListOf<Sample>()
        var height: Double? = null
        do {
            val params = mutableMapOf("action" to "getmeas", "category" to "1", "meastypes" to MEAS_TYPES.keys.joinToString(",") + ",4")
            if (since > 0) params["lastupdate"] = since.toString()
            else { params["startdate"] = "0"; params["enddate"] = startedAt.toString() }
            if (offset > 0) params["offset"] = offset.toString()
            val body = call("measure", params)
            val parsed = parseMeasures(body)
            samples += parsed.first
            parsed.second?.let { height = it }
            val more = body.opt("more").let { it == true || it == 1 || it == "1" }
            offset = if (more) body.optInt("offset", 0) else 0
        } while (offset > 0)
        db.putSamples(samples)
        // Moyennes du jour recalculées avec toutes les mesures Withings de ces jours
        samples.map { it.metric to Instant.ofEpochMilli(it.time).atZone(z).toLocalDate() }.toSet()
            .forEach { (m, d) -> db.rebuildDaily(m, d, Sources.WITHINGS, z) }
        height?.let { if (!prefs.heightManual) prefs.heightCm = it }
        prefs.withingsMeasSince = startedAt
    }

    private fun fetchSleep(from: LocalDate, to: LocalDate, z: ZoneId): List<Db.Daily> {
        val out = JSONArray()
        var offset = 0
        do {
            val params = mutableMapOf(
                "action" to "getsummary",
                "startdateymd" to from.toString(),
                "enddateymd" to to.toString(),
                "data_fields" to SLEEP_FIELDS.joinToString(","),
            )
            if (offset > 0) params["offset"] = offset.toString()
            val body = call("v2/sleep", params)
            body.optJSONArray("series")?.let { s -> for (i in 0 until s.length()) out.put(s.get(i)) }
            val more = body.opt("more").let { it == true || it == 1 || it == "1" }
            offset = if (more) body.optInt("offset", 0) else 0
        } while (offset > 0)
        return parseSleep(out, z)
    }

    private fun fetchActivity(from: LocalDate, to: LocalDate): List<Db.Daily> {
        val out = JSONArray()
        var offset = 0
        do {
            val params = mutableMapOf(
                "action" to "getactivity",
                "startdateymd" to from.toString(),
                "enddateymd" to to.toString(),
                "data_fields" to ACTIVITY_FIELDS.joinToString(","),
            )
            if (offset > 0) params["offset"] = offset.toString()
            val body = call("v2/measure", params)
            body.optJSONArray("activities")?.let { s -> for (i in 0 until s.length()) out.put(s.get(i)) }
            val more = body.opt("more").let { it == true || it == 1 || it == "1" }
            offset = if (more) body.optInt("offset", 0) else 0
        } while (offset > 0)
        return parseActivity(out)
    }

    private fun fetchWorkouts(from: LocalDate, to: LocalDate): List<Workout> {
        val out = JSONArray()
        var offset = 0
        do {
            val params = mutableMapOf(
                "action" to "getworkouts",
                "startdateymd" to from.toString(),
                "enddateymd" to to.toString(),
                "data_fields" to WORKOUT_FIELDS.joinToString(","),
            )
            if (offset > 0) params["offset"] = offset.toString()
            val body = call("v2/measure", params)
            body.optJSONArray("series")?.let { s -> for (i in 0 until s.length()) out.put(s.get(i)) }
            val more = body.opt("more").let { it == true || it == 1 || it == "1" }
            offset = if (more) body.optInt("offset", 0) else 0
        } while (offset > 0)
        return parseWorkouts(out)
    }

    /** Déconnexion : oublie les jetons ; [keepData] garde les mesures déjà importées. */
    fun disconnect(keepData: Boolean) {
        prefs.clearWithingsSession()
        if (!keepData) db.deleteSource(Sources.WITHINGS)
    }

    companion object {
        private const val TAG = "Monivie"

        /** Codes « meastype » de Withings → mesure de Moni-vie. */
        val MEAS_TYPES: Map<Int, Metric> = mapOf(
            1 to Metric.WEIGHT,
            5 to Metric.LEAN_MASS,
            6 to Metric.FAT_RATIO,
            8 to Metric.FAT_MASS,
            9 to Metric.DIASTOLIC,
            10 to Metric.SYSTOLIC,
            11 to Metric.HR_SPOT,
            12 to Metric.BODY_TEMP,
            54 to Metric.SPO2,
            71 to Metric.BODY_TEMP,
            73 to Metric.SKIN_TEMP,
            76 to Metric.MUSCLE_MASS,
            77 to Metric.WATER_MASS,
            88 to Metric.BONE_MASS,
            91 to Metric.PWV,
            123 to Metric.VO2MAX,
            155 to Metric.VASCULAR_AGE,
            170 to Metric.VISCERAL_FAT,
            226 to Metric.BMR,
            227 to Metric.METABOLIC_AGE,
        )

        val SLEEP_FIELDS = listOf(
            "total_sleep_time", "total_timeinbed", "deepsleepduration", "remsleepduration", "lightsleepduration",
            "wakeupduration", "waso", "wakeupcount", "sleep_efficiency", "sleep_latency", "sleep_score",
            "hr_average", "hr_min", "hr_max", "rr_average", "apnea_hypopnea_index", "breathing_disturbances_intensity",
            "snoring", "snoringepisodecount", "core_body_temperature_avg", "rmssd_start_avg", "rmssd_end_avg",
        )

        val ACTIVITY_FIELDS = listOf(
            "steps", "distance", "elevation", "active", "calories", "totalcalories", "hr_average", "hr_min", "hr_max",
        )

        val SLEEP_ACTIVITY_METRICS: Set<Metric> = setOf(
            Metric.SLEEP_TOTAL, Metric.SLEEP_IN_BED, Metric.SLEEP_DEEP, Metric.SLEEP_REM, Metric.SLEEP_LIGHT,
            Metric.SLEEP_AWAKE, Metric.WAKEUP_COUNT, Metric.SLEEP_EFFICIENCY, Metric.SLEEP_LATENCY, Metric.SLEEP_SCORE,
            Metric.SLEEP_HR, Metric.SLEEP_RR, Metric.AHI, Metric.BREATHING_DISTURBANCES, Metric.SNORING, Metric.CORE_TEMP,
            Metric.HRV, Metric.HR_RESTING, Metric.RESP_RATE,
            Metric.STEPS, Metric.DISTANCE, Metric.FLOORS, Metric.ACTIVE_MIN, Metric.ACTIVE_KCAL, Metric.TOTAL_KCAL,
            Metric.HR_AVG, Metric.HR_MIN, Metric.HR_MAX,
        )

        /** Groupes de mesures → mesures ponctuelles, plus la taille (cm) si présente. */
        fun parseMeasures(body: JSONObject): Pair<List<Sample>, Double?> {
            val out = mutableListOf<Sample>()
            var height: Double? = null
            var heightTime = 0L
            val groups = body.optJSONArray("measuregrps") ?: return out to null
            for (i in 0 until groups.length()) {
                val g = groups.getJSONObject(i)
                val time = g.getLong("date") * 1000
                val measures = g.optJSONArray("measures") ?: continue
                for (j in 0 until measures.length()) {
                    val m = measures.getJSONObject(j)
                    val value = m.getLong("value") * 10.0.pow(m.getInt("unit"))
                    val type = m.getInt("type")
                    if (type == 4) {
                        if (time >= heightTime) { height = value * 100; heightTime = time }
                        continue
                    }
                    val metric = MEAS_TYPES[type] ?: continue
                    out += Sample(metric, time, value, Sources.WITHINGS)
                }
            }
            return out to height
        }

        /** Nuits Withings → valeurs journalières (jour du réveil ; la plus longue si plusieurs). */
        fun parseSleep(series: JSONArray, zone: ZoneId): List<Db.Daily> {
            data class Night(val day: LocalDate, val data: JSONObject, val total: Double)
            val nights = (0 until series.length()).mapNotNull { i ->
                val s = series.optJSONObject(i) ?: return@mapNotNull null
                val data = s.optJSONObject("data") ?: return@mapNotNull null
                val day = if (s.has("enddate")) Instant.ofEpochSecond(s.getLong("enddate")).atZone(zone).toLocalDate()
                else LocalDate.parse(s.getString("date"))
                Night(day, data, data.num("total_sleep_time") ?: 0.0)
            }
            val out = mutableListOf<Db.Daily>()
            for ((day, list) in nights.groupBy { it.day }) {
                val main = list.maxBy { it.total }.data
                fun put(metric: Metric, v: Double?) { if (v != null && v.isFinite()) out += Db.Daily(metric, day, Sources.WITHINGS, v) }
                fun minutes(field: String) = main.num(field)?.div(60.0)
                // Durées : siestes comprises
                put(Metric.SLEEP_TOTAL, list.sumOf { it.data.num("total_sleep_time") ?: 0.0 }.takeIf { it > 0 }?.div(60.0))
                put(Metric.SLEEP_IN_BED, list.sumOf { it.data.num("total_timeinbed") ?: 0.0 }.takeIf { it > 0 }?.div(60.0))
                put(Metric.SLEEP_DEEP, minutes("deepsleepduration"))
                put(Metric.SLEEP_REM, minutes("remsleepduration"))
                put(Metric.SLEEP_LIGHT, minutes("lightsleepduration"))
                put(Metric.SLEEP_AWAKE, minutes("waso") ?: minutes("wakeupduration"))
                put(Metric.WAKEUP_COUNT, main.num("wakeupcount"))
                put(Metric.SLEEP_LATENCY, minutes("sleep_latency"))
                // Efficacité : ratio 0-1 ou pourcentage selon les appareils
                put(Metric.SLEEP_EFFICIENCY, main.num("sleep_efficiency")?.let { if (it <= 1.0) it * 100 else it })
                put(Metric.SLEEP_SCORE, main.num("sleep_score"))
                put(Metric.SLEEP_HR, main.num("hr_average"))
                put(Metric.HR_RESTING, main.num("hr_min"))
                put(Metric.SLEEP_RR, main.num("rr_average"))
                put(Metric.RESP_RATE, main.num("rr_average"))
                put(Metric.AHI, main.num("apnea_hypopnea_index"))
                put(Metric.BREATHING_DISTURBANCES, main.num("breathing_disturbances_intensity"))
                put(Metric.SNORING, minutes("snoring"))
                put(Metric.CORE_TEMP, main.num("core_body_temperature_avg"))
                val hrv = listOfNotNull(main.num("rmssd_start_avg"), main.num("rmssd_end_avg")).filter { it > 0 }
                if (hrv.isNotEmpty()) put(Metric.HRV, hrv.average())
            }
            return out
        }

        /** Journées d'activité Withings → valeurs journalières. */
        fun parseActivity(activities: JSONArray): List<Db.Daily> {
            val out = mutableListOf<Db.Daily>()
            for (i in 0 until activities.length()) {
                val a = activities.optJSONObject(i) ?: continue
                val day = runCatching { LocalDate.parse(a.getString("date")) }.getOrNull() ?: continue
                fun put(metric: Metric, v: Double?) { if (v != null && v.isFinite()) out += Db.Daily(metric, day, Sources.WITHINGS, v) }
                put(Metric.STEPS, a.num("steps")?.takeIf { it > 0 })
                put(Metric.DISTANCE, a.num("distance")?.takeIf { it > 0 })
                put(Metric.FLOORS, a.num("elevation")?.takeIf { it > 0 })
                put(Metric.ACTIVE_MIN, a.num("active")?.div(60.0))
                put(Metric.ACTIVE_KCAL, a.num("calories")?.takeIf { it > 0 })
                put(Metric.TOTAL_KCAL, a.num("totalcalories")?.takeIf { it > 0 })
                put(Metric.HR_AVG, a.num("hr_average")?.takeIf { it > 0 })
                put(Metric.HR_MIN, a.num("hr_min")?.takeIf { it > 0 })
                put(Metric.HR_MAX, a.num("hr_max")?.takeIf { it > 0 })
            }
            return out
        }

        val WORKOUT_FIELDS = listOf("calories", "manual_calories", "distance", "manual_distance", "hr_average", "hr_max", "steps", "elevation")

        /** Catégories de séances Withings → sports de Moni-vie. */
        private val WORKOUT_CATEGORIES = mapOf(
            1 to Sport.WALKING, 2 to Sport.RUNNING, 3 to Sport.HIKING, 6 to Sport.CYCLING, 7 to Sport.SWIMMING,
            12 to Sport.TENNIS, 15 to Sport.BADMINTON, 16 to Sport.STRENGTH, 17 to Sport.STRENGTH, 18 to Sport.ELLIPTICAL,
            19 to Sport.PILATES, 20 to Sport.BASKETBALL, 21 to Sport.FOOTBALL, 28 to Sport.YOGA, 29 to Sport.DANCING,
            30 to Sport.BOXING, 33 to Sport.BOXING, 34 to Sport.SKIING, 187 to Sport.ROWING, 195 to Sport.CLIMBING,
            306 to Sport.WALKING, 307 to Sport.TREADMILL, 308 to Sport.INDOOR_CYCLING,
        )

        fun parseWorkouts(series: JSONArray): List<Workout> {
            val out = mutableListOf<Workout>()
            for (i in 0 until series.length()) {
                val w = series.optJSONObject(i) ?: continue
                val start = w.optLong("startdate", 0).takeIf { it > 0 } ?: continue
                val end = w.optLong("enddate", 0).takeIf { it > start } ?: continue
                val d = w.optJSONObject("data") ?: JSONObject()
                out += Workout(
                    id = "withings:" + (w.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: start.toString()),
                    source = Sources.WITHINGS,
                    sport = WORKOUT_CATEGORIES[w.optInt("category")] ?: Sport.OTHER,
                    start = Instant.ofEpochSecond(start), end = Instant.ofEpochSecond(end),
                    distanceM = (d.num("distance") ?: d.num("manual_distance"))?.takeIf { it > 0 },
                    activeKcal = (d.num("calories") ?: d.num("manual_calories"))?.takeIf { it > 0 },
                    avgHr = d.num("hr_average")?.takeIf { it > 0 },
                    maxHr = d.num("hr_max")?.takeIf { it > 0 },
                )
            }
            return out
        }

        private fun JSONObject.num(field: String): Double? =
            if (!has(field) || isNull(field)) null else optDouble(field).takeIf { !it.isNaN() }
    }
}
