package com.vale.explorer

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Item terpilih yang sedang dipratinjau; daftarnya dibekukan saat dibuka supaya item yang dilepas tetap bisa dipilih lagi. */
class SelPreview(val tab: Tab, val items: List<FItem>)

/**
 * Popup pratinjau di tengah layar, dengan layar di belakangnya diburamkan (lihat [ExplorerApp]).
 * Dibuka dari tombol Lihat di bar seleksi (semua item terpilih) atau dengan menahan thumbnail satu item.
 * Geser kiri/kanan antar item: foto tampil utuh, video bisa diputar, folder dan file lain menampilkan keterangannya.
 * Tombol di tiap halaman memilih atau melepas item itu, supaya tidak salah salin, pindah, kirim, atau hapus.
 * Ketuk di luar kartu atau tombol kembali untuk menutup.
 */
@Composable
fun AnimatedVisibilityScope.SelectionPreview(s: AppState, pv: SelPreview) {
    val p = pal
    val t = pv.tab
    val items = pv.items
    val pager = rememberPagerState { items.size }
    BackHandler { s.preview = null }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Latar gelap di belakang kartu: ketuk untuk menutup. Kartu di atasnya menerima ketukannya sendiri.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).pointerInput(Unit) { detectTapGestures { s.preview = null } })
        Column(
            Modifier.animateEnterExit(
                enter = scaleIn(spring(dampingRatio = 1f, stiffness = 500f), initialScale = 0.9f),
                exit = scaleOut(spring(dampingRatio = 1f, stiffness = 700f), targetScale = 0.94f),
            )
                .swipeDown { s.preview = null }
                .fillMaxWidth(0.88f).fillMaxHeight(0.82f)
                .shadow(24.dp, RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp)).background(p.surface),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pratinjau", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.ink)
                    val n = t.selected.size
                    RawText(
                        if (items.size > 1) "${pager.currentPage + 1} / ${items.size}" + if (n > 0) " · $n ${I18n.tr("dipilih")}" else ""
                        else if (n > 0) "$n ${I18n.tr("dipilih")}" else "",
                        fontSize = 12.sp, color = p.ink3,
                    )
                }
                IconBtn(Icons.Rounded.Close, "Tutup") { s.preview = null }
            }
            HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 1, key = { items[it].path }) { i ->
                PreviewPage(s, t, items[i], current = pager.currentPage == i)
            }
        }
    }
}

/** Keterangan yang perlu membaca file, plus rasio lebar/tinggi media (null kalau bukan foto/video). */
private class Info(val aspect: Float?, val rows: List<Pair<String, String>>)

/**
 * Tegak: media di atas mengisi sisa tinggi, keterangan rapat di bawah.
 * Mendatar: media di kiri, keterangan di kanan. Lebar media mengikuti rasionya (video mendatar melebar, foto tegak menyempit),
 * keterangan mengambil sisanya tapi selalu minimal [INFO_MIN].
 */
@Composable
private fun PreviewPage(s: AppState, t: Tab, f: FItem, current: Boolean) {
    val ctx = LocalContext.current
    val info by produceState(Info(null, emptyList()), f.path) { value = withContext(Dispatchers.IO) { details(ctx, f) } }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 14.dp).padding(top = 8.dp)) {
        if (maxWidth > maxHeight) {
            val gap = 14.dp
            val room = maxWidth - INFO_MIN - gap
            val fit = maxHeight * (info.aspect ?: 1f)
            val mediaW = minOf(room, fit).coerceAtLeast(maxWidth * 0.35f)
            Row(Modifier.fillMaxSize().padding(bottom = 14.dp)) {
                Media(f, current && s.openMedia == null, Modifier.width(mediaW).fillMaxHeight())
                Column(Modifier.weight(1f).padding(start = gap).verticalScroll(rememberScrollState())) {
                    Details(s, t, f, info)
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Media(f, current && s.openMedia == null, Modifier.fillMaxWidth().weight(1f))
                Details(s, t, f, info, Modifier.padding(top = 10.dp, bottom = 14.dp))
            }
        }
    }
}

private val INFO_MIN = 200.dp

@Composable
private fun Media(f: FItem, current: Boolean, modifier: Modifier) {
    val p = pal
    Box(
        modifier.clip(RoundedCornerShape(16.dp)).background(if (f.kind == Kind.VIDEO || f.kind == Kind.AUDIO) Color.Black else p.surface2),
        contentAlignment = Alignment.Center,
    ) {
        when (f.kind) {
            Kind.IMAGE -> PreviewImage(f)
            Kind.VIDEO, Kind.AUDIO -> PreviewVideo(f, current)
            else -> Icon(kindIcon(f.kind), null, tint = if (f.isDir) p.accent else p.ink2, modifier = Modifier.size(64.dp))
        }
    }
}

@Composable
private fun Details(s: AppState, t: Tab, f: FItem, info: Info, modifier: Modifier = Modifier) {
    val p = pal
    val on = t.selected.containsKey(f.path)
    Column(modifier) {
        RawText(
            f.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = p.ink, maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Facts(f, info.rows)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(if (on) "Dipilih" else "Pilih", if (on) Icons.Rounded.Check else null, on) { s.toggle(t, f) }
            // Penampil bawaan (foto, video/audio, PDF) tampil di atas pratinjau.
            if (f.kind == Kind.IMAGE || f.kind == Kind.VIDEO || f.kind == Kind.AUDIO || f.kind == Kind.PDF) Pill("Buka", Icons.Rounded.OpenInFull, false) { s.openFile(f) }
        }
    }
}

