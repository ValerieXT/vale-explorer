package com.vale.explorer

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper

/**
 * Pemutar di luar aplikasi: sesi media (kartu pemutar di pusat kontrol, layar kunci, kapsul status bar One UI)
 * dan Picture-in-Picture untuk video.
 */
object MediaNote {
    private const val ID = 7301
    private const val CHANNEL = "media"

    @OptIn(UnstableApi::class)
    fun show(ctx: Context, session: MediaSession, title: String, playing: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Pemutar media", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        // Tombol, penggeser, dan sampul diambil sistem dari sesi media; animasi kartunya digambar One UI.
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(title)
            .setContentText("Vale Explorer")
            .setStyle(MediaStyleNotificationHelper.MediaStyle(session))
            .setContentIntent(session.sessionActivity)
            .setOngoing(playing)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(ID, n) }
    }

    fun cancel(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID)
}

/** Sesi media selama pemutar terbuka, plus notifikasinya yang ikut berubah saat judul atau status putar berganti. */
@OptIn(UnstableApi::class)
@Composable
fun MediaSessionFor(ctx: Context, player: Player, title: String, playing: Boolean) {
    val session = remember(player) {
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        MediaSession.Builder(ctx, player).setId("vale-${System.nanoTime()}").setSessionActivity(open).build()
    }
    DisposableEffect(session) { onDispose { MediaNote.cancel(ctx); session.release() } }
    // Android 13+: kartu pemutar butuh izin notifikasi; diminta sekali saat pemutar pertama dibuka.
    var asked by remember { mutableStateOf(false) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        if (it) MediaNote.show(ctx, session, title, playing)
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && !asked &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            asked = true; ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(session, title, playing) { MediaNote.show(ctx, session, title, playing) }
}

private const val PIP_ACTION = "com.vale.explorer.PIP"

/**
 * Picture-in-Picture: otomatis saat aplikasi ditinggal ketika video berjalan (Android 12+), atau lewat [enter].
 * Jendela kecil berisi mundur 5 dtk, putar/jeda, maju 5 dtk. Mengembalikan apakah sedang dalam PiP.
 */
class PipControl(val active: Boolean, val enter: () -> Unit)

@Composable
fun rememberPip(act: ComponentActivity, player: Player, enabled: Boolean, playing: Boolean, aspect: Rational): PipControl {
    var inPip by remember { mutableStateOf(act.isInPictureInPictureMode) }
    DisposableEffect(act) {
        val l = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        act.addOnPictureInPictureModeChangedListener(l)
        onDispose { act.removeOnPictureInPictureModeChangedListener(l) }
    }
    // Tombol di jendela PiP dikirim sebagai siaran ke aplikasi sendiri.
    DisposableEffect(player) {
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.getIntExtra("cmd", 0)) {
                    1 -> player.seekTo((player.currentPosition - 5_000).coerceAtLeast(0))
                    2 -> if (player.isPlaying) player.pause() else player.play()
                    3 -> player.seekTo(player.currentPosition + 5_000)
                }
            }
        }
        ContextCompat.registerReceiver(act, rx, IntentFilter(PIP_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { act.unregisterReceiver(rx) }
    }
    fun action(cmd: Int, icon: Int, label: String) = RemoteAction(
        Icon.createWithResource(act, icon), tr(label), tr(label),
        PendingIntent.getBroadcast(act, cmd, Intent(PIP_ACTION).setPackage(act.packageName).putExtra("cmd", cmd), PendingIntent.FLAG_IMMUTABLE),
    )
    fun params(): PictureInPictureParams {
        // Android menolak rasio di luar 1:2,39 … 2,39:1.
        val r = aspect.toFloat().coerceIn(1 / 2.39f, 2.39f)
        val safe = if (r == aspect.toFloat()) aspect else Rational((r * 1000).toInt(), 1000)
        return PictureInPictureParams.Builder()
            .setAspectRatio(safe)
            .setActions(listOf(
                action(1, R.drawable.pip_rewind, "Mundur 5 detik"),
                action(2, if (playing) R.drawable.pip_pause else R.drawable.pip_play, if (playing) "Jeda" else "Putar"),
                action(3, R.drawable.pip_forward, "Maju 5 detik"),
            ))
            .apply { if (Build.VERSION.SDK_INT >= 31) { setAutoEnterEnabled(enabled && playing); setSeamlessResizeEnabled(true) } }
            .build()
    }
    LaunchedEffect(enabled, playing, aspect) { if (enabled) runCatching { act.setPictureInPictureParams(params()) } }
    DisposableEffect(enabled) {
        // Android 8–11 tidak punya masuk-otomatis: pakai saat pengguna meninggalkan aplikasi.
        PipHook.onLeave = if (enabled && Build.VERSION.SDK_INT < 31) ({ if (player.isPlaying) runCatching { act.enterPictureInPictureMode(params()) } }) else null
        onDispose {
            PipHook.onLeave = null
            if (Build.VERSION.SDK_INT >= 31) runCatching { act.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) }
        }
    }
    return PipControl(inPip) { runCatching { act.enterPictureInPictureMode(params()) } }
}

object PipHook { var onLeave: (() -> Unit)? = null }
