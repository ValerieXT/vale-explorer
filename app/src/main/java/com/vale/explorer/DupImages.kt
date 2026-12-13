package com.vale.explorer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Gambar dengan sidik jari visual (dHash 64 bit) dan resolusinya. */
private class Shot(val f: FItem, val hash: Long, val w: Int, val h: Int) { val px get() = w.toLong() * h }

/**
 * Pencari gambar duplikat berdasarkan isi visual, bukan nama atau byte file.
 * Gambar yang dikompres ulang, di-resize, atau beda format tetap terdeteksi sebagai satu grup.
 */
private object DupFinder {
    /** Beda bit maksimum agar dua gambar dianggap sama. 64 bit; 5 cukup ketat untuk menghindari salah tebak. */
    private const val MAX_DIST = 5

    suspend fun scan(ctx: Context, progress: (Int, Int) -> Unit): List<List<Shot>> = withContext(Dispatchers.IO) {
        val imgs = Catalog.get(force = true).files.filter {
            it.kind == Kind.IMAGE && it.size >= 8 * 1024 && it.ext !in Raw.exts && !it.path.contains("/.")
        }
        val cacheFile = File(ctx.cacheDir, "dhash.tsv")
        val cache = HashMap<String, Shot>()
        runCatching {
            cacheFile.forEachLine { line ->
                val c = line.split('\t')
                if (c.size == 6) cache[c[0]] = Shot(FItem(File(c[0]).name, c[0], false, c[1].toLong(), c[2].toLong()), c[3].toLong(), c[4].toInt(), c[5].toInt())
            }
        }
        val done = AtomicInteger(0)
        progress(0, imgs.size)
        // Dibagi ke beberapa pekerja; gambar yang tidak berubah sejak pindai terakhir diambil dari cache.
        val shots = coroutineScope {
            imgs.chunked((imgs.size / 4).coerceAtLeast(1)).map { part ->
                async {
                    part.mapNotNull { f ->
                        val old = cache[f.path]
                        val s = if (old != null && old.f.size == f.size && old.f.modified == f.modified) Shot(f, old.hash, old.w, old.h) else shot(f)
                        val n = done.incrementAndGet()
                        if (n % 25 == 0 || n == imgs.size) progress(n, imgs.size)
                        s
                    }
                }
            }.awaitAll().flatten()
        }
        runCatching {
            cacheFile.bufferedWriter().use { w -> shots.forEach { s -> w.write("${s.f.path}\t${s.f.size}\t${s.f.modified}\t${s.hash}\t${s.w}\t${s.h}\n") } }
        }
        group(shots)
    }

    /** dHash: kecilkan ke 9×8 abu-abu, lalu tiap bit = apakah piksel lebih terang dari tetangga kanannya. */
    private fun shot(f: FItem): Shot? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var s = 1
        while (o.outWidth / (s * 2) >= 64 && o.outHeight / (s * 2) >= 64) s *= 2
        val src = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        val small = Bitmap.createScaledBitmap(src, 9, 8, true)
        if (small !== src) src.recycle()
        val px = IntArray(72).also { small.getPixels(it, 0, 9, 0, 0, 9, 8) }
        small.recycle()
        fun lum(c: Int) = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114)
        var h = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            h = h shl 1
            if (lum(px[y * 9 + x]) > lum(px[y * 9 + x + 1])) h = h or 1L
        }
        Shot(f, h, o.outWidth, o.outHeight)
    }.getOrNull()

    /** Gabungkan gambar yang sidik jarinya dekat; tiap grup diurutkan dari resolusi lalu ukuran terbesar. */
    private fun group(shots: List<Shot>): List<List<Shot>> {
        val parent = IntArray(shots.size) { it }
        fun root(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        // Gambar polos (hampir tanpa detail) diabaikan supaya langit atau layar hitam tidak dianggap sama.
        val ok = BooleanArray(shots.size) { java.lang.Long.bitCount(shots[it].hash) in 4..60 }
        for (i in shots.indices) {
            if (!ok[i]) continue
            for (j in i + 1 until shots.size) {
                if (ok[j] && java.lang.Long.bitCount(shots[i].hash xor shots[j].hash) <= MAX_DIST) {
                    val a = root(i); val b = root(j); if (a != b) parent[b] = a
                }
            }
        }
        return shots.indices.filter { ok[it] }.groupBy { root(it) }.values.filter { it.size > 1 }
            .map { g -> g.map { shots[it] }.sortedWith(compareByDescending<Shot> { it.px }.thenByDescending { it.f.size }) }
            .sortedByDescending { g -> g.drop(1).sumOf { it.f.size } }
    }
}

