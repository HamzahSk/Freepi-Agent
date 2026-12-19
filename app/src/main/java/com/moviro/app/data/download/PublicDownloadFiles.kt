package com.moviro.app.data.download

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

private val downloadJournalLock = Any()

internal fun readDownloadJson(file: AtomicFile): JSONObject = synchronized(downloadJournalLock) {
    try {
        JSONObject(file.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        JSONObject()
    }
}

internal fun writeDownloadJson(file: AtomicFile, data: JSONObject) = synchronized(downloadJournalLock) {
    val output = file.startWrite()
    try {
        output.write(data.toString().encodeToByteArray())
        file.finishWrite(output)
    } catch (error: Exception) {
        file.failWrite(output)
        throw error
    }
}

internal class PublicDownloadFiles(private val context: Context) {
    private val resolver = context.contentResolver
    private val collection get() = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val legacyRoot get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "moviro")

    fun ensureUnused(path: String, name: String) {
        DownloadPermissions.requireExport(context)
        if (Build.VERSION.SDK_INT < 29 && fileAt(path, name).exists()) throw IOException("Public download filename already exists")
    }

    fun find(path: String, name: String): Uri? {
        DownloadPermissions.requireExport(context)
        if (Build.VERSION.SDK_INT < 29) return fileAt(path, name).takeIf { it.isFile }?.let(Uri::fromFile)
        val columns = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
        val displayName = MediaStore.Downloads.DISPLAY_NAME
        val selection = "${MediaStore.Downloads.RELATIVE_PATH} = ? AND ${MediaStore.Downloads.OWNER_PACKAGE_NAME} = ? " +
            "AND ($displayName = ? OR $displayName LIKE ? ESCAPE '!' OR $displayName LIKE ? ESCAPE '!')"
        val stem = name.substringBeforeLast('.').replace("!", "!!").replace("%", "!%").replace("_", "!_")
        val args = arrayOf("$path/", context.packageName, name, "$stem.%", "$stem (%)%")
        val cursor = if (Build.VERSION.SDK_INT >= 30) {
            resolver.query(collection, columns, Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }, null)
        } else {
            @Suppress("DEPRECATION")
            resolver.query(MediaStore.setIncludePending(collection), columns, selection, args, null)
        }
        return cursor?.use {
            var renamed: Long? = null
            var multiple = false
            while (it.moveToNext()) {
                val id = it.getLong(0)
                if (it.getString(1) == name) return@use ContentUris.withAppendedId(collection, id)
                if (renamed == null) renamed = id else multiple = true
            }
            if (multiple) throw IOException("Public download filename is ambiguous")
            renamed?.let { id -> ContentUris.withAppendedId(collection, id) }
        }
    }

    fun create(path: String, name: String, mime: String): Uri {
        DownloadPermissions.requireExport(context)
        DownloadNames.checked(path)
        if (Build.VERSION.SDK_INT >= 29) {
            return resolver.insert(collection, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.RELATIVE_PATH, "$path/")
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }) ?: throw IOException("Cannot create public download")
        }
        val file = fileAt(path, name)
        val folder = requireNotNull(file.parentFile)
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("Cannot create download directory")
        if (!file.createNewFile()) throw IOException("Public download filename already exists")
        return Uri.fromFile(file)
    }

    fun exists(uri: Uri): Boolean {
        DownloadPermissions.requireExport(context)
        if (uri.scheme == "file") return checkedFile(uri).isFile
        return resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } == true
    }

    fun write(uri: Uri, block: (FileChannel) -> Unit) {
        DownloadPermissions.requireExport(context)
        if (uri.scheme == "file") {
            val file = checkedFile(uri)
            if (!file.isFile) throw FileNotFoundException("Public download is missing")
            RandomAccessFile(file, "rw").use { block(it.channel) }
        } else {
            val descriptor = resolver.openFileDescriptor(uri, "rw") ?: throw FileNotFoundException("Public download is unavailable")
            ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { block(it.channel) }
        }
    }

    fun publish(uri: Uri) {
        DownloadPermissions.requireExport(context)
        if (uri.scheme == "file") {
            if (!checkedFile(uri).isFile) throw FileNotFoundException("Public download is missing")
        } else if (Build.VERSION.SDK_INT >= 29) {
            val updated = resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            if (updated == 0) throw IOException("Could not publish public download")
        }
    }

    fun canRead(uri: Uri): Boolean = try {
        if (uri.scheme == "file") checkedFile(uri).let { it.isFile && it.length() > 0 && it.canRead() }
        else resolver.openAssetFileDescriptor(uri, "r")?.use { it.length != 0L } == true
    } catch (_: FileNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    fun delete(uri: Uri) {
        DownloadPermissions.requireExport(context)
        if (uri.scheme == "file") {
            val file = checkedFile(uri)
            if (file.isFile && !file.delete()) throw IOException("Could not delete public download")
        } else {
            resolver.delete(uri, null, null)
        }
    }

    private fun fileAt(path: String, name: String): File {
        DownloadNames.checked(path)
        require(name == File(name).name && name != "." && name != ".." && name.isNotBlank())
        val subfolder = path.removePrefix(DownloadNames.relativePath).removePrefix("/")
        return checkedFile(Uri.fromFile(File(File(legacyRoot, subfolder), name)))
    }

    private fun checkedFile(uri: Uri): File {
        val root = legacyRoot.absoluteFile
        val file = File(requireNotNull(uri.path)).absoluteFile
        val canonicalRoot = File(requireNotNull(root.parentFile).canonicalFile, root.name)
        val relative = when {
            file.path.startsWith(root.path + File.separator) -> file.path.removePrefix(root.path + File.separator)
            file.path.startsWith(canonicalRoot.path + File.separator) -> file.path.removePrefix(canonicalRoot.path + File.separator)
            else -> throw IOException("Public download is outside its directory")
        }
        DownloadNames.checked(listOf(DownloadNames.relativePath, relative.substringBeforeLast(File.separator, "")).filter { it.isNotEmpty() }.joinToString("/"))
        val canonical = file.canonicalFile
        if (canonical != File(canonicalRoot, relative)) {
            throw IOException("Public download is outside its directory")
        }
        return canonical
    }
}

internal class DownloadFolderStore(private val directory: File) {
    fun reserved(id: String): String? = readDownloadJson(file(id)).text("path")?.let(DownloadNames::checked)

    fun reserve(metadata: DownloadMetadata): String = synchronized(lock) {
        val file = file(metadata.requestId)
        reserved(metadata.requestId)?.let { return@synchronized it }
        val claims = directory.listFiles { candidate -> candidate.name.endsWith(SUFFIX) || candidate.name.endsWith("$SUFFIX.bak") }
            .orEmpty().mapNotNull { candidate ->
                val claim = readDownloadJson(AtomicFile(File(directory, candidate.name.removeSuffix(".bak"))))
                DownloadFolderClaim(claim.text("id") ?: return@mapNotNull null,
                    claim.text("titleId") ?: return@mapNotNull null,
                    DownloadNames.checked(claim.text("path") ?: return@mapNotNull null))
            }
        val path = DownloadNames.directory(metadata, claims)
        writeDownloadJson(file, JSONObject().put("id", metadata.requestId).put("titleId", metadata.folderId).put("path", path))
        path
    }

    fun remove(id: String) = synchronized(lock) { file(id).delete() }

    private fun file(id: String) = AtomicFile(File(directory, "${downloadHash(id)}$SUFFIX"))

    private companion object {
        val lock = Any()
        const val SUFFIX = ".folder"
    }
}
