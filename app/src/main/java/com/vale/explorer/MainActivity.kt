package com.vale.explorer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        state = AppState(this, lifecycleScope, intent.getStringExtra(EXTRA_PATH))
        // Perbarui daftar penyimpanan di beranda saat kartu SD, flashdisk, atau HDD USB dicolok/dicabut.
        val mounts = IntentFilter().apply {
            listOf(Intent.ACTION_MEDIA_MOUNTED, Intent.ACTION_MEDIA_UNMOUNTED, Intent.ACTION_MEDIA_REMOVED,
                Intent.ACTION_MEDIA_BAD_REMOVAL, Intent.ACTION_MEDIA_EJECT).forEach(::addAction)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(this, mountRx, mounts, ContextCompat.RECEIVER_EXPORTED)
        // Android 11+: siaran media tidak selalu sampai untuk USB OTG; callback StorageManager selalu terpanggil.
        if (Build.VERSION.SDK_INT >= 30) getSystemService(StorageManager::class.java).registerStorageVolumeCallback(mainExecutor, volCb)
        setContent {
            val dark = when (state.theme) {
                Theme.LIGHT -> false
                Theme.DARK -> true
                Theme.AUTO -> isSystemInDarkTheme()
            }
            // Ikon status bar mengikuti tema aplikasi, bukan tema sistem.
            LaunchedEffect(dark) {
                val bar = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(bar, bar)
            }
            ValeTheme(dark) { ExplorerApp(state) }
        }
    }

    // Android 8–11: masuk PiP saat pengguna meninggalkan aplikasi ketika video berjalan.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        PipHook.onLeave?.invoke()
    }

    private val mountRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { state.loadVols() }
    }

    private val volCb by lazy {
        @androidx.annotation.RequiresApi(30)
        object : StorageManager.StorageVolumeCallback() {
            override fun onStateChanged(volume: StorageVolume) { state.loadVols() }
        }
    }

    override fun onDestroy() {
        unregisterReceiver(mountRx)
        if (Build.VERSION.SDK_INT >= 30) getSystemService(StorageManager::class.java).unregisterStorageVolumeCallback(volCb)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        state.onResume()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        state.onPerms(requestCode)
    }

    companion object { const val EXTRA_PATH = "path" }
}