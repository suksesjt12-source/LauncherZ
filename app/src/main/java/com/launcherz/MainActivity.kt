package com.launcherz

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private data class GameEntry(val name: String, val folderUri: String)

class MainActivity : ComponentActivity() {
    private val games = mutableStateListOf<GameEntry>()
    private var runtimeStatus by mutableStateOf("Runtime belum dipasang")
    private var progress by mutableFloatStateOf(0f)
    private var progressLabel by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var message by mutableStateOf("Pilih folder game PC untuk menambahkannya ke pustaka.")

    private val gameFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) importGameFolder(uri)
    }
    private val runtimePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) installRuntime(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadGames()
        if (getPreferences(MODE_PRIVATE).getString("runtime_dir", null) != null) {
            runtimeStatus = "Runtime Amphora tersimpan"
        }
        setContent {
            LauncherZTheme {
                LauncherScreen(
                    games = games,
                    runtimeStatus = runtimeStatus,
                    progress = progress,
                    progressLabel = progressLabel,
                    busy = busy,
                    message = message,
                    onAddGame = { gameFolderPicker.launch(null) },
                    onInstallRuntime = { runtimePicker.launch(arrayOf("*/*")) },
                    onPlay = { message = "Integrasi eksekusi Amphora belum tersedia. Game belum dijalankan." }
                )
            }
        }
    }

    private fun importGameFolder(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) { }
        val document = androidx.documentfile.provider.DocumentFile.fromTreeUri(this, uri)
        val displayName = document?.name?.takeIf { it.isNotBlank() } ?: "Game " + (games.size + 1)
        if (games.none { it.folderUri == uri.toString() }) {
            games.add(GameEntry(displayName, uri.toString()))
            saveGames()
        }
        message = "Folder game '$displayName' berhasil ditambahkan."
    }

    private fun installRuntime(uri: Uri) {
        if (busy) return
        busy = true
        progress = 0f
        progressLabel = "Menyiapkan instalasi..."
        message = "Memeriksa paket runtime..."
        lifecycleScope.launch {
            try {
                val result = RuntimeInstaller(this@MainActivity).install(uri) { value, phase ->
                    runOnUiThread {
                        progress = value
                        progressLabel = phase
                    }
                }
                getPreferences(MODE_PRIVATE).edit().putString("runtime_dir", result.absolutePath).apply()
                progress = 1f
                progressLabel = "Selesai • 100%"
                runtimeStatus = "Runtime Amphora terpasang"
                message = "Runtime berhasil diekstrak dan disimpan."
            } catch (error: Exception) {
                message = "Instalasi gagal: " + (error.message ?: "format paket tidak valid")
            } finally {
                busy = false
            }
        }
    }

    private fun saveGames() {
        val array = JSONArray()
        games.forEach { game ->
            array.put(JSONObject().put("name", game.name).put("uri", game.folderUri))
        }
        getPreferences(MODE_PRIVATE).edit().putString("games", array.toString()).apply()
    }

    private fun loadGames() {
        val raw = getPreferences(MODE_PRIVATE).getString("games", null) ?: return
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                games.add(GameEntry(item.getString("name"), item.getString("uri")))
            }
        } catch (_: Exception) { }
    }
}

@Composable
private fun LauncherZTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Color(0xFFB7C4D8),
        background = Color(0xFF101114),
        surface = Color(0xFF191B20),
        onBackground = Color(0xFFF0F1F3),
        onSurface = Color(0xFFF0F1F3)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LauncherScreen(
    games: List<GameEntry>,
    runtimeStatus: String,
    progress: Float,
    progressLabel: String,
    busy: Boolean,
    message: String,
    onAddGame: () -> Unit,
    onInstallRuntime: () -> Unit,
    onPlay: (GameEntry) -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("LauncherZ", style = MaterialTheme.typography.titleLarge)
                        Text("PC game library", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    IconButton(onClick = onInstallRuntime, enabled = !busy) {
                        Icon(Icons.Default.Settings, contentDescription = "Pasang runtime")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddGame, containerColor = MaterialTheme.colorScheme.primary, contentColor = Color(0xFF15171A)) {
                Icon(Icons.Default.Add, contentDescription = "Tambah game")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pustaka game", style = MaterialTheme.typography.headlineSmall)
                    Text("Game Windows yang kamu impor akan muncul di sini.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Runtime", style = MaterialTheme.typography.titleMedium)
                                Text(runtimeStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = onInstallRuntime, enabled = !busy) { Text("Pilih file") }
                        }
                        if (busy) {
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                            Text("${progressLabel} • ${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (games.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.SportsEsports, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Belum ada game", style = MaterialTheme.typography.titleMedium)
                            Text("Tekan + untuk memilih folder game.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                items(games, key = { it.folderUri }) { game ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(46.dp).background(Color(0xFF262A31), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(game.name, style = MaterialTheme.typography.titleMedium)
                                Text("Folder game terdaftar", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Button(onClick = { onPlay(game) }, enabled = false) { Text("Play") }
                        }
                    }
                }
            }
        }
    }
}
