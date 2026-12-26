package com.moviro.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** State for the extension-settings dialog (phase 5). */
internal data class SettingsDialogState(
    val title: String,
    val message: String,
    val hasSettings: Boolean? = null,
    val busy: Boolean = false,
)

/** State for the Cloudflare clearance dialog (phase 5). */
internal data class CloudflareDialogState(
    val initialUrl: String,
    val status: String,
    val busy: Boolean = false,
)

@Composable
internal fun SettingsDialog(state: SettingsDialogState, onClose: () -> Unit) {
    DialogShell(onClose = onClose) {
        Label("Settings ekstensi", size = 13, color = Accent, bold = true)
        Label(state.title, size = 24, bold = true, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(14.dp))
        Label(
            when (state.hasSettings) {
                true -> "Ekstensi ini menyediakan settings (openSettings)."
                false -> "Ekstensi ini tidak menyediakan settings."
                null -> "Memeriksa settings ekstensi..."
            },
            size = 14,
            bold = true,
        )
        Label(state.message, size = 13, color = TextMuted, modifier = Modifier.padding(top = 10.dp))
        Label(
            "Nilai yang disimpan ekstensi lewat SharedPreferences awet di folder sandbox " +
                "per ekstensi, jadi tetap ada setelah aplikasi dibuka lagi. Dialog settings " +
                "Android (fragment/preference screen) tidak bisa dirender di desktop; callback-nya " +
                "tetap dijalankan di proses worker ekstensi dan hasilnya dilaporkan apa adanya.",
            size = 12,
            color = TextMuted,
            modifier = Modifier.padding(top = 14.dp),
        )
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(if (state.busy) "Menjalankan..." else "Tutup", primary = true, onClick = onClose)
        }
    }
}

@Composable
internal fun CloudflareDialog(
    state: CloudflareDialogState,
    onSolve: (String) -> Unit,
    onClose: () -> Unit,
) {
    var url by remember(state.initialUrl) { mutableStateOf(state.initialUrl) }
    DialogShell(onClose = onClose) {
        Label("Cloudflare", size = 13, color = Accent, bold = true)
        Label("Selesaikan challenge", size = 24, bold = true, modifier = Modifier.padding(top = 8.dp))
        Label(
            "Jendela Microsoft Edge (mesin Chromium yang sama dengan WebView2) akan dibuka " +
                "dengan profil khusus MoviRo. Selesaikan challenge Cloudflare di sana; cookie " +
                "cf_clearance + user-agent ditangkap otomatis dan diteruskan ke ekstensi. " +
                "Cookie itu terikat user-agent dan IP, jadi keduanya selalu dipakai bersama.",
            size = 13,
            color = TextMuted,
            modifier = Modifier.padding(top = 12.dp),
        )
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
                .background(Bg).border(1.dp, SurfaceHigh, RoundedCornerShape(999.dp))
                .padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            if (url.isEmpty()) Label("https://situs-yang-terblokir.example", size = 13, color = TextMuted)
            BasicTextField(
                value = url,
                onValueChange = { url = it },
                singleLine = true,
                textStyle = TextStyle(color = TextMain, fontSize = 13.sp),
                cursorBrush = SolidColor(Accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Label(state.status, size = 12, color = Accent, modifier = Modifier.padding(top = 12.dp))
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(
                if (state.busy) "Menunggu challenge..." else "Buka browser & selesaikan",
                enabled = !state.busy && url.isNotBlank(),
                primary = true,
            ) { onSolve(url.trim()) }
            PillButton("Tutup", enabled = !state.busy, onClick = onClose)
        }
    }
}

@Composable
private fun DialogShell(onClose: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable { onClose() }
            .padding(36.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.width(620.dp)
                .clip(RoundedCornerShape(22.dp)).background(Surface)
                .border(1.dp, SurfaceHigh, RoundedCornerShape(22.dp))
                .clickable(enabled = false) {}
                .padding(28.dp),
        ) {
            content()
        }
    }
}
