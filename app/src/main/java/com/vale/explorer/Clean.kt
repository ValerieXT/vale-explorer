package com.vale.explorer

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class JunkKind(val title: String, val desc: String, val icon: ImageVector) {
    CACHE("Cache aplikasi", "File sementara aplikasi. Aman dihapus, aplikasi membuatnya lagi saat perlu", Icons.Rounded.Cached),
    SYSTEM("Sampah sistem", "Thumbnail lama, file sementara (.tmp), log, dan LOST.DIR", Icons.Rounded.Memory),
    ADS("Sisa iklan", "Folder yang ditinggalkan SDK iklan dan pelacak", Icons.Rounded.Campaign),
    RESIDUE("Sisa aplikasi terhapus", "Data Android/data dan Android/obb milik aplikasi yang sudah tidak terpasang", Icons.Rounded.LayersClear),
    APK("APK tidak berguna", "Aplikasinya sudah terpasang dengan versi yang sama atau lebih baru", Icons.Rounded.Android),
    EMPTY("Folder kosong", "Folder tanpa isi apa pun", Icons.Rounded.FolderOff),
    TRASH("Sampah Vale Explorer", "File yang sebelumnya dipindahkan ke Sampah", Icons.Rounded.DeleteOutline),
}

class JunkGroup(val kind: JunkKind, val items: List<FItem>, val note: String? = null) {
    val bytes = items.sumOf { it.size }
    var on by mutableStateOf(items.isNotEmpty() && kind != JunkKind.TRASH)
}

/** Pemindai dan pembersih. Tanpa Mode ADB/root hanya penyimpanan bersama yang terjangkau. */
object Junk {
    private val adDirs = listOf(
        ".adc", "ads", ".ads", ".vungle", ".um", ".UTSystemConfig", ".DataStorage", ".mob", ".tbs", ".uxx", ".imprint",
        ".mta", ".gs_fs0", ".gs_file", ".com.taobao.dp", "backups/.SystemConfig", ".anythink", ".pangle", "MiPushLog",
        "Tencent/ams", "tencent/ams", "baidu/ad", "bytedance/ad", ".zza", ".youmi", ".adwo", ".mobvista", ".mbridge",
        ".appodeal", ".applovin", ".ironsource", ".unityads", ".chartboost", ".inmobi", ".startapp",
    )
    private val tmpExt = setOf("tmp", "temp", "log", "dmp", "chk")

    suspend fun scan(ctx: Context, step: (String, Long) -> Unit): List<JunkGroup> = withContext(Dispatchers.IO) {
        val home = Fs.home
        val priv = Fs.viaRoot
        val out = ArrayList<JunkGroup>()

        step("Memeriksa cache aplikasi", out.sumOf { it.bytes })
        val own = listOfNotNull(ctx.cacheDir, ctx.externalCacheDir).map { d -> FItem("Vale Explorer", d.path, true, dirSize(d), d.lastModified()) }
        val others = if (priv) duList("$home/Android/data/*/cache").filter { it.size > 0 }
            .map { it.copy(name = it.path.removeSuffix("/cache").substringAfterLast('/')) } else emptyList()
        out += JunkGroup(JunkKind.CACHE, (own + others).filter { it.size > 0 }.sortedByDescending { it.size },
            if (priv) null else "Aktifkan Mode ADB atau Mode root untuk membersihkan cache semua aplikasi")

        step("Mencari file sementara", out.sumOf { it.bytes })
        val sys = ArrayList<FItem>()
        fun walk(d: File, depth: Int) {
            val list = d.listFiles() ?: return
            for (f in list) {
                val p = f.path
                if (p == "$home/Android" || p == Fs.trash) continue
                if (f.isDirectory) {
                    if (f.name == ".thumbnails" || f.name == "LOST.DIR" || f.name.startsWith(".Trash-")) {
                        val s = dirSize(f); if (s > 0) sys += FItem(f.name, p, true, s, f.lastModified())
                    } else if (depth < 12) walk(f, depth + 1)
                } else if (f.extension.lowercase() in tmpExt || f.name == "Thumbs.db" || f.name == ".DS_Store") {
                    sys += FItem(f.name, p, false, f.length(), f.lastModified())
                }
            }
        }
        walk(File(home), 0)
        out += JunkGroup(JunkKind.SYSTEM, sys.sortedByDescending { it.size })

        step("Mencari sisa iklan", out.sumOf { it.bytes })
        out += JunkGroup(JunkKind.ADS, adDirs.map { File(home, it) }.filter { it.exists() }
            .map { FItem(it.path.removePrefix("$home/"), it.path, it.isDirectory, if (it.isDirectory) dirSize(it) else it.length(), it.lastModified()) })

        step("Memeriksa sisa aplikasi", out.sumOf { it.bytes })
        val pm = ctx.packageManager
        val installed = runCatching { pm.getInstalledPackages(0).map { it.packageName }.toHashSet() }.getOrDefault(hashSetOf())
        val residue = if (priv && installed.isNotEmpty()) listOf("data", "obb").flatMap { sub ->
            duList("$home/Android/$sub/*").filter { f ->
                val pkg = f.path.substringAfterLast('/')
                '.' in pkg && pkg !in installed && !pkg.startsWith(".")
            }.map { it.copy(name = "${it.path.substringAfterLast('/')} · $sub") }
        } else emptyList()
        out += JunkGroup(JunkKind.RESIDUE, residue.sortedByDescending { it.size }, if (priv) null else "Butuh Mode ADB atau Mode root")

        step("Memeriksa file APK", out.sumOf { it.bytes })
        val ix = Catalog.get(force = true)
        val apks = Catalog.items(ix, Cat.APK).filter { f ->
            runCatching {
                val a = pm.getPackageArchiveInfo(f.path, 0) ?: return@runCatching false
                val i = pm.getPackageInfo(a.packageName, 0)
                versionOf(i) >= versionOf(a)
            }.getOrDefault(false)
        }
        out += JunkGroup(JunkKind.APK, apks)

        step("Mencari folder kosong", out.sumOf { it.bytes })
        out += JunkGroup(JunkKind.EMPTY, ix.emptyDirs)

        step("Memeriksa Sampah", out.sumOf { it.bytes })
        out += JunkGroup(JunkKind.TRASH, runCatching { Fs.list(Fs.trash).first }.getOrDefault(emptyList())
            .map { if (it.isDir) it.copy(size = runCatching { Fs.sizeOf(it.path) }.getOrDefault(0)) else it })
        out
    }

