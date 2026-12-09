package com.vale.explorer

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** PdfRenderer hanya boleh membuka satu halaman sekaligus: semua render lewat satu thread. */
private class Pdf(file: java.io.File) {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val r = PdfRenderer(pfd)
    @OptIn(ExperimentalCoroutinesApi::class)
    val io = Dispatchers.IO.limitedParallelism(1)
    val count = r.pageCount
    val ratios: List<Float> = (0 until count).map { i -> r.openPage(i).use { it.width.toFloat() / it.height } }
    private val cache = object : LruCache<Int, Bitmap>(64 * 1024 * 1024) { override fun sizeOf(k: Int, v: Bitmap) = v.byteCount }

    fun render(i: Int, widthPx: Int): Bitmap = cache.get(i)?.takeIf { it.width >= widthPx } ?: r.openPage(i).use { pg ->
        val w = widthPx.coerceAtMost(2400)
        val bmp = Bitmap.createBitmap(w, (w / ratios[i]).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.WHITE)
        pg.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bmp.also { cache.put(i, it) }
    }

    fun close() { runCatching { r.close(); pfd.close() } }
}

@Composable
fun PdfViewer(s: AppState, f: FItem) {
    val p = pal
    val ctx = LocalContext.current
    BackHandler { s.pdf = null }
    val doc by produceState<Result<Pdf>?>(null, f.path) {
        value = withContext(Dispatchers.IO) { runCatching { Pdf(Fs.readable(ctx, f)) } }
    }
    // Tangkap nilainya: kalau membaca `doc` saat dispose, yang tertutup justru dokumen yang baru dibuka.
    val opened = doc
    DisposableEffect(opened) { onDispose { opened?.getOrNull()?.close() } }

    Column(Modifier.fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Rounded.Close, "Tutup") { s.pdf = null }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(f.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    Fs.size(f.size) + (doc?.getOrNull()?.let { " · ${it.count} halaman" } ?: ""),
                    fontSize = 12.sp, color = p.ink3,
                )
            }
            IconBtn(Icons.Rounded.Share, "Bagikan") { s.share(listOf(f)) }
            IconBtn(Icons.Rounded.OpenInNew, "Buka dengan") { s.openExternal(f, chooser = true) }
        }
        HorizontalDivider(color = p.line, thickness = 0.5.dp)
        val d = doc
        when {
            d == null -> Spinner()
            d.isFailure -> Empty(
                when (d.exceptionOrNull()) {
                    is SecurityException -> "PDF ini dikunci kata sandi. Buka dengan aplikasi lain lewat tombol di atas."
                    else -> "PDF tidak bisa dibuka. File mungkin rusak."
                }
            )
            else -> Pages(d.getOrThrow())
        }
    }
}

@Composable
private fun Pages(doc: Pdf) {
    val p = pal
    val list = rememberLazyListState()
    val scale = remember { Animatable(1f) }
    val off = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    var showPage by remember { mutableStateOf(true) }
    LaunchedEffect(list) {
        snapshotFlow { list.firstVisibleItemIndex to list.isScrollInProgress }.collect { (_, scrolling) ->
            if (scrolling) showPage = true else { delay(1500); showPage = false }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(if (p == DarkPal) Color(0xFF050506) else Color(0xFFE6E6EA))) {
        val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
        val maxX = { widthPx * (scale.value - 1) / 2f }
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        scope.launch {
                            val target = if (scale.value < 1.5f) 2f else 1f
                            launch { off.animateTo(Offset.Zero, spring(dampingRatio = 1f, stiffness = 380f)) }
                            scale.animateTo(target, spring(dampingRatio = 1f, stiffness = 380f))
                        }
                    })
                }
                .pointerInput(Unit) {
                    // Cubit dua jari untuk zoom; satu jari tetap menggulir halaman.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val ev = awaitPointerEvent()
                            if (ev.changes.count { it.pressed } >= 2) {
                                val ns = (scale.value * ev.calculateZoom()).coerceIn(1f, 4f)
                                val cx = ev.calculateCentroid().x - widthPx / 2f
                                val nx = ((off.value.x - cx) * (ns / scale.value) + cx + ev.calculatePan().x)
                                    .coerceIn(-widthPx * (ns - 1) / 2f, widthPx * (ns - 1) / 2f)
                                scope.launch { scale.snapTo(ns); off.snapTo(Offset(nx, 0f)) }
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                    }
                }
                .draggable(
                    rememberDraggableState { dx -> scope.launch { off.snapTo(Offset((off.value.x + dx).coerceIn(-maxX(), maxX()), 0f)) } },
                    Orientation.Horizontal, enabled = scale.value > 1.01f,
                ),
        ) {
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale.value; scaleY = scale.value
                    translationX = off.value.x
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                },
            ) {
                items(doc.count) { i ->
                    val img by produceState<Result<ImageBitmap>?>(null, i) {
                        value = withContext(doc.io) { runCatching { doc.render(i, widthPx * 2).asImageBitmap() } }
                    }
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(doc.ratios[i]).shadow(2.dp, RoundedCornerShape(4.dp))
                            .clip(RoundedCornerShape(4.dp)).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        val r = img
                        when {
                            r == null -> CircularProgressIndicator(Modifier.padding(24.dp), color = Color(0xFFB0B0B8), strokeWidth = 2.dp)
                            r.isFailure -> Text("Halaman ${i + 1} gagal dimuat", color = Color(0xFF8A8A91), fontSize = 13.sp)
                            else -> Image(r.getOrThrow(), "Halaman ${i + 1}", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        AnimatedVisibility(showPage, Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp), enter = fadeIn(), exit = fadeOut()) {
            Text(
                "${list.firstVisibleItemIndex + 1} / ${doc.count}", color = Color.White, fontSize = 13.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}
