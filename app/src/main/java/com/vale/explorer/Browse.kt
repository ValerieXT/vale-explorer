package com.vale.explorer

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.animation.core.animate
import androidx.compose.ui.draw.clipToBounds
import kotlin.math.ln
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Cara isi folder ditampilkan, seperti pilihan Tampilan di Windows Explorer. */
enum class ViewMode(val label: String, val grid: Boolean) {
    LIST("Daftar", false), COMPACT("Ringkas", false), GRID("Kisi", true), LARGE("Ikon besar", true)
}

/**
 * Daftar file dengan mode tampilan dan pegangan gulir cepat. [header] dan [footer] memenuhi satu baris penuh.
 * Dipakai folder biasa dan tampilan kategori.
 */
@Composable
fun FileList(
    s: AppState, t: Tab, items: List<FItem>, list: LazyListState, grid: LazyGridState,
    showPath: Boolean = false,
    header: @Composable () -> Unit = {}, footer: (@Composable () -> Unit)? = null,
) {
    val mode = s.viewMode
    // Pindah daftar <-> kisi lewat cubitan: pertahankan item yang sedang terlihat.
    var wasGrid by remember { mutableStateOf(mode.grid) }
    LaunchedEffect(mode.grid) {
        if (wasGrid != mode.grid) {
            if (mode.grid) grid.scrollToItem(list.firstVisibleItemIndex) else list.scrollToItem(grid.firstVisibleItemIndex)
            wasGrid = mode.grid
        }
    }
    Box(Modifier.fillMaxSize().pinchView(s)) {
        if (mode.grid) {
            LazyVerticalGrid(
                GridCells.Adaptive(s.tileDp.dp),
                Modifier.fillMaxSize().dragSelect(s, t, items, { o ->
                    grid.layoutInfo.visibleItemsInfo.firstOrNull {
                        o.x.toInt() in it.offset.x until it.offset.x + it.size.width && o.y.toInt() in it.offset.y until it.offset.y + it.size.height
                    }?.key as? String
                }) { grid.scrollBy(it) },
                grid,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
                items(items, key = { it.path }, contentType = { if (it.isDir) 0 else 1 }) { FileTile(s, t, it, mode == ViewMode.LARGE) }
                if (footer != null) item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { footer() }
            }
            val total by remember(grid) { derivedStateOf { grid.layoutInfo.totalItemsCount } }
            val shown by remember(grid) { derivedStateOf { grid.layoutInfo.visibleItemsInfo.size } }
            val first by remember(grid) { derivedStateOf { grid.firstVisibleItemIndex } }
            FastScroller(total, shown, first, grid.isScrollInProgress, Modifier.align(Alignment.TopEnd)) { grid.scrollToItem(it) }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().dragSelect(s, t, items, { o ->
                    list.layoutInfo.visibleItemsInfo.firstOrNull { o.y.toInt() in it.offset until it.offset + it.size }?.key as? String
                }) { list.scrollBy(it) },
                list, contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                item(key = "header") { header() }
                rows(s, t, items, mode == ViewMode.COMPACT, showPath)
                if (footer != null) item(key = "footer") { footer() }
            }
            val total by remember(list) { derivedStateOf { list.layoutInfo.totalItemsCount } }
            val shown by remember(list) { derivedStateOf { list.layoutInfo.visibleItemsInfo.size } }
            val first by remember(list) { derivedStateOf { list.firstVisibleItemIndex } }
            FastScroller(total, shown, first, list.isScrollInProgress, Modifier.align(Alignment.TopEnd)) { list.scrollToItem(it) }
        }
    }
}

private const val TILE_MIN = 84f
private const val TILE_LARGE = 140f
private const val GRID_PAD = 12f
private const val GRID_GAP = 6f