    /** Hapus semua yang dicentang; kembalikan jumlah byte yang dibebaskan. */
    suspend fun clean(s: AppState, groups: List<JunkGroup>, progress: (Float, Long) -> Unit): Long = withContext(Dispatchers.IO) {
        val todo = groups.filter { it.on }.flatMap { g -> g.items.map { g.kind to it } }
        var freed = 0L
        todo.forEachIndexed { i, (kind, f) ->
            val ok = runCatching { Fs.delete(f.path) }.isSuccess
            if (ok) freed += f.size
            if (ok && kind == JunkKind.TRASH) s.forgetTrash(listOf(f.path))
            progress((i + 1f) / todo.size.coerceAtLeast(1), freed)
        }
        // Cache internal semua aplikasi hanya bisa dipangkas lewat shell (ADB/root).
        if (groups.any { it.kind == JunkKind.CACHE && it.on } && Fs.viaRoot) {
            val before = freeData()
            runCatching { Root.exec("pm trim-caches 999G") }
            freed += (freeData() - before).coerceAtLeast(0)
        }
        progress(1f, freed)
        freed
    }

    private fun freeData() = runCatching { StatFs(Environment.getDataDirectory().path).availableBytes }.getOrDefault(0L)

    @Suppress("DEPRECATION")
    private fun versionOf(i: android.content.pm.PackageInfo) = if (Build.VERSION.SDK_INT >= 28) i.longVersionCode else i.versionCode.toLong()

    private fun dirSize(d: File): Long = d.walkTopDown().onFail { _, _ -> }.filter { it.isFile }.sumOf { it.length() }

    /** Ukuran banyak folder sekaligus lewat satu perintah du (shell ADB/root). */
    private fun duList(glob: String): List<FItem> {
        val r = Root.exec("du -sk $glob 2>/dev/null")
        return r.out.lineSequence().mapNotNull { line ->
            val kb = line.substringBefore('\t').trim().toLongOrNull() ?: return@mapNotNull null
            val p = line.substringAfter('\t').trim()
            FItem(p.substringAfterLast('/'), p, true, kb * 1024, 0)
        }.toList()
    }
}

// ---------------- layar Pembersih ----------------

private sealed interface CleanStage {
    data class Scanning(val steps: List<String>, val found: Long) : CleanStage
    data class Ready(val groups: List<JunkGroup>) : CleanStage
    data class Cleaning(val progress: Float, val freed: Long) : CleanStage
    data class Done(val freed: Long) : CleanStage
}

