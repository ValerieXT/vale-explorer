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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class TaskKind(val verb: String, val done: String) {
    COPY("Menyalin", "Selesai disalin"),
    MOVE("Memindahkan", "Selesai dipindah"),
    TRASH("Memindah ke Sampah", "Dipindah ke Sampah"),
    RESTORE("Memulihkan", "Selesai dipulihkan"),
    DELETE("Menghapus", "Selesai dihapus"),
    ZIP("Mengompres", "Arsip selesai dibuat"),
    UNZIP("Mengekstrak", "Selesai diekstrak"),
}

enum class TaskStatus { RUNNING, DONE, FAILED, CANCELLED }

/** Satu operasi file panjang. Progres dicatat di atomik lalu diterbitkan ke UI berkala, bukan per blok data. */
class FileTask(val id: Int, val kind: TaskKind, val count: Int, val target: String?) : Fs.Ticker {
    private val bytesA = AtomicLong()
    private val itemsA = AtomicInteger()
    @Volatile private var cur = ""
    internal var job: Job? = null

    var total by mutableLongStateOf(0L)
    var done by mutableLongStateOf(0L); private set
    var items by mutableIntStateOf(0); private set
    var current by mutableStateOf(""); private set
    var speed by mutableLongStateOf(0L)        // byte per detik
    var status by mutableStateOf(TaskStatus.RUNNING)
    var error by mutableStateOf<String?>(null)
    val startedAt = System.currentTimeMillis()

    override fun file(name: String) { cur = name }
    override fun bytes(n: Long) { bytesA.addAndGet(n) }
    override fun item() { itemsA.incrementAndGet() }
    override fun check() { job?.ensureActive() }

    fun publish() { done = bytesA.get(); items = itemsA.get(); current = cur }

    /** null = tidak bisa dihitung (jalur shell untuk satu item). */
    val fraction: Float?
        get() = when {
            status == TaskStatus.DONE -> 1f
            total > 0 -> (done.toFloat() / total).coerceIn(0f, 1f)
            count > 1 -> items.toFloat() / count
            else -> null
        }

    val title get() = "${kind.verb} ${if (count == 1) "1 item" else "$count item"}"
}

object Tasks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val list = mutableStateListOf<FileTask>()
    /** true = lembar progres terbuka; false = dikecilkan jadi gelembung. */
    var expanded by mutableStateOf(true)
    private var seq = 0

    val running get() = list.filter { it.status == TaskStatus.RUNNING }

    fun start(
        ctx: Context, kind: TaskKind, count: Int, target: String?,
        measure: () -> Long, work: (FileTask) -> Unit, after: (FileTask) -> Unit,
    ): FileTask {
        val t = FileTask(seq++, kind, count, target)
        list.add(t)
        expanded = true
        TransferService.ensure(ctx)
        t.job = scope.launch(start = CoroutineStart.LAZY) {
            val pub = launch {
                var lastB = 0L; var lastT = System.currentTimeMillis()
                while (isActive) {
                    delay(120)
                    t.publish()
                    val now = System.currentTimeMillis()
                    if (now - lastT >= 600) { t.speed = (t.done - lastB) * 1000 / (now - lastT); lastB = t.done; lastT = now }
                }
            }
            try {
                t.total = measure()
                work(t)
                t.publish()
                t.status = TaskStatus.DONE
            } catch (e: CancellationException) {
                t.status = TaskStatus.CANCELLED
            } catch (e: Exception) {
                if (t.job?.isCancelled == true) t.status = TaskStatus.CANCELLED
                else { t.error = e.message ?: "Gagal"; t.status = TaskStatus.FAILED }
            } finally {
                pub.cancel()
                withContext(NonCancellable + Dispatchers.Main) {
                    after(t)
                    // Biarkan tanda selesai terlihat sebentar, lalu hilang sendiri. Yang gagal tetap sampai ditutup.
                    if (t.status != TaskStatus.FAILED) { delay(if (t.status == TaskStatus.DONE) 2200 else 600); dismiss(t) }
                }
            }
        }
        t.job?.start()
        return t
    }

    fun cancel(t: FileTask) { t.job?.cancel() }
    fun cancelAll() = running.forEach(::cancel)

    fun dismiss(t: FileTask) {
        list.remove(t)
        if (list.isEmpty()) expanded = true // tugas berikutnya mulai dengan lembar terbuka
    }
}

/** Menjaga proses tetap hidup selama ada salinan berjalan, dengan progres di notifikasi. */
class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) { Tasks.cancelAll(); return START_NOT_STICKY }
        channel()
        ServiceCompat.startForeground(
            this, ID, build(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        if (loop?.isActive != true) loop = scope.launch {
            delay(300)
            while (Tasks.running.isNotEmpty()) {
                getSystemService(NotificationManager::class.java).notify(ID, build())
                delay(900)
            }
            ServiceCompat.stopForeground(this@TransferService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun build(): android.app.Notification {
        val run = Tasks.running
        val t = run.firstOrNull()
        val pct = t?.fraction?.let { (it * 100).toInt() }
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(t?.title ?: "Menyiapkan")
            .setContentText(listOfNotNull(pct?.let { "$it%" }, t?.current?.takeIf { it.isNotEmpty() }, if (run.size > 1) "${run.size} tugas" else null).joinToString(" · "))
            .setProgress(100, pct ?: 0, pct == null)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Batal", PendingIntent.getService(
                this, 1, Intent(this, TransferService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
            ))
            .build()
    }

    private fun channel() = getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, "Proses file", NotificationManager.IMPORTANCE_LOW).apply { description = "Progres salin, pindah, hapus" }
    )

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val CHANNEL = "transfer"
        private const val ID = 4713
        private const val ACTION_CANCEL = "com.vale.explorer.CANCEL_TASKS"
        fun ensure(ctx: Context) = runCatching {
            ContextCompat.startForegroundService(ctx, Intent(ctx, TransferService::class.java))
        }
    }
}
