package app.monivie.report

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import app.monivie.BuildConfig
import app.monivie.data.Category
import app.monivie.data.Fmt
import app.monivie.data.Kind
import app.monivie.data.Metric
import app.monivie.data.PeriodStats
import app.monivie.data.Prefs
import app.monivie.data.Repo
import app.monivie.data.Sample
import app.monivie.data.Sources
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Ce que contient le rapport. */
data class ReportOptions(
    val from: LocalDate,
    val to: LocalDate,
    val categories: Set<Category> = Category.entries.toSet(),
    val charts: Boolean = true,
    val bpReadings: Boolean = true,
    val notes: String = "",
)

/** Rapport PDF (A4) pour un médecin, et export CSV de toutes les données. */
class Report(private val context: Context, private val repo: Repo, private val prefs: Prefs) {

    private val zone = ZoneId.systemDefault()

    private fun exportDir() = File(context.cacheDir, "exports").apply {
        mkdirs()
        // Les anciens exports ne restent pas sur le téléphone
        listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3_600_000) it.delete() }
    }

    // ================================================================== PDF

    fun pdf(o: ReportOptions): File {
        val doc = PdfDocument()
        val w = Writer(doc)
        try {
            header(w, o)
            summary(w, o)
            if (Category.HEART in o.categories) bloodPressure(w, o)
            if (Category.SLEEP in o.categories) sleep(w, o)
            if (o.charts) charts(w, o)
            if (o.notes.isNotBlank()) {
                w.section("Notes du patient")
                w.paragraph(o.notes.trim(), Styles.body)
            }
            w.space(10f)
            w.paragraph(
                "Données importées automatiquement depuis les sources indiquées (appareils Withings, applis enregistrées dans Health Connect, saisies manuelles). " +
                    "Les scores et classements de ce document sont indicatifs et ne constituent pas un diagnostic.",
                Styles.small,
            )
            w.finish()
            val name = "Rapport-sante-${o.from}-${o.to}.pdf"
            val file = File(exportDir(), name)
            file.outputStream().use { doc.writeTo(it) }
            return file
        } finally {
            doc.close()
        }
    }

    private fun header(w: Writer, o: ReportOptions) {
        w.ensure(110f)
        val c = w.canvas
        c.drawRect(Writer.M, w.y, Writer.W - Writer.M, w.y + 4f, Styles.fill(Styles.ACCENT))
        w.y += 26f
        c.drawText("Rapport de santé", Writer.M, w.y, Styles.title)
        val period = "Du ${Fmt.date(o.from)} au ${Fmt.date(o.to)} (${ChronoUnit.DAYS.between(o.from, o.to) + 1} jours)"
        w.y += 18f
        c.drawText(period, Writer.M, w.y, Styles.subtitle)
        w.y += 22f

        val rows = mutableListOf<Pair<String, String>>()
        if (prefs.name.isNotBlank()) rows += "Patient" to prefs.name
        prefs.birthDate?.let { b ->
            rows += "Naissance" to "${Fmt.date(b)} (${Period.between(b, LocalDate.now()).years} ans)"
        }
        when (prefs.sex) { "F" -> rows += "Sexe" to "Femme"; "H" -> rows += "Sexe" to "Homme" }
        if (prefs.heightCm > 0) rows += "Taille" to "${Fmt.num(prefs.heightCm, 0)} cm"
        if (prefs.doctor.isNotBlank()) rows += "Médecin" to prefs.doctor
        rows += "Établi le" to Fmt.dayYear(LocalDate.now()) + " avec Moni-vie ${BuildConfig.VERSION_NAME}"
        val colW = (Writer.W - 2 * Writer.M) / 2
        rows.chunked(2).forEach { pair ->
            pair.forEachIndexed { i, (k, v) ->
                val x = Writer.M + i * colW
                c.drawText(k, x, w.y, Styles.label)
                c.drawText(v, x + 70f, w.y, Styles.body)
            }
            w.y += 15f
        }
        w.y += 8f
    }

    private data class Row(val metric: Metric, val stats: PeriodStats, val previous: PeriodStats, val sources: Set<String>)

    private fun rows(o: ReportOptions, categories: Collection<Category>): Map<Category, List<Row>> {
        val have = repo.metricsWithData()
        val len = ChronoUnit.DAYS.between(o.from, o.to) + 1
        val prevFrom = o.from.minusDays(len)
        val prevTo = o.from.minusDays(1)
        return categories.associateWith { cat ->
            Metric.entries.filter { it.category == cat && it in have }.mapNotNull { m ->
                val s = PeriodStats.of(repo.series(m, o.from, o.to).values)
                if (s.days == 0) return@mapNotNull null
                Row(m, s, PeriodStats.of(repo.series(m, prevFrom, prevTo).values), repo.sources(m, o.from, o.to))
            }
        }.filterValues { it.isNotEmpty() }
    }

    private fun summary(w: Writer, o: ReportOptions) {
        val byCat = rows(o, Category.entries.filter { it in o.categories })
        w.section("Synthèse")
        if (byCat.isEmpty()) {
            w.paragraph("Aucune donnée sur cette période.", Styles.body)
            return
        }
        w.paragraph("Valeurs journalières de la période. « Évolution » : écart de la moyenne avec la période précédente de même durée.", Styles.small)
        val cols = floatArrayOf(178f, 66f, 60f, 60f, 82f, 69f)
        val heads = listOf("Mesure", "Moyenne", "Min", "Max", "Évolution", "Jours mesurés")
        for ((cat, list) in byCat) {
            w.ensure(60f)
            w.y += 16f
            w.canvas.drawText(cat.label.uppercase(), Writer.M, w.y, Styles.caps)
            w.y += 5f
            w.tableRow(heads, cols, header = true)
            list.forEachIndexed { i, r ->
                val m = r.metric
                val evo = if (r.stats.mean != null && r.previous.mean != null) Fmt.signedDiff(m, r.stats.mean - r.previous.mean) else "—"
                val mean = if (m.kind == Kind.TOTAL) Fmt.value(m, r.stats.mean) + "/j" else Fmt.value(m, r.stats.mean)
                w.tableRow(
                    listOf(m.label, mean, Fmt.value(m, r.stats.min), Fmt.value(m, r.stats.max), evo, r.stats.days.toString()),
                    cols, shaded = i % 2 == 1,
                )
            }
        }
        val sources = byCat.values.flatten().flatMap { it.sources }.map { Sources.label(it) }.toSortedSet()
        w.y += 6f
        w.paragraph("Sources : " + sources.joinToString(", "), Styles.small)
    }

    /** Classification d'une tension (seuils ESH 2023, mesure au cabinet). */
    fun bpClass(sys: Double, dia: Double): String = when {
        sys >= 180 || dia >= 110 -> "HTA grade 3"
        sys >= 160 || dia >= 100 -> "HTA grade 2"
        sys >= 140 || dia >= 90 -> "HTA grade 1"
        sys >= 130 || dia >= 85 -> "Normale haute"
        sys >= 120 || dia >= 80 -> "Normale"
        else -> "Optimale"
    }

    private fun bloodPressure(w: Writer, o: ReportOptions) {
        val sys = repo.samples(Metric.SYSTOLIC, o.from, o.to)
        val dia = repo.samples(Metric.DIASTOLIC, o.from, o.to).associateBy { it.time to it.source }
        val pulse = repo.samples(Metric.HR_SPOT, o.from, o.to).associateBy { it.time }
        val readings = sys.mapNotNull { s -> dia[s.time to s.source]?.let { Triple(s, it, pulse[s.time]) } }
        if (readings.isEmpty()) return
        w.section("Tension artérielle", keep = 90f)
        val ms = readings.map { it.first.value }.average()
        val md = readings.map { it.second.value }.average()
        val home = ms >= 135 || md >= 85
        w.paragraph(
            "${readings.size} mesures. Moyenne ${Fmt.num(ms, 0)}/${Fmt.num(md, 0)} mmHg. " +
                (if (home) "Moyenne au-dessus du seuil d'hypertension en automesure (135/85 mmHg)."
                else "Moyenne sous le seuil d'hypertension en automesure (135/85 mmHg)."),
            Styles.body,
        )
        val counts = readings.groupingBy { bpClass(it.first.value, it.second.value) }.eachCount()
        val order = listOf("Optimale", "Normale", "Normale haute", "HTA grade 1", "HTA grade 2", "HTA grade 3")
        w.paragraph("Répartition (seuils ESH) : " + order.filter { (counts[it] ?: 0) > 0 }.joinToString(" · ") { "$it ${counts[it]}" }, Styles.small)
        if (!o.bpReadings) return
        val cols = floatArrayOf(110f, 60f, 90f, 60f, 195f)
        w.y += 4f
        w.tableRow(listOf("Date", "Heure", "Tension (mmHg)", "Pouls", "Classe"), cols, header = true)
        val timeF = DateTimeFormatter.ofPattern("HH:mm")
        readings.sortedByDescending { it.first.time }.take(MAX_BP_ROWS).forEachIndexed { i, (s, d, p) ->
            val t = Instant.ofEpochMilli(s.time).atZone(zone)
            w.tableRow(
                listOf(Fmt.date(t.toLocalDate()), t.format(timeF), "${Fmt.num(s.value, 0)} / ${Fmt.num(d.value, 0)}",
                    p?.let { Fmt.num(it.value, 0) } ?: "—", bpClass(s.value, d.value)),
                cols, shaded = i % 2 == 1,
            )
        }
        if (readings.size > MAX_BP_ROWS) w.paragraph("… et ${readings.size - MAX_BP_ROWS} mesures plus anciennes (voir l'export CSV).", Styles.small)
    }

    private fun sleep(w: Writer, o: ReportOptions) {
        val ahi = repo.series(Metric.AHI, o.from, o.to).values
        val spo2 = repo.series(Metric.SPO2, o.from, o.to).values
        val total = repo.series(Metric.SLEEP_TOTAL, o.from, o.to).values
        if (ahi.isEmpty() && total.isEmpty()) return
        w.section("Sommeil et respiration nocturne")
        if (total.isNotEmpty()) {
            val short = total.count { it < 6 * 60 }
            w.paragraph("${total.size} nuits enregistrées, durée moyenne ${Fmt.duration(total.average())} ; $short nuits de moins de 6 h.", Styles.body)
        }
        if (ahi.isNotEmpty()) {
            val mild = ahi.count { it >= 5 && it < 15 }
            val moderate = ahi.count { it >= 15 && it < 30 }
            val severe = ahi.count { it >= 30 }
            w.paragraph(
                "Index d'apnées-hypopnées (IAH) : moyenne ${Fmt.num(ahi.average(), 1)}/h, maximum ${Fmt.num(ahi.max(), 1)}/h. " +
                    "Nuits normales (< 5) : ${ahi.size - mild - moderate - severe} · légères (5-15) : $mild · modérées (15-30) : $moderate · sévères (≥ 30) : $severe.",
                Styles.body,
            )
            w.paragraph("Mesure de dépistage (appareil grand public), à confirmer par un examen du sommeil.", Styles.small)
        }
        if (spo2.isNotEmpty()) {
            w.paragraph("SpO₂ : moyenne ${Fmt.num(spo2.average(), 1)} %, minimum ${Fmt.num(spo2.min(), 1)} %.", Styles.body)
        }
    }

    private fun charts(w: Writer, o: ReportOptions) {
        val wanted = listOf(
            Metric.WEIGHT, Metric.FAT_RATIO, Metric.SYSTOLIC, Metric.HR_RESTING, Metric.HRV, Metric.SPO2,
            Metric.SLEEP_TOTAL, Metric.SLEEP_SCORE, Metric.AHI, Metric.RESP_RATE, Metric.BODY_TEMP, Metric.GLUCOSE,
            Metric.STEPS, Metric.ACTIVE_MIN, Metric.PWV, Metric.VO2MAX,
        ).filter { it.category in o.categories }
        val data = wanted.mapNotNull { m ->
            val s = repo.series(m, o.from, o.to)
            if (s.size < 2) null else m to s
        }
        if (data.isEmpty()) return
        w.section("Évolution", keep = 140f)
        val gap = 16f
        val cw = (Writer.W - 2 * Writer.M - gap) / 2
        val ch = 120f
        data.chunked(2).forEach { pair ->
            w.ensure(ch + 10f)
            pair.forEachIndexed { i, (m, s) ->
                val rect = RectF(Writer.M + i * (cw + gap), w.y, Writer.M + i * (cw + gap) + cw, w.y + ch)
                val second = if (m == Metric.SYSTOLIC) repo.series(Metric.DIASTOLIC, o.from, o.to) else null
                chart(w.canvas, rect, m, s, second, o.from, o.to)
            }
            w.y += ch + 12f
        }
    }

    private fun chart(c: Canvas, r: RectF, m: Metric, s: Map<LocalDate, Double>, second: Map<LocalDate, Double>?, from: LocalDate, to: LocalDate) {
        val title = if (m == Metric.SYSTOLIC) "Tension artérielle (mmHg)" else m.label + if (m.unit.isNotEmpty()) " (${m.unit})" else ""
        c.drawText(title, r.left, r.top + 10f, Styles.label)
        val plot = RectF(r.left + 30f, r.top + 20f, r.right - 4f, r.bottom - 14f)
        val all = s.values.map { m.display(it) } + (second?.values?.map { m.display(it) } ?: emptyList())
        var lo = all.min()
        var hi = all.max()
        if (hi - lo < 1e-6) { lo -= 1; hi += 1 }
        val pad = (hi - lo) * 0.12
        lo -= pad; hi += pad
        val step = niceStep((hi - lo) / 3)
        lo = floor(lo / step) * step
        hi = ceil(hi / step) * step
        val days = max(1L, ChronoUnit.DAYS.between(from, to))
        fun x(d: LocalDate) = plot.left + plot.width() * ChronoUnit.DAYS.between(from, d) / days.toFloat()
        fun y(v: Double) = (plot.bottom - plot.height() * ((v - lo) / (hi - lo))).toFloat()
        // Grille
        var g = lo
        while (g <= hi + step / 2) {
            c.drawLine(plot.left, y(g), plot.right, y(g), Styles.grid)
            c.drawText(Fmt.num(g, if (step < 1) 1 else 0), plot.left - 4f, y(g) + 3f, Styles.axisRight)
            g += step
        }
        c.drawText(Fmt.dayShort(from), plot.left, r.bottom - 2f, Styles.axis)
        c.drawText(Fmt.dayShort(to), plot.right, r.bottom - 2f, Styles.axisRight)
        fun line(series: Map<LocalDate, Double>, color: Int) {
            val stroke = Styles.stroke(color, 1.4f)
            val dot = Styles.fill(color)
            val path = Path()
            var first = true
            var prev: LocalDate? = null
            series.toSortedMap().forEach { (d, v) ->
                val px = x(d); val py = y(m.display(v))
                // Pas de ligne au-dessus d'un trou de plus de 7 jours
                if (first || (prev != null && ChronoUnit.DAYS.between(prev, d) > 7)) path.moveTo(px, py) else path.lineTo(px, py)
                first = false
                prev = d
                if (series.size <= 62) c.drawCircle(px, py, 1.6f, dot)
            }
            c.drawPath(path, stroke)
        }
        line(s, Styles.ACCENT)
        second?.let { line(it, Styles.SECOND) }
    }

    private fun niceStep(raw: Double): Double {
        val exp = floor(kotlin.math.log10(abs(raw).coerceAtLeast(1e-9)))
        val base = Math.pow(10.0, exp)
        val f = raw / base
        return base * when { f <= 1 -> 1.0; f <= 2 -> 2.0; f <= 2.5 -> 2.5; f <= 5 -> 5.0; else -> 10.0 }
    }

    /** Mise en page : pages A4, curseur vertical, pied de page. */
    private class Writer(private val doc: PdfDocument) {
        companion object {
            const val W = 595f
            const val H = 842f
            const val M = 40f
            const val BOTTOM = H - 46f
        }
        private var page: PdfDocument.Page? = null
        private var number = 0
        var y = M
        val canvas: Canvas get() = (page ?: newPage()).canvas

        private fun newPage(): PdfDocument.Page {
            page?.let { finishPage(it) }
            number++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), number).create())
            page = p
            y = M
            return p
        }

        private fun finishPage(p: PdfDocument.Page) {
            val c = p.canvas
            c.drawLine(M, H - 32f, W - M, H - 32f, Styles.grid)
            c.drawText("Moni-vie · rapport de santé", M, H - 20f, Styles.small)
            c.drawText("Page $number", W - M, H - 20f, Styles.smallRight)
            doc.finishPage(p)
        }

        fun ensure(h: Float) { if (page == null || y + h > BOTTOM) newPage() }
        fun space(h: Float) { y += h }

        /** Titre de section ; [keep] : place à garder dessous pour ne pas laisser le titre seul en bas de page. */
        fun section(title: String, keep: Float = 60f) {
            ensure(36f + keep)
            y += 16f
            canvas.drawText(title, M, y, Styles.h2)
            y += 6f
            canvas.drawLine(M, y, W - M, y, Styles.rule)
            y += 14f
        }

        /** Paragraphe avec retour à la ligne automatique. */
        fun paragraph(text: String, paint: Paint) {
            val maxW = W - 2 * M
            val lineH = paint.textSize * 1.4f
            text.split("\n").forEach { para ->
                var line = ""
                para.split(" ").forEach { word ->
                    val candidate = if (line.isEmpty()) word else "$line $word"
                    if (paint.measureText(candidate) > maxW && line.isNotEmpty()) {
                        ensure(lineH); canvas.drawText(line, M, y + paint.textSize, paint); y += lineH
                        line = word
                    } else line = candidate
                }
                if (line.isNotEmpty()) { ensure(lineH); canvas.drawText(line, M, y + paint.textSize, paint); y += lineH }
            }
            y += 3f
        }

        fun tableRow(cells: List<String>, widths: FloatArray, header: Boolean = false, shaded: Boolean = false) {
            val h = 15f
            ensure(h)
            val c = canvas
            if (header) c.drawRect(M, y, W - M, y + h, Styles.fill(Styles.HEADER_BG))
            else if (shaded) c.drawRect(M, y, W - M, y + h, Styles.fill(Styles.SHADE))
            var x = M + 4f
            cells.forEachIndexed { i, text ->
                val paint = if (header) Styles.tableHead else Styles.table
                val cw = widths[i] - 8f
                var t = text
                while (paint.measureText(t) > cw && t.length > 2) t = t.dropLast(2) + "…"
                if (i == 0) c.drawText(t, x, y + 11f, paint)
                else c.drawText(t, x + cw, y + 11f, if (header) Styles.tableHeadRight else Styles.tableRight)
                x += widths[i]
            }
            y += h
        }

        fun finish() { page?.let { finishPage(it) }; page = null }
    }

    private object Styles {
        const val ACCENT = 0xFFD8343A.toInt()
        const val SECOND = 0xFF3B6FB6.toInt()
        const val HEADER_BG = 0xFFEDEFF2.toInt()
        const val SHADE = 0xFFF7F8FA.toInt()
        private const val TEXT = 0xFF16181D.toInt()
        private const val MUTED = 0xFF5F6670.toInt()

        private fun p(size: Float, color: Int = TEXT, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; textAlign = align
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val title = p(22f, bold = true)
        val subtitle = p(11f, MUTED)
        val h2 = p(14f, bold = true)
        val caps = p(8.5f, MUTED, bold = true).apply { letterSpacing = 0.08f }
        val label = p(9f, MUTED, bold = true)
        val body = p(9.5f)
        val small = p(8f, MUTED)
        val smallRight = p(8f, MUTED, align = Paint.Align.RIGHT)
        val table = p(8.6f)
        val tableRight = p(8.6f, align = Paint.Align.RIGHT)
        val tableHead = p(8f, MUTED, bold = true)
        val tableHeadRight = p(8f, MUTED, bold = true, align = Paint.Align.RIGHT)
        val axis = p(7f, MUTED)
        val axisRight = p(7f, MUTED, align = Paint.Align.RIGHT)
        val grid = Paint().apply { color = 0xFFE2E5EA.toInt(); strokeWidth = 0.6f }
        val rule = Paint().apply { color = ACCENT; strokeWidth = 1.2f }
        fun fill(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c; style = Paint.Style.FILL }
        fun stroke(c: Int, wd: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = c; style = Paint.Style.STROKE; strokeWidth = wd; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
        }
        @Suppress("unused") val white = Color.WHITE
    }

    // ================================================================== CSV

    /**
     * Export complet : une ligne par valeur journalière (toutes sources) et par mesure ponctuelle.
     * Séparateur « ; » et virgule décimale, pour s'ouvrir directement dans un tableur français.
     */
    fun csv(): File {
        val file = File(exportDir(), "Moni-vie-donnees-${LocalDate.now()}.csv")
        val timeF = DateTimeFormatter.ofPattern("HH:mm")
        file.bufferedWriter().use { out ->
            out.write("﻿") // BOM : accents corrects dans Excel
            out.write("type;date;heure;mesure;valeur;unite;source\n")
            repo.db.allDaily { d ->
                out.write("jour;${d.day};;${csvText(d.metric.label)};${csvNum(d.metric, d.value)};${d.metric.unit};${csvText(sourceName(d.source))}\n")
            }
            repo.db.allSamples { s: Sample ->
                val t = Instant.ofEpochMilli(s.time).atZone(zone)
                out.write("mesure;${t.toLocalDate()};${t.format(timeF)};${csvText(s.metric.label)};${csvNum(s.metric, s.value)};${s.metric.unit};${csvText(sourceName(s.source))}\n")
            }
        }
        return file
    }

    private fun sourceName(s: String) = if (s.startsWith(Sources.HEALTH_CONNECT + ":")) "Health Connect (${s.substringAfter(':')})" else Sources.label(s)
    private fun csvNum(m: Metric, v: Double) = Fmt.num(m.display(v), min(m.decimals + 1, 3)).replace(" ", "")
    private fun csvText(s: String) = if (s.contains(';') || s.contains('"')) "\"" + s.replace("\"", "\"\"") + "\"" else s

    companion object {
        const val MAX_BP_ROWS = 60
    }
}
