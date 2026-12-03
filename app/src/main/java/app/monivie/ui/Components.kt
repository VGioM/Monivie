package app.monivie.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.monivie.data.Bucket
import app.monivie.data.Category
import app.monivie.data.Fmt
import app.monivie.data.Kind
import app.monivie.data.Metric
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

fun Category.icon(): ImageVector = when (this) {
    Category.SLEEP -> Icons.Default.Bedtime
    Category.HEART -> Icons.Default.Favorite
    Category.BODY -> Icons.Default.MonitorWeight
    Category.VITALS -> Icons.Default.Air
    Category.ACTIVITY -> Icons.AutoMirrored.Filled.DirectionsWalk
    Category.NUTRITION -> Icons.Default.Restaurant
}

@Composable
fun MvCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Palette.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(c.card)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        content = content,
    )
}

@Composable
fun CardHeader(category: Category, title: String = category.label, trailing: String? = null) {
    val c = Palette.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Icon(category.icon(), null, tint = c.category(category), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.8.sp),
        color = Palette.colors.textSecondary, modifier = modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** Anneau de score sur 100. */
@Composable
fun ScoreRing(value: Int?, label: String, color: Color, modifier: Modifier = Modifier, hint: String? = null, onClick: () -> Unit) {
    val c = Palette.colors
    val target = (value ?: 0) / 100f
    val sweep by animateFloatAsState(target, tween(700), label = "ring")
    Column(modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(92.dp)) {
                val stroke = 9.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(color.copy(alpha = 0.18f), -90f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                if (value != null) drawArc(color, -90f, 360f * sweep, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Text(value?.toString() ?: "—", style = MaterialTheme.typography.headlineSmall, color = c.text)
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = c.text)
        // Score impossible : on dit ce qui manque, sur deux lignes au plus
        if (value == null && hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = c.textSecondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

/** Petite case de mesure : libellé, valeur, précision (date, écart…). */
@Composable
fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    noteColor: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = Palette.colors
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(c.field.copy(alpha = if (c.isDark) 0.55f else 0.6f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.titleLarge, color = c.text, maxLines = 1)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = noteColor ?: c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Grille de cases, 2 par ligne. */
@Composable
fun TileGrid(tiles: List<@Composable (Modifier) -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { it(Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Couleur d'un écart : vert s'il va dans le bon sens, rouge sinon, neutre si la mesure n'a pas de « bon » sens. */
@Composable
fun deltaColor(metric: Metric, diff: Double?, reference: Double? = null): Color {
    val c = Palette.colors
    if (diff == null || metric.better == 0 || !meaningful(metric, diff, reference)) return c.textSecondary
    return if ((diff > 0) == (metric.better > 0)) c.good else c.bad
}

/**
 * Un écart mérite d'être signalé (couleur, flèche) s'il ne s'arrondit pas à zéro et,
 * quand on connaît la valeur de référence, s'il dépasse 2 % de celle-ci.
 */
fun meaningful(metric: Metric, diff: Double, reference: Double? = null): Boolean {
    if (Fmt.value(metric, kotlin.math.abs(diff), false).none { it in '1'..'9' }) return false
    if (reference != null && reference != 0.0 && kotlin.math.abs(diff / reference) < 0.02) return false
    return true
}

@Composable
fun DeltaText(metric: Metric, now: Double?, before: Double?, suffix: String = "") {
    if (now == null || before == null) return
    val diff = now - before
    val col = deltaColor(metric, diff, before)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (Fmt.value(metric, kotlin.math.abs(diff), false).any { it in '1'..'9' }) {
            Icon(if (diff > 0) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward, null, tint = col, modifier = Modifier.size(14.dp))
        }
        Text(Fmt.signedDiff(metric, diff) + suffix, style = MaterialTheme.typography.bodySmall, color = col)
    }
}

/** Sélecteur de période (puces). */
@Composable
fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = Palette.colors
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(c.field).padding(3.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { o ->
            val sel = o == selected
            Box(
                Modifier.clip(RoundedCornerShape(10.dp))
                    .background(if (sel) c.card else Color.Transparent)
                    .clickable { onSelect(o) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(label(o), style = MaterialTheme.typography.labelLarge, color = if (sel) c.text else c.textSecondary)
            }
        }
    }
}

/** Mini courbe sans axes. */
@Composable
fun Sparkline(values: List<Double?>, color: Color, modifier: Modifier = Modifier) {
    val pts = values.withIndex().filter { it.value != null }
    if (pts.size < 2) return
    Canvas(modifier) {
        var lo = pts.minOf { it.value!! }
        var hi = pts.maxOf { it.value!! }
        val mid = (hi + lo) / 2
        val minSpan = maxOf(kotlin.math.abs(mid) * 0.10, 1e-3)
        if (hi - lo < minSpan) { lo = mid - minSpan / 2; hi = mid + minSpan / 2 }
        val span = hi - lo
        val n = max(1, values.size - 1)
        val path = Path()
        pts.forEachIndexed { i, p ->
            val x = size.width * p.index / n
            val y = (size.height - size.height * ((p.value!! - lo) / span)).toFloat().coerceIn(2f, size.height - 2f)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/**
 * Graphique de période : barres (cumuls) ou courbe à points (moyennes), avec la moyenne en pointillés.
 * [second] : seconde série (diastolique sous la systolique). Toucher une barre affiche sa valeur.
 */
@Composable
fun PeriodChart(
    metric: Metric,
    buckets: List<Bucket>,
    color: Color,
    modifier: Modifier = Modifier,
    second: List<Bucket>? = null,
    secondColor: Color = color.copy(alpha = 0.55f),
    selected: Int?,
    onSelect: (Int?) -> Unit,
) {
    val c = Palette.colors
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 10.sp, color = c.textSecondary)
    val values = (buckets.mapNotNull { it.value } + (second?.mapNotNull { it.value } ?: emptyList())).map { metric.display(it) }
    val bars = metric.kind == Kind.TOTAL
    Canvas(
        modifier.pointerInput(buckets) {
            detectTapGestures { pos ->
                val left = 36.dp.toPx()
                val w = size.width - left
                val i = ((pos.x - left) / (w / buckets.size)).toInt()
                onSelect(if (i in buckets.indices && buckets[i].value != null) (if (selected == i) null else i) else null)
            }
        },
    ) {
        val left = 36.dp.toPx()
        val bottom = size.height - 18.dp.toPx()
        val top = 8.dp.toPx()
        val w = size.width - left
        if (values.isEmpty()) {
            val t = measurer.measure("Aucune donnée sur cette période", labelStyle.copy(fontSize = 13.sp))
            drawText(t, topLeft = Offset((size.width - t.size.width) / 2, (size.height - t.size.height) / 2))
            return@Canvas
        }
        var lo = if (bars) 0.0 else values.min()
        var hi = values.max()
        // Écart minimal affiché : ±5 % autour de la moyenne (évite d'exagérer de toutes petites variations)
        if (!bars) {
            val mid = (hi + lo) / 2
            val minSpan = maxOf(kotlin.math.abs(mid) * 0.10, 1e-3)
            if (hi - lo < minSpan) { lo = mid - minSpan / 2; hi = mid + minSpan / 2 }
        }
        if (hi - lo < 1e-6) { lo -= 1; hi += 1 }
        if (!bars) { val pad = (hi - lo) * 0.15; lo -= pad; hi += pad }
        val step = niceStep((hi - lo) / 3)
        lo = if (bars) 0.0 else floor(lo / step) * step
        hi = ceil(hi / step) * step
        fun y(v: Double) = (bottom - (bottom - top) * ((v - lo) / (hi - lo))).toFloat()
        // Grille et graduations
        var g = lo
        while (g <= hi + step / 2) {
            drawLine(c.separator, Offset(left, y(g)), Offset(size.width, y(g)), 1f)
            val t = measurer.measure(axisLabel(metric, g, step), labelStyle)
            drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), y(g) - t.size.height / 2))
            g += step
        }
        val slot = w / buckets.size
        // Étiquettes de l'axe horizontal : au plus ~8
        val every = max(1, ceil(buckets.size / 8.0).toInt())
        buckets.forEachIndexed { i, b ->
            if (i % every == 0 || buckets.size <= 12) {
                val t = measurer.measure(b.label, labelStyle)
                drawText(t, topLeft = Offset(left + slot * i + (slot - t.size.width) / 2, bottom + 4.dp.toPx()))
            }
        }
        fun series(list: List<Bucket>, col: Color) {
            if (bars) {
                val bw = (slot * 0.62f).coerceAtMost(28.dp.toPx())
                list.forEachIndexed { i, b ->
                    val v = b.value ?: return@forEachIndexed
                    val x = left + slot * i + (slot - bw) / 2
                    val alpha = if (selected == null || selected == i) 1f else 0.4f
                    drawRoundRect(col.copy(alpha = alpha), Offset(x, y(metric.display(v))), Size(bw, bottom - y(metric.display(v))), CornerRadius(4.dp.toPx()))
                }
            } else {
                val path = Path()
                var started = false
                var lastIndex = -10
                list.forEachIndexed { i, b ->
                    val v = b.value ?: return@forEachIndexed
                    val x = left + slot * i + slot / 2
                    val yy = y(metric.display(v))
                    // On ne relie pas deux points séparés par plus de 7 cases vides
                    if (!started || i - lastIndex > 7) path.moveTo(x, yy) else path.lineTo(x, yy)
                    started = true
                    lastIndex = i
                }
                drawPath(path, col, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                list.forEachIndexed { i, b ->
                    val v = b.value ?: return@forEachIndexed
                    val x = left + slot * i + slot / 2
                    val r = if (selected == i) 6.dp.toPx() else if (list.size > 40) 2.dp.toPx() else 3.5.dp.toPx()
                    drawCircle(col, r, Offset(x, y(metric.display(v))))
                }
            }
        }
        second?.let { series(it, secondColor) }
        series(buckets, color)
        // Moyenne
        val mean = buckets.mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.average()
        if (mean != null && buckets.count { it.value != null } > 1) {
            drawLine(c.textSecondary.copy(alpha = 0.8f), Offset(left, y(metric.display(mean))), Offset(size.width, y(metric.display(mean))),
                1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        }
        // Valeur sélectionnée
        if (selected != null && selected in buckets.indices) {
            val b = buckets[selected]
            val v = b.value
            if (v != null) {
                val text = b.label + " · " + Fmt.value(metric, v) + (second?.getOrNull(selected)?.value?.let { " / " + Fmt.value(metric, it, false) } ?: "")
                val t = measurer.measure(text, TextStyle(fontSize = 12.sp, color = c.text, fontWeight = FontWeight.SemiBold))
                val x = (left + slot * selected + slot / 2 - t.size.width / 2).coerceIn(left, size.width - t.size.width - 8)
                drawRoundRect(c.field, Offset(x - 6, 0f), Size(t.size.width + 12f, t.size.height + 6f), CornerRadius(8f))
                drawText(t, topLeft = Offset(x, 3f))
            }
        }
    }
}

/** Graduation : heures en « 7 h 30 », sinon autant de décimales que le pas en demande. */
private fun axisLabel(metric: Metric, v: Double, step: Double): String {
    if (metric.unit == "h") return Fmt.duration(v * 60).replace(" h 00", " h")
    val decimals = when { step >= 1 -> 0; step >= 0.1 -> 1; else -> 2 }
    return Fmt.num(v, decimals)
}

private fun niceStep(raw: Double): Double {
    val exp = floor(kotlin.math.log10(kotlin.math.abs(raw).coerceAtLeast(1e-9)))
    val base = Math.pow(10.0, exp)
    val f = raw / base
    return base * when { f <= 1 -> 1.0; f <= 2 -> 2.0; f <= 2.5 -> 2.5; f <= 5 -> 5.0; else -> 10.0 }
}

/** Ligne de réglage avec flèche. */
@Composable
fun SettingRow(title: String, subtitle: String? = null, icon: ImageVector? = null, iconTint: Color? = null, onClick: () -> Unit) {
    val c = Palette.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(34.dp).clip(CircleShape).background((iconTint ?: c.accent).copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = iconTint ?: c.accent, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textSecondary)
    }
}

/** Groupe de lignes sur fond de carte. */
@Composable
fun SettingGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.colors.card), content = content)
}

/** Barre des phases de sommeil. */
@Composable
fun SleepStagesBar(deep: Double?, rem: Double?, light: Double?, awake: Double?, modifier: Modifier = Modifier) {
    val c = Palette.colors
    val base = c.category(Category.SLEEP)
    val parts = listOf(
        Triple("Profond", deep ?: 0.0, base),
        Triple("Paradoxal", rem ?: 0.0, base.copy(alpha = 0.7f)),
        Triple("Léger", light ?: 0.0, base.copy(alpha = 0.4f)),
        Triple("Éveillé", awake ?: 0.0, c.textSecondary.copy(alpha = 0.5f)),
    ).filter { it.second > 0 }
    val total = parts.sumOf { it.second }
    if (total <= 0) return
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
            parts.forEach { (_, v, col) -> Box(Modifier.weight((v / total).toFloat().coerceAtLeast(0.01f)).height(10.dp).background(col)) }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            parts.forEach { (name, v, col) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(col))
                    Spacer(Modifier.width(4.dp))
                    Text("$name ${Fmt.duration(v)}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            }
        }
    }
}
