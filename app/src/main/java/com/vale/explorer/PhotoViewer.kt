package com.vale.explorer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

/** Penampil foto: geser antar foto di folder, cubit untuk zoom, ketuk dua kali, tarik ke bawah untuk menutup. */
@Composable
fun PhotoViewer(s: AppState, m: MediaOpen) {
    val pager = rememberPagerState(m.start) { m.items.size }
    var chrome by remember { mutableStateOf(true) }
    val zoomed = remember { mutableStateMapOf<Int, Boolean>() }
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val dismissPx = with(LocalDensity.current) { 140.dp.toPx() }
    BackHandler { s.openMedia = null }

    val pull = (abs(drag.value) / (dismissPx * 3)).coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 1f - pull * 0.9f))) {
        HorizontalPager(
            pager,
            userScrollEnabled = zoomed[pager.currentPage] != true,
            beyondViewportPageCount = 1,
            key = { m.items[it].path },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                translationY = drag.value
                val sc = 1f - pull * 0.25f
                scaleX = sc; scaleY = sc
            },
        ) { page ->
            ZoomImage(
                m.items[page],
                onTap = { chrome = !chrome },
                onZoom = { zoomed[page] = it },
                onPull = { dy -> scope.launch { drag.snapTo(drag.value + dy) } },
                onRelease = {
                    scope.launch {
                        if (abs(drag.value) > dismissPx) s.openMedia = null
                        else drag.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 500f))
                    }
                },
            )
        }

        val cur = m.items.getOrNull(pager.currentPage)
        AnimatedVisibility(chrome && pull < 0.05f, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)))
                        .windowInsetsPadding(WindowInsets.safeDrawing).height(56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBtn(Icons.Rounded.ArrowBackIosNew, "Tutup", tint = Color.White, size = 20) { s.openMedia = null }
                    Column(Modifier.weight(1f)) {
                        Text(cur?.name ?: "", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${pager.currentPage + 1} dari ${m.items.size}" + (cur?.let { " · ${Fs.size(it.size)}" } ?: ""),
                            color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))))
                        .windowInsetsPadding(WindowInsets.safeDrawing).padding(vertical = 8.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
                ) {
                    cur?.let { f ->
                        IconBtn(Icons.Rounded.Share, "Bagikan", tint = Color.White) { s.share(listOf(f)) }
                        IconBtn(Icons.Rounded.OpenInNew, "Buka dengan", tint = Color.White) { s.openExternal(f, chooser = true) }
                        IconBtn(Icons.Rounded.Info, "Properti", tint = Color.White) { s.dialog = Dlg.Props(f) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomImage(f: FItem, onTap: () -> Unit, onZoom: (Boolean) -> Unit, onPull: (Float) -> Unit, onRelease: () -> Unit) {
    val ctx = LocalContext.current
    val img by produceState<ImageBitmap?>(null, f.path) { value = withContext(Dispatchers.IO) { decode(ctx, f) }?.asImageBitmap() }
    val scale = remember { Animatable(1f) }
    val off = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()

    fun clamp(o: Offset, sc: Float): Offset {
        val mx = box.width * (sc - 1) / 2f; val my = box.height * (sc - 1) / 2f
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }

    Box(
        Modifier.fillMaxSize().onSizeChanged { box = it }
            .pointerInput(f.path) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { p ->
                        scope.launch {
                            val zoomIn = scale.value < 1.5f
                            val target = if (zoomIn) 2.6f else 1f
                            // Perbesar tepat di titik yang diketuk.
                            val c = Offset(p.x - box.width / 2f, p.y - box.height / 2f)
                            val to = if (zoomIn) clamp(-c * (target - 1f), target) else Offset.Zero
                            onZoom(zoomIn)
                            launch { off.animateTo(to, spring(dampingRatio = 1f, stiffness = 380f)) }
                            scale.animateTo(target, spring(dampingRatio = 1f, stiffness = 380f))
                        }
                    },
                )
            }
            .pointerInput(f.path) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var pulling = false; var decided = false; var moved = Offset.Zero
                    do {
                        val ev = awaitPointerEvent()
                        val fingers = ev.changes.count { it.pressed }
                        if (fingers >= 2 || scale.value > 1.01f) {
                            // Zoom di sekitar titik tengah jari, geser saat sudah diperbesar.
                            val z = ev.calculateZoom(); val pan = ev.calculatePan()
                            val cen = ev.calculateCentroid(useCurrent = false).let { Offset(it.x - box.width / 2f, it.y - box.height / 2f) }
                            val ns = (scale.value * z).coerceIn(1f, 6f)
                            val no = clamp((off.value - cen) * (ns / scale.value) + cen + pan, ns)
                            scope.launch { scale.snapTo(ns); off.snapTo(no) }
                            onZoom(ns > 1.01f)
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else {
                            moved += ev.calculatePan()
                            if (!decided && moved.getDistance() > viewConfiguration.touchSlop) {
                                decided = true; pulling = abs(moved.y) > abs(moved.x) * 1.3f
                            }
                            if (pulling) { onPull(ev.calculatePan().y); ev.changes.forEach { it.consume() } }
                        }
                    } while (ev.changes.any { it.pressed })
                    if (pulling) onRelease()
                    if (scale.value < 1.02f) scope.launch { scale.snapTo(1f); off.snapTo(Offset.Zero); onZoom(false) }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val b = img
        if (b == null) CircularProgressIndicator(color = Color.White.copy(alpha = 0.6f), strokeWidth = 2.dp)
        else Image(
            b, f.name, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale.value; scaleY = scale.value
                translationX = off.value.x; translationY = off.value.y
            },
        )
    }
}

/** Dekode dengan sampling (maks ~2560 px) dan putar sesuai EXIF, supaya foto kamera tidak miring. */
internal fun decode(ctx: Context, f: FItem): Bitmap? = runCatching {
    val file = Fs.readable(ctx, f)
    if (f.ext in Raw.exts) return Raw.decode(file.path, 2560)?.let { Raw.rotate(it, file.path) }
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, o)
    var smp = 1
    while (max(o.outWidth, o.outHeight) / smp > 2560) smp *= 2
    val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = smp }) ?: return null
    val deg = runCatching {
        when (android.media.ExifInterface(file.path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    }.getOrDefault(0f)
    if (deg == 0f) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
}.getOrNull()
