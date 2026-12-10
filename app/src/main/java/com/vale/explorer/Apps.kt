package com.vale.explorer

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Satu aplikasi terpasang. [apks]: base.apk lalu split APK (kalau aplikasinya dipecah, seperti kebanyakan aplikasi Play Store). */
data class AppInfo(
    val pkg: String, val label: String, val version: String, val size: Long, val apks: List<String>, val system: Boolean,
) {
    val split get() = apks.size > 1
}

/** Daftar aplikasi terpasang, ekspor APK untuk dikirim (mis. lewat Quick Share), dan pemasang paket .apks. */
object Apps {
    @Suppress("DEPRECATION")
    fun list(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        return pm.getInstalledApplications(0).mapNotNull { a ->
            val dir = a.sourceDir ?: return@mapNotNull null
            val apks = listOf(dir) + a.splitSourceDirs.orEmpty().toList()
            val info = runCatching { pm.getPackageInfo(a.packageName, 0) }.getOrNull()
            AppInfo(
                pkg = a.packageName,
                label = runCatching { a.loadLabel(pm).toString() }.getOrDefault(a.packageName),
                version = info?.versionName ?: "",
                size = apks.sumOf { File(it).length() },
                apks = apks,
                system = a.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            )
        }.sortedBy { it.label.lowercase() }
    }

    private val icons = LruCache<String, ImageBitmap>(200)
    fun icon(ctx: Context, pkg: String): ImageBitmap? = icons.get(pkg) ?: runCatching {
        ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
    }.getOrNull()?.also { icons.put(pkg, it) }

    /** Nama file yang aman dan mudah dikenali penerima: "Nama_versi.apk" atau ".apks" untuk aplikasi split. */
    fun fileName(a: AppInfo): String {
        val base = (a.label + if (a.version.isNotEmpty()) "_" + a.version else "").replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(80)
        return base + if (a.split) ".apks" else ".apk"
    }

    /** Salin APK ke [dir]. Aplikasi split dikemas jadi satu .apks (ZIP berisi semua bagian), bisa dipasang Vale Explorer. */
    fun export(a: AppInfo, dir: File): File {
        dir.mkdirs()
        val out = File(dir, fileName(a))
        if (!a.split) return File(a.apks[0]).copyTo(out, overwrite = true)
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            z.setLevel(0) // APK sudah terkompresi; tanpa kompres jauh lebih cepat
            a.apks.forEach { p ->
                z.putNextEntry(java.util.zip.ZipEntry(File(p).name))
                File(p).inputStream().use { it.copyTo(z, 1 shl 16) }
                z.closeEntry()
            }
        }
        return out
    }

    /** Pasang paket .apks/.xapk/.apkm: semua APK di dalamnya dimasukkan ke satu sesi PackageInstaller. */
    fun installSplits(ctx: Context, file: File) {
        val pi = ctx.packageManager.packageInstaller
        ZipFile(file).use { z ->
            val parts = z.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(".apk", ignoreCase = true) }.toList()
            if (parts.isEmpty()) throw FsException("File ini bukan paket aplikasi")
            val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
            pi.openSession(id).use { s ->
                parts.forEachIndexed { i, e ->
                    z.getInputStream(e).use { inp ->
                        s.openWrite("part$i-" + e.name.substringAfterLast('/'), 0, e.size).use { out -> inp.copyTo(out, 1 shl 16); s.fsync(out) }
                    }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val p = PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java).putExtra(InstallReceiver.EXTRA_APP, true), flags)
                s.commit(p.intentSender)
            }
        }
    }
}
