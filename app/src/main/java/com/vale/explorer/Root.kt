package com.vale.explorer

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.io.File
import kotlin.concurrent.thread

/** Jalur akses lanjutan: ROOT lewat su, ADB lewat ADB bawaan atau Shizuku (hak user shell, cukup untuk Android/data tanpa root). */
enum class Priv { NONE, ROOT, ADB }

object Root {
    data class Res(val ok: Boolean, val out: String, val err: String)

    @Volatile private var granted: Boolean? = null

    /** Ada biner su di perangkat (tanpa memunculkan dialog izin root). */
    fun present(): Boolean {
        val dirs = (System.getenv("PATH") ?: "").split(':') +
            listOf("/system/bin", "/system/xbin", "/sbin", "/su/bin", "/debug_ramdisk", "/system_ext/bin")
        return dirs.any { it.isNotEmpty() && File(it, "su").exists() }
    }

    /** Meminta izin root (Magisk/KernelSU menampilkan dialog sekali). Hasil disimpan. */
    fun grant(): Boolean = granted ?: shell { ProcessBuilder("su", "-c", "id").start() }
        .let { it.ok && it.out.contains("uid=0") }.also { granted = it }

    /** Jalankan perintah sesuai mode akses yang aktif. */
    fun exec(cmd: String): Res = when (Fs.priv) {
        Priv.ADB -> if (LocalAdb.connected) LocalAdb.exec(cmd) else shell { Adb.process(cmd) }
        else -> shell { ProcessBuilder("su", "-c", cmd).start() }
    }

    private fun shell(start: () -> Process): Res = try {
        val p = start()
        var err = ""
        val t = thread { err = p.errorStream.bufferedReader().readText() }
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        t.join()
        Res(code == 0, out, err.trim())
    } catch (e: Exception) {
        Res(false, "", e.message ?: "Shell tidak tersedia")
    }

    /** Kutip argumen shell: 'abc' dengan ' di dalamnya di-escape. */
    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
}

/** Shizuku: aplikasi pihak ketiga yang menjalankan layanan dengan hak ADB setelah diaktifkan lewat Wireless debugging. */
object Adb {
    const val REQ = 4711

    /** Mode ADB siap: ADB bawaan tersambung, atau Shizuku berjalan dan sudah diizinkan. */
    fun granted(): Boolean = LocalAdb.connected || shizukuGranted()

    fun shizukuRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun shizukuGranted(): Boolean = shizukuRunning() && runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    // Shizuku 13 menyembunyikan newProcess; tetap dipakai lewat refleksi seperti aplikasi pengelola file lain.
    private val newProcess by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        ).apply { isAccessible = true }
    }

    fun process(cmd: String): Process = newProcess.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
}
