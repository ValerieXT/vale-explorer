package com.vale.explorer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Lapisan progres: lembar besar saat dibuka, gelembung kecil saat dikecilkan. */
@Composable
fun BoxScope.TaskLayer() {
    val tasks = Tasks.list
    val last = remember { mutableStateOf<FileTask?>(null) }
    val main = tasks.firstOrNull { it.status == TaskStatus.RUNNING } ?: tasks.firstOrNull()
    if (main != null) last.value = main
    val show = tasks.isNotEmpty()
    BackHandler(enabled = show && Tasks.expanded) { Tasks.expanded = false }

    AnimatedVisibility(
        show && Tasks.expanded,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(navSpring) { it } + fadeIn(tween(180)),
        exit = slideOutVertically(navSpring) { it } + fadeOut(tween(160)),
    ) { last.value?.let { TaskSheet(it, tasks.filter { o -> o !== it }) } }

    AnimatedVisibility(
        show && !Tasks.expanded,
        modifier = Modifier.align(Alignment.BottomStart).windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 20.dp, bottom = 20.dp),
        // Gelembung "jatuh" dari lembar: membesar dengan sedikit pantulan.
        enter = scaleIn(spring(dampingRatio = 0.62f, stiffness = 420f), initialScale = 0.3f) + fadeIn(tween(120)),
        exit = scaleOut(tween(160), targetScale = 0.4f) + fadeOut(tween(120)),
    ) { last.value?.let { TaskBubble(it, tasks.count { t -> t.status == TaskStatus.RUNNING }) } }
}