@Composable
private fun Pill(label: String, icon: ImageVector?, on: Boolean, onClick: () -> Unit) {
    val p = pal
    Row(
        Modifier.clip(CircleShape).background(if (on) p.accent else p.surface2).press(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = if (on) p.onAccent else p.ink, modifier = Modifier.size(18.dp).padding(end = 2.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) p.onAccent else p.ink, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun PreviewImage(f: FItem) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(Thumbs.peek(f.path)?.asImageBitmap(), f.path) {
        withContext(Dispatchers.IO) { decode(ctx, f) }?.let { value = it.asImageBitmap() }
    }
    val b = bmp
    if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) else Spinner()
}

/** Halaman yang sedang tampil langsung diputar; halaman lain cukup gambar sampul supaya pemutarnya dilepas. */
@Composable
private fun PreviewVideo(f: FItem, current: Boolean) {
    if (current) {
        VideoBox(f)
        return
    }
    val thumb by produceState<ImageBitmap?>(Thumbs.peek(f.path)?.asImageBitmap(), f.path) {
        if (value == null) value = withContext(Dispatchers.IO) { Thumbs.load(f) }?.asImageBitmap()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        Box(Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, "Putar", tint = Color.White, modifier = Modifier.size(36.dp))
        }
    }
}

@Composable
private fun VideoBox(f: FItem) {
    val ctx = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(ctx, NextRenderersFactory(ctx).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
            .setSeekBackIncrementMs(5_000).setSeekForwardIncrementMs(5_000).build()
    }
    LaunchedEffect(f.path) {
        val file = withContext(Dispatchers.IO) { Fs.readable(ctx, f) }
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
        player.play()
    }
    DisposableEffect(player) { onDispose { player.release() } }
    // Pratinjau tidak diputar di latar belakang; PiP hanya untuk pemutar penuh.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    AndroidView(
        factory = {
            (LayoutInflater.from(it).inflate(R.layout.player_view, null) as PlayerView).apply {
                this.player = player
                useController = true
                controllerAutoShow = false
                controllerShowTimeoutMs = 1500
                setShowNextButton(false)
                setShowPreviousButton(false)
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun Facts(f: FItem, extra: List<Pair<String, String>>) {
    val p = pal
    val rows = buildList {
        add("Jenis" to if (f.isDir) I18n.tr("Folder") else f.ext.uppercase().ifEmpty { "File" })
        if (!f.isDir) add("Ukuran" to Fs.size(f.size))
        add("Diubah" to Fs.date(f.modified))
        add("Lokasi" to (Fs.parent(f.path) ?: "/"))
        addAll(extra)
    }
    Column(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface)) {
        rows.forEachIndexed { i, (k, v) ->
            if (i > 0) HorizontalDivider(color = p.line, thickness = 0.5.dp, modifier = Modifier.padding(start = 14.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text(k, fontSize = 13.sp, color = p.ink3, modifier = Modifier.width(80.dp))
                RawText(v, fontSize = 13.sp, color = p.ink, maxLines = 2, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Keterangan tambahan yang perlu membaca file: isi folder, resolusi foto, durasi dan resolusi video/audio. */
private fun details(ctx: Context, f: FItem): Info = runCatching {
    when {
        f.isDir -> Info(null, listOfNotNull(
            File(f.path).list()?.size?.let { "Isi" to "$it item" },
            "Ukuran" to Fs.size(Fs.sizeOf(f.path)),
        ))
        f.kind == Kind.IMAGE -> {
            val path = Fs.readable(ctx, f).path
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            // Foto kamera tegak sering disimpan mendatar dengan tanda EXIF: tukar sisi seperti tampilannya.
            val turned = runCatching {
                android.media.ExifInterface(path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) in 5..8
            }.getOrDefault(false)
            val (w, h) = if (turned) o.outHeight to o.outWidth else o.outWidth to o.outHeight
            if (w > 0 && h > 0) Info(w.toFloat() / h, listOf("Resolusi" to "$w × $h")) else Info(null, emptyList())
        }
        f.kind == Kind.VIDEO || f.kind == Kind.AUDIO -> {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(Fs.readable(ctx, f).path)
                val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                // Video tegak disimpan mendatar dengan tanda rotasi: tukar supaya resolusi sesuai tampilan.
                val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val vw = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                val vh = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                val (w, h) = if (rot % 180 == 0) vw to vh else vh to vw
                val wf = w?.toFloatOrNull()
                val hf = h?.toFloatOrNull()
                Info(
                    if (wf != null && hf != null && hf > 0f) wf / hf else null,
                    listOfNotNull(
                        ms?.let { "Durasi" to duration(it) },
                        if (w != null && h != null) "Resolusi" to "$w × $h" else null,
                    ),
                )
            } finally {
                r.release()
            }
        }
        else -> Info(null, emptyList())
    }
}.getOrDefault(Info(null, emptyList()))

private fun duration(ms: Long): String {
    val sec = ms / 1000
    val h = sec / 3600
    val m = sec % 3600 / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
