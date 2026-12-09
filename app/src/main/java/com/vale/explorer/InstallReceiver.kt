package com.vale.explorer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast

/** Menerima status pemasangan update dari PackageInstaller. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { c.startActivity(confirm) }
            return
        }
        if (st == PackageInstaller.STATUS_SUCCESS) {
            Updater.events.tryEmit(Updater.Ev.Installed)
            return
        }
        val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val m = when (st) {
            PackageInstaller.STATUS_FAILURE_ABORTED -> "Pemasangan dibatalkan."
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "Gagal: tanda tangan aplikasi berbeda atau versi lebih lama."
            PackageInstaller.STATUS_FAILURE_STORAGE -> "Gagal: memori perangkat penuh."
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Gagal: update tidak cocok dengan perangkat ini."
            else -> "Gagal memasang update" + (msg?.let { ": $it" } ?: ".")
        }
        Toast.makeText(c, m, Toast.LENGTH_LONG).show()
        Updater.events.tryEmit(Updater.Ev.Error(m, download = false))
    }
}
