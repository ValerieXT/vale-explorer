package com.vale.explorer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        state = AppState(this, lifecycleScope, intent.getStringExtra(EXTRA_PATH))
        setContent { ValeTheme { ExplorerApp(state) } }
    }

    override fun onResume() {
        super.onResume()
        state.onResume()
    }

    companion object { const val EXTRA_PATH = "path" }
}
