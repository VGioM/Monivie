package app.monivie.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.sqrt

/** Périodes de comparaison. */
enum class Period(val label: String) {
    DAY("Jour"), WEEK("Semaine"), MONTH("Mois"), YEAR("Année");

    /** Période contenant [day] (semaine du lundi au dimanche). */
    fun range(day: LocalDate): ClosedRange<LocalDate> = when (this) {
        DAY -> day..day
        WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { it..it.plusDays(6) }
        MONTH -> day.withDayOfMonth(1).let { it..it.plusMonths(1).minusDays(1) }
        YEAR -> day.withDayOfYear(1).let { it..it.plusYears(1).minusDays(1) }
    }

    fun shift(day: LocalDate, n: Long): LocalDate = when (this) {
        DAY -> day.plusDays(n)
        WEEK -> day.plusWeeks(n)
        MONTH -> day.plusMonths(n)
        YEAR -> day.plusYears(n)
    }

    /** Titre de la période : « Mardi 3 décembre », « Semaine du 1er déc. », « Décembre 2026 », « 2026 ». */
    fun title(day: LocalDate, today: LocalDate): String {
        val r = range(day)
        return when (this) {
            DAY -> when (day) {
                today -> "Aujourd'hui"
                today.minusDays(1) -> "Hier"
                else -> Fmt.dayLong(day)
            }
            WEEK -> if (today in r) "Cette semaine" else "Semaine du ${Fmt.dayShort(r.start)}"
            MONTH -> Fmt.month(day).replaceFirstChar { it.uppercase() }
            YEAR -> day.year.toString()
        }
    }
}

/** Résumé d'une mesure sur une période. */
data class PeriodStats(
    val mean: Double?,
    val min: Double?,
    val max: Double?,
    val total: Double?,
    val days: Int,
    val sd: Double?,
) {
    companion object {
        val EMPTY = PeriodStats(null, null, null, null, 0, null)

        fun of(values: Collection<Double>): PeriodStats {
            if (values.isEmpty()) return EMPTY
            val mean = values.average()
            val sd = if (values.size > 1) sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)) else null
            return PeriodStats(mean, values.min(), values.max(), values.sum(), values.size, sd)
        }
    }
}

/** Une barre ou un point du graphique. */
data class Bucket(val label: String, val start: LocalDate, val value: Double?)

object Stats {

    fun stats(repo: Repo, metric: Metric, range: ClosedRange<LocalDate>): PeriodStats =
        PeriodStats.of(repo.series(metric, range.start, range.endInclusive).values)

    /** Graphique de la période : jours (semaine, mois) ou mois (année). */
    fun buckets(series: Map<LocalDate, Double>, period: Period, day: LocalDate): List<Bucket> {
        val r = period.range(day)
        return when (period) {
            Period.DAY -> listOf(Bucket(Fmt.dayShort(day), day, series[day]))
            Period.WEEK, Period.MONTH -> generateSequence(r.start) { it.plusDays(1) }.takeWhile { it <= r.endInclusive }
                .map { d ->
                    val label = if (period == Period.WEEK) d.dayOfWeek.getDisplayName(TextStyle.NARROW, Fmt.locale) else d.dayOfMonth.toString()
                    Bucket(label, d, series[d])
                }.toList()
            Period.YEAR -> (1..12).map { m ->
                val start = day.withDayOfYear(1).withMonth(m)
                val end = start.plusMonths(1).minusDays(1)
                val v = series.filterKeys { it in start..end }.values
                Bucket(start.month.getDisplayName(TextStyle.NARROW, Fmt.locale), start, v.takeIf { it.isNotEmpty() }?.average())
            }
        }
    }

    /** Écart relatif en % (null si impossible). */
    fun deltaPct(now: Double?, before: Double?): Double? =
        if (now == null || before == null || before == 0.0) null else (now - before) / kotlin.math.abs(before) * 100
}

/** Formats français. */
object Fmt {
    val locale: Locale = Locale.FRANCE
    private val dayLongF = DateTimeFormatter.ofPattern("EEEE d MMMM", locale)
    private val dayShortF = DateTimeFormatter.ofPattern("d MMM", locale)
    private val dayYearF = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    private val dateF = DateTimeFormatter.ofPattern("dd/MM/yyyy", locale)
    private val monthF = DateTimeFormatter.ofPattern("MMMM yyyy", locale)

    fun dayLong(d: LocalDate): String = d.format(dayLongF).replaceFirstChar { it.uppercase() }
    fun dayShort(d: LocalDate): String = d.format(dayShortF)
    fun dayYear(d: LocalDate): String = d.format(dayYearF)
    fun date(d: LocalDate): String = d.format(dateF)
    fun month(d: LocalDate): String = d.format(monthF)

    /** Nombre au format français, avec le nombre de décimales voulu. */
    fun num(v: Double, decimals: Int): String {
        val nf = java.text.NumberFormat.getNumberInstance(locale)
        nf.minimumFractionDigits = decimals
        nf.maximumFractionDigits = decimals
        // Arrondi « scolaire » sur la valeur décimale affichée (72,35 → 72,4 comme chez Withings)
        nf.roundingMode = java.math.RoundingMode.HALF_UP
        val text = if (v.isFinite()) nf.format(java.math.BigDecimal.valueOf(v)) else "—"
        // Espaces fines insécables → espaces normales (lisibles partout, y compris le PDF)
        return text.replace(' ', ' ').replace(' ', ' ')
    }

    /** Valeur stockée → texte affiché (unité comprise si [withUnit]). */
    fun value(metric: Metric, stored: Double?, withUnit: Boolean = true): String {
        if (stored == null) return "—"
        val v = metric.display(stored)
        val text = when {
            metric.unit == "h" -> duration(stored)
            else -> num(v, metric.decimals)
        }
        return if (!withUnit || metric.unit.isEmpty() || metric.unit == "h") text
        else if (metric.unit.startsWith("/")) text + metric.unit else "$text ${metric.unit}"
    }

    /** Minutes → « 7 h 32 ». */
    fun duration(minutes: Double): String {
        val total = Math.round(minutes).toInt()
        val h = total / 60
        val m = total % 60
        return if (h == 0) "$m min" else "$h h ${m.toString().padStart(2, '0')}"
    }

    fun signedPct(p: Double): String = (if (p > 0) "+" else if (p < 0) "−" else "") + num(kotlin.math.abs(p), if (kotlin.math.abs(p) < 10) 1 else 0) + " %"

    /** Écart absolu dans l'unité de la mesure, signé. */
    fun signedDiff(metric: Metric, diffStored: Double): String {
        val text = value(metric, kotlin.math.abs(diffStored))
        // Écart arrondi à zéro : pas de signe (« 0 mmHg », pas « −0 mmHg »)
        val zero = text.none { it in '1'..'9' }
        val sign = if (zero) "" else if (diffStored > 0) "+" else "−"
        return sign + text
    }
}
