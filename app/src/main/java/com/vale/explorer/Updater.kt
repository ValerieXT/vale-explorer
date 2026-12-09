package com.vale.explorer

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Update lewat APK, alurnya sama dengan Kasir BSJ: cek latest.json, unduh dengan progres,
 * cocokkan SHA-256 dan nama paket, lalu pasang menimpa versi lama lewat PackageInstaller.
 * latest.json diterbitkan GitHub Actions sebagai aset rilis terbaru.
 */
object Updater {
    const val REPO = "ValerieXT/vale-explorer"
    private const val LATEST = "https://github.com/$REPO/releases/latest/download/latest.json"

    data class Release(val code: Long, val name: String, val url: String, val sha256: String, val size: Long, val notes: String)

    sealed interface Ev {
        data class Progress(val got: Long, val total: Long) : Ev
        data object Downloaded : Ev
        data object Installing : Ev
        data object Installed : Ev
        data class Error(val message: String, val download: Boolean) : Ev
    }

    val events = MutableSharedFlow<Ev>(extraBufferCapacity = 64)

    /** Pesan galat jaringan dalam bahasa pengguna, bukan pesan Java mentah. */
    fun friendly(e: Exception): String = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException ->
            "Tidak ada koneksi internet. Periksa jaringan lalu coba lagi."
        is java.net.SocketTimeoutException -> "Server terlalu lama merespons. Coba lagi."
        else -> e.message ?: "Terjadi kesalahan."
    }

    private fun open(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(6) {
            val c = (u.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000; readTimeout = 30000; instanceFollowRedirects = false
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = c.responseCode
            val loc = c.getHeaderField("Location")
            if (code in 300..399 && loc != null) { u = URL(u, loc); c.disconnect() } else return c
        }
        throw Exception("Terlalu banyak pengalihan dari server")
    }

    /** null = belum ada rilis yang diterbitkan. */
    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val c = open(LATEST)
        try {
            when (c.responseCode) {
                404 -> null
                200 -> JSONObject(c.inputStream.bufferedReader().readText()).run {
                    Release(
                        getLong("version_code"), getString("version_name"), getString("apk_url"),
                        optString("sha256"), optLong("size_bytes"), optString("notes"),
                    )
                }
                else -> throw Exception("Gagal cek update (${c.responseCode})")
            }
        } finally { c.disconnect() }
    }

    private fun file(ctx: Context) = File(ctx.getExternalFilesDir(null), "update/vale-explorer-update.apk")

    @Volatile private var busy = false

    suspend fun download(ctx: Context, rel: Release) = withContext(Dispatchers.IO) {
        if (busy) return@withContext
        busy = true
        val f = file(ctx)
        val tmp = File(f.path + ".part")
        try {
            f.parentFile?.mkdirs()
            val c = open(rel.url)
            if (c.responseCode != 200) throw Exception("Server membalas ${c.responseCode}")
            val total = c.contentLengthLong
            var got = 0L
            var last = 0L
            val md = MessageDigest.getInstance("SHA-256")
            c.inputStream.use { inp ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); md.update(buf, 0, n); got += n
                        val now = System.currentTimeMillis()
                        if (now - last > 200) { last = now; events.tryEmit(Ev.Progress(got, total)) }
                    }
                }
            }
            c.disconnect()
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            if (rel.sha256.isNotBlank() && !hex.equals(rel.sha256.trim(), ignoreCase = true))
                throw Exception("File update rusak (checksum tidak cocok). Coba unduh ulang.")
            f.delete()
            if (!tmp.renameTo(f)) throw Exception("Gagal menyimpan file update")
            val pi = ctx.packageManager.getPackageArchiveInfo(f.path, 0)
            if (pi == null || pi.packageName != ctx.packageName) {
                f.delete(); throw Exception("File bukan update Vale Explorer")
            }
            events.tryEmit(Ev.Downloaded)
        } catch (e: Exception) {
            tmp.delete()
            events.tryEmit(Ev.Error(friendly(e), download = true))
        } finally { busy = false }
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun openInstallSettings(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
        }.onFailure { ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)) }
    }

    suspend fun install(ctx: Context) = withContext(Dispatchers.IO) {
        try {
            val f = file(ctx)
            if (!f.isFile) throw Exception("File update belum diunduh")
            val pi = ctx.packageManager.packageInstaller
            val sp = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(ctx.packageName)
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = pi.createSession(sp)
            pi.openSession(id).use { s ->
                f.inputStream().use { inp ->
                    s.openWrite("vale-explorer.apk", 0, f.length()).use { out -> inp.copyTo(out, 65536); s.fsync(out) }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val p = PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java), flags)
                s.commit(p.intentSender)
            }
            events.tryEmit(Ev.Installing)
        } catch (e: Exception) {
            events.tryEmit(Ev.Error("Gagal memasang: ${e.message}", download = false))
        }
    }
}
