package com.vale.explorer

import java.io.File
import kotlin.concurrent.thread

/** Akses root lewat `su -c`. Tiap perintah memanggil su sendiri: lebih lambat sedikit, tapi tidak ada sesi yang bisa macet. */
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
    fun grant(): Boolean = granted ?: exec("id").let { it.ok && it.out.contains("uid=0") }.also { granted = it }

    fun exec(cmd: String): Res = try {
        val p = ProcessBuilder("su", "-c", cmd).start()
        var err = ""
        val t = thread { err = p.errorStream.bufferedReader().readText() }
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        t.join()
        Res(code == 0, out, err.trim())
    } catch (e: Exception) {
        Res(false, "", e.message ?: "su tidak tersedia")
    }

    /** Kutip argumen shell: 'abc' dengan ' di dalamnya di-escape. */
    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
