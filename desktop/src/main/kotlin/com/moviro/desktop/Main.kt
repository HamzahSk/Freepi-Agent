package com.moviro.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.lagradost.cloudstream3.MainAPI
import com.moviro.pluginruntime.DesktopPluginLoader
import com.moviro.shared.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

// Midnight Cinema palette (mirrors the Android theme tokens).
private val MidnightBackground = Color(0xFF0B1020)
private val MidnightSurface = Color(0xFF151B31)
private val MidnightText = Color(0xFFF2F4FA)
private val MidnightMuted = Color(0xFF9AA3B8)
private val MidnightAccent = Color(0xFF2DD4BF)
private val MidnightError = Color(0xFFF87171)

@Composable
private fun ActionButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(if (enabled) MidnightAccent else MidnightSurface)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        BasicText(
            text = label,
            style = TextStyle(
                color = if (enabled) MidnightBackground else MidnightMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

@Composable
private fun DesktopHome() {
    val loader = remember { DesktopPluginLoader() }
    val scope = rememberCoroutineScope()
    var providers by remember { mutableStateOf<List<MainAPI>>(emptyList()) }
    var selected by remember { mutableStateOf<MainAPI?>(null) }
    var status by remember { mutableStateOf("Pilih file .cs3 untuk memuat ekstensi.") }
    var error by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<String>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun run(label: String, block: suspend () -> Unit) {
        scope.launch {
            busy = true
            error = null
            status = label
            try {
                block()
            } catch (t: Throwable) {
                error = "${t.javaClass.simpleName}: ${t.message ?: t.toString()}"
                status = "Gagal."
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(MidnightBackground)
            .verticalScroll(rememberScrollState()).padding(32.dp),
    ) {
        BasicText(
            text = AppInfo.DESKTOP_NAME,
            style = TextStyle(color = MidnightText, fontSize = 40.sp, fontWeight = FontWeight.Bold),
        )
        BasicText(
            text = "Fase 2: runtime ekstensi .cs3 (konversi dex ke JVM, dimuat lokal di laptop ini).",
            style = TextStyle(color = MidnightMuted, fontSize = 16.sp),
            modifier = Modifier.padding(top = 12.dp),
        )

        Row(modifier = Modifier.padding(top = 24.dp)) {
            ActionButton("Pilih file .cs3", enabled = !busy) {
                val dialog = FileDialog(null as Frame?, "Pilih ekstensi .cs3", FileDialog.LOAD)
                dialog.file = "*.cs3"
                dialog.isVisible = true
                val dir = dialog.directory
                val name = dialog.file
                if (dir != null && name != null) {
                    val file = File(dir, name)
                    run("Memuat ${file.name}...") {
                        val loaded = loader.load(file)
                        providers = loader.providers
                        selected = loaded.providers.firstOrNull()
                        results = emptyList()
                        status = "Terdaftar: " + loaded.providers.joinToString { it.name }
                    }
                }
            }
        }

        if (providers.isNotEmpty()) {
            BasicText(
                text = "Source terdaftar:",
                style = TextStyle(color = MidnightText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(top = 24.dp),
            )
            providers.forEach { api ->
                BasicText(
                    text = (if (api === selected) "● " else "○ ") + api.name,
                    style = TextStyle(
                        color = if (api === selected) MidnightAccent else MidnightMuted,
                        fontSize = 15.sp,
                    ),
                    modifier = Modifier.clickable { selected = api }.padding(top = 8.dp),
                )
            }

            Row(modifier = Modifier.padding(top = 20.dp)) {
                ActionButton("Muat katalog", enabled = !busy && selected != null) {
                    val api = selected ?: return@ActionButton
                    run("Memuat katalog ${api.name}...") {
                        val sections = withContext(Dispatchers.IO) { loader.mainPageTitles(api) }
                        results = sections.flatMap { (section, titles) ->
                            listOf("— $section") + titles.map { "  $it" }
                        }
                        status = "Katalog ${api.name}: ${results.count { it.startsWith("  ") }} judul."
                    }
                }
            }

            Row(modifier = Modifier.padding(top = 16.dp)) {
                Box(
                    modifier = Modifier.background(MidnightSurface)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        textStyle = TextStyle(color = MidnightText, fontSize = 14.sp),
                        modifier = Modifier.fillMaxWidth(0.5f),
                    )
                }
                Box(modifier = Modifier.padding(start = 12.dp)) {
                    ActionButton("Cari", enabled = !busy && selected != null && query.isNotBlank()) {
                        val api = selected ?: return@ActionButton
                        run("Mencari \"$query\" di ${api.name}...") {
                            val titles = withContext(Dispatchers.IO) { loader.searchTitles(api, query) }
                            results = titles.map { "  $it" }
                            status = "Hasil pencarian: ${titles.size} judul."
                        }
                    }
                }
            }
        }

        BasicText(
            text = status,
            style = TextStyle(color = MidnightMuted, fontSize = 14.sp),
            modifier = Modifier.padding(top = 24.dp),
        )
        error?.let {
            BasicText(
                text = it,
                style = TextStyle(color = MidnightError, fontSize = 14.sp),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        results.forEach { line ->
            BasicText(
                text = line,
                style = TextStyle(color = MidnightText, fontSize = 14.sp),
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

fun main(args: Array<String>) {
    // Headless CI proof: --smoke-test <path.cs3> [--query <text>] loads a real
    // extension and fetches its catalog without opening a window.
    if (smokeMain(args)) return
    application {
        Window(onCloseRequest = ::exitApplication, title = AppInfo.DESKTOP_NAME) {
            DesktopHome()
        }
    }
}
