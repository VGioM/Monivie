package app.monivie.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Base locale (sur le téléphone uniquement) :
 * - `daily` : une valeur par mesure, jour et source ;
 * - `samples` : les mesures ponctuelles horodatées (pesées, tensions…), pour le détail et le rapport ;
 * - `workouts` : les séances de sport.
 */
class Db(context: Context, name: String? = "monivie.db") : SQLiteOpenHelper(context, name, null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) = createSchema(db)

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createWorkouts(db)
    }

    // ------------------------------------------------------------------ Sauvegarde

    /** Copie complète de la base dans un fichier SQLite à part (contenu d'une sauvegarde). */
    fun exportTo(dest: File) {
        dest.delete()
        SQLiteDatabase.openOrCreateDatabase(dest, null).use { out ->
            createSchema(out)
            out.version = VERSION
            val src = readableDatabase
            out.transaction {
                for (t in TABLES) src.rawQuery("SELECT * FROM $t", null).use { c ->
                    val cv = ContentValues()
                    while (c.moveToNext()) {
                        cv.clear()
                        for (i in 0 until c.columnCount) when (c.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> cv.putNull(c.getColumnName(i))
                            Cursor.FIELD_TYPE_INTEGER -> cv.put(c.getColumnName(i), c.getLong(i))
                            Cursor.FIELD_TYPE_FLOAT -> cv.put(c.getColumnName(i), c.getDouble(i))
                            else -> cv.put(c.getColumnName(i), c.getString(i))
                        }
                        out.insert(t, null, cv)
                    }
                }
            }
        }
    }

    /**
     * Remplace toutes les données par celles d'une sauvegarde. [renameSource] change la source de
     * chaque ligne (les données Health Connect de l'ancien téléphone deviennent une source à part).
     * Renvoie le nombre de lignes reprises.
     */
    fun restoreFrom(src: File, renameSource: (String) -> String): Int {
        var n = 0
        SQLiteDatabase.openDatabase(src.path, null, SQLiteDatabase.OPEN_READONLY).use { inp ->
            val tables = inp.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(0)) }
            }
            if ("daily" !in tables) throw IllegalArgumentException("La sauvegarde ne contient pas de données Moni-vie.")
            writableDatabase.transaction {
                for (t in TABLES) delete(t, null, null)
                for (t in TABLES) if (t in tables) inp.rawQuery("SELECT * FROM $t", null).use { c ->
                    val cv = ContentValues()
                    while (c.moveToNext()) {
                        cv.clear()
                        for (i in 0 until c.columnCount) {
                            val col = c.getColumnName(i)
                            when (c.getType(i)) {
                                Cursor.FIELD_TYPE_NULL -> cv.putNull(col)
                                Cursor.FIELD_TYPE_INTEGER -> cv.put(col, c.getLong(i))
                                Cursor.FIELD_TYPE_FLOAT -> cv.put(col, c.getDouble(i))
                                else -> cv.put(col, if (col == "source") renameSource(c.getString(i)) else c.getString(i))
                            }
                        }
                        insertWithOnConflict(t, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                        n++
                    }
                }
            }
        }
        return n
    }

    companion object {
        const val VERSION = 2

        /** Moyenne par jour de mesures ponctuelles (une valeur par mesure, jour et source). */
        fun dailyFromSamples(samples: Collection<Sample>, zone: ZoneId = ZoneId.systemDefault()): List<Daily> =
            samples.groupBy { Triple(it.metric, Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate(), it.source) }
                .map { (k, v) -> Daily(k.first, k.second, k.third, v.map { it.value }.average()) }
        private val TABLES = listOf("daily", "samples", "workouts")

        fun createSchema(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE daily (metric TEXT NOT NULL, day TEXT NOT NULL, source TEXT NOT NULL, value REAL NOT NULL, " +
                    "PRIMARY KEY (metric, day, source))"
            )
            db.execSQL(
                "CREATE TABLE samples (metric TEXT NOT NULL, time INTEGER NOT NULL, source TEXT NOT NULL, value REAL NOT NULL, " +
                    "PRIMARY KEY (metric, time, source))"
            )
            db.execSQL("CREATE INDEX samples_time ON samples (time)")
            db.execSQL("CREATE INDEX daily_day ON daily (day)")
            createWorkouts(db)
        }

        private fun createWorkouts(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS workouts (id TEXT PRIMARY KEY, source TEXT NOT NULL, sport TEXT NOT NULL, " +
                    "start INTEGER NOT NULL, end_time INTEGER NOT NULL, distance REAL, kcal REAL, avg_hr REAL, max_hr REAL, title TEXT)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS workouts_start ON workouts (start)")
        }
    }

    // ------------------------------------------------------------------ Séances

    fun putWorkouts(list: List<Workout>) {
        if (list.isEmpty()) return
        writableDatabase.transaction {
            for (w in list) insertWithOnConflict("workouts", null, ContentValues().apply {
                put("id", w.id); put("source", w.source); put("sport", w.sport.key)
                put("start", w.start.toEpochMilli()); put("end_time", w.end.toEpochMilli())
                put("distance", w.distanceM); put("kcal", w.activeKcal); put("avg_hr", w.avgHr); put("max_hr", w.maxHr); put("title", w.title)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    /** Séances commencées entre [fromMs] et [toMs] (exclu), toutes sources. */
    fun workouts(fromMs: Long, toMs: Long): List<Workout> {
        val out = mutableListOf<Workout>()
        readableDatabase.rawQuery(
            "SELECT id, source, sport, start, end_time, distance, kcal, avg_hr, max_hr, title FROM workouts WHERE start >= ? AND start < ? ORDER BY start DESC",
            arrayOf(fromMs.toString(), toMs.toString())
        ).use { c ->
            fun d(i: Int) = if (c.isNull(i)) null else c.getDouble(i)
            while (c.moveToNext()) out += Workout(
                c.getString(0), c.getString(1), Sport.of(c.getString(2)), Instant.ofEpochMilli(c.getLong(3)), Instant.ofEpochMilli(c.getLong(4)),
                d(5), d(6), d(7), d(8), if (c.isNull(9)) null else c.getString(9),
            )
        }
        return out
    }

    fun deleteWorkouts(sourcePrefix: String, fromMs: Long = Long.MIN_VALUE, toMs: Long = Long.MAX_VALUE) {
        writableDatabase.delete("workouts", "(source = ? OR source LIKE ?) AND start >= ? AND start < ?",
            arrayOf(sourcePrefix, "$sourcePrefix:%", fromMs.toString(), toMs.toString()))
    }

    fun deleteWorkout(id: String) { writableDatabase.delete("workouts", "id = ?", arrayOf(id)) }

    data class Daily(val metric: Metric, val day: LocalDate, val source: String, val value: Double)

    /** Écrit des valeurs journalières (remplace celles de la même source). */
    fun putDaily(values: Collection<Daily>) {
        if (values.isEmpty()) return
        writableDatabase.transaction {
            values.forEach { d ->
                if (!d.value.isFinite()) return@forEach
                insertWithOnConflict("daily", null, ContentValues().apply {
                    put("metric", d.metric.key); put("day", d.day.toString())
                    put("source", d.source); put("value", d.value)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
    }

    /** Écrit des mesures ponctuelles (remplace celles de la même source à la même heure). */
    fun putSamples(values: Collection<Sample>) {
        if (values.isEmpty()) return
        writableDatabase.transaction {
            values.forEach { s ->
                if (!s.value.isFinite()) return@forEach
                insertWithOnConflict("samples", null, ContentValues().apply {
                    put("metric", s.metric.key); put("time", s.time)
                    put("source", s.source); put("value", s.value)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
    }

    /** Efface les données d'une source sur une période (avant de les relire à jour). */
    fun deleteRange(sourcePrefix: String, from: LocalDate, to: LocalDate, metrics: Collection<Metric>? = null, zone: ZoneId = ZoneId.systemDefault()) {
        val fromMs = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val toMs = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val metricClause = metrics?.joinToString(",", " AND metric IN (", ")") { "'${it.key}'" } ?: ""
        writableDatabase.transaction {
            delete("daily", "(source = ? OR source LIKE ?) AND day >= ? AND day <= ?$metricClause",
                arrayOf(sourcePrefix, "$sourcePrefix:%", from.toString(), to.toString()))
            delete("samples", "(source = ? OR source LIKE ?) AND time >= ? AND time < ?$metricClause",
                arrayOf(sourcePrefix, "$sourcePrefix:%", fromMs.toString(), toMs.toString()))
        }
    }

    fun deleteSource(sourcePrefix: String) {
        writableDatabase.transaction {
            delete("daily", "source = ? OR source LIKE ?", arrayOf(sourcePrefix, "$sourcePrefix:%"))
            delete("samples", "source = ? OR source LIKE ?", arrayOf(sourcePrefix, "$sourcePrefix:%"))
            delete("workouts", "source = ? OR source LIKE ?", arrayOf(sourcePrefix, "$sourcePrefix:%"))
        }
    }

    fun deleteAll() {
        writableDatabase.transaction {
            delete("daily", null, null)
            delete("samples", null, null)
            delete("workouts", null, null)
        }
    }

    /** Supprime une mesure ponctuelle et recalcule la moyenne du jour pour sa source. */
    fun deleteSample(sample: Sample, zone: ZoneId = ZoneId.systemDefault()) {
        writableDatabase.delete("samples", "metric = ? AND time = ? AND source = ?",
            arrayOf(sample.metric.key, sample.time.toString(), sample.source))
        val day = Instant.ofEpochMilli(sample.time).atZone(zone).toLocalDate()
        rebuildDaily(sample.metric, day, sample.source, zone)
    }

    /** Recalcule la valeur journalière d'une source à partir de ses mesures ponctuelles. */
    fun rebuildDaily(metric: Metric, day: LocalDate, source: String, zone: ZoneId = ZoneId.systemDefault()) {
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val values = samples(metric, from, to).filter { it.source == source }.map { it.value }
        if (values.isEmpty()) {
            writableDatabase.delete("daily", "metric = ? AND day = ? AND source = ?", arrayOf(metric.key, day.toString(), source))
        } else {
            putDaily(listOf(Daily(metric, day, source, values.average())))
        }
    }

    /** Valeurs journalières d'une mesure : jour → (source → valeur). */
    fun daily(metric: Metric, from: LocalDate, to: LocalDate): Map<LocalDate, Map<String, Double>> {
        val out = sortedMapOf<LocalDate, MutableMap<String, Double>>()
        readableDatabase.rawQuery(
            "SELECT day, source, value FROM daily WHERE metric = ? AND day >= ? AND day <= ?",
            arrayOf(metric.key, from.toString(), to.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.getOrPut(LocalDate.parse(c.getString(0))) { mutableMapOf() }[c.getString(1)] = c.getDouble(2)
            }
        }
        return out
    }

    fun samples(metric: Metric, fromMs: Long, toMs: Long): List<Sample> {
        val out = mutableListOf<Sample>()
        readableDatabase.rawQuery(
            "SELECT time, source, value FROM samples WHERE metric = ? AND time >= ? AND time < ? ORDER BY time",
            arrayOf(metric.key, fromMs.toString(), toMs.toString())
        ).use { c ->
            while (c.moveToNext()) out += Sample(metric, c.getLong(0), c.getDouble(2), c.getString(1))
        }
        return out
    }

    /** Mesures ayant au moins une valeur. */
    fun metricsWithData(): Set<Metric> {
        val out = mutableSetOf<Metric>()
        readableDatabase.rawQuery("SELECT DISTINCT metric FROM daily", null).use { c ->
            while (c.moveToNext()) Metric.of(c.getString(0))?.let { out += it }
        }
        return out
    }

    /** Dernier jour où la mesure a une valeur, au plus tard [upTo]. */
    fun lastDay(metric: Metric, upTo: LocalDate): LocalDate? =
        readableDatabase.rawQuery(
            "SELECT MAX(day) FROM daily WHERE metric = ? AND day <= ?", arrayOf(metric.key, upTo.toString())
        ).use { c -> if (c.moveToFirst() && !c.isNull(0)) LocalDate.parse(c.getString(0)) else null }

    /** Premier jour avec des données (toutes mesures). */
    fun firstDay(): LocalDate? =
        readableDatabase.rawQuery("SELECT MIN(day) FROM daily", null).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) LocalDate.parse(c.getString(0)) else null
        }

    /** Nombre de valeurs par source (écran « Données »). */
    /** Nombre de jours avec une valeur, par mesure, pour une source (« withings », ou « hc:com.withings… »). */
    fun daysByMetric(source: String): Map<Metric, Int> {
        val out = mutableMapOf<Metric, Int>()
        readableDatabase.rawQuery("SELECT metric, COUNT(DISTINCT day) FROM daily WHERE source = ? OR source LIKE ? GROUP BY metric",
            arrayOf(source, "$source:%")).use { c ->
            while (c.moveToNext()) Metric.of(c.getString(0))?.let { out[it] = c.getInt(1) }
        }
        return out
    }

    /** Par source : nombre de jours qui ont au moins une donnée, et premier jour. */
    data class SourceSpan(val days: Int, val first: LocalDate?)

    fun countsBySource(): Map<String, SourceSpan> {
        val days = mutableMapOf<String, MutableSet<String>>()
        readableDatabase.rawQuery("SELECT DISTINCT source, day FROM daily", null).use { c ->
            while (c.moveToNext()) days.getOrPut(c.getString(0).substringBefore(':')) { mutableSetOf() } += c.getString(1)
        }
        return days.mapValues { (_, d) -> SourceSpan(d.size, d.minOrNull()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }) }
    }

    /** Toutes les valeurs journalières (export CSV). */
    fun allDaily(block: (Daily) -> Unit) {
        readableDatabase.rawQuery("SELECT metric, day, source, value FROM daily ORDER BY day, metric", null).use { c ->
            while (c.moveToNext()) {
                val m = Metric.of(c.getString(0)) ?: continue
                block(Daily(m, LocalDate.parse(c.getString(1)), c.getString(2), c.getDouble(3)))
            }
        }
    }

    fun allSamples(block: (Sample) -> Unit) {
        readableDatabase.rawQuery("SELECT metric, time, source, value FROM samples ORDER BY time, metric", null).use { c ->
            while (c.moveToNext()) {
                val m = Metric.of(c.getString(0)) ?: continue
                block(Sample(m, c.getLong(1), c.getDouble(3), c.getString(2)))
            }
        }
    }

    private inline fun SQLiteDatabase.transaction(block: SQLiteDatabase.() -> Unit) {
        beginTransaction()
        try {
            block()
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

}
