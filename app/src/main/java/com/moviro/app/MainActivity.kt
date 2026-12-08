package com.moviro.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.moviro.app.ui.AppRoot
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.theme.MoviRoTheme

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        com.lagradost.cloudstream3.CommonActivity.setActivityInstance(this)
    }
    override fun onStop() {
        if (com.lagradost.cloudstream3.CommonActivity.activity === this) com.lagradost.cloudstream3.CommonActivity.setActivityInstance(null)
        super.onStop()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            val appearance = (application as MovieApp).container.appearance
            val theme by appearance.theme.collectAsStateWithLifecycle()
            val language by appearance.language.collectAsStateWithLifecycle()
            AppLocale(language) {
                MoviRoTheme(theme) {
                    AppRoot()
                }
            }
        }
    }
}