/*
 * Tingkat ukuran tampilan, dari kecil ke besar: 0 = Ringkas, 1 = Daftar, 2.. = Kisi dengan kolom makin sedikit
 * (kotak makin besar). Ukuran tiap tingkat (dp) dipakai untuk mencocokkan besar cubitan dengan tingkat terdekat.
 */
private fun maxCols(w: Float) = ((w - 2 * GRID_PAD + GRID_GAP) / (TILE_MIN + GRID_GAP)).toInt().coerceAtLeast(2)
private fun cellOf(w: Float, cols: Int) = (w - 2 * GRID_PAD - GRID_GAP * (cols - 1)) / cols
private fun levelCols(w: Float, l: Int) = maxCols(w) - (l - 2)
private fun levelSize(w: Float, l: Int) = when (l) { 0 -> 44f; 1 -> 60f; else -> cellOf(w, levelCols(w, l)) }
private fun levelNow(s: AppState, w: Float): Int {
    if (!s.viewMode.grid) return if (s.viewMode == ViewMode.COMPACT) 0 else 1
    val cols = ((w - 2 * GRID_PAD + GRID_GAP) / (s.tileDp + GRID_GAP)).toInt().coerceIn(2, maxCols(w))
    return 2 + maxCols(w) - cols
}
private fun applyLevel(s: AppState, w: Float, l: Int) {
    when (l) {
        0 -> s.zoomView(ViewMode.COMPACT)
        1 -> s.zoomView(ViewMode.LIST)
        else -> {
            val cols = levelCols(w, l)
            // Sedikit di bawah batas supaya GridCells.Adaptive menghasilkan tepat [cols] kolom.
            val tile = (w - 2 * GRID_PAD + GRID_GAP) / cols - GRID_GAP - 0.5f
            s.zoomView(if (cellOf(w, cols) >= TILE_LARGE) ViewMode.LARGE else ViewMode.GRID, tile)
        }
    }
    s.saveView()
}

/**
 * Cubit dua jari untuk mengganti ukuran tampilan, seperti galeri Foto di iOS.
 * Selama dicubit, isi membesar/mengecil mengikuti jari dari titik tengah cubitan tanpa menyusun ulang tata letak.
 * Saat jari diangkat, tingkat yang ukurannya paling dekat dengan besar cubitan dipasang, lalu sisa skalanya
 * meluruh ke 1 dengan pegas tanpa pantulan, jadi tidak ada lompatan.
 */
private fun Modifier.pinchView(s: AppState): Modifier = composed {
    val hap = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var zoom by remember { mutableFloatStateOf(1f) }
    var fade by remember { mutableFloatStateOf(1f) }
    var origin by remember { mutableStateOf(androidx.compose.ui.graphics.TransformOrigin.Center) }
    var settle by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    clipToBounds().graphicsLayer {
        scaleX = zoom; scaleY = zoom; alpha = fade; transformOrigin = origin
    }.pointerInput(s) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var scale = 1f
            var pinched = false
            do {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                if (ev.changes.count { it.pressed } < 2) continue
                if (!pinched) {
                    pinched = true
                    settle?.cancel()
                    scale = zoom // lanjut dari skala yang sedang meluruh, tanpa lompatan
                    fade = 1f
                    val c = ev.calculateCentroid(useCurrent = true)
                    if (c != Offset.Unspecified) origin = androidx.compose.ui.graphics.TransformOrigin(c.x / size.width, c.y / size.height)
                }
                // Di luar 0,4x-2,5x cubitan makin berat, seperti karet.
                val raw = scale * ev.calculateZoom()
                scale = when {
                    raw > 2.5f -> 2.5f + (raw - 2.5f) * 0.25f
                    raw < 0.4f -> 0.4f - (0.4f - raw) * 0.25f
                    else -> raw
                }
                zoom = scale
                ev.changes.forEach { it.consume() }
            } while (currentEvent.changes.any { it.pressed })
            if (!pinched) return@awaitEachGesture
            val w = size.width / density
            val from = levelNow(s, w)
            val want = levelSize(w, from) * scale
            val top = 2 + maxCols(w) - 2
            val to = (0..top).minBy { abs(ln(levelSize(w, it) / want)) }
            val residual = scale * levelSize(w, from) / levelSize(w, to)
            if (to != from) {
                applyLevel(s, w, to)
                hap.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            settle = scope.launch {
                val spec = androidx.compose.animation.core.spring<Float>(dampingRatio = 1f, stiffness = 320f)
                launch { animate(residual, 1f, animationSpec = spec) { v, _ -> zoom = v } }
                if (to != from) animate(0.35f, 1f, animationSpec = spec) { v, _ -> fade = v }
            }
        }
    }
}