@Composable
fun CleanerScreen(s: AppState) {
    val p = pal
    val scope = rememberCoroutineScope()
    var stage by remember { mutableStateOf<CleanStage>(CleanStage.Scanning(emptyList(), 0)) }
    var found by remember { mutableLongStateOf(0L) }
    var run by remember { mutableStateOf(0) }
    LaunchedEffect(run) {
        found = 0
        stage = CleanStage.Scanning(emptyList(), 0)
        val t0 = System.currentTimeMillis()
        val groups = Junk.scan(s.ctx) { msg, bytes ->
            scope.launch { (stage as? CleanStage.Scanning)?.let { stage = CleanStage.Scanning(it.steps + msg, bytes) } }
        }
        (stage as? CleanStage.Scanning)?.let { stage = CleanStage.Scanning(it.steps + "Selesai memindai", groups.sumOf { g -> g.bytes }) }
        found = groups.sumOf { it.bytes }
        delay((2200 - (System.currentTimeMillis() - t0)).coerceAtLeast(600))
        stage = CleanStage.Ready(groups)
    }
    SubScreen("Pembersih", { s.cleanerOpen = false }) {
        when (val st = stage) {
            is CleanStage.Scanning -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(28.dp))
                val shownBytes by animateFloatAsState(st.found.toFloat(), tween(600), label = "found")
                CleanOrb(p.ok, scanning = true, progress = { 0f }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(Fs.size(shownBytes.toLong()), fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = p.ink,
                            style = TextStyle(fontFeatureSettings = "tnum"))
                        Text("ditemukan", fontSize = 12.sp, color = p.ink3)
                    }
                }
                Text("Memindai perangkat", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.padding(top = 20.dp))
                Column(Modifier.padding(top = 20.dp).width(280.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    st.steps.forEachIndexed { i, msg -> key(msg) { StepRow(msg, done = i < st.steps.lastIndex || msg == "Selesai memindai", tint = p.ok) } }
                }
            }
            is CleanStage.Ready -> CleanResults(s, st.groups) { groups ->
                scope.launch {
                    stage = CleanStage.Cleaning(0f, 0)
                    val freed = Junk.clean(s, groups) { f, b -> scope.launch { stage = CleanStage.Cleaning(f, b) } }
                    delay(350)
                    stage = CleanStage.Done(freed)
                    s.loadHome()
                }
            }
            is CleanStage.Cleaning -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(28.dp))
                val shown by animateFloatAsState(st.progress, tween(350), label = "clean")
                CleanOrb(p.ok, scanning = false, progress = { shown }) {
                    Text("${(shown * 100).toInt()}%", fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = p.ink,
                        style = TextStyle(fontFeatureSettings = "tnum"))
                }
                Text("Membersihkan", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.padding(top = 20.dp))
                Text("${Fs.size(st.freed)} dibebaskan", fontSize = 14.sp, color = p.ink3, modifier = Modifier.padding(top = 6.dp),
                    style = TextStyle(fontFeatureSettings = "tnum"))
            }
            is CleanStage.Done -> Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(48.dp))
                DoneBurst(p.ok)
                Text("Selesai", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.padding(top = 28.dp))
                Text(
                    if (st.freed > 0) "${Fs.size(st.freed)} ruang dibebaskan" else "Perangkat sudah bersih",
                    fontSize = 15.sp, color = p.ink2, modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(32.dp))
                Btn("Pindai lagi", Modifier.fillMaxWidth()) { run++ }
            }
        }
    }
}

