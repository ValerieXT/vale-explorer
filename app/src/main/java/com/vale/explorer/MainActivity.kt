package com.vale.explorer

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.lifecycleScope

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        state = AppState(this, lifecycleScope, intent.getStringExtra(EXTRA_PATH))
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

    override fun onResume() {
        super.onResume()
        state.onResume()
    }

    companion object { const val EXTRA_PATH = "path" }
}