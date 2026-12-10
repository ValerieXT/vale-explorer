package com.vale.explorer

import android.os.Environment
import android.os.StatFs
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Hasil analisis penyimpanan internal. */
private class Report(
    val parts: List<Triple<String, Long, Long>>, // nama, total, terpakai
    val byCat: List<Pair<Cat?, Long>>,           // null = lainnya
    val used: Long,
    val large: List<FItem>, val recent: List<FItem>, val empty: List<FItem>,
    val folders: List<FItem>, val dupes: List<List<FItem>>,
)

private object Analyzer {
    suspend fun run(s: AppState, step: (String) -> Unit): Report = withContext(Dispatchers.IO) {
        step("Membaca partisi")
        val parts = s.vols.map { Triple(it.name, it.total, it.total - it.free) } +
            listOfNotNull(runCatching { StatFs(Environment.getRootDirectory().path).let { Triple("Sistem", it.totalBytes, it.totalBytes - it.availableBytes) } }.getOrNull())

        step("Mengindeks semua file")
        val ix = Catalog.get(force = true)
        val files = ix.files

        step("Mengelompokkan per jenis")
        val sums = HashMap<Cat?, Long>()
        files.forEach { f -> val c = Catalog.catOf(f); sums[c] = (sums[c] ?: 0) + f.size }
        val used = s.vols.firstOrNull()?.let { it.total - it.free } ?: files.sumOf { it.size }
        sums[null] = (used - sums.filterKeys { it != null }.values.sum()).coerceAtLeast(0)

        step("Mencari file besar dan terbaru")
        val large = files.filter { it.size >= Catalog.LARGE_MIN }.sortedByDescending { it.size }.take(200)
        val week = System.currentTimeMillis() - 7L * 86_400_000
        val recent = files.filter { it.modified >= week }.sortedByDescending { it.modified }.take(300)

        step("Mengukur folder")
        val home = Fs.home
        val folderSize = HashMap<String, Long>()
        files.forEach { f ->
            val top = f.path.removePrefix("$home/").substringBefore('/', "")
            if (top.isNotEmpty()) folderSize[top] = (folderSize[top] ?: 0) + f.size
        }
        val folders = folderSize.entries.sortedByDescending { it.value }.take(20).map { (n, sz) -> FItem(n, "$home/$n", true, sz, 0) }

        step("Mencari file duplikat")
        val dupes = files.filter { it.size >= 16 * 1024 }.groupBy { it.size }.values.filter { it.size > 1 }
            .flatMap { g -> g.groupBy { hash(it.path, quick = true) }.filterKeys { it != null }.values.filter { it.size > 1 } }
            .flatMap { g -> if (g.first().size > 256L shl 20) listOf(g) else g.groupBy { hash(it.path, quick = false) }.filterKeys { it != null }.values.filter { it.size > 1 } }
            .map { g -> g.sortedBy { it.modified } }
            .sortedByDescending { it.first().size * (it.size - 1) }

        Report(parts, sums.entries.sortedByDescending { it.value }.map { it.key to it.value }, used, large, recent, ix.emptyDirs, folders, dupes)
    }

    /** MD5 isi file. Cepat = 64 KB awal + 64 KB akhir, cukup untuk menyaring sebelum hash penuh. */
    private fun hash(path: String, quick: Boolean): String? = runCatching {
        val md = MessageDigest.getInstance("MD5")
        RandomAccessFile(File(path), "r").use { r ->
            val buf = ByteArray(64 * 1024)
            if (quick) {
                md.update(buf, 0, r.read(buf).coerceAtLeast(0))
                if (r.length() > buf.size) { r.seek(r.length() - buf.size); md.update(buf, 0, r.read(buf).coerceAtLeast(0)) }
            } else while (true) { val n = r.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}

private class Detail(val title: String, val items: List<FItem> = emptyList(), val groups: List<List<FItem>> = emptyList(), val folders: Boolean = false)

@Composable
fun AnalysisScreen(s: AppState) {
    val p = pal
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<Report?>(null) }
    var step by remember { mutableStateOf("Menyiapkan") }
    var run by remember { mutableStateOf(0) }
    var detail by remember { mutableStateOf<Detail?>(null) }
    LaunchedEffect(run) {
        report = null; detail = null
        val t0 = System.currentTimeMillis()
        val r = Analyzer.run(s) { m -> scope.launch { step = m } }
        kotlinx.coroutines.delay((2000 - (System.currentTimeMillis() - t0)).coerceAtLeast(0))
        report = r
    }
    SubScreen(detail?.title ?: "Analisis penyimpanan", { if (detail != null) detail = null else s.analysisOpen = false }) {
        val r = report
        if (r == null) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(40.dp))
            Radar(p.accent)
            Text("Menganalisis penyimpanan", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.padding(top = 28.dp))
            AnimatedContent(step, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "step") {
                Text(it, fontSize = 14.sp, color = p.ink3, modifier = Modifier.padding(top = 6.dp))
            }
        } else AnimatedContent(
            detail,
            transitionSpec = {
                val fwd = targetState != null
                (slideInHorizontally(navSpring) { w -> if (fwd) w / 3 else -w / 3 } + fadeIn(tween(200))) togetherWith
                    (slideOutHorizontally(navSpring) { w -> if (fwd) -w / 4 else w / 4 } + fadeOut(tween(140)))
            },
            label = "detail",
        ) { d ->
            if (d == null) Overview(s, r) { detail = it }
            else PickList(s, d, onOpenDir = { path -> s.analysisOpen = false; s.go(s.tab, path) }) { run++ }
        }
    }
}

