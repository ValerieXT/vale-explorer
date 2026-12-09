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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import kotlinx.coroutines.withContext
import java.io.File

private val speeds = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)

/** Pemutar bawaan untuk video dan audio, dengan daftar putar berisi file sejenis di folder yang sama. */
@Composable
fun MediaPlayerScreen(s: AppState, m: MediaOpen) {
    val ctx = LocalContext.current
    val video = m.kind == Kind.VIDEO
    val player = remember { ExoPlayer.Builder(ctx).build() }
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

    LaunchedEffect(m) {
        // File yang hanya terbaca lewat ADB/root disalin dulu; daftar putar dibatasi ke file itu saja.
        val readable = withContext(Dispatchers.IO) { m.items.all { File(it.path).canRead() } }
        val list = if (readable) m.items else listOf(m.items[m.start])
        val uris = withContext(Dispatchers.IO) { list.map { Uri.fromFile(if (readable) File(it.path) else Fs.readable(ctx, it)) } }
        playlist = list
        player.setMediaItems(
            list.zip(uris).map { (f, u) ->
                MediaItem.Builder().setUri(u).setMediaId(f.path).setMediaMetadata(MediaMetadata.Builder().setTitle(f.name).build()).build()
            },
            if (readable) m.start else 0, 0L,
        )
        player.prepare(); player.play()
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                index = player.currentMediaItemIndex; title = item?.mediaMetadata?.title?.toString() ?: title; artist = null; err = null
            }
            override fun onMediaMetadataChanged(md: MediaMetadata) {
                md.title?.let { title = it.toString() }; artist = md.artist?.toString()
            }
            override fun onPlayerError(e: PlaybackException) { err = "File ini tidak bisa diputar (${e.errorCodeName})" }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    LaunchedEffect(player) { while (true) { pos = player.currentPosition; dur = player.duration.coerceAtLeast(0L); delay(250) } }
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

    val toggle = { if (player.isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }
    val prev = { if (player.currentPosition > 3000 || !player.hasPreviousMediaItem()) player.seekTo(0) else player.seekToPreviousMediaItem() }
    val next = { if (player.hasNextMediaItem()) player.seekToNextMediaItem() }
    val sub = "${index + 1} dari ${playlist.size}"

    if (video) VideoUi(player, playing, pos, dur, title, sub, err, controls, speed,
        onControls = { controls = it }, onToggle = toggle, onPrev = prev, onNext = next,
        onSeek = { player.seekTo(it) }, onSpeed = { speed = it; player.setPlaybackSpeed(it) }, onClose = { s.openMedia = null })
    else AudioUi(playlist.getOrNull(index), playing, pos, dur, title, artist, sub, err, speed, repeat,
        onToggle = toggle, onPrev = prev, onNext = next, onSeek = { player.seekTo(it) },
        onSpeed = { speed = it; player.setPlaybackSpeed(it) },
        onRepeat = {
            repeat = when (repeat) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
            player.repeatMode = repeat
        },
        onClose = { s.openMedia = null })
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoUi(
    player: ExoPlayer, playing: Boolean, pos: Long, dur: Long, title: String, sub: String, err: String?, controls: Boolean, speed: Float,
    onControls: (Boolean) -> Unit, onToggle: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit,
    onSeek: (Long) -> Unit, onSpeed: (Float) -> Unit, onClose: () -> Unit,
) {
    var flash by remember { mutableStateOf<Pair<Boolean, Long>?>(null) } // (maju?, waktu) untuk penanda ±10 dtk
    Box(
        Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
            detectTapGestures(
                onTap = { onControls(!controls) },
                onDoubleTap = { o ->
                    val fwd = o.x > size.width / 2
                    onSeek((player.currentPosition + if (fwd) 10_000 else -10_000).coerceIn(0, player.duration.coerceAtLeast(0)))
                    flash = fwd to System.currentTimeMillis()
                },
            )
        },
    ) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    useController = false
                    this.player = player
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        flash?.let { (fwd, at) ->
            LaunchedEffect(at) { delay(600); flash = null }
            Box(Modifier.align(if (fwd) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 48.dp)) {
                Icon(if (fwd) Icons.Rounded.Forward10 else Icons.Rounded.Replay10, null, tint = Color.White, modifier = Modifier.size(44.dp)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).padding(6.dp))
            }
        }
        err?.let { Text(it, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(32.dp)) }

        AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f))) {
                Row(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                        .windowInsetsPadding(WindowInsets.safeDrawing).height(56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBtn(Icons.Rounded.ArrowBackIosNew, "Tutup", tint = Color.White, size = 20, onClick = onClose)
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(sub, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    }
                    SpeedChip(speed, Color.White, onSpeed)
                }
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(Icons.Rounded.SkipPrevious, "Sebelumnya", tint = Color.White, size = 32, onClick = onPrev)
                    PlayButton(playing, Color.White.copy(alpha = 0.18f), Color.White, onToggle)
                    IconBtn(Icons.Rounded.SkipNext, "Berikutnya", tint = Color.White, size = 32, onClick = onNext)
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                        .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 8.dp),
                ) { SeekBar(pos, dur, Color.White, Color.White.copy(alpha = 0.3f), Color.White.copy(alpha = 0.75f), onSeek) }
            }
        }
    }
}

@Composable
private fun AudioUi(
    f: FItem?, playing: Boolean, pos: Long, dur: Long, title: String, artist: String?, sub: String, err: String?, speed: Float, repeat: Int,
    onToggle: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit, onSeek: (Long) -> Unit, onSpeed: (Float) -> Unit, onRepeat: () -> Unit, onClose: () -> Unit,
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

/** Penggeser posisi: nilai saat diseret dipegang lokal supaya tidak melompat-lompat mengikuti pemutar. */
@Composable
private fun SeekBar(pos: Long, dur: Long, active: Color, track: Color, text: Color, onSeek: (Long) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val v = drag ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    Slider(
        value = v, onValueChange = { drag = it },
        onValueChangeFinished = { drag?.let { onSeek((it * dur).toLong()) }; drag = null },
        colors = SliderDefaults.colors(thumbColor = active, activeTrackColor = active, inactiveTrackColor = track),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(time(if (drag != null) (v * dur).toLong() else pos), color = text, fontSize = 12.sp, style = TextStyle(fontFeatureSettings = "tnum"))
        Text("-" + time((dur - (if (drag != null) (v * dur).toLong() else pos)).coerceAtLeast(0)), color = text, fontSize = 12.sp, style = TextStyle(fontFeatureSettings = "tnum"))
    }
}

private fun time(ms: Long): String {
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