@Composable
fun DupImagesScreen(s: AppState) {
    val p = pal
    val scope = rememberCoroutineScope()
    var groups by remember { mutableStateOf<List<List<Shot>>?>(null) }
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var run by remember { mutableIntStateOf(0) }
    LaunchedEffect(run) {
        groups = null; done = 0; total = 0
        groups = DupFinder.scan(s.ctx) { n, t -> scope.launch { done = n; total = t } }
    }
    SubScreen("Gambar duplikat", { s.dupImagesOpen = false }) {
        val g = groups
        if (g == null) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(28.dp))
            val shown by animateFloatAsState(if (total > 0) done.toFloat() / total else 0f, tween(300), label = "dup")
            CleanOrb(p.accent, scanning = total == 0, progress = { shown }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${(shown * 100).toInt()}%", fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = p.ink, style = TextStyle(fontFeatureSettings = "tnum"))
                    if (total > 0) Text("$done / $total", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.ink.copy(alpha = 0.85f), style = TextStyle(fontFeatureSettings = "tnum"))
                }
            }
            Text("Membandingkan gambar", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = p.ink, modifier = Modifier.padding(top = 20.dp))
            Text("Pindai berikutnya lebih cepat", fontSize = 14.sp, color = p.ink3, modifier = Modifier.padding(top = 6.dp))
        } else DupResults(s, g) { run++ }
    }
}

@Composable
private fun DupResults(s: AppState, groups: List<List<Shot>>, rescan: () -> Unit) {
    val p = pal
    val picked = remember(groups) { mutableStateMapOf<String, FItem>() }
    // Yang resolusi (lalu ukuran) terbesar di tiap grup disimpan; sisanya dipilih otomatis.
    LaunchedEffect(groups) { groups.forEach { g -> g.drop(1).forEach { picked[it.f.path] = it.f } } }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (groups.isEmpty()) item { Empty("Tidak ada gambar duplikat") }
            else item {
                Text(
                    "${groups.size} grup · ${Fs.size(groups.sumOf { g -> g.drop(1).sumOf { it.f.size } })} bisa dihemat",
                    fontSize = 14.sp, color = p.ink2, modifier = Modifier.padding(start = 16.dp, top = 8.dp),
                )
            }
            itemsIndexed(groups, key = { _, g -> g.first().f.path }) { _, g ->
                Column(Modifier.padding(top = 16.dp)) {
                    Text("${g.size} gambar mirip", fontSize = 12.sp, color = p.ink3, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(g, key = { it.f.path }) { sh ->
                            DupTile(sh, keep = sh === g.first(), on = picked.containsKey(sh.f.path),
                                onOpen = { s.openFile(sh.f, g.map { it.f }) },
                                onToggle = { if (picked.remove(sh.f.path) == null) picked[sh.f.path] = sh.f })
                        }
                    }
                }
            }
        }
        if (picked.isNotEmpty()) Box(Modifier.fillMaxWidth().background(p.bg).padding(16.dp)) {
            Btn("Hapus ${picked.size} gambar · ${Fs.size(picked.values.sumOf { it.size })}", Modifier.fillMaxWidth()) {
                s.askRemoveItems(picked.values.toList(), after = rescan)
            }
        }
    }
}

@Composable
private fun DupTile(sh: Shot, keep: Boolean, on: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    val p = pal
    val thumb by produceState<ImageBitmap?>(Thumbs.peek(sh.f.path)?.asImageBitmap(), sh.f.path) {
        if (value == null) value = withContext(Dispatchers.IO) { Thumbs.load(sh.f) }?.asImageBitmap()
    }
    Column(Modifier.width(112.dp)) {
        Box(Modifier.size(112.dp).clip(RoundedCornerShape(12.dp)).background(p.surface2).press(onClick = onOpen)) {
            thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (keep) Text(
                "Disimpan", fontSize = 10.sp, color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Box(Modifier.align(Alignment.TopEnd).clip(CircleShape).press(onClick = onToggle).padding(6.dp)) { CheckDot(on) }
        }
        Text("${sh.w}×${sh.h}", fontSize = 11.sp, color = p.ink2, modifier = Modifier.padding(top = 4.dp), style = TextStyle(fontFeatureSettings = "tnum"))
        Text(Fs.size(sh.f.size), fontSize = 11.sp, color = p.ink3, style = TextStyle(fontFeatureSettings = "tnum"))
    }
}
