package com.moviro.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.moviro.shared.AppInfo

// Midnight Cinema palette (mirrors the Android theme tokens).
private val MidnightBackground = Color(0xFF0B1020)
private val MidnightText = Color(0xFFF2F4FA)
private val MidnightMuted = Color(0xFF9AA3B8)
private val MidnightAccent = Color(0xFF2DD4BF)

@Composable
private fun DesktopHome() {
    Box(
        modifier = Modifier.fillMaxSize().background(MidnightBackground),
        contentAlignment = Alignment.Center,
    ) {
        Column(modifier = Modifier.padding(32.dp)) {
            BasicText(
                text = AppInfo.DESKTOP_NAME,
                style = TextStyle(color = MidnightText, fontSize = 40.sp, fontWeight = FontWeight.Bold),
            )
            BasicText(
                text = "Fase 1: scaffold desktop. Runtime ekstensi menyusul di fase 2.",
                style = TextStyle(color = MidnightMuted, fontSize = 16.sp),
                modifier = Modifier.padding(top = 12.dp),
            )
            BasicText(
                text = AppInfo.APP_NAME,
                style = TextStyle(color = MidnightAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(top = 24.dp),
            )
        }
    }
}

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = AppInfo.DESKTOP_NAME) {
        DesktopHome()
    }
}
