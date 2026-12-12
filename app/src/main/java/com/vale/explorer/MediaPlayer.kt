package com.vale.explorer

import android.app.Activity
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.OpenableColumns
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionOff
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.Subtitles
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.SeekParameters
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import android.view.LayoutInflater
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DefaultLoadControl
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val speeds = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)

/** Pemutar bawaan untuk video dan audio, dengan daftar putar berisi file sejenis di folder yang sama. */
@Composable
fun MediaPlayerScreen(s: AppState, m: MediaOpen) {
    val ctx = LocalContext.current
    val video = m.kind == Kind.VIDEO
    // Decoder perangkat dulu (hemat baterai); FFmpeg dipakai kalau codec tidak didukung perangkat.
    val player = remember {
        ExoPlayer.Builder(ctx, NextRenderersFactory(ctx).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
            // File lokal: mulai putar setelah 250 ms data, tidak menunggu buffer besar.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(2_500, 30_000, 250, 500).build())
            .setSeekBackIncrementMs(5_000).setSeekForwardIncrementMs(5_000)
            .build()
    }
    var listOpen by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1f) }
    var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var title by remember { mutableStateOf(m.items[m.start].name) }
    var artist by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var controls by remember { mutableStateOf(true) }
    var playlist by remember { mutableStateOf(m.items) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(m) {
      try {
        // Hanya file yang dipilih yang diperiksa; daftar putar dibuat tanpa menyentuh disk, jadi video langsung diputar.
        // File yang hanya terbaca lewat ADB/root disalin dulu; daftar putar dibatasi ke file itu saja.
        val start = m.items[m.start]
        val readable = withContext(Dispatchers.IO) { File(start.path).canRead() }
        val list = if (readable) m.items else listOf(start)
        val copy = if (readable) null else withContext(Dispatchers.IO) { Fs.readable(ctx, start) }
        val items = list.map { f ->
            MediaItem.Builder().setUri(Uri.fromFile(copy ?: File(f.path)))
                .setMediaId(f.path).setMediaMetadata(MediaMetadata.Builder().setTitle(f.name).build()).build()
        }
        playlist = list
        player.setMediaItems(items, if (readable) m.start else 0, 0L)
        player.prepare(); player.play()
      } catch (e: kotlinx.coroutines.CancellationException) { throw e
      } catch (e: Exception) { loading = false; err = "File ini tidak bisa dibuka: ${e.message ?: e.javaClass.simpleName}" }
    }

    // Subtitle: nama yang aktif, nyala/mati, dan pemilih file.
    var subName by remember { mutableStateOf<String?>(null) }
    var subsOn by remember { mutableStateOf(true) }
    fun setSubs(on: Boolean) {
        subsOn = on
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on).build()
    }
    val pickSub = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: "subtitle.srt"
        val cur = player.currentMediaItem ?: return@rememberLauncherForActivityResult
        val idx = player.currentMediaItemIndex; val at = player.currentPosition
        player.replaceMediaItem(idx, cur.buildUpon().setSubtitleConfigurations(listOf(subConfig(uri, name))).build())
        player.seekTo(idx, at); player.play()
        subName = name; setSubs(true)
    }
    // Subtitle otomatis (.srt/.vtt/.ass senama di folder yang sama), dicari hanya untuk video yang sedang diputar.
    val subScope = rememberCoroutineScope()
    val subChecked = remember { HashSet<String>() }
    suspend fun attachSubtitle(item: MediaItem) {
        val id = item.mediaId
        if (!subChecked.add(id)) return
        val sf = withContext(Dispatchers.IO) { siblingSubtitle(File(id)) } ?: return
        val idx = player.currentMediaItemIndex
        if (player.currentMediaItem?.mediaId != id) return
        val at = player.currentPosition
        player.replaceMediaItem(idx, item.buildUpon().setSubtitleConfigurations(listOf(subConfig(Uri.fromFile(sf), sf.name))).build())
        player.seekTo(idx, at)
        subName = sf.name
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) { loading = state == Player.STATE_BUFFERING }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                index = player.currentMediaItemIndex; title = item?.mediaMetadata?.title?.toString() ?: title; artist = null; err = null
                subName = item?.localConfiguration?.subtitleConfigurations?.firstOrNull()?.label?.toString()
                if (video && item != null && subName == null) subScope.launch { attachSubtitle(item) }
            }
            override fun onMediaMetadataChanged(md: MediaMetadata) {
                md.title?.let { title = it.toString() }; artist = md.artist?.toString()
            }
            override fun onPlayerError(e: PlaybackException) { loading = false; err = "File ini tidak bisa diputar (${e.errorCodeName})" }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    LaunchedEffect(player) { while (true) { pos = player.currentPosition; dur = player.duration.coerceAtLeast(0L); delay(250) } }
    // Kartu pemutar di notifikasi, pusat kontrol, dan layar kunci.
    MediaSessionFor(ctx, player, title, playing)
    LaunchedEffect(controls, playing) { if (video && controls && playing) { delay(3000); controls = false } }
    // Video tidak berbunyi di belakang; audio tetap jalan saat aplikasi ditinggal sebentar.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (video) player.pause() }

    // Layar penuh: bilah sistem ikut sembunyi bersama kontrol video.
    val view = LocalView.current
    DisposableEffect(video, controls) {
        val win = (ctx as? Activity)?.window
        val c = win?.let { WindowCompat.getInsetsController(it, view) }
        c?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (video && !controls) c?.hide(WindowInsetsCompat.Type.systemBars()) else c?.show(WindowInsetsCompat.Type.systemBars())
        onDispose { c?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    BackHandler { s.openMedia = null }

    // Film lanskap otomatis tampil lanskap; tombol putar layar mengambil alih. Orientasi bebas lagi saat pemutar ditutup.
    val act = ctx as? Activity
    var userOrient by remember { mutableStateOf(false) }
    var vAspect by remember { mutableStateOf(android.util.Rational(16, 9)) }
    val pip = rememberPip(ctx as androidx.activity.ComponentActivity, player, video, playing, vAspect)
    LaunchedEffect(pip.active) { if (pip.active) { controls = false; listOpen = false } }
    DisposableEffect(Unit) { onDispose { act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }
    DisposableEffect(player, video) {
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(vs: VideoSize) {
                if (!video || vs.width == 0 || vs.height == 0) return
                val sideways = vs.unappliedRotationDegrees % 180 != 0
                val w = (if (sideways) vs.height else vs.width) * vs.pixelWidthHeightRatio
                val h = if (sideways) vs.width else vs.height
                vAspect = android.util.Rational(w.toInt().coerceAtLeast(1), h.coerceAtLeast(1))
                if (userOrient) return
                act?.requestedOrientation = if (w > h) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    val rotate = {
        userOrient = true
        val land = ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        act?.requestedOrientation = if (land) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    val toggle = { if (player.isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }
    val prev = { if (player.currentPosition > 3000 || !player.hasPreviousMediaItem()) player.seekTo(0) else player.seekToPreviousMediaItem() }
    val next = { if (player.hasNextMediaItem()) player.seekToNextMediaItem() }
    val sub = "${index + 1} dari ${playlist.size}"

    Box(Modifier.fillMaxSize()) {
    val openOther = { playlist.getOrNull(index)?.let { s.openExternal(it, true) }; Unit }
    if (video) VideoUi(player, playing, pos, dur, title, sub, err, loading, openOther, controls, speed, subName, subsOn, playlist.getOrNull(index)?.let { File(it.path) },
        onControls = { controls = it }, onRotate = rotate, onToggle = toggle, onPrev = prev, onNext = next,
        onSeek = { player.seekTo(it) }, onSpeed = { speed = it; player.setPlaybackSpeed(it) },
        onSubs = ::setSubs, onPickSub = { pickSub.launch(arrayOf("*/*")) }, onList = { listOpen = true }, onPip = pip.enter, onClose = { s.openMedia = null })
    else AudioUi(playlist.getOrNull(index), playing, pos, dur, title, artist, sub, err, speed, repeat,
        onToggle = toggle, onPrev = prev, onNext = next, onSeek = { player.seekTo(it) },
        onSpeed = { speed = it; player.setPlaybackSpeed(it) },
        onRepeat = {
            repeat = when (repeat) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
            player.repeatMode = repeat
        },
        onList = { listOpen = true }, onClose = { s.openMedia = null })
    PlaylistPanel(listOpen, playlist, index, video, onClose = { listOpen = false }) { i -> player.seekTo(i, 0L); player.play(); listOpen = false }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoUi(
    player: ExoPlayer, playing: Boolean, pos: Long, dur: Long, title: String, sub: String, err: String?, loading: Boolean, onOther: () -> Unit, controls: Boolean, speed: Float,
    subName: String?, subsOn: Boolean, file: File?,
    onControls: (Boolean) -> Unit, onRotate: () -> Unit, onToggle: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit,
    onSeek: (Long) -> Unit, onSpeed: (Float) -> Unit, onSubs: (Boolean) -> Unit, onPickSub: () -> Unit, onList: () -> Unit, onPip: () -> Unit, onClose: () -> Unit,
) {
    val ctl by rememberUpdatedState(controls)
    val strip = rememberFrameStrip(file, dur)
    var flash by remember { mutableStateOf<Pair<Boolean, Long>?>(null) } // (maju?, waktu) untuk penanda ±5 dtk
    var boost by remember { mutableStateOf(false) }
    var subMenu by remember { mutableStateOf(false) }
    // Saat penggeser dipegang: jeda, lompat ke frame kunci terdekat (cepat) supaya gambar ikut bergerak; lepas = posisi tepat.
    var scrubbing by remember { mutableStateOf(false) }
    var resume by remember { mutableStateOf(false) }
    var lastSeek by remember { mutableLongStateOf(0L) }
    val scrub: (Float?) -> Unit = { f ->
        if (f != null) {
            if (!scrubbing) { scrubbing = true; resume = player.isPlaying; player.pause(); player.setSeekParameters(SeekParameters.CLOSEST_SYNC) }
            val now = System.currentTimeMillis()
            if (now - lastSeek > 70) { lastSeek = now; player.seekTo((f * player.duration.coerceAtLeast(0)).toLong()) }
        } else if (scrubbing) {
            scrubbing = false; player.setSeekParameters(SeekParameters.EXACT); if (resume) player.play()
        }
    }
    val seekBy = { ms: Long ->
        onSeek((player.currentPosition + ms).coerceIn(0, player.duration.coerceAtLeast(0)))
        flash = (ms > 0) to System.currentTimeMillis()
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).pointerInput(speed) {
            detectTapGestures(
                // Lepas setelah ditahan: kembali ke kecepatan yang dipilih.
                onPress = { tryAwaitRelease(); if (boost) { boost = false; player.setPlaybackSpeed(speed) } },
                // Ketuk di mana saja: jeda/putar. Kontrol tampil saat dijeda.
                // Seperti iOS: ketuk menampilkan atau menyembunyikan kontrol; jeda lewat tombol tengah.
                onTap = { onControls(!ctl) },
                onDoubleTap = { o -> seekBy(if (o.x > size.width / 2) 5_000 else -5_000) },
                // Tahan sisi kanan: 2× selama jari menempel.
                onLongPress = { o -> if (o.x > size.width / 2 && player.isPlaying) { boost = true; player.setPlaybackSpeed(2f) } },
            )
        },
    ) {
        AndroidView(
            factory = {
                (LayoutInflater.from(it).inflate(R.layout.player_view, null) as PlayerView).apply {
                    useController = false
                    this.player = player
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    // Ukuran subtitle tetap (bukan ikut tinggi video), teks putih di latar gelap transparan.
                    subtitleView?.apply {
                        setBottomPaddingFraction(0.08f)
                        setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
                        setStyle(
                            androidx.media3.ui.CaptionStyleCompat(
                                android.graphics.Color.WHITE, 0x99000000.toInt(), android.graphics.Color.TRANSPARENT,
                                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE, android.graphics.Color.WHITE, null,
                            )
                        )
                    }
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
            },
            // Subtitle naik saat kontrol tampil supaya tidak tertutup penggeser.
            update = { it.subtitleView?.setBottomPaddingFraction(if (controls) 0.17f else 0.06f) },
            modifier = Modifier.fillMaxSize(),
        )
        flash?.let { (fwd, at) ->
            LaunchedEffect(at) { delay(650); flash = null }
            Row(
                Modifier.align(if (fwd) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 40.dp)
                    .clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (fwd) Icons.Rounded.Forward5 else Icons.Rounded.Replay5, null, tint = Color.White, modifier = Modifier.size(28.dp))
                Text(if (fwd) "  +5 dtk" else "  −5 dtk", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        AnimatedVisibility(boost, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 64.dp), enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("2×", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Rounded.FastForward, null, tint = Color.White, modifier = Modifier.padding(start = 4.dp).size(20.dp))
            }
        }
        if (loading && err == null && !controls) CircularProgressIndicator(Modifier.align(Alignment.Center).size(36.dp), color = Color.White, strokeWidth = 2.5.dp)
        err?.let {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(it, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                Text(
                    "Buka dengan aplikasi lain", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 16.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.18f))
                        .clickable(onClick = onOther).padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }

        // Kontrol ala iOS: tombol kaca bulat, kapsul aksi di kanan atas, ikon besar tanpa latar di tengah, kapsul penggeser di bawah.
        AnimatedVisibility(controls, enter = fadeIn(tween(180)), exit = fadeOut(tween(220))) {
            Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = 0.32f)) }) {
                Row(
                    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glass(Modifier.size(40.dp), CircleShape) { IconBtn(Icons.Rounded.Close, "Tutup", tint = Color.White, size = 20, onClick = onClose) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        RawText(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(sub, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                    }
                    Glass(Modifier.height(40.dp), RoundedCornerShape(20.dp)) {
                        Row(Modifier.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                IconBtn(
                                    if (subName != null && subsOn) Icons.Rounded.ClosedCaption else Icons.Rounded.ClosedCaptionOff, "Subtitle",
                                    tint = Color.White, size = 20,
                                ) { subMenu = true }
                                Menu(subMenu, { subMenu = false }) {
                                    if (subName != null) MenuItem(if (subsOn) "Matikan subtitle" else "Nyalakan subtitle", if (subsOn) Icons.Rounded.Check else null) {
                                        subMenu = false; onSubs(!subsOn)
                                    }
                                    MenuItem("Pilih file subtitle", Icons.Rounded.Subtitles) { subMenu = false; onPickSub() }
                                }
                            }
                            IconBtn(Icons.Rounded.PlaylistPlay, "Daftar putar", tint = Color.White, size = 20, onClick = onList)
                            IconBtn(Icons.Rounded.PictureInPictureAlt, "Jendela kecil", tint = Color.White, size = 20, onClick = onPip)
                            IconBtn(Icons.Rounded.ScreenRotation, "Putar layar", tint = Color.White, size = 20, onClick = onRotate)
                            SpeedChip(speed, Color.White, onSpeed)
                        }
                    }
                }
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(Icons.Rounded.SkipPrevious, "Sebelumnya", tint = Color.White.copy(alpha = 0.85f), size = 26, onClick = onPrev)
                    IconBtn(Icons.Rounded.Replay5, "Mundur 5 detik", tint = Color.White, size = 34) { seekBy(-5_000) }
                    Box(Modifier.size(72.dp).clip(CircleShape).press(onClick = onToggle), contentAlignment = Alignment.Center) {
                        if (loading && err == null) CircularProgressIndicator(Modifier.size(40.dp), color = Color.White, strokeWidth = 2.5.dp)
                        else Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Jeda" else "Putar", tint = Color.White, modifier = Modifier.size(60.dp))
                    }
                    IconBtn(Icons.Rounded.Forward5, "Maju 5 detik", tint = Color.White, size = 34) { seekBy(5_000) }
                    IconBtn(Icons.Rounded.SkipNext, "Berikutnya", tint = Color.White.copy(alpha = 0.85f), size = 26, onClick = onNext)
                }
                Glass(
                    Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp).fillMaxWidth(),
                    RoundedCornerShape(22.dp),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        SeekBar(
                            pos, dur, Color.White, Color.White.copy(alpha = 0.3f), Color.White.copy(alpha = 0.75f), onSeek,
                            onDrag = { f -> scrub(f) }, preview = { ms -> FramePreview(strip, file, ms, dur) },
                        )
                    }
                }
            }
        }
    }
}
@Composable
private fun AudioUi(
    f: FItem?, playing: Boolean, pos: Long, dur: Long, title: String, artist: String?, sub: String, err: String?, speed: Float, repeat: Int,
    onToggle: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit, onSeek: (Long) -> Unit, onSpeed: (Float) -> Unit, onRepeat: () -> Unit, onList: () -> Unit, onClose: () -> Unit,
) {
    val p = pal
    val ctx = LocalContext.current
    val art by produceState<ImageBitmap?>(null, f?.path) {
        value = f?.let { withContext(Dispatchers.IO) { artwork(ctx, it) } }
    }
    // Sampul mengecil saat dijeda, seperti pemutar musik iOS.
    val sc by animateFloatAsState(if (playing) 1f else 0.86f, spring(dampingRatio = 0.75f, stiffness = 300f), label = "art")
    Column(Modifier.fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Rounded.ArrowBackIosNew, "Tutup", size = 20, onClick = onClose)
            Text("Sedang diputar · $sub", fontSize = 14.sp, color = p.ink2, modifier = Modifier.weight(1f))
            IconBtn(Icons.Rounded.PlaylistPlay, "Daftar putar", onClick = onList)
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            Box(
                Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f)
                    .graphicsLayer { scaleX = sc; scaleY = sc }
                    .shadow(if (playing) 24.dp else 8.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
                    .background(p.surface2),
                contentAlignment = Alignment.Center,
            ) {
                val a = art
                if (a != null) Image(a, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Rounded.MusicNote, null, tint = p.accent, modifier = Modifier.size(96.dp))
            }
            Column(Modifier.fillMaxWidth()) {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(err ?: artist ?: "Artis tidak diketahui", fontSize = 16.sp, color = if (err != null) p.bad else p.ink2, maxLines = 2)
                Spacer(Modifier.height(16.dp))
                SeekBar(pos, dur, p.ink, p.ink.copy(alpha = 0.15f), p.ink3, onSeek)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SpeedChip(speed, p.ink2, onSpeed)
                IconBtn(Icons.Rounded.SkipPrevious, "Sebelumnya", tint = p.ink, size = 36, onClick = onPrev)
                PlayButton(playing, p.btn, p.onBtn, onToggle)
                IconBtn(Icons.Rounded.SkipNext, "Berikutnya", tint = p.ink, size = 36, onClick = onNext)
                IconBtn(
                    if (repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    "Ulang", tint = if (repeat == Player.REPEAT_MODE_OFF) p.ink3 else p.accent, onClick = onRepeat,
                )
            }
        }
    }
}

@Composable
private fun PlayButton(playing: Boolean, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(Modifier.size(72.dp).clip(CircleShape).background(bg).press(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Jeda" else "Putar", tint = fg, modifier = Modifier.size(40.dp))
    }
}

@Composable
private fun SpeedChip(speed: Float, color: Color, onSpeed: (Float) -> Unit) {
    val label = if (speed % 1f == 0f) "${speed.toInt()}×" else "${speed}×".replace('.', ',')
    Text(
        label, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, style = TextStyle(fontFeatureSettings = "tnum"),
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).press { onSpeed(speeds[(speeds.indexOf(speed) + 1) % speeds.size]) }.padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

/**
 * Penggeser posisi tipis ala iOS: menebal saat dipegang, nilai saat diseret dipegang lokal.
 * [onDrag] memberi tahu posisi selama diseret (null = dilepas); [preview] tampil di atas jari.
 */
@Composable
private fun SeekBar(
    pos: Long, dur: Long, active: Color, track: Color, text: Color, onSeek: (Long) -> Unit,
    onDrag: (Float?) -> Unit = {}, preview: (@Composable (Long) -> Unit)? = null,
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val v = drag ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val bar by animateDpAsState(if (drag != null) 10.dp else 5.dp, spring(dampingRatio = 1f, stiffness = 700f), label = "bar")
    val knob by animateDpAsState(if (drag != null) 20.dp else 13.dp, spring(dampingRatio = 0.7f, stiffness = 600f), label = "knob")
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(36.dp)
            .pointerInput(dur) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f); onDrag(drag) },
                    onDragEnd = { val f = drag; drag = null; onDrag(null); f?.let { onSeek((it * dur).toLong()) } },
                    onDragCancel = { drag = null; onDrag(null) },
                ) { ch, _ -> ch.consume(); drag = (ch.position.x / size.width).coerceIn(0f, 1f); onDrag(drag) }
            }
            .pointerInput(dur) { detectTapGestures { o -> onSeek(((o.x / size.width).coerceIn(0f, 1f) * dur).toLong()) } },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(bar).clip(CircleShape).background(track)) {
            Box(Modifier.fillMaxWidth(v).fillMaxHeight().background(active))
        }
        Box(Modifier.offset(x = maxWidth * v - knob / 2).size(knob).shadow(3.dp, CircleShape).clip(CircleShape).background(active))
        if (drag != null && preview != null) {
            val full = constraints.maxWidth
            // Diletakkan di atas penggeser, mengikuti jari, ukurannya ditentukan pratinjau (tegak atau mendatar).
            Box(Modifier.layout { m, _ ->
                val pl = m.measure(androidx.compose.ui.unit.Constraints())
                layout(0, 0) {
                    val x = (full * v - pl.width / 2f).toInt().coerceIn(0, (full - pl.width).coerceAtLeast(0))
                    pl.place(x, -pl.height - 6.dp.roundToPx())
                }
            }) { preview((v * dur).toLong()) }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val at = if (drag != null) (v * dur).toLong() else pos
        Text(time(at), color = text, fontSize = 12.sp, style = TextStyle(fontFeatureSettings = "tnum"))
        Text("-" + time((dur - at).coerceAtLeast(0)), color = text, fontSize = 12.sp, style = TextStyle(fontFeatureSettings = "tnum"))
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val frameIo = Dispatchers.IO.limitedParallelism(1) // MediaMetadataRetriever tidak aman dipakai paralel

/** Deretan frame yang disiapkan di belakang begitu video dibuka, supaya pratinjau saat menggeser tampil seketika. */
private class FrameStrip(val count: Int) {
    val frames = mutableStateMapOf<Int, ImageBitmap>()
    var aspect by mutableFloatStateOf(16f / 9f)
    fun nearest(i: Int): ImageBitmap? {
        for (d in 0 until count) { frames[i - d]?.let { return it }; frames[i + d]?.let { return it } }
        return null
    }
}

/** Urutan kasar-ke-halus (0, akhir, tengah, perempat, …): seluruh durasi cepat tertutup walau belum selesai. */
private fun coarseToFine(n: Int): List<Int> {
    val out = LinkedHashSet<Int>()
    out += 0; out += n - 1
    var step = n
    while (step >= 1) { var i = 0; while (i < n) { out += i; i += step }; step /= 2 }
    return out.toList()
}

@Composable
private fun rememberFrameStrip(file: File?, dur: Long): FrameStrip? {
    if (file == null || dur <= 0) return null
    val strip = remember(file.path, dur) { FrameStrip((dur / 1000).toInt().coerceIn(12, 160)) }
    LaunchedEffect(strip) {
        withContext(stripIo) {
            val r = runCatching { MediaMetadataRetriever().apply { setDataSource(file.path) } }.getOrNull() ?: return@withContext
            try {
                for (i in coarseToFine(strip.count)) {
                    if (!isActive) return@withContext
                    val us = dur * 1000L * i / (strip.count - 1)
                    val b = runCatching {
                        if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 320)
                        else r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }.getOrNull() ?: continue
                    if (strip.frames.isEmpty()) strip.aspect = b.width.toFloat() / b.height.coerceAtLeast(1)
                    strip.frames[i] = b.asImageBitmap()
                }
            } finally { runCatching { r.release() } }
        }
    }
    return strip
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val stripIo = Dispatchers.IO.limitedParallelism(1)

/** Gelembung pratinjau: frame terdekat dari deretan (instan), lalu frame persis saat jari berhenti sebentar. */
@Composable
private fun FramePreview(strip: FrameStrip?, file: File?, ms: Long, dur: Long) {
    val retr = remember(file) { file?.let { f -> runCatching { MediaMetadataRetriever().apply { setDataSource(f.path) } }.getOrNull() } }
    DisposableEffect(retr) { onDispose { runCatching { retr?.release() } } }
    var exact by remember { mutableStateOf<Pair<Long, ImageBitmap>?>(null) }
    val cur by rememberUpdatedState(ms)
    LaunchedEffect(retr) {
        if (retr == null) return@LaunchedEffect
        snapshotFlow { cur }.distinctUntilChanged().collectLatest { at ->
            delay(140)
            withContext(frameIo) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= 27) retr.getScaledFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 360)
                    else retr.getFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull()
            }?.let { exact = at to it.asImageBitmap() }
        }
    }
    val idx = if (strip != null && dur > 0) ((ms.toDouble() / dur) * (strip.count - 1)).toInt().coerceIn(0, strip.count - 1) else -1
    val img = exact?.takeIf { kotlin.math.abs(it.first - ms) < 300 }?.second ?: strip?.takeIf { idx >= 0 }?.nearest(idx)
    val aspect = strip?.aspect ?: (16f / 9f)
    val w = if (aspect < 1f) 108.dp else 176.dp
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.width(w).aspectRatio(aspect).shadow(12.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))
                .background(Color.Black).border(1.5.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(12.dp)),
        ) { img?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } }
        Text(
            time(ms), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}private fun time(ms: Long): String {
    val t = ms / 1000; val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private fun artwork(ctx: android.content.Context, f: FItem): ImageBitmap? = runCatching {
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(Fs.readable(ctx, f).path)
        r.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    } finally { r.release() }
}.getOrNull()