@Composable
private fun TaskSheet(t: FileTask, others: List<FileTask>) {
    val p = pal
    Column(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(10.dp)
            .swipeDown { Tasks.expanded = false }
            .shadow(28.dp, RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .background(p.surface)
            .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(top = 6.dp)) {
                Text(
                    when (t.status) { TaskStatus.DONE -> t.kind.done; TaskStatus.FAILED -> "Gagal"; TaskStatus.CANCELLED -> "Dibatalkan"; else -> t.title },
                    fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.ink,
                )
                t.target?.let { Text("ke $it", fontSize = 13.sp, color = p.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            IconBtn(Icons.Rounded.KeyboardArrowDown, "Kecilkan") { Tasks.expanded = false }
        }
        Column(Modifier.padding(end = 8.dp)) {
            TransferArt(t, Modifier.fillMaxWidth().height(150.dp))

            val frac = t.fraction
            val shown by animateFloatAsState(frac ?: 0f, spring(dampingRatio = 1f, stiffness = 90f), label = "pct")
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    if (frac == null) "…" else "${(shown * 100).roundToInt()}%",
                    fontSize = 40.sp, fontWeight = FontWeight.Medium, letterSpacing = (-1).sp, color = p.ink,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
                Spacer(Modifier.width(10.dp))
                Text(detail(t), fontSize = 13.sp, color = p.ink2, modifier = Modifier.padding(bottom = 9.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            ProgressBar(frac, t.status == TaskStatus.RUNNING)
            Spacer(Modifier.height(8.dp))
            Text(
                t.error ?: t.current.ifEmpty { "Menyiapkan" }, fontSize = 12.sp,
                color = if (t.error != null) p.bad else p.ink3, fontFamily = if (t.error != null) null else FontFamily.Monospace,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )

            others.take(3).forEach { o ->
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(o.title, fontSize = 13.sp, color = p.ink2, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(o.fraction?.let { "${(it * 100).roundToInt()}%" } ?: "…", fontSize = 13.sp, color = p.ink3, style = TextStyle(fontFeatureSettings = "tnum"))
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when (t.status) {
                    TaskStatus.RUNNING -> {
                        Btn("Batal", Modifier.weight(1f), primary = false) { Tasks.cancel(t) }
                        Btn("Kecilkan", Modifier.weight(1f)) { Tasks.expanded = false }
                    }
                    else -> Btn("Tutup", Modifier.weight(1f), primary = t.status != TaskStatus.DONE) { Tasks.dismiss(t) }
                }
            }
        }
    }
}

private fun detail(t: FileTask): String {
    if (t.status == TaskStatus.DONE) return "${t.count} item"
    val parts = mutableListOf<String>()
    if (t.total > 0) parts += "${Fs.size(t.done)} dari ${Fs.size(t.total)}"
    else if (t.count > 1) parts += "${t.items} dari ${t.count} item"
    if (t.speed > 0) {
        parts += "${Fs.size(t.speed)}/dtk"
        if (t.total > 0) {
            val sec = ((t.total - t.done) / t.speed).coerceAtLeast(0)
            parts += "sisa " + if (sec >= 60) "${sec / 60} mnt ${sec % 60} dtk" else "$sec dtk"
        }
    }
    return parts.joinToString(" · ")
}

/** Batang progres dengan kilau yang bergerak selama tugas berjalan (penanda masih bekerja, bukan hiasan). */
@Composable
private fun ProgressBar(frac: Float?, running: Boolean) {
    val p = pal
    val inf = rememberInfiniteTransition(label = "bar")
    val sweep by inf.animateFloat(-0.4f, 1.4f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "sweep")
    val w by animateFloatAsState(frac ?: 0.35f, spring(dampingRatio = 1f, stiffness = 120f), label = "w")
    BoxWithConstraints(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.surface2)) {
        val full = maxWidth
        val start = if (frac == null) full * ((sweep + 0.4f) / 1.8f * 1.2f - 0.3f).coerceIn(-0.3f, 1f) else 0.dp
        Box(
            Modifier.padding(start = start.coerceAtLeast(0.dp)).width(full * w).fillMaxHeight().clip(RoundedCornerShape(3.dp))
                .background(p.accent)
                .then(
                    if (running) Modifier.background(
                        Brush.horizontalGradient(
                            0f to Color.Transparent, (sweep - 0.15f).coerceIn(0f, 1f) to Color.Transparent,
                            sweep.coerceIn(0f, 1f) to Color.White.copy(alpha = 0.35f),
                            (sweep + 0.15f).coerceIn(0f, 1f) to Color.Transparent, 1f to Color.Transparent,
                        )
                    ) else Modifier
                ),
        )
    }
}

@Composable
private fun TaskBubble(t: FileTask, running: Int) {
    val p = pal
    val inf = rememberInfiniteTransition(label = "bubble")
    val spin by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "spin")
    val frac = t.fraction
    val sweep by animateFloatAsState(frac ?: 0.28f, spring(dampingRatio = 1f, stiffness = 120f), label = "ring")
    Box(
        Modifier.size(64.dp).shadow(12.dp, CircleShape).clip(CircleShape).background(p.surface).press { Tasks.expanded = true },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(52.dp)) {
            val st = 4.dp.toPx()
            drawCircle(p.surface2, style = Stroke(st))
            val start = if (frac == null) spin - 90f else -90f
            drawArc(p.accent, start, 360f * sweep, false, style = Stroke(st, cap = StrokeCap.Round))
        }
        when (t.status) {
            TaskStatus.DONE -> Icon(Icons.Rounded.Check, "Selesai", tint = p.ok, modifier = Modifier.size(24.dp))
            TaskStatus.FAILED -> Icon(Icons.Rounded.ErrorOutline, "Gagal", tint = p.bad, modifier = Modifier.size(22.dp))
            else -> Text(
                frac?.let { "${(it * 100).roundToInt()}" } ?: "…", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.ink,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
        if (running > 1) Box(
            Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(p.accent),
            contentAlignment = Alignment.Center,
        ) { Text("$running", fontSize = 11.sp, color = p.onAccent, fontWeight = FontWeight.SemiBold) }
    }
}

// ---------------- ilustrasi ----------------

private enum class Node { FOLDER, BIN, BOX }

/**
 * Kartu dokumen terbang melengkung dari asal ke tujuan, tujuan terisi cairan bergelombang sesuai progres.
 * Pindah/hapus: wadah asal ikut surut. Selesai: tanda centang digambar dan percikan menyebar sekali.
 */
@Composable
fun TransferArt(t: FileTask, modifier: Modifier = Modifier) {
    val p = pal
    val dark = p == DarkPal
    val inf = rememberInfiniteTransition(label = "art")
    val flow by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "flow")
    val wave by inf.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(2100, easing = LinearEasing)), label = "wave")
    val running = t.status == TaskStatus.RUNNING
    val frac = t.fraction
    val level by animateFloatAsState(
        frac ?: (0.22f + 0.08f * sin(wave)), spring(dampingRatio = 1f, stiffness = 60f), label = "level",
    )
    val done by animateFloatAsState(if (t.status == TaskStatus.DONE) 1f else 0f, tween(800), label = "done")

    val (src, dst) = when (t.kind) {
        TaskKind.DELETE, TaskKind.TRASH -> Node.FOLDER to Node.BIN
        TaskKind.ZIP -> Node.FOLDER to Node.BOX
        TaskKind.UNZIP -> Node.BOX to Node.FOLDER
        else -> Node.FOLDER to Node.FOLDER
    }
    val drains = t.kind != TaskKind.COPY && t.kind != TaskKind.ZIP && t.kind != TaskKind.UNZIP
    val shell = if (dark) Color(0xFF2C2C31) else Color(0xFFEDEDF1)
    val edge = p.ink.copy(alpha = 0.14f)
    val card = if (dark) Color(0xFF45454C) else Color.White
    val liquid = if (t.kind == TaskKind.DELETE) p.bad else p.accent

    Canvas(modifier) {
        val w = size.width; val h = size.height
        val nw = min(w * 0.24f, 104.dp.toPx()); val nh = nw * 0.78f
        val s = Offset(w * 0.19f, h * 0.64f); val d = Offset(w * 0.81f, h * 0.64f)
        val a = Offset(s.x, s.y - nh * 0.42f); val b = Offset(d.x, d.y - nh * 0.42f)
        val c = Offset(w / 2f, h * -0.08f)

        // Jejak lengkung putus-putus yang "mengalir" ke arah tujuan.
        val trail = Path().apply { moveTo(a.x, a.y); quadraticTo(c.x, c.y, b.x, b.y) }
        val dash = 6.dp.toPx()
        drawPath(
            trail, liquid.copy(alpha = if (running) 0.35f else 0.15f),
            style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, dash * 1.6f), -flow * dash * 3.2f)),
        )

        node(src, s, nw, nh, shell, edge, liquid, if (drains) 1f - level else 0.85f, wave, 0.55f)
        val pop = 1f + 0.08f * sin(done * PI.toFloat())
        scaleAround(d, pop) { node(dst, d, nw, nh, shell, edge, liquid, level, wave + 1.3f, 1f) }

        if (running) for (i in 0 until 4) {
            val ph = (flow + i / 4f) % 1f
            val pt = bez(a, c, b, ph)
            val tg = bezT(a, c, b, ph)
            val vis = sin(ph * PI).toFloat()
            var sc = 0.8f + 0.35f * vis
            if (dst == Node.BIN && ph > 0.8f) sc *= 1f - (ph - 0.8f) * 4f // tersedot ke tempat sampah
            val ang = Math.toDegrees(atan2(tg.y, tg.x).toDouble()).toFloat() * 0.35f
            paper(pt, nw * 0.34f * sc, nw * 0.42f * sc, ang, card, edge, p.ink, vis.coerceIn(0f, 1f))
        }

        if (done > 0f) {
            // Percikan sekali di sekitar tujuan.
            repeat(10) { k ->
                val th = k / 10f * 2 * PI.toFloat() + 0.3f
                val r = nw * (0.45f + 0.55f * done)
                drawCircle(liquid.copy(alpha = (1f - done) * 0.9f), 3.dp.toPx() * (1f - done * 0.5f), Offset(d.x + cos(th) * r, d.y - nh * 0.1f + sin(th) * r))
            }
            val cr = nw * 0.2f
            val cc = Offset(d.x, d.y - nh * 0.05f)
            drawCircle(p.ok, cr * min(1f, done * 1.6f), cc)
            val check = Path().apply {
                moveTo(cc.x - cr * 0.45f, cc.y + cr * 0.02f); lineTo(cc.x - cr * 0.1f, cc.y + cr * 0.36f); lineTo(cc.x + cr * 0.5f, cc.y - cr * 0.32f)
            }
            // Centang "tergambar" dari kiri ke kanan.
            val m = android.graphics.PathMeasure(check.asAndroidPath(), false)
            val seg = android.graphics.Path(); m.getSegment(0f, m.length * ((done - 0.35f) / 0.65f).coerceIn(0f, 1f), seg, true)
            drawPath(seg.asComposePath(), Color.White, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

private fun bez(a: Offset, c: Offset, b: Offset, t: Float): Offset {
    val u = 1 - t
    return Offset(u * u * a.x + 2 * u * t * c.x + t * t * b.x, u * u * a.y + 2 * u * t * c.y + t * t * b.y)
}

private fun bezT(a: Offset, c: Offset, b: Offset, t: Float) =
    Offset(2 * (1 - t) * (c.x - a.x) + 2 * t * (b.x - c.x), 2 * (1 - t) * (c.y - a.y) + 2 * t * (b.y - c.y))

private inline fun DrawScope.scaleAround(o: Offset, s: Float, block: DrawScope.() -> Unit) = scale(s, o, block)

/** Wadah (map, tempat sampah, atau kotak arsip) dengan cairan bergelombang setinggi [fill]. */
private fun DrawScope.node(kind: Node, c: Offset, w: Float, h: Float, shell: Color, edge: Color, liquid: Color, fill: Float, phase: Float, liquidAlpha: Float) {
    val body: Path
    val left = c.x - w / 2; val top = c.y - h / 2; val r = w * 0.12f
    when (kind) {
        Node.FOLDER -> {
            val tab = Path().apply {
                addRoundRect(RoundRect(Rect(left, top - h * 0.12f, left + w * 0.42f, top + h * 0.2f), CornerRadius(r * 0.8f)))
            }
            drawPath(tab, shell); drawPath(tab, edge, style = Stroke(1.dp.toPx()))
            body = Path().apply { addRoundRect(RoundRect(Rect(left, top, left + w, top + h), CornerRadius(r))) }
        }
        Node.BIN -> {
            body = Path().apply {
                moveTo(left + w * 0.1f, top + h * 0.08f); lineTo(left + w * 0.9f, top + h * 0.08f)
                lineTo(left + w * 0.8f, top + h); lineTo(left + w * 0.2f, top + h); close()
            }
            val lid = RoundRect(Rect(left, top - h * 0.1f, left + w, top + h * 0.02f), CornerRadius(r * 0.6f))
            drawPath(Path().apply { addRoundRect(lid) }, shell)
            drawPath(Path().apply { addRoundRect(lid) }, edge, style = Stroke(1.dp.toPx()))
            drawLine(edge, Offset(c.x - w * 0.1f, top - h * 0.18f), Offset(c.x + w * 0.1f, top - h * 0.18f), 3.dp.toPx(), StrokeCap.Round)
        }
        Node.BOX -> body = Path().apply { addRoundRect(RoundRect(Rect(left, top, left + w, top + h), CornerRadius(r))) }
    }
    drawPath(body, shell)
    clipPath(body) {
        val y0 = top + h - h * fill.coerceIn(0f, 1f)
        val amp = h * 0.045f
        for (layer in 0..1) {
            val wp = Path().apply {
                moveTo(left - 4, top + h + 4)
                var x = left - 4
                while (x <= left + w + 4) {
                    lineTo(x, y0 + sin((x - left) / w * 2 * PI.toFloat() * 1.2f + phase + layer * 2.2f) * amp * (1 - layer * 0.35f))
                    x += 3f
                }
                lineTo(left + w + 4, top + h + 4); close()
            }
            drawPath(wp, liquid.copy(alpha = liquidAlpha * if (layer == 0) 0.45f else 0.9f))
        }
    }
    if (kind == Node.BOX) {
        // Ritsleting di tengah kotak arsip.
        var y = top + h * 0.12f
        while (y < top + h * 0.9f) {
            drawLine(edge.copy(alpha = 0.5f), Offset(c.x - w * 0.05f, y), Offset(c.x + w * 0.05f, y), 2.dp.toPx(), StrokeCap.Round); y += h * 0.11f
        }
    }
    drawPath(body, edge, style = Stroke(1.dp.toPx()))
}

/** Kartu dokumen kecil: sudut terlipat dan dua garis teks. */
private fun DrawScope.paper(o: Offset, w: Float, h: Float, deg: Float, fill: Color, edge: Color, ink: Color, alpha: Float) {
    rotate(deg, o) {
        val r = Rect(o.x - w / 2, o.y - h / 2, o.x + w / 2, o.y + h / 2)
        drawRoundRect(Color.Black.copy(alpha = 0.10f * alpha), r.topLeft + Offset(0f, h * 0.08f), r.size, CornerRadius(w * 0.12f))
        drawRoundRect(fill.copy(alpha = alpha), r.topLeft, r.size, CornerRadius(w * 0.12f))
        drawRoundRect(edge.copy(alpha = edge.alpha * alpha), r.topLeft, r.size, CornerRadius(w * 0.12f), style = Stroke(1.dp.toPx()))
        val fold = w * 0.28f
        drawPath(Path().apply { moveTo(r.right - fold, r.top); lineTo(r.right, r.top + fold); lineTo(r.right - fold, r.top + fold); close() }, edge.copy(alpha = 0.35f * alpha))
        for (k in 0..2) {
            val y = r.top + h * (0.42f + k * 0.17f)
            drawLine(ink.copy(alpha = 0.18f * alpha), Offset(r.left + w * 0.18f, y), Offset(r.right - w * (if (k == 2) 0.4f else 0.18f), y), 1.5.dp.toPx(), StrokeCap.Round)
        }
    }
}

