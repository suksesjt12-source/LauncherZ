package com.launcherz

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class LauncherUpdateInfo(
    val versionCode: Int,
    val tag: String,
    val releaseUrl: String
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
                    val page = release.optString("html_url")
                    if (code <= currentCode || page.isBlank()) null
                    else LauncherUpdateInfo(code, tag, page)
                }
                .maxByOrNull { it.versionCode }
        } finally {
            connection.disconnect()
        }
    }
}