@Composable
private fun Overview(s: AppState, r: Report, open: (Detail) -> Unit) {
    val p = pal
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Donut(r.byCat.map { (c, b) -> (c?.let { catTint(it, p) } ?: p.ink3) to b }, r.used, 132.dp)
                    Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        r.byCat.filter { it.second > 0 }.take(7).forEach { (c, b) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(c?.let { catTint(it, p) } ?: p.ink3))
                                Text(c?.label ?: "Lainnya", fontSize = 12.sp, color = p.ink2, modifier = Modifier.padding(start = 6.dp).width(84.dp), maxLines = 1)
                                Text(Fs.size(b), fontSize = 12.sp, color = p.ink3, style = TextStyle(fontFeatureSettings = "tnum"))
                            }
                        }
                    }
                }
            }
        }
        item { SectionLabel("Semua partisi") }
        item {
            Group {
                r.parts.forEachIndexed { i, (name, total, used) ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row {
                            Text(name, fontSize = 15.sp, color = p.ink, modifier = Modifier.weight(1f))
                            Text("${Fs.size(used)} / ${Fs.size(total)}", fontSize = 13.sp, color = p.ink3, style = TextStyle(fontFeatureSettings = "tnum"))
                        }
                        val f = if (total > 0) used.toFloat() / total else 0f
                        val grow = remember { Animatable(0f) }
                        LaunchedEffect(f) { grow.animateTo(f, tween(700)) }
                        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.surface2)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(grow.value).clip(RoundedCornerShape(3.dp)).background(if (f > 0.9f && name != "Sistem") p.bad else p.accent))
                        }
                    }
                    if (i < r.parts.lastIndex) Hairline()
                }
            }
        }
        item { SectionLabel("Temuan") }
        item {
            Group {
                Finding(Icons.Rounded.SdStorage, "File besar", "${r.large.size} file ≥ 50 MB", r.large.sumOf { it.size }) { open(Detail("File besar", r.large)) }
                Finding(Icons.Rounded.Schedule, "Berkas terbaru", "${r.recent.size} file dalam 7 hari", r.recent.sumOf { it.size }) { open(Detail("Berkas terbaru", r.recent)) }
                Finding(Icons.Rounded.FileCopy, "File duplikat", "${r.dupes.size} grup, isi identik", r.dupes.sumOf { g -> g.first().size * (g.size - 1) }, extra = "bisa dihemat") {
                    open(Detail("File duplikat", groups = r.dupes))
                }
                Finding(Icons.Rounded.Folder, "Folder terbesar", "Di akar penyimpanan", null) { open(Detail("Folder terbesar", r.folders, folders = true)) }
                Finding(Icons.Rounded.FolderOff, "Folder kosong", "${r.empty.size} folder", null) { open(Detail("Folder kosong", r.empty)) }
                Finding(Icons.Rounded.CleaningServices, "Cache dan sisa aplikasi", "Bersihkan lewat Pembersih", null, last = true) { s.analysisOpen = false; s.cleanerOpen = true }
            }
        }
    }
}

@Composable
private fun Finding(icon: ImageVector, title: String, sub: String, bytes: Long?, extra: String? = null, last: Boolean = false, onClick: () -> Unit) {
    val p = pal
    Row(
        Modifier.fillMaxWidth().rowPress(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(icon, null, tint = p.accent, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, fontSize = 15.sp, color = p.ink)
            Text(sub, fontSize = 12.sp, color = p.ink3)
        }
        if (bytes != null) Column(horizontalAlignment = Alignment.End) {
            Text(Fs.size(bytes), fontSize = 14.sp, color = p.ink2, style = TextStyle(fontFeatureSettings = "tnum"))
            if (extra != null) Text(extra, fontSize = 11.sp, color = p.ink3)
        }
        androidx.compose.material3.Icon(Icons.Rounded.ChevronRight, null, tint = p.ink3, modifier = Modifier.padding(start = 4.dp).size(18.dp))
    }
    if (!last) Hairline(50)
}

