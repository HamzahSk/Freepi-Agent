package com.moviro.app.data.download

import android.util.AtomicFile
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.MAX_SUBTITLE_BYTES
import com.moviro.app.data.subtitle.OnlineSubtitleResult
import com.moviro.app.data.subtitle.requireSubRip
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

internal class DownloadSubtitles(private val directory: File) {
    @Synchronized fun read(id: String): DownloadedSubtitle? {
        val input = try { file(id).openRead() } catch (_: FileNotFoundException) { return null }
        return DataInputStream(input).use { data ->
            val title = data.readUTF()
            val language = data.readUTF()
            val size = data.readInt()
            require(size in 1..MAX_SUBTITLE_BYTES)
            val bytes = ByteArray(size).also { data.readFully(it) }
            requireSubRip(bytes)
            DownloadedSubtitle(OnlineSubtitleResult("local", title, language), bytes)
        }
    }

    @Synchronized fun write(id: String, subtitle: DownloadedSubtitle, isRetained: () -> Boolean) {
        if (!isRetained()) return
        requireSubRip(subtitle.bytes)
        val file = file(id)
        val output = file.startWrite()
        try {
            val data = DataOutputStream(output)
            data.writeUTF(subtitle.result.title)
            data.writeUTF(subtitle.result.languageCode)
            data.writeInt(subtitle.bytes.size)
            data.write(subtitle.bytes)
            data.flush()
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    @Synchronized fun remove(id: String) = file(id).delete()

    private fun file(id: String): AtomicFile {
        val digest = MessageDigest.getInstance("SHA-256").digest(id.encodeToByteArray())
        return AtomicFile(File(directory, "${android.util.Base64.encodeToString(digest, BASE64_FLAGS)}.subtitle"))
    }

    private companion object {
        const val BASE64_FLAGS = android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
    }
}
