package com.launcherz

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

/**
 * Imports a selected ZIP runtime bundle into app-private storage.
 * Package extraction is not the same as loading or executing native runtime code.
 */
class RuntimeInstaller(private val context: Context) {
    suspend fun install(uri: Uri, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val staging = File(context.cacheDir, "amphora-runtime-import.zip")
        context.contentResolver.openInputStream(uri)?.use { input ->
            staging.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Tidak dapat membaca file yang dipilih")
        require(staging.length() > 0L) { "File kosong" }

        val destination = File(context.filesDir, "runtimes/amphora")
        val temporary = File(context.filesDir, "runtimes/amphora.tmp")
        temporary.deleteRecursively()
        temporary.mkdirs()

        try {
            ZipFile(staging).use { zip ->
                val entries = zip.entries().toList()
                require(entries.isNotEmpty()) { "Arsip tidak memiliki isi" }
                val total = entries.size.coerceAtLeast(1)
                entries.forEachIndexed { index, entry ->
                    val output = File(temporary, entry.name)
                    val root = temporary.canonicalPath + File.separator
                    require(output.canonicalPath == temporary.canonicalPath || output.canonicalPath.startsWith(root)) {
                        "Arsip berisi jalur file yang tidak aman"
                    }
                    if (entry.isDirectory) {
                        output.mkdirs()
                    } else {
                        output.parentFile?.mkdirs()
                        zip.getInputStream(entry).use { input ->
                            output.outputStream().use { target -> input.copyTo(target) }
                        }
                    }
                    onProgress((index + 1).toFloat() / total)
                }
            }
            destination.deleteRecursively()
            check(temporary.renameTo(destination)) { "Tidak dapat menyimpan runtime ke penyimpanan aplikasi" }
            destination
        } catch (error: Exception) {
            temporary.deleteRecursively()
            throw error
        } finally {
            staging.delete()
        }
    }
}