/** Daftar hasil dengan centang; hapus memakai pilihan Sampah/permanen yang sama dengan penjelajah. */
@Composable
private fun PickList(s: AppState, d: Detail, onOpenDir: (String) -> Unit, rescan: () -> Unit) {
    val p = pal
    val picked = remember(d) { mutableStateMapOf<String, FItem>() }
    // Duplikat: salinan selain yang paling lama dipilih otomatis.
    LaunchedEffect(d) { d.groups.forEach { g -> g.drop(1).forEach { picked[it.path] = it } } }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (d.items.isEmpty() && d.groups.isEmpty()) item { Empty("Tidak ada temuan") }
            items(d.items, key = { it.path }) { f -> PickRow(s, f, picked, d.folders, onOpenDir) }
            d.groups.forEachIndexed { gi, g ->
                item(key = "g$gi") {
                    Text(
                        "${g.size} salinan · ${Fs.size(g.first().size)} masing-masing", fontSize = 12.sp, color = p.ink3,
                        modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
                    )
                }
                items(g, key = { "g$gi" + it.path }) { f -> PickRow(s, f, picked, false, onOpenDir) }
            }
        }
        if (!d.folders && picked.isNotEmpty()) Box(Modifier.fillMaxWidth().background(p.bg).padding(16.dp)) {
            Btn("Hapus ${picked.size} item · ${Fs.size(picked.values.sumOf { it.size })}", Modifier.fillMaxWidth()) {
                s.askRemoveItems(picked.values.toList(), after = rescan)
            }
        }
    }
}

@Composable
private fun PickRow(s: AppState, f: FItem, picked: MutableMap<String, FItem>, folder: Boolean, onOpenDir: (String) -> Unit) {
    val p = pal
    val on = picked.containsKey(f.path)
    Row(
        Modifier.fillMaxWidth().rowPress(on) { if (f.isDir) onOpenDir(f.path) else s.openFile(f) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileIcon(f)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(f.name, fontSize = 15.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (if (f.size > 0 || !f.isDir) Fs.size(f.size) + " · " else "") + (Fs.parent(f.path)?.removePrefix(Fs.home)?.ifEmpty { "/" } ?: "/"),
                fontSize = 12.sp, color = p.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Default,
            )
        }
        if (!folder) Box(Modifier.clip(CircleShape).rowPress { if (on) picked.remove(f.path) else picked[f.path] = f }.padding(8.dp)) { CheckDot(on) }
    }
}

/** Cincin donat per jenis file; tiap segmen tumbuh berurutan saat tampil. */
@Composable
private fun Donut(parts: List<Pair<Color, Long>>, total: Long, size: Dp) {
    val p = pal
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900)) }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 14.dp.toPx()
            val tl = Offset(w / 2, w / 2)
            val sz = Size(this.size.width - w, this.size.height - w)
            drawArc(p.surface2, 0f, 360f, false, tl, sz, style = Stroke(w))
            val sum = parts.sumOf { it.second }.coerceAtLeast(1)
            var start = -90f
            parts.forEach { (c, b) ->
                val sweep = 360f * b / sum * grow.value
                if (sweep > 0.5f) drawArc(c, start, (sweep - 1.2f).coerceAtLeast(0.5f), false, tl, sz, style = Stroke(w, cap = StrokeCap.Butt))
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(Fs.size(total), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.ink, style = TextStyle(fontFeatureSettings = "tnum"))
            Text("terpakai", fontSize = 11.sp, color = p.ink3)
        }
    }
}

/** Radar: sapuan berputar, titik temuan muncul lalu memudar. */
@Composable
private fun Radar(color: Color, size: Dp = 220.dp) {
    val inf = rememberInfiniteTransition(label = "radar")
    val angle by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "a")
    val blips = remember { mutableStateListOf<Triple<Float, Float, Long>>() } // sudut, jarak (0..1), lahir
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var next = 0L
        while (true) withFrameMillis { t ->
            now = t
            if (t > next) {
                blips += Triple(Random.nextFloat() * 360f, 0.25f + Random.nextFloat() * 0.7f, t)
                blips.removeAll { t - it.third > 1800 }
                next = t + 260 + Random.nextLong(240)
            }
        }
    }
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2
        val c = center
        listOf(1f, 0.66f, 0.33f).forEach { drawCircle(color.copy(alpha = 0.16f), r * it - 1, style = Stroke(1.dp.toPx())) }
        drawLine(color.copy(alpha = 0.08f), Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1.dp.toPx())
        drawLine(color.copy(alpha = 0.08f), Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1.dp.toPx())
        rotate(angle) {
            drawArc(
                Brush.sweepGradient(0f to Color.Transparent, 0.8f to color.copy(alpha = 0.05f), 1f to color.copy(alpha = 0.45f)),
                startAngle = -80f, sweepAngle = 80f, useCenter = true,
            )
            drawLine(color, c, Offset(c.x + r, c.y), 2.dp.toPx(), cap = StrokeCap.Round)
        }
        blips.forEach { (a, d, born) ->
            val life = ((now - born) / 1800f).coerceIn(0f, 1f)
            val rad = Math.toRadians(a.toDouble())
            val pt = Offset(c.x + (cos(rad) * r * d).toFloat(), c.y + (sin(rad) * r * d).toFloat())
            drawCircle(color.copy(alpha = (1 - life) * 0.9f), 4.dp.toPx() * (1 + life * 0.6f), pt)
        }
        drawCircle(color, 5.dp.toPx(), c)
    }
}