/**
 * Geser untuk memilih seperti di iOS. Dalam mode pilih, geser menyamping di atas item memilih (atau melepas) rentang
 * dari item awal sampai item di bawah jari. Tahan item lalu geser ke arah mana pun juga memilih rentang.
 * Geser vertikal biasa tetap menggulir. Daftar ikut bergulir saat jari dekat tepi atas atau bawah.
 * [hit] memberi path item di titik layar, [scrollBy] menggulir daftar.
 */
private fun Modifier.dragSelect(
    s: AppState, t: Tab, items: List<FItem>, hit: (Offset) -> String?, scrollBy: suspend (Float) -> Unit,
): Modifier = composed {
    val hap = LocalHapticFeedback.current
    val itemsNow by rememberUpdatedState(items)
    val hitNow by rememberUpdatedState(hit)
    val scrollNow by rememberUpdatedState(scrollBy)
    pointerInput(t) {
        val edge = 64.dp.toPx()
        coroutineScope {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val anchor = hitNow(down.position) ?: return@awaitEachGesture
                val wasSel = t.selected.isNotEmpty()
                val longAt = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
                var held = false
                var pos = down.position
                // Tunggu sampai niatnya jelas: geser menyamping saat mode pilih, atau tahan lalu geser.
                while (true) {
                    val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (!ch.pressed) return@awaitEachGesture
                    val d = ch.position - down.position
                    if (d.getDistance() < viewConfiguration.touchSlop) continue
                    if (currentEvent.changes.size > 1) return@awaitEachGesture
                    held = ch.uptimeMillis >= longAt && t.selected.isNotEmpty()
                    if (!held && !(wasSel && abs(d.x) > abs(d.y))) return@awaitEachGesture
                    ch.consume(); pos = ch.position
                    break
                }
                // Tahan sudah memilih item awal lewat ketukan lama; geser menyamping membalik status item awal.
                val add = if (held) t.selected.containsKey(anchor) else !t.selected.containsKey(anchor)
                val list = itemsNow
                val base = HashMap(t.selected)
                val index = HashMap<String, Int>(list.size * 2).also { m -> list.forEachIndexed { i, f -> m[f.path] = i } }
                val a = index[anchor] ?: return@awaitEachGesture
                var lo = a
                var hi = a
                fun paint(cur: Int) {
                    val nlo = minOf(a, cur)
                    val nhi = maxOf(a, cur)
                    for (i in minOf(lo, nlo)..maxOf(hi, nhi)) {
                        val f = list[i]
                        if (if (i in nlo..nhi) add else base.containsKey(f.path)) t.selected[f.path] = f else t.selected.remove(f.path)
                    }
                    if (nlo != lo || nhi != hi) hap.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    lo = nlo; hi = nhi
                }
                paint(a)
                if (!held) hap.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                val auto = launch {
                    while (true) {
                        val v = when {
                            pos.y < edge -> pos.y - edge
                            pos.y > size.height - edge -> pos.y - (size.height - edge)
                            else -> 0f
                        }
                        if (v != 0f) {
                            scrollNow(v * 0.3f)
                            hitNow(pos)?.let { index[it] }?.let { paint(it) }
                        }
                        delay(16)
                    }
                }
                try {
                    while (true) {
                        val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        ch.consume()
                        if (!ch.pressed) break
                        pos = ch.position
                        hitNow(pos)?.let { index[it] }?.let { paint(it) }
                    }
                } finally {
                    auto.cancel()
                }
            }
        }
    }
}