private val subExt = listOf("srt", "vtt", "ass", "ssa", "ttml")

/** Subtitle dengan nama dasar yang sama, mis. film.mp4 → film.srt atau film.id.srt. */
private fun siblingSubtitle(video: File): File? {
    val base = video.nameWithoutExtension
    return video.parentFile?.listFiles()?.filter { it.isFile && it.extension.lowercase() in subExt && it.name.startsWith(base) }
        ?.minByOrNull { it.name.length }
}

@OptIn(UnstableApi::class)
private fun subConfig(uri: Uri, name: String): MediaItem.SubtitleConfiguration =
    MediaItem.SubtitleConfiguration.Builder(uri)
        .setMimeType(
            when (name.substringAfterLast('.').lowercase()) {
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                "ttml" -> MimeTypes.APPLICATION_TTML
                else -> MimeTypes.APPLICATION_SUBRIP
            }
        )
        .setLabel(name)
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .build()
/** Daftar putar di dalam pemutar: pindah file tanpa keluar. Panel meluncur dari kanan. */
@Composable
private fun PlaylistPanel(open: Boolean, items: List<FItem>, current: Int, video: Boolean, onClose: () -> Unit, onPick: (Int) -> Unit) {
    val p = pal
    if (open) BackHandler { onClose() }
    AnimatedVisibility(open, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).pointerInput(Unit) { detectTapGestures { onClose() } })
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        AnimatedVisibility(
            open,
            enter = slideInHorizontally(navSpring) { it },
            exit = slideOutHorizontally(navSpring) { it },
        ) {
            val list = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))
            Column(
                Modifier.fillMaxHeight().widthIn(max = 380.dp).fillMaxWidth(0.86f).background(p.surface)
                    .windowInsetsPadding(WindowInsets.safeDrawing).pointerInput(Unit) { detectTapGestures { } },
            ) {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Daftar putar", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.ink)
                        Text("${items.size} ${if (video) "video" else "lagu"}", fontSize = 12.sp, color = p.ink3)
                    }
                    IconBtn(Icons.Rounded.Close, "Tutup", onClick = onClose)
                }
                HorizontalDivider(color = p.line, thickness = 0.5.dp)
                LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(items, key = { _, f -> f.path }) { i, f ->
                        val on = i == current
                        Row(
                            Modifier.fillMaxWidth().rowPress(on) { onPick(i) }.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ListThumb(f, video)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                RawText(f.name, fontSize = 14.sp, color = if (on) p.accentInk else p.ink, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(Fs.size(f.size), fontSize = 12.sp, color = p.ink3)
                            }
                            if (on) Icon(Icons.Rounded.GraphicEq, "Sedang diputar", tint = p.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListThumb(f: FItem, video: Boolean) {
    val p = pal
    val img by produceState<ImageBitmap?>(Thumbs.peek(f.path)?.asImageBitmap(), f.path) {
        if (video && value == null) value = withContext(Dispatchers.IO) { Thumbs.load(f) }?.asImageBitmap()
    }
    Box(
        Modifier.size(if (video) 72.dp else 44.dp, 44.dp).clip(RoundedCornerShape(8.dp)).background(p.surface2),
        contentAlignment = Alignment.Center,
    ) {
        val b = img
        if (b != null) Image(b, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(if (video) Icons.Rounded.Movie else Icons.Rounded.MusicNote, null, tint = p.ink3, modifier = Modifier.size(20.dp))
    }
}
/** Permukaan kaca gelap tembus pandang untuk kontrol pemutar (tanpa blur agar ringan). */
@Composable
private fun Glass(modifier: Modifier, shape: androidx.compose.ui.graphics.Shape, content: @Composable () -> Unit) {
    Box(
        // Tanpa clip: pratinjau frame di atas penggeser harus boleh keluar dari kapsul.
        modifier.background(Color.White.copy(alpha = 0.14f), shape).border(0.5.dp, Color.White.copy(alpha = 0.12f), shape),
        contentAlignment = Alignment.Center,
    ) { content() }
}