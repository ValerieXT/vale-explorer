package com.vale.explorer

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.NetworkInterface
import kotlin.coroutines.resume

/**
 * ADB bawaan: Vale Explorer menyambung sendiri ke Wireless debugging (seperti iADB/LADB),
 * lalu menjalankan perintah dengan hak user shell. Tanpa Shizuku, tanpa root.
 */
object LocalAdb {
    sealed interface St {
        data object Idle : St
        data object Searching : St
        data object WaitCode : St
        data object Pairing : St
        data object Connecting : St
        data object Connected : St
        data class Failed(val message: String) : St
    }

    val state = MutableStateFlow<St>(St.Idle)

    private const val PAIRING = "_adb-tls-pairing._tcp"
    private const val CONNECT = "_adb-tls-connect._tcp"

    @Volatile private var kadb: Kadb? = null
    private val lock = Any()
    @Volatile private var certLoaded = false

    val supported get() = Build.VERSION.SDK_INT >= 30 // Wireless debugging ada sejak Android 11
    val connected get() = kadb != null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("adb", Context.MODE_PRIVATE)
    fun paired(ctx: Context) = prefs(ctx).getBoolean("paired", false)

    /** Kunci ADB dibuat sekali dan disimpan; HP mengingatnya setelah dipasangkan. */
    private fun loadCert(ctx: Context) {
        if (certLoaded) return
        val dir = File(ctx.filesDir, "adb").apply { mkdirs() }
        val c = File(dir, "cert.pem")
        val k = File(dir, "key.pem")
        if (c.isFile && k.isFile) KadbCert.set(c.readBytes(), k.readBytes())
        else {
            val (cert, key) = KadbCert.get(
                cn = "Vale Explorer", ou = "Vale Explorer", o = "Vale Explorer", l = "ID", st = "ID", c = "ID",
                notAfter = System.currentTimeMillis() + 30L * 365 * 24 * 3600 * 1000,
            )
            c.writeBytes(cert); k.writeBytes(key)
        }
        certLoaded = true
    }

    private fun ownAddresses(): Set<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .mapNotNull { it.hostAddress?.substringBefore('%') }.toSet()
    }.getOrDefault(emptySet())

    /** Cari layanan Wireless debugging milik HP ini lewat mDNS. Layanan dari HP lain di Wi-Fi yang sama diabaikan. */
    suspend fun discover(ctx: Context, type: String, timeoutMs: Long): Pair<String, Int>? = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            val nsd = ctx.getSystemService(NsdManager::class.java)
            val own = ownAddresses()
            lateinit var listener: NsdManager.DiscoveryListener
            fun stop() = runCatching { nsd.stopServiceDiscovery(listener) }
            listener = object : NsdManager.DiscoveryListener {
                override fun onServiceFound(info: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    nsd.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onServiceResolved(r: NsdServiceInfo) {
                            val h = r.host?.hostAddress?.substringBefore('%')
                            if (cont.isActive && (h == null || own.isEmpty() || h in own)) {
                                stop(); cont.resume((h ?: "127.0.0.1") to r.port)
                            }
                        }
                        override fun onResolveFailed(i: NsdServiceInfo, code: Int) {}
                    })
                }
                override fun onStartDiscoveryFailed(t: String, code: Int) { if (cont.isActive) cont.resume(null) }
                override fun onStopDiscoveryFailed(t: String, code: Int) {}
                override fun onDiscoveryStarted(t: String) {}
                override fun onDiscoveryStopped(t: String) {}
                override fun onServiceLost(info: NsdServiceInfo) {}
            }
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
            cont.invokeOnCancellation { stop() }
        }
    }

    suspend fun findPairing(ctx: Context, timeoutMs: Long) = discover(ctx, PAIRING, timeoutMs)

    suspend fun pair(ctx: Context, host: String, port: Int, code: String): Boolean = withContext(Dispatchers.IO) {
        state.value = St.Pairing
        try {
            loadCert(ctx)
            Kadb.pair(host, port, code.trim())
            prefs(ctx).edit().putBoolean("paired", true).apply()
            connect(ctx)
        } catch (e: Exception) {
            state.value = St.Failed(pairError(e)); false
        }
    }

    private fun pairError(e: Exception): String {
        val m = (e.message ?: "").lowercase()
        return when {
            e is java.net.ConnectException -> "Layanan pasangan sudah tertutup. Buka lagi dialog kode pasangan di Pengaturan."
            "auth" in m || "password" in m || "decrypt" in m -> "Kode pasangan salah. Coba lagi dengan kode yang tampil sekarang."
            else -> "Gagal memasangkan: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    /** Sambung ke Wireless debugging. Port berubah tiap kali dinyalakan, jadi selalu dicari ulang lewat mDNS. */
    suspend fun connect(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        if (connected) { state.value = St.Connected; return@withContext true }
        state.value = St.Connecting
        try {
            loadCert(ctx)
            val (host, port) = discover(ctx, CONNECT, 6000)
                ?: throw IllegalStateException("Wireless debugging belum aktif. Nyalakan di Opsi pengembang.")
            val k = listOf("127.0.0.1", host).distinct().firstNotNullOfOrNull { h ->
                runCatching { Kadb.create(h, port, 5000, 0).takeIf { it.shell("echo ok").output.trim() == "ok" } }.getOrNull()
            } ?: throw IllegalStateException("HP menolak sambungan. Pasangkan ulang ADB bawaan.")
            kadb = k
            state.value = St.Connected
            true
        } catch (e: Exception) {
            state.value = St.Failed(e.message ?: "Gagal menyambung"); false
        }
    }

    fun exec(cmd: String): Root.Res = synchronized(lock) {
        val k = kadb ?: return Root.Res(false, "", "ADB bawaan belum tersambung")
        try {
            val r = k.shell(cmd)
            Root.Res(r.exitCode == 0, r.output, r.errorOutput.trim())
        } catch (e: Exception) {
            // Sambungan putus (Wi-Fi ganti, Wireless debugging dimatikan): lepas, akan disambung ulang saat dibutuhkan.
            runCatching { k.close() }
            kadb = null
            state.value = St.Idle
            Root.Res(false, "", "Sambungan ADB terputus. Nyalakan Wireless debugging lalu buka lagi.")
        }
    }

    fun forget(ctx: Context) {
        synchronized(lock) { runCatching { kadb?.close() }; kadb = null }
        prefs(ctx).edit().putBoolean("paired", false).apply()
        state.value = St.Idle
    }
}