private fun LazyListScope.rows(s: AppState, t: Tab, items: List<FItem>, compact: Boolean, showPath: Boolean) =
    items(items, key = { it.path }, contentType = { if (it.isDir) 0 else 1 }) { FileRow(s, t, it, showPath, compact) }

/** Kotak file untuk mode kisi: gambar pratinjau besar, nama dua baris. */
@Composable
private fun FileTile(s: AppState, t: Tab, f: FItem, large: Boolean) {
    val p = pal
    val hap = LocalHapticFeedback.current
    val selMode = t.selected.isNotEmpty()
    val on = t.selected.containsKey(f.path)
    val k = f.kind
    val thumb by produceState<ImageBitmap?>(Thumbs.peek(f.path)?.asImageBitmap(), f.path) {
        if (value == null && (k == Kind.IMAGE || k == Kind.VIDEO)) value = withContext(thumbIo) { Thumbs.load(f) }?.asImageBitmap()
    }
    Column(
        Modifier.clip(RoundedCornerShape(12.dp))
            .rowPress(on, onLong = { hap.performHapticFeedback(HapticFeedbackType.LongPress); s.toggle(t, f) }) {
                if (selMode) s.toggle(t, f) else s.open(t, f)
            }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                .background(if (k == Kind.DIR) p.accent.copy(alpha = 0.13f) else p.surface2),
            contentAlignment = Alignment.Center,
        ) {
            val b = thumb
            if (b != null) Image(b, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(kindIcon(k), null, tint = if (k == Kind.DIR) p.accent else p.ink2, modifier = Modifier.size(if (large) 48.dp else 34.dp))
            if (selMode) Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { CheckDot(on) }
        }
        RawText(
            f.name, fontSize = 12.sp, lineHeight = 15.sp, color = p.ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
        )
        if (large) Text(if (f.isDir) Fs.date(f.modified) else Fs.size(f.size), fontSize = 11.sp, color = p.ink3, maxLines = 1)
    }
}

/**
 * Pegangan gulir cepat di tepi kanan: muncul saat menggulir, seret untuk melompat ke mana saja (paling atas/bawah).
 * Hanya tampil kalau isi lebih dari dua layar.
 */
@Composable
fun FastScroller(total: Int, shown: Int, first: Int, scrolling: Boolean, modifier: Modifier, scrollTo: suspend (Int) -> Unit) {
    if (shown == 0 || total <= shown * 2) return
    val p = pal
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling, dragging) { if (scrolling || dragging) visible = true else { delay(2500); visible = false } }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(if (visible) 120 else 300), label = "scroller")
    val span = (total - shown).coerceAtLeast(1)
    val frac = if (dragging) dragFrac else first.toFloat() / span
    val cur by rememberUpdatedState(frac)
    val spanNow by rememberUpdatedState(span)
    if (alpha == 0f) return
    BoxWithConstraints(modifier.fillMaxHeight().padding(top = 8.dp, bottom = 88.dp).width(40.dp)) {
        val thumbH = with(LocalDensity.current) { 48.dp.toPx() }
        val track = (constraints.maxHeight - thumbH).coerceAtLeast(1f)
        val trackNow by rememberUpdatedState(track)
        Box(
            Modifier.offset { IntOffset(0, (track * frac.coerceIn(0f, 1f)).roundToInt()) }
                .align(Alignment.TopEnd).padding(end = 4.dp).size(30.dp, 48.dp)
                .graphicsLayer { this.alpha = alpha }
                .clip(RoundedCornerShape(15.dp)).background(if (dragging) p.accent else p.surface)
                .border(0.5.dp, p.line, RoundedCornerShape(15.dp))
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { dragging = true; dragFrac = cur.coerceIn(0f, 1f) },
                        onDragEnd = { dragging = false }, onDragCancel = { dragging = false },
                    ) { ch, dy ->
                        ch.consume()
                        dragFrac = (dragFrac + dy / trackNow).coerceIn(0f, 1f)
                        val target = (dragFrac * spanNow).roundToInt()
                        scope.launch { scrollTo(target) }
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.UnfoldMore, "Gulir cepat", tint = if (dragging) p.onAccent else p.ink2, modifier = Modifier.size(18.dp)) }
    }
}

