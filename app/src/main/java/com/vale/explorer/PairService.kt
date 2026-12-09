package com.vale.explorer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Memasangkan ADB bawaan. Dialog kode pasangan di Pengaturan tertutup kalau pengguna pindah aplikasi,
 * jadi kodenya diketik di balasan notifikasi. Layanan latar depan perlu karena Android membekukan
 * aplikasi di belakang, dan pencarian mDNS harus tetap jalan selama pengguna di Pengaturan.
 */
class PairService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var search: Job? = null
    private var target: Pair<String, Int>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CODE -> {
                val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString()?.filter { it.isDigit() }
                val t = target
                if (code.isNullOrEmpty() || t == null) notifyWaiting("Kode kosong. Ketik 6 digit kode pasangan.")
                else pair(t, code)
            }
            ACTION_STOP -> finish()
            else -> start()
        }
        return START_NOT_STICKY
    }

    private fun start() {
        channel(this)
        val n = base("Mencari layanan pasangan", "Di Wireless debugging, ketuk “Pasangkan perangkat dengan kode pasangan”.")
            .setProgress(0, 0, true).build()
        ServiceCompat.startForeground(
            this, NOTIF_ID, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        LocalAdb.state.value = LocalAdb.St.Searching
        search?.cancel()
        search = scope.launch {
            val found = LocalAdb.findPairing(this@PairService, 5 * 60_000L)
            if (found == null) {
                LocalAdb.state.value = LocalAdb.St.Failed("Layanan pasangan tidak ditemukan. Pastikan HP tersambung ke Wi-Fi dan dialog kode pasangan terbuka.")
                done("Pemasangan dihentikan", "Layanan pasangan tidak ditemukan dalam 5 menit.")
                return@launch
            }
            target = found
            LocalAdb.state.value = LocalAdb.St.WaitCode
            notifyWaiting(null)
        }
    }

    private fun notifyWaiting(error: String?) {
        val reply = PendingIntent.getService(
            this, 1, Intent(this, PairService::class.java).setAction(ACTION_CODE),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
        )
        val input = RemoteInput.Builder(KEY_CODE).setLabel("Kode pasangan").build()
        val action = NotificationCompat.Action.Builder(R.drawable.ic_launcher_fg, "Masukkan kode", reply)
            .addRemoteInput(input).setAllowGeneratedReplies(false).build()
        notify(
            base("Layanan pasangan ditemukan", error ?: "Ketuk Masukkan kode, lalu ketik 6 digit kode dari layar Wireless debugging.")
                .addAction(action).build()
        )
    }

    private fun pair(t: Pair<String, Int>, code: String) {
        notify(base("Memasangkan…", "Tunggu sebentar.").setProgress(0, 0, true).build())
        scope.launch {
            val ok = LocalAdb.pair(this@PairService, t.first, t.second, code)
            if (ok) done("ADB bawaan tersambung", "Mode ADB aktif. Android/data dan Android/obb sekarang bisa dibuka.")
            else {
                val msg = (LocalAdb.state.value as? LocalAdb.St.Failed)?.message ?: "Gagal memasangkan."
                // Salah kode: tetap tunggu kode berikutnya selama dialog di Pengaturan masih terbuka.
                LocalAdb.state.value = LocalAdb.St.WaitCode
                notifyWaiting(msg)
            }
        }
    }

    private fun done(title: String, text: String) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        notify(base(title, text).setOngoing(false).setAutoCancel(true).build())
        finish()
    }

    private fun finish() {
        search?.cancel()
        stopSelf()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun base(title: String, text: String) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_launcher_fg)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setOnlyAlertOnce(false)
        .setOngoing(true)
        .addAction(0, "Batal", PendingIntent.getService(
            this, 2, Intent(this, PairService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        ))

    private fun notify(n: android.app.Notification) =
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)

    companion object {
        private const val CHANNEL = "adb_pair"
        private const val NOTIF_ID = 4712
        private const val KEY_CODE = "code"
        private const val ACTION_CODE = "com.vale.explorer.PAIR_CODE"
        private const val ACTION_STOP = "com.vale.explorer.PAIR_STOP"

        private fun channel(ctx: Context) {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Pemasangan ADB", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "Kolom kode pasangan Wireless debugging" }
            )
        }

        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, PairService::class.java))
    }
}
