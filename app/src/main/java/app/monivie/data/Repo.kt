package app.monivie.data

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Point d'entrée des données : synchronisation des sources et lecture avec priorité des sources. */
class Repo(
    private val prefs: Prefs,
    val db: Db,
    private val hc: HealthConnect,
    private val withings: Withings,
    private val scope: CoroutineScope,
) {
    data class SyncState(val running: Boolean = false, val errors: List<String> = emptyList(), val last: Long = 0)

    private val _sync = MutableStateFlow(SyncState(last = prefs.lastSync))
    val sync: StateFlow<SyncState> = _sync.asStateFlow()

    /** Change à chaque modification des données : les écrans relisent alors la base. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()
    fun changed() { _version.value++ }

    private val mutex = Mutex()
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun syncInBackground() { scope.launch { syncNow() } }

    suspend fun syncNow() = withContext(Dispatchers.IO) {
        if (mutex.isLocked) return@withContext
        mutex.withLock {
            _sync.value = _sync.value.copy(running = true)
            val errors = mutableListOf<String>()
            val today = LocalDate.now(zone)
            // Health Connect
            if (prefs.hcEnabled && hc.status() == HealthConnect.Status.AVAILABLE && hc.grantedPermissions().isNotEmpty()) {
                try {
                    // 1.0.1 : calories totales et cumuls lus autrement → relecture complète une fois
                    if (prefs.hcDataVersion < HC_DATA_VERSION) { prefs.hcSyncedUntil = null; prefs.hcDataVersion = HC_DATA_VERSION }
                    val from = prefs.hcSyncedUntil?.minusDays(3) ?: today.minusYears(HC_HISTORY_YEARS)
                    val r = hc.read(from, today, zone)
                    db.deleteRange(Sources.HEALTH_CONNECT, from, today, null, zone)
                    db.putSamples(r.samples)
                    db.putDaily(r.daily)
                    r.heightCm?.let { if (!prefs.heightManual && prefs.heightCm <= 0) prefs.heightCm = it }
                    errors += r.errors
                    prefs.hcSyncedUntil = today
                } catch (t: Throwable) {
                    Log.w(TAG, "Health Connect", t)
                    errors += "Health Connect : ${t.message ?: t.javaClass.simpleName}"
                }
                changed()
            }
            // Withings
            if (withings.configured && prefs.withingsConnected) {
                errors += withings.sync()
                changed()
            }
            computeDerived()
            prefs.lastSync = System.currentTimeMillis()
            _sync.value = SyncState(running = false, errors = errors, last = prefs.lastSync)
            changed()
        }
    }

    /** IMC à partir du poids retenu chaque jour et de la taille du profil. */
    fun computeDerived() {
        db.deleteSource(Sources.COMPUTED)
        val h = prefs.heightCm
        if (h < 100 || h > 250) return
        val first = db.firstDay() ?: return
        val weights = series(Metric.WEIGHT, first, LocalDate.now(zone).plusDays(1))
        db.putDaily(weights.map { (day, w) -> Db.Daily(Metric.BMI, day, Sources.COMPUTED, w / ((h / 100) * (h / 100))) })
    }

    // ------------------------------------------------------------------ Lecture

    /** Valeur retenue pour un jour, selon l'ordre des sources (plusieurs applis d'une même source : moyenne). */
    fun resolve(bySource: Map<String, Double>, metric: Metric? = null): Double? {
        // Plusieurs applis d'une même source (ex. téléphone + montre dans Health Connect) :
        // pour un cumul (pas, calories…) on garde la plus grande valeur, jamais la somme ni la moyenne.
        fun pick(values: Collection<Double>) = if (metric?.kind == Kind.TOTAL) values.max() else values.average()
        for (group in prefs.sourceOrder) {
            val values = bySource.filterKeys { it == group || it.startsWith("$group:") }.values
            if (values.isNotEmpty()) return pick(values)
        }
        return bySource.values.takeIf { it.isNotEmpty() }?.let(::pick)
    }

    /** Groupe de source (« hc:com.withings… » → « hc ») et son rang dans l'ordre de priorité. */
    private fun rank(source: String): Int {
        val i = prefs.sourceOrder.indexOfFirst { source == it || source.startsWith("$it:") }
        return if (i < 0) Int.MAX_VALUE else i
    }

    /** Source retenue pour un jour (affichage « Source : … »). */
    fun resolvedSource(bySource: Map<String, Double>): String? {
        for (group in prefs.sourceOrder) {
            bySource.keys.firstOrNull { it == group || it.startsWith("$group:") }?.let { return it }
        }
        return bySource.keys.firstOrNull()
    }

    fun series(metric: Metric, from: LocalDate, to: LocalDate): Map<LocalDate, Double> =
        db.daily(metric, from, to).mapNotNull { (d, m) -> resolve(m, metric)?.let { d to it } }.toMap(sortedMapOf())

    fun value(metric: Metric, day: LocalDate): Double? = series(metric, day, day)[day]

    /** Dernière valeur connue au plus tard le jour donné. */
    fun latest(metric: Metric, upTo: LocalDate): Pair<LocalDate, Double>? {
        val day = db.lastDay(metric, upTo) ?: return null
        return value(metric, day)?.let { day to it }
    }

    fun sources(metric: Metric, from: LocalDate, to: LocalDate): Set<String> =
        db.daily(metric, from, to).values.mapNotNull { resolvedSource(it) }.toSet()

    /**
     * Mesures ponctuelles, une seule source par jour : une pesée arrivée à la fois par l'API Withings
     * et par Health Connect (appli Withings) n'apparaît qu'une fois, depuis la source prioritaire.
     */
    fun samples(metric: Metric, from: LocalDate, to: LocalDate): List<Sample> =
        db.samples(metric, from.atStartOfDay(zone).toInstant().toEpochMilli(), to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            .groupBy { java.time.Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate() }
            .values.flatMap { day ->
                val best = day.minOf { rank(it.source) }
                val kept = day.filter { rank(it.source) == best }
                // Même groupe mais plusieurs applis Health Connect : celle qui a le plus de mesures ce jour-là
                if (kept.map { it.source }.distinct().size <= 1 || kept.first().source == Sources.MANUAL) kept
                else kept.groupBy { it.source }.maxBy { it.value.size }.value
            }

    fun metricsWithData(): Set<Metric> = db.metricsWithData()

    // ------------------------------------------------------------------ Saisie manuelle

    fun addManual(values: List<Pair<Metric, Double>>, time: Instant) {
        val ms = time.toEpochMilli()
        db.putSamples(values.map { (m, v) -> Sample(m, ms, v, Sources.MANUAL) })
        val day = time.atZone(zone).toLocalDate()
        values.forEach { (m, _) -> db.rebuildDaily(m, day, Sources.MANUAL, zone) }
        if (values.any { it.first == Metric.WEIGHT }) computeDerived()
        changed()
    }

    fun deleteSample(sample: Sample) {
        db.deleteSample(sample, zone)
        if (sample.metric == Metric.WEIGHT) computeDerived()
        changed()
    }

    /** Efface toutes les données locales ; elles seront relues depuis les sources. */
    fun resetAll(keepManual: Boolean) {
        if (keepManual) {
            db.deleteSource(Sources.HEALTH_CONNECT)
            db.deleteSource(Sources.WITHINGS)
            db.deleteSource(Sources.COMPUTED)
        } else db.deleteAll()
        prefs.hcSyncedUntil = null
        prefs.withingsMeasSince = 0
        prefs.withingsSyncedUntil = null
        changed()
    }

    companion object {
        private const val TAG = "Monivie"
        /** Première lecture de Health Connect : jusqu'à 5 ans (si l'historique est autorisé). */
        const val HC_HISTORY_YEARS = 5L
        const val HC_DATA_VERSION = 2
    }
}