@Composable
private fun CleanResults(s: AppState, groups: List<JunkGroup>, onClean: (List<JunkGroup>) -> Unit) {
    val p = pal
    val total = groups.filter { it.on }.sumOf { it.bytes }
    val all = groups.sumOf { it.bytes }
    var open by remember { mutableStateOf<JunkKind?>(null) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val shown = remember { Animatable(0f) }
                    LaunchedEffect(all) { shown.animateTo(all.toFloat(), tween(900)) }
                    Text(Fs.size(shown.value.toLong()), fontSize = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.8).sp, color = p.ink,
                        style = TextStyle(fontFeatureSettings = "tnum"))
                    Text("bisa dibersihkan", fontSize = 14.sp, color = p.ink3)
                }
            }
            items(groups, key = { it.kind }) { g ->
                Column(Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(p.surface)) {
                    Row(
                        Modifier.fillMaxWidth().rowPress { open = if (open == g.kind) null else g.kind }.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(p.ok.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                            Icon(g.kind.icon, null, tint = p.ok, modifier = Modifier.size(20.dp))
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(g.kind.title, fontSize = 15.sp, color = p.ink)
                            Text(
                                g.note ?: if (g.items.isEmpty()) "Bersih" else "${g.items.size} item · ${Fs.size(g.bytes)}",
                                fontSize = 12.sp, color = if (g.note != null && g.items.isEmpty()) p.warn else p.ink3, lineHeight = 16.sp,
                            )
                        }
                        if (g.items.isNotEmpty()) Box(Modifier.clip(CircleShape).rowPress { g.on = !g.on }.padding(6.dp)) { CheckDot(g.on) }
                    }
                    AnimatedVisibility(open == g.kind, enter = expandVertically(spring(1f, 500f)) + fadeIn(), exit = shrinkVertically(spring(1f, 500f)) + fadeOut()) {
                        Column(Modifier.padding(start = 62.dp, end = 14.dp, bottom = 12.dp)) {
                            Text(g.kind.desc, fontSize = 12.sp, color = p.ink2, lineHeight = 16.sp, modifier = Modifier.padding(bottom = 6.dp))
                            g.items.take(40).forEach { f ->
                                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RawText(f.name, fontSize = 12.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(Fs.size(f.size), fontSize = 12.sp, color = p.ink3, modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                            if (g.items.size > 40) Text("dan ${g.items.size - 40} lainnya", fontSize = 12.sp, color = p.ink3)
                        }
                    }
                }
            }
            item(key = "dupimg") {
                Row(
                    Modifier.padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).background(p.surface).fillMaxWidth()
                        .rowPress { s.dupImagesOpen = true }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(p.accent.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PhotoLibrary, null, tint = p.accent, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("Gambar duplikat", fontSize = 15.sp, color = p.ink)
                        Text("Cari gambar yang sama walau nama atau formatnya beda", fontSize = 12.sp, color = p.ink3, lineHeight = 16.sp)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = p.ink3)
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(p.bg).padding(16.dp)) {
            val any = groups.any { it.on && it.items.isNotEmpty() }
            Btn(if (any) "Bersihkan ${Fs.size(total)}" else "Tidak ada yang dipilih", Modifier.fillMaxWidth(), primary = any) {
                if (any) onClean(groups)
            }
        }
    }
}

/** Satu baris tahap pindai: masuk dengan geser + pudar, centang saat selesai. */
@Composable
private fun StepRow(msg: String, done: Boolean, tint: Color) {
    val p = pal
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(0.8f, 380f)) }
    Row(
        Modifier.graphicsLayer { alpha = enter.value; translationY = (1 - enter.value) * 14.dp.toPx() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            AnimatedContent(done, transitionSpec = { (fadeIn(tween(160)) + androidx.compose.animation.scaleIn(spring(0.5f, 500f), 0.4f)) togetherWith fadeOut(tween(100)) }, label = "step") { d ->
                if (d) Box(Modifier.size(18.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                } else androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = tint, strokeWidth = 2.dp)
            }
        }
        Text(msg, fontSize = 14.sp, color = if (done) p.ink2 else p.ink, modifier = Modifier.padding(start = 12.dp))
    }
}

/**
 * Bola pembersih. Pindai: gelombang radar berdenyut, komet bercahaya mengelilingi cincin, partikel mengorbit.
 * Bersihkan: cairan bergelombang naik mengisi lingkaran sesuai kemajuan, partikel tersedot ke tengah.
 * Semua nilai animasi dibaca di fase gambar, jadi tidak memicu komposisi ulang tiap frame.
 */
