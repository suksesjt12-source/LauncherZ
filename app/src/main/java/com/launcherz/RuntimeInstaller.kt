package com.launcherz

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import org.json.JSONObject

/**
 * Imports Amphora's .tar.xz runtime archive into app-private storage.
 * Extraction is package management only; it does not load or execute native code.
 */
class RuntimeInstaller(private val context: Context) {
    suspend fun install(uri: Uri, onProgress: (Float, String) -> Unit): File = withContext(Dispatchers.IO) {
        val staging = File(context.cacheDir, "amphora-runtime.tar.xz")
        val expectedSize = querySize(uri)
        onProgress(0f, "Menyalin paket runtime")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(staging).use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var copied = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    copied += count
                    if (expectedSize > 0L) {
                        onProgress((copied.toFloat() / expectedSize * 0.10f).coerceIn(0f, 0.10f), "Menyalin paket runtime")
                    }
                }
            }
        } ?: error("Tidak dapat membaca file yang dipilih")
        require(staging.length() > 0L) { "File kosong" }
        onProgress(0.10f, "Memeriksa isi arsip")

        val destination = File(context.filesDir, "runtimes/amphora")
        val temporary = File(context.filesDir, "runtimes/amphora.tmp")
        temporary.deleteRecursively()
        temporary.mkdirs()

        try {
            var totalBytes = 0L
            openTar(staging).use { tar ->
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    require(tar.canReadEntryData(entry) && (entry.isDirectory || entry.isFile)) {
                        "Jenis entri arsip tidak didukung: " + entry.name
                    }
                    if (!entry.isDirectory) totalBytes += entry.size.coerceAtLeast(0L)
                }
            }
            require(totalBytes > 0L) { "Arsip tidak berisi file runtime" }
            onProgress(0.12f, "Mengekstrak runtime")

            var extractedBytes = 0L
            var fileCount = 0
            openTar(staging).use { tar ->
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    val output = File(temporary, entry.name)
                    val root = temporary.canonicalPath + File.separator
                    require(output.canonicalPath == temporary.canonicalPath || output.canonicalPath.startsWith(root)) {
                        "Arsip berisi jalur file yang tidak aman"
                    }
                    if (entry.isDirectory) {
                        output.mkdirs()
                    } else {
                        output.parentFile?.mkdirs()
                        FileOutputStream(output).use { target ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val count = tar.read(buffer)
                                if (count < 0) break
                                target.write(buffer, 0, count)
                                extractedBytes += count
                                val value = 0.12f + (extractedBytes.toFloat() / totalBytes * 0.87f)
                                onProgress(value.coerceIn(0.12f, 0.99f), "Mengekstrak runtime")
                            }
                        }
                        fileCount++
                    }
                }
            }
            require(fileCount > 0) { "Tidak ada file yang berhasil diekstrak" }
            val manifestFile = File(temporary, "amphora-runtime.json")
            require(manifestFile.isFile) {
                "Manifest amphora-runtime.json tidak ditemukan; pilih arsip runtime resmi Amphora (.tar.xz)"
            }
            val manifest = JSONObject(manifestFile.readText())
            require(manifest.optInt("format", -1) == 1) { "Format manifest runtime tidak didukung" }
            require(manifest.optString("abi") == "arm64-v8a") { "Runtime ini bukan paket Android ARM64" }
            val loaderPath = manifest.optString("loader")
            val serverPath = manifest.optString("server")
            require(loaderPath.startsWith("lib/") && File(temporary, loaderPath).isFile) {
                "Wine loader tidak ditemukan di dalam paket runtime"
            }
            require(serverPath.startsWith("bin/") && File(temporary, serverPath).isFile) {
                "Wineserver tidak ditemukan di dalam paket runtime"
            }
            require(File(temporary, "lib/libvulkan_wrapper.so").isFile) {
                "Vulkan Wrapper tidak ditemukan di dalam paket runtime"
            }
            onProgress(0.99f, "Menyimpan runtime")
            destination.deleteRecursively()
            check(temporary.renameTo(destination)) { "Tidak dapat menyimpan runtime ke penyimpanan aplikasi" }
            onProgress(1f, "Selesai")
            destination
        } catch (error: Exception) {
            temporary.deleteRecursively()
            throw error
        } finally {
            staging.delete()
        }
    }

    private fun querySize(uri: Uri): Long {
        var cursor: Cursor? = null
        return try {
            cursor = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            if (cursor != null && cursor.moveToFirst()) cursor.getLong(0).coerceAtLeast(0L) else -1L
        } catch (_: Exception) {
            -1L
        } finally {
            cursor?.close()
        }
    }

    private fun openTar(file: File): TarArchiveInputStream =
        TarArchiveInputStream(XZCompressorInputStream(BufferedInputStream(FileInputStream(file))))
}
