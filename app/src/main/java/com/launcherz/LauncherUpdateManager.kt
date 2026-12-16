package com.launcherz

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.json.JSONArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LauncherUpdateInfo(
    val versionCode: Int,
    val tag: String,
    val apkUrl: String,
    val sha256Url: String
)

object LauncherUpdateManager {
    private const val RELEASES_URL =
        "https://api.github.com/repos/suksesjt12-source/LauncherZ/releases?per_page=30"

    suspend fun check(context: Context): LauncherUpdateInfo? = withContext(Dispatchers.IO) {
        val currentCode = context.packageManager
            .getPackageInfo(context.packageName, 0).longVersionCode.toInt()
        val connection = (URL(RELEASES_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 12000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "LauncherZ-Android")
        }
        try {
            val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            (0 until releases.length())
                .map { releases.getJSONObject(it) }
                .filter { !it.optBoolean("draft", true) && !it.optBoolean("prerelease", true) }
                .mapNotNull { release ->
                    val tag = release.optString("tag_name")
                    val code = tag.removePrefix("launcherz-release-").toIntOrNull()
                        ?: return@mapNotNull null
                    if (code <= currentCode) return@mapNotNull null
                    val assets = release.optJSONArray("assets") ?: return@mapNotNull null
                    var apk: String? = null
                    var checksum: String? = null
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        when (asset.optString("name")) {
                            "app-release.apk" -> apk = asset.optString("browser_download_url")
                            "app-release.apk.sha256" -> checksum = asset.optString("browser_download_url")
                        }
                    }
                    if (apk.isNullOrBlank() || checksum.isNullOrBlank()) null
                    else LauncherUpdateInfo(code, tag, apk!!, checksum!!)
                }
                .maxByOrNull { it.versionCode }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun downloadAndVerify(context: Context, update: LauncherUpdateInfo): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apk = File(dir, "launcherz-update.apk")
            val expected = readText(update.sha256Url).trim().substringBefore(" ")
                .removePrefix("*").lowercase()
            require(expected.matches(Regex("[a-f0-9]{64}"))) { "Checksum rilis tidak valid" }
            URL(update.apkUrl).openStream().use { input ->
                apk.outputStream().use { output -> input.copyTo(output) }
            }
            val actual = MessageDigest.getInstance("SHA-256")
                .digest(apk.readBytes()).joinToString("") { "%02x".format(it) }
            check(actual == expected) { "Verifikasi SHA-256 APK gagal" }
            apk
        }

    private fun readText(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 12000
            setRequestProperty("User-Agent", "LauncherZ-Android")
        }
        return try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