@Composable
fun CleanOrb(color: Color, scanning: Boolean, progress: () -> Float, size: Dp = 240.dp, content: @Composable () -> Unit) {
    val p = pal
    val inf = rememberInfiniteTransition(label = "orb")
    val t by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "t")
    val spin by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "spin")
    val wave by inf.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "wave")
    val seeds = remember { List(14) { i -> Triple(0.62f + (i * 37 % 29) / 100f, 0.4f + (i * 53 % 61) / 100f, i * 360f / 14) } }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            val c = center
            val ring = r * 0.80f
            val inner = r * 0.62f
            // Gelombang radar (pindai) atau cincin kemajuan (bersihkan).
            if (scanning) for (k in 0..2) {
                val ph = (t + k / 3f) % 1f
                drawCircle(color.copy(alpha = (1 - ph) * 0.30f), inner + (r - inner) * ph, c, style = Stroke(1.5.dp.toPx()))
            }
            drawCircle(color.copy(alpha = 0.12f), ring, c, style = Stroke(6.dp.toPx()))
            if (scanning) rotate(spin, c) {
                drawArc(
                    Brush.sweepGradient(0f to Color.Transparent, 0.7f to color.copy(alpha = 0.15f), 1f to color, center = c),
                    0f, 359f, false, Offset(c.x - ring, c.y - ring), Size(ring * 2, ring * 2), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round),
                )
                val head = Offset(c.x + ring, c.y)
                drawCircle(color.copy(alpha = 0.25f), 12.dp.toPx(), head)
                drawCircle(color, 5.dp.toPx(), head)
            } else {
                drawArc(color, -90f, 360f * progress(), false, Offset(c.x - ring, c.y - ring), Size(ring * 2, ring * 2),
                    style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
            }
            // Partikel: mengorbit saat pindai, tersedot ke tengah saat bersihkan.
            seeds.forEach { (rad, speed, base) ->
                if (scanning) {
                    val a = Math.toRadians((base + t * 360f * speed * 2f).toDouble())
                    val d = r * rad + (r * 0.06f) * kotlin.math.sin(t * 6.28f * speed * 3f)
                    val twinkle = 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin(t * 6.28f * 2 + base))
                    drawCircle(color.copy(alpha = 0.55f * twinkle), 2.6.dp.toPx(),
                        Offset(c.x + (kotlin.math.cos(a) * d).toFloat(), c.y + (kotlin.math.sin(a) * d).toFloat()))
                } else {
                    val ph = (t * (1 + speed) + base / 360f) % 1f
                    val a = Math.toRadians((base + ph * 90f).toDouble())
                    val d = r * (1f - ph * 0.42f)
                    drawCircle(color.copy(alpha = (1 - ph) * 0.8f), (3.2f * (1 - ph * 0.6f)).dp.toPx(),
                        Offset(c.x + (kotlin.math.cos(a) * d).toFloat(), c.y + (kotlin.math.sin(a) * d).toFloat()))
                }
            }
            // Isi tengah: piringan permukaan; saat bersihkan berisi cairan bergelombang yang naik.
            drawCircle(p.surface, inner, c)
            if (!scanning) {
                val level = c.y + inner - 2 * inner * progress().coerceIn(0f, 1f)
                val clip = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, inner)) }
                clipPath(clip) {
                    listOf(0f to 0.30f, 1.6f to 0.55f).forEach { (shift, alpha) ->
                        val path = Path().apply {
                            moveTo(c.x - inner, c.y + inner)
                            var x = c.x - inner
                            while (x <= c.x + inner) {
                                val y = level + kotlin.math.sin((x - c.x) / inner * 3.1f + wave + shift) * 6.dp.toPx()
                                lineTo(x, y); x += 4f
                            }
                            lineTo(c.x + inner, c.y + inner); close()
                        }
                        drawPath(path, color.copy(alpha = alpha))
                    }
                }
            } else {
                drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.10f + 0.06f * kotlin.math.sin(t * 6.28f)), Color.Transparent), c, inner), inner, c)
            }
            drawCircle(p.line, inner, c, style = Stroke(0.5.dp.toPx()))
        }
        content()
    }
}

/** Selesai: lingkaran memantul, centang tergambar garis demi garis, partikel memercik keluar. */
@Composable
fun DoneBurst(color: Color) {
    val pop = remember { Animatable(0.3f) }
    val draw = remember { Animatable(0f) }
    val burst = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { burst.animateTo(1f, tween(900, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
        pop.animateTo(1f, spring(0.45f, 420f))
        draw.animateTo(1f, tween(380))
    }
    Canvas(Modifier.size(240.dp)) {
        val c = center
        val r = 56.dp.toPx()
        for (i in 0 until 16) {
            val a = Math.toRadians(i * 22.5 + 8)
            val d = r + burst.value * 72.dp.toPx() * (0.7f + (i % 3) * 0.15f)
            drawCircle(color.copy(alpha = (1 - burst.value) * 0.9f), (4 - (i % 2)).dp.toPx() * (1 - burst.value * 0.5f),
                Offset(c.x + (kotlin.math.cos(a) * d).toFloat(), c.y + (kotlin.math.sin(a) * d).toFloat()))
        }
        drawCircle(color.copy(alpha = (1 - burst.value) * 0.35f), r + burst.value * 60.dp.toPx(), c, style = Stroke(2.dp.toPx()))
        drawCircle(color, r * pop.value, c)
        val check = Path().apply {
            moveTo(c.x - r * 0.42f, c.y + r * 0.02f); lineTo(c.x - r * 0.10f, c.y + r * 0.34f); lineTo(c.x + r * 0.45f, c.y - r * 0.30f)
        }
        val seg = Path()
        androidx.compose.ui.graphics.PathMeasure().apply { setPath(check, false); getSegment(0f, length * draw.value, seg, true) }
        drawPath(seg, Color.White, style = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}