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
import androidx.compose.material3.Text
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

    suspend fun scan(ctx: Context, step: (String) -> Unit): List<JunkGroup> = withContext(Dispatchers.IO) {
        val home = Fs.home
        val priv = Fs.viaRoot
        val out = ArrayList<JunkGroup>()

        step("Memeriksa cache aplikasi")
        val own = listOfNotNull(ctx.cacheDir, ctx.externalCacheDir).map { d -> FItem("Vale Explorer", d.path, true, dirSize(d), d.lastModified()) }
        val others = if (priv) duList("$home/Android/data/*/cache").filter { it.size > 0 }
            .map { it.copy(name = it.path.removeSuffix("/cache").substringAfterLast('/')) } else emptyList()
        out += JunkGroup(JunkKind.CACHE, (own + others).filter { it.size > 0 }.sortedByDescending { it.size },
            if (priv) null else "Aktifkan Mode ADB atau Mode root untuk membersihkan cache semua aplikasi")

        step("Mencari file sementara")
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

        step("Mencari sisa iklan")
        out += JunkGroup(JunkKind.ADS, adDirs.map { File(home, it) }.filter { it.exists() }
            .map { FItem(it.path.removePrefix("$home/"), it.path, it.isDirectory, if (it.isDirectory) dirSize(it) else it.length(), it.lastModified()) })

        step("Memeriksa sisa aplikasi")
        val pm = ctx.packageManager
        val installed = runCatching { pm.getInstalledPackages(0).map { it.packageName }.toHashSet() }.getOrDefault(hashSetOf())
        val residue = if (priv && installed.isNotEmpty()) listOf("data", "obb").flatMap { sub ->
            duList("$home/Android/$sub/*").filter { f ->
                val pkg = f.path.substringAfterLast('/')
                '.' in pkg && pkg !in installed && !pkg.startsWith(".")
            }.map { it.copy(name = "${it.path.substringAfterLast('/')} · $sub") }
        } else emptyList()
        out += JunkGroup(JunkKind.RESIDUE, residue.sortedByDescending { it.size }, if (priv) null else "Butuh Mode ADB atau Mode root")

        step("Memeriksa file APK")
        val ix = Catalog.get(force = true)
        val apks = Catalog.items(ix, Cat.APK).filter { f ->
            runCatching {
                val a = pm.getPackageArchiveInfo(f.path, 0) ?: return@runCatching false
                val i = pm.getPackageInfo(a.packageName, 0)
                versionOf(i) >= versionOf(a)
            }.getOrDefault(false)
        }
        out += JunkGroup(JunkKind.APK, apks)

        step("Mencari folder kosong")
        out += JunkGroup(JunkKind.EMPTY, ix.emptyDirs)

        step("Memeriksa Sampah")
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
    data class Scanning(val step: String) : CleanStage
    data class Ready(val groups: List<JunkGroup>) : CleanStage
    data class Cleaning(val progress: Float, val freed: Long) : CleanStage
    data class Done(val freed: Long) : CleanStage
}

@Composable
fun CleanerScreen(s: AppState) {
    val p = pal
    val scope = rememberCoroutineScope()
    var stage by remember { mutableStateOf<CleanStage>(CleanStage.Scanning("Menyiapkan")) }
    var found by remember { mutableLongStateOf(0L) }
    var run by remember { mutableStateOf(0) }
    LaunchedEffect(run) {
        found = 0
        stage = CleanStage.Scanning("Menyiapkan")
        val t0 = System.currentTimeMillis()
        val groups = Junk.scan(s.ctx) { msg -> scope.launch { stage = CleanStage.Scanning(msg) } }
        found = groups.sumOf { it.bytes }
        delay((1600 - (System.currentTimeMillis() - t0)).coerceAtLeast(300))
        stage = CleanStage.Ready(groups)
    }
    SubScreen("Pembersih", { s.cleanerOpen = false }) {
        when (val st = stage) {
            is CleanStage.Scanning -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(48.dp))
                ScanOrb(p.ok, spinning = true, progress = null) {
                    Icon(Icons.Rounded.CleaningServices, null, tint = p.ok, modifier = Modifier.size(40.dp))
                }
                Text("Memindai perangkat", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.padding(top = 28.dp))
                AnimatedContent(st.step, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "step") {
                    Text(it, fontSize = 14.sp, color = p.ink3, modifier = Modifier.padding(top = 6.dp))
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
                Spacer(Modifier.height(48.dp))
                val shown by animateFloatAsState(st.progress, tween(220), label = "clean")
                ScanOrb(p.ok, spinning = false, progress = shown) {
                    Text("${(shown * 100).toInt()}%", fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = p.ink,
                        style = TextStyle(fontFeatureSettings = "tnum"))
                }
                Text("Membersihkan", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.padding(top = 28.dp))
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
                                    Text(f.name, fontSize = 12.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(Fs.size(f.size), fontSize = 12.sp, color = p.ink3, modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                            if (g.items.size > 40) Text("dan ${g.items.size - 40} lainnya", fontSize = 12.sp, color = p.ink3)
                        }
                    }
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

/**
 * Lingkaran pindai: cincin tipis dengan sapuan berputar saat memindai, atau busur kemajuan saat membersihkan.
 * Satu warna aksen, bergerak linear agar terasa seperti alat ukur.
 */
@Composable
fun ScanOrb(color: Color, spinning: Boolean, progress: Float?, size: Dp = 200.dp, center: @Composable () -> Unit) {
    val p = pal
    val inf = rememberInfiniteTransition(label = "orb")
    val angle by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "a")
    val breathe by inf.animateFloat(0.96f, 1.02f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "b")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().scale(if (spinning) breathe else 1f)) {
            val w = 10.dp.toPx()
            val inset = w / 2
            val arcSize = Size(this.size.width - w, this.size.height - w)
            drawCircle(color.copy(alpha = 0.10f), radius = this.size.minDimension / 2 - inset, style = Stroke(w))
            if (spinning) rotate(angle) {
                drawArc(
                    Brush.sweepGradient(listOf(Color.Transparent, color.copy(alpha = 0.15f), color)),
                    startAngle = 0f, sweepAngle = 300f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(w, cap = StrokeCap.Round),
                )
            }
            if (progress != null) drawArc(
                color, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round),
            )
        }
        Box(Modifier.size(size * 0.62f).clip(CircleShape).background(p.surface).border(0.5.dp, p.line, CircleShape), contentAlignment = Alignment.Center) {
            center()
        }
    }
}

/** Tanda selesai: centang memantul, dua gelombang melebar lalu hilang. */
@Composable
fun DoneBurst(color: Color) {
    val ring = remember { Animatable(0f) }
    val pop = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) {
        launch { ring.animateTo(1f, tween(900)) }
        pop.animateTo(1f, spring(0.45f, 400f))
    }
    Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            listOf(0f, 0.25f).forEach { lag ->
                val t = ((ring.value - lag) / (1 - lag)).coerceIn(0f, 1f)
                if (t > 0f) drawCircle(color.copy(alpha = (1 - t) * 0.35f), radius = size.minDimension / 2 * (0.5f + 0.5f * t), style = Stroke(3.dp.toPx()))
            }
        }
        Box(Modifier.size(104.dp).scale(pop.value).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(52.dp))
        }
    }
}