/**
 * Satu kategori seluruh perangkat (mis. semua gambar). Bisa ditampilkan sebagai semua file sekaligus,
 * atau dikelompokkan per folder; mengetuk folder menampilkan isi kategori di folder itu saja.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CategoryPage(s: AppState, t: Tab, path: String) {
    val p = pal
    val c = Catalog.cat(path) ?: return
    val dir = Catalog.dir(path)
    val l = t.listings[path]
    val sort = s.sortOf(path)
    val items = remember(l, s.showHidden, sort) {
        l?.items?.let { if (c == Cat.LARGE) it else s.arrange(it, path) }
    }
    val byFolder = s.catByFolder && dir == null && c != Cat.LARGE
    Box(Modifier.fillMaxSize()) {
        if (items == null) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f)) { Spinner() }
            Text("Memindai penyimpanan…", fontSize = 13.sp, color = p.ink3, modifier = Modifier.padding(bottom = 120.dp))
        } else {
            val header: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                    if (dir != null) Text(dir, fontSize = 12.sp, color = p.ink3, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 2)
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${items.size} ${c.unit} · ${Fs.size(items.sumOf { it.size })}" + if (c == Cat.LARGE) " · ≥ 50 MB" else "",
                            fontSize = 13.sp, color = p.ink2, modifier = Modifier.weight(1f),
                        )
                        if (dir == null && c != Cat.LARGE) Segmented(listOf("Semua", "Per folder"), if (s.catByFolder) 1 else 0, Modifier.width(176.dp)) {
                            s.catByFolder = it == 1
                        }
                    }
                    if (items.isEmpty()) Empty("Tidak ada ${c.unit} di penyimpanan internal")
                }
            }
            if (byFolder) FolderGroups(s, t, c, items, t.listState("$path#dir"), header)
            else FileList(s, t, items, t.listState(path), t.gridState(path), header = header)
        }
    }
}

@Composable
private fun FolderGroups(s: AppState, t: Tab, c: Cat, items: List<FItem>, state: LazyListState, header: @Composable () -> Unit) {
    val p = pal
    val groups = remember(items) {
        items.groupBy { Fs.parent(it.path) ?: "/" }.entries.sortedByDescending { it.value.size }.map { it.key to it.value }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "header") { header() }
            items(groups, key = { it.first }) { (dir, files) ->
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().rowPress(onLong = { s.newTab(Catalog.path(c, dir)) }) { s.go(t, Catalog.path(c, dir)) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FileIcon(files.first(), 52.dp)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(Fs.label(dir), fontSize = 15.sp, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${files.size} ${c.unit} · ${Fs.size(files.sumOf { it.size })}", fontSize = 12.sp, color = p.ink3)
                        Text(dir.removePrefix(Fs.home).ifEmpty { "/" }, fontSize = 11.sp, color = p.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = p.ink3, modifier = Modifier.size(18.dp))
                }
            }
        }
        val total by remember(state) { derivedStateOf { state.layoutInfo.totalItemsCount } }
        val shown by remember(state) { derivedStateOf { state.layoutInfo.visibleItemsInfo.size } }
        val first by remember(state) { derivedStateOf { state.firstVisibleItemIndex } }
        FastScroller(total, shown, first, state.isScrollInProgress, Modifier.align(Alignment.TopEnd)) { state.scrollToItem(it) }
    }
}