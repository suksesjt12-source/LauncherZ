package com.launcherz

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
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
import build.amphora.sdk.AmphoraSdk
import build.amphora.sdk.engine.RuntimeState
import build.amphora.sdk.library.AddResult
import build.amphora.sdk.library.Game
import build.amphora.sdk.session.LaunchExtras
import build.amphora.sdk.session.LaunchResult
import build.amphora.sdk.session.LaunchTarget
import build.amphora.sdk.settings.ResolvedSettings
import build.amphora.sdk.settings.SettingType
import build.amphora.sdk.settings.SettingGroup
import build.amphora.sdk.settings.SettingLevel
import build.amphora.sdk.settings.SettingsCatalog
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val sdk by lazy { AmphoraSdk.get(applicationContext) }
    private var games by mutableStateOf<List<Game>>(emptyList())
    private var runtimeState by mutableStateOf<RuntimeState>(RuntimeState.Checking)
    private var progress by mutableFloatStateOf(0f)
    private var progressLabel by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var runtimeArchiveReady by mutableStateOf(false)
    private var availableUpdate by mutableStateOf<LauncherUpdateInfo?>(null)
    private var message by mutableStateOf("Pilih folder game PC untuk menambahkannya.")
    private var pendingExecutables by mutableStateOf<List<File>>(emptyList())
    private var pendingGameRoot by mutableStateOf<File?>(null)
    private var pendingFolderUri: Uri? = null
    private var settingsGame by mutableStateOf<Game?>(null)
    private var gameSettings by mutableStateOf<ResolvedSettings?>(null)
    private var presentMode by mutableStateOf("application")
    private var deviceCapabilities by mutableStateOf<DeviceCapabilities?>(null)
    private var vulkanExtensions by mutableStateOf<VulkanExtensionSnapshot?>(null)
    private var hiddenVulkanExtensions by mutableStateOf<Set<String>>(emptySet())

    private val gameFolderPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) importGameFolder(uri)
        }
    private val storageAccessSettings =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val uri = pendingFolderUri
            if (Environment.isExternalStorageManager() && uri != null) {
                pendingFolderUri = null
                importGameFolder(uri)
            } else if (uri != null) {
                message = "Akses file belum diizinkan. Folder game belum ditambahkan."
                pendingFolderUri = null
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lifecycleScope.launch {
            availableUpdate = runCatching { LauncherUpdateManager.check(this@MainActivity) }.getOrNull()
        }

        // Stage the APK-bundled archive before creating AmphoraSdk: RuntimeManager
        // checks its app-specific external-files sideload directory during startup.
        busy = true
        progressLabel = "Menyiapkan runtime bawaan"
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val recipeText = assets.open("amphora/recipe.json").bufferedReader().use { it.readText() }
                    val runtime = org.json.JSONObject(recipeText).getJSONObject("runtime")
                    val archiveName = runtime.getString("name") + ".tar.xz"
                    val expectedSize = runtime.getLong("size")
                    val sideloadDir = getExternalFilesDir(null)
                        ?: error("Penyimpanan aplikasi eksternal tidak tersedia")
                    val archive = File(sideloadDir, archiveName)
                    if (!archive.isFile || archive.length() != expectedSize) {
                        archive.delete()
                        assets.open("amphora/$archiveName").use { input ->
                            FileOutputStream(archive).use { output -> input.copyTo(output) }
                        }
                    }
                    check(archive.length() == expectedSize) { "Arsip runtime bawaan tidak lengkap" }
                }
                runtimeArchiveReady = true
                busy = false

                lifecycleScope.launch {
                    sdk.library.games.collect { value -> games = value.orEmpty().filterNot { it.hidden } }
                }
                lifecycleScope.launch {
                    restoreLastGame()
                }
                lifecycleScope.launch {
                    sdk.runtime.state.collect { state ->
                        runtimeState = state
                        when (state) {
                            RuntimeState.Checking -> {
                                if (!busy) runtimeStatusMessage("Memeriksa runtime bawaan...")
                            }
                            is RuntimeState.Missing -> {
                                if (!busy) {
                                    runtimeStatusMessage("Memasang runtime dari APK LauncherZ...")
                                    sdk.runtime.install()
                                }
                            }
                            is RuntimeState.Working -> {
                                busy = true
                                progress = state.fraction.coerceIn(0f, 1f)
                                progressLabel = when (state.phase) {
                                    build.amphora.sdk.engine.InstallPhase.Downloading -> "Menyiapkan runtime"
                                    build.amphora.sdk.engine.InstallPhase.Verifying -> "Memverifikasi SHA-256"
                                    build.amphora.sdk.engine.InstallPhase.Extracting -> "Mengekstrak runtime"
                                    build.amphora.sdk.engine.InstallPhase.Finalizing -> "Menyelesaikan instalasi"
                                }
                                message = ""
                            }
                            is RuntimeState.Ready -> {
                                busy = false
                                progress = 1f
                                progressLabel = "Runtime siap"
                                message = ""
                            }
                            is RuntimeState.Failed -> {
                                busy = false
                                progressLabel = ""
                                message = "Pemasangan runtime gagal: ${state.error.message}"
                            }
                        }
                    }
                }
            } catch (error: Exception) {
                busy = false
                progressLabel = ""
                message = "Runtime bawaan tidak dapat disiapkan: ${error.message}"
            }
        }

        setContent {
            LauncherZTheme {
                availableUpdate?.let { update ->
                    AlertDialog(
                        onDismissRequest = { availableUpdate = null },
                        title = { Text("Pembaruan LauncherZ tersedia") },
                        text = {
                            Text("Versi ${update.tag} tersedia. Unduh APK dari GitHub Releases terlebih dahulu. Setelah selesai, hapus LauncherZ lama lalu pasang APK baru. Penghapusan aplikasi dapat menghapus data internal LauncherZ; file game di penyimpanan bersama tetap aman.")
                        },
                        confirmButton = {
                            TextButton(onClick = { openReleasePage(update) }) {
                                Text("Buka GitHub Releases")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { availableUpdate = null }) { Text("Nanti") }
                        }
                    )
                }
                LauncherScreen(
                    games = games,
                    runtimeReady = runtimeState is RuntimeState.Ready,
                    progress = progress,
                    progressLabel = progressLabel,
                    busy = busy,
                    message = message,
                    deviceCapabilities = deviceCapabilities,
                    vulkanExtensions = vulkanExtensions,
                    hiddenVulkanExtensions = hiddenVulkanExtensions,
                    pendingExecutables = pendingExecutables,
                    pendingRoot = pendingGameRoot,
                    onAddGame = { if (!busy) gameFolderPicker.launch(null) },
                    onInstallRuntime = { if (!busy && runtimeArchiveReady) sdk.runtime.install() },
                    onChooseExecutable = ::registerExecutable,
                    onCancelExecutableChoice = {
                        pendingExecutables = emptyList()
                        pendingGameRoot = null
                    },
                    onPlay = ::playGame,
                    settingsGame = settingsGame,
                    gameSettings = gameSettings,
                    presentMode = presentMode,
                    onOpenSettings = ::openGameSettings,
                    onChangeSetting = ::changeGameSetting,
                    onChangePresentMode = ::changePresentMode,
                    onChangeHiddenVulkanExtensions = ::changeHiddenVulkanExtensions,
                    onCloseSettings = {
                        settingsGame = null
                        gameSettings = null
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                DeviceCapabilities.probe(applicationContext) to VulkanExtensionSnapshot.read()
            }
            deviceCapabilities = result.first
            vulkanExtensions = result.second
        }
    }

    private fun openReleasePage(update: LauncherUpdateInfo) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)))
        }.onFailure { error ->
            message = "Halaman GitHub Releases tidak dapat dibuka: ${error.message ?: error.javaClass.simpleName}"
        }
        availableUpdate = null
    }

    private fun runtimeStatusMessage(value: String) {
        message = value
    }

    private fun importGameFolder(uri: Uri) {
        if (busy) return
        if (!Environment.isExternalStorageManager()) {
            pendingFolderUri = uri
            message = "Android meminta izin Akses semua file (akses luas ke penyimpanan bersama). LauncherZ memerlukannya agar runtime dapat membaca file game dari folder yang kamu pilih tanpa menyalinnya."
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:$packageName")
            )
            runCatching { storageAccessSettings.launch(intent) }
                .onFailure {
                    storageAccessSettings.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            return
        }

        val gameRoot = resolveLocalGameFolder(uri)
        if (gameRoot == null || !gameRoot.isDirectory || !gameRoot.canRead()) {
            message = "Folder ini tidak berada di penyimpanan lokal yang didukung atau tidak dapat dibaca. Pilih folder dari penyimpanan internal atau kartu SD."
            return
        }

        busy = true
        progress = 0f
        progressLabel = "Memindai executable"
        message = "Membaca daftar file game tanpa menyalin data..."
        lifecycleScope.launch {
            try {
                val executables = withContext(Dispatchers.IO) {
                    gameRoot.walkTopDown()
                        .onEnter { it.canRead() }
                        .filter { it.isFile && it.extension.equals("exe", ignoreCase = true) }
                        .sortedBy { it.relativeTo(gameRoot).path.lowercase() }
                        .toList()
                }
                busy = false
                progress = 1f
                progressLabel = "Pemindaian selesai"
                if (executables.isEmpty()) {
                    message = "Tidak ditemukan file .exe di folder yang dipilih. Tidak ada file game yang disalin."
                    return@launch
                }
                pendingGameRoot = gameRoot
                pendingExecutables = executables
                message = "Pilih executable utama game. File tetap di lokasi aslinya."
            } catch (error: Exception) {
                busy = false
                progressLabel = ""
                message = "Pemindaian game gagal: ${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    private fun resolveLocalGameFolder(treeUri: Uri): File? {
        if (treeUri.authority != "com.android.externalstorage.documents" ||
            !DocumentsContract.isTreeUri(treeUri)
        ) return null

        val documentId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val separator = documentId.indexOf(':')
        if (separator <= 0) return null
        val volumeId = documentId.substring(0, separator)
        val relativePath = documentId.substring(separator + 1)
        val volumeRoot = if (volumeId.equals("primary", ignoreCase = true)) {
            Environment.getExternalStorageDirectory()
        } else {
            File("/storage", volumeId)
        }
        return runCatching {
            val canonicalRoot = volumeRoot.canonicalFile
            val selected = File(canonicalRoot, relativePath).canonicalFile
            val rootPrefix = canonicalRoot.path.trimEnd(File.separatorChar) + File.separator
            require(selected.path == canonicalRoot.path || selected.path.startsWith(rootPrefix)) {
                "Folder path escapes its storage volume"
            }
            selected
        }.getOrNull()
    }

    private fun rememberLastGame(root: File, executable: File) {
        getSharedPreferences("launcherz", MODE_PRIVATE).edit()
            .putString("last_game_root", root.absolutePath)
            .putString("last_game_executable", executable.absolutePath)
            .apply()
    }

    private suspend fun restoreLastGame() {
        val prefs = getSharedPreferences("launcherz", MODE_PRIVATE)
        val rootPath = prefs.getString("last_game_root", null) ?: return
        val executablePath = prefs.getString("last_game_executable", null) ?: return
        val root = File(rootPath).canonicalFile
        val executable = File(executablePath).canonicalFile
        val rootPrefix = root.path.trimEnd(File.separatorChar) + File.separator
        if (!root.isDirectory || !root.canRead() || !executable.isFile ||
            !(executable.path == root.path || executable.path.startsWith(rootPrefix))
        ) {
            message = "Lokasi game tersimpan tidak tersedia. Pilih folder game sekali lagi."
            return
        }

        when (val result = sdk.library.add(executable, rootDir = root, title = root.name)) {
            is AddResult.Added -> message = "Game '${result.game.title}' dipulihkan dari pilihan sebelumnya."
            is AddResult.AlreadyAdded -> Unit
            is AddResult.Rejected -> message = "Game tersimpan tidak dapat dipulihkan: ${result.reason}"
        }
    }

    private fun registerExecutable(executable: File) {
        val root = pendingGameRoot ?: return
        pendingExecutables = emptyList()
        pendingGameRoot = null
        busy = true
        progress = 0f
        progressLabel = "Menambahkan game"
        message = "Menambahkan game..."
        lifecycleScope.launch {
            when (val result = sdk.library.add(executable, rootDir = root, title = root.name)) {
                is AddResult.Added -> {
                    rememberLastGame(root, executable)
                    message = "Game '${result.game.title}' berhasil ditambahkan. Pilihan game disimpan."
                }
                is AddResult.AlreadyAdded -> {
                    rememberLastGame(root, executable)
                    message = "Game '${result.game.title}' sudah ada di pustaka. Pilihan game disimpan."
                }
                is AddResult.Rejected -> message = "Game tidak dapat didaftarkan: ${result.reason}"
            }
            busy = false
            progress = 1f
            progressLabel = "Pendaftaran selesai"
        }
    }

    private fun openGameSettings(game: Game) {
        settingsGame = game
        presentMode = getSharedPreferences("launcherz", MODE_PRIVATE)
            .getString("present_mode_${game.id}", "application") ?: "application"
        hiddenVulkanExtensions = getSharedPreferences("launcherz", MODE_PRIVATE)
            .getStringSet("hidden_vulkan_extensions_${game.id}", emptySet())?.toSet().orEmpty()
        gameSettings = null
        lifecycleScope.launch {
            gameSettings = sdk.settings.game(game).first()
        }
    }

    private fun changePresentMode(value: String) {
        if (value !in setOf("application", "fifo", "mailbox")) return
        val game = settingsGame ?: return
        presentMode = value
        getSharedPreferences("launcherz", MODE_PRIVATE).edit()
            .putString("present_mode_${game.id}", value)
            .apply()
    }

    private fun changeHiddenVulkanExtensions(value: Set<String>) {
        val game = settingsGame ?: return
        hiddenVulkanExtensions = value
        getSharedPreferences("launcherz", MODE_PRIVATE).edit()
            .putStringSet("hidden_vulkan_extensions_${game.id}", value.toSet())
            .apply()
    }

    private fun changeGameSetting(id: String, value: String) {
        val game = settingsGame ?: return
        lifecycleScope.launch {
            val error = sdk.settings.setGame(game, id, value)
            if (error != null) {
                message = error
            } else {
                gameSettings = sdk.settings.game(game).first()
            }
        }
    }

    private fun playGame(game: Game) {
        if (busy || runtimeState !is RuntimeState.Ready) {
            message = "Tunggu sampai runtime siap sebelum menjalankan game."
            return
        }
        if (!Environment.isExternalStorageManager()) {
            message = "Izin akses file dicabut. Aktifkan kembali Akses semua file untuk menjalankan game dari lokasi aslinya."
            return
        }
        busy = true
        message = "Menyiapkan sesi game..."
        lifecycleScope.launch {
            val selectedPresentMode = getSharedPreferences("launcherz", MODE_PRIVATE)
                .getString("present_mode_${game.id}", "application") ?: "application"
            val launchEnv = buildMap {
                if (selectedPresentMode != "application") {
                    put("WINE_ANDROID_PRESENT_MODE", selectedPresentMode)
                }
                val hidden = getSharedPreferences("launcherz", MODE_PRIVATE)
                    .getStringSet("hidden_vulkan_extensions_${game.id}", emptySet())
                    .orEmpty()
                if (hidden.isNotEmpty()) {
                    put("WRAPPER_EXTENSION_BLACKLIST", hidden.sorted().joinToString(","))
                }
            }
            val launchExtras = LaunchExtras(env = launchEnv)
            when (val result = sdk.sessions.launch(
                LaunchTarget.Play(game),
                extras = launchExtras
            )) {
                is LaunchResult.Started -> message = "Sesi '${game.title}' berhasil dimulai."
                is LaunchResult.Busy -> message = "Masih ada sesi game yang berjalan."
                LaunchResult.RuntimeNotReady -> message = "Runtime belum siap."
                is LaunchResult.Failed -> message = "Game gagal dijalankan: ${result.message}"
            }
            busy = false
        }
    }
}


@Composable
private fun GameSettingsDialog(
    game: Game,
    settings: ResolvedSettings,
    presentMode: String,
    onChange: (String, String) -> Unit,
    onChangePresentMode: (String) -> Unit,
    vulkanExtensions: VulkanExtensionSnapshot?,
    hiddenVulkanExtensions: Set<String>,
    onChangeHiddenVulkanExtensions: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val groups = SettingGroup.entries
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pengaturan game · ${game.title}") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 540.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "launcherz_present_mode") {
                    PresentModeRow(value = presentMode, onSelected = onChangePresentMode)
                }
                item(key = "launcherz_vulkan_extensions") {
                    VulkanExtensionsSettingRow(
                        snapshot = vulkanExtensions,
                        hiddenExtensions = hiddenVulkanExtensions,
                        onHiddenExtensionsChanged = onChangeHiddenVulkanExtensions,
                    )
                }
                groups.forEach { group ->
                    val specs = SettingsCatalog.all.filter {
                        it.group == group &&
                            it.scope.game &&
                            it.level != SettingLevel.Developer
                    }
                    if (specs.isNotEmpty()) {
                        item(key = "group_${group.name}") {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(group.title, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        specs.forEach { spec ->
                            val visible = spec.visibleWhen?.let { (otherId, expected) ->
                                settings.value(otherId) == expected
                            } ?: true
                            if (visible) {
                                item(key = spec.id) {
                                    when (val type = spec.type) {
                                        is SettingType.Choice -> SettingChoiceRow(
                                            title = spec.doc.title(context),
                                            value = settings.value(spec.id),
                                            options = type.options,
                                            context = context,
                                            onSelected = { onChange(spec.id, it) }
                                        )
                                        is SettingType.Toggle -> SettingToggleRow(
                                            title = spec.doc.title(context),
                                            summary = spec.doc.summary(context),
                                            checked = settings.value(spec.id) == SettingType.Toggle.ON,
                                            onChecked = {
                                                onChange(spec.id, if (it) SettingType.Toggle.ON else SettingType.Toggle.OFF)
                                            }
                                        )
                                        is SettingType.Text -> SettingTextRow(
                                            title = spec.doc.title(context),
                                            summary = spec.doc.summary(context),
                                            value = settings.value(spec.id),
                                            placeholder = type.placeholder,
                                            multiline = type.multiline,
                                            onApply = { onChange(spec.id, it) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Selesai") } }
    )
}

@Composable
private fun PresentModeRow(
    value: String,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Vulkan Present Mode", style = MaterialTheme.typography.labelLarge)
        Text(
            "Application mengikuti pilihan game/driver. Mailbox mengutamakan frame terbaru; FIFO menjaga urutan frame dan kompatibilitas.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(when (value) { "mailbox" -> "Mailbox"; "fifo" -> "FIFO"; else -> "Application" }, modifier = Modifier.weight(1f))
                Icon(Icons.Default.Settings, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text("Application") },
                    onClick = { expanded = false; onSelected("application") }
                )
                DropdownMenuItem(
                    text = { Text("Mailbox") },
                    onClick = { expanded = false; onSelected("mailbox") }
                )
                DropdownMenuItem(
                    text = { Text("FIFO") },
                    onClick = { expanded = false; onSelected("fifo") }
                )
            }
        }
    }
}

@Composable
private fun SettingChoiceRow(
    title: String,
    value: String,
    options: List<build.amphora.sdk.settings.ChoiceOption>,
    context: android.content.Context,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.key == value }?.label(context) ?: value
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(selected, modifier = Modifier.weight(1f))
                Icon(Icons.Default.Settings, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        enabled = option.available,
                        text = {
                            Column {
                                Text(option.label(context))
                                option.detail(context)?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        },
                        onClick = {
                            expanded = false
                            onSelected(option.key)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    summary: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(summary, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

@Composable
private fun SettingTextRow(
    title: String,
    summary: String,
    value: String,
    placeholder: String,
    multiline: Boolean,
    onApply: (String) -> Unit
) {
    var edited by remember(title, value) { mutableStateOf(value) }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Text(summary, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = edited,
            onValueChange = { edited = it },
            placeholder = { Text(placeholder) },
            modifier = Modifier.fillMaxWidth(),
            minLines = if (multiline) 3 else 1,
            maxLines = if (multiline) 5 else 1
        )
        TextButton(onClick = { onApply(edited) }, enabled = edited != value) {
            Text("Terapkan")
        }
    }
}

@Composable
private fun LauncherZTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Color(0xFFFF7A00),
        background = Color(0xFF09090D),
        surface = Color(0xFF17171D),
        onBackground = Color(0xFFF2F2F4),
        onSurface = Color(0xFFF2F2F4)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LauncherScreen(
    games: List<Game>,
    runtimeReady: Boolean,
    progress: Float,
    progressLabel: String,
    busy: Boolean,
    message: String,
    deviceCapabilities: DeviceCapabilities?,
    vulkanExtensions: VulkanExtensionSnapshot?,
    hiddenVulkanExtensions: Set<String>,
    pendingExecutables: List<File>,
    pendingRoot: File?,
    onAddGame: () -> Unit,
    onInstallRuntime: () -> Unit,
    onChooseExecutable: (File) -> Unit,
    onCancelExecutableChoice: () -> Unit,
    onPlay: (Game) -> Unit,
    settingsGame: Game?,
    gameSettings: ResolvedSettings?,
    presentMode: String,
    onOpenSettings: (Game) -> Unit,
    onChangeSetting: (String, String) -> Unit,
    onChangePresentMode: (String) -> Unit,
    onChangeHiddenVulkanExtensions: (Set<String>) -> Unit,
    onCloseSettings: () -> Unit
) {
    if (settingsGame != null) {
        if (gameSettings == null) {
            AlertDialog(
                onDismissRequest = onCloseSettings,
                title = { Text("Pengaturan ${settingsGame.title}") },
                text = { CircularProgressIndicator() },
                confirmButton = { TextButton(onClick = onCloseSettings) { Text("Tutup") } }
            )
        } else {
            GameSettingsDialog(
                game = settingsGame,
                settings = gameSettings,
                presentMode = presentMode,
                onChange = onChangeSetting,
                onChangePresentMode = onChangePresentMode,
                vulkanExtensions = vulkanExtensions,
                hiddenVulkanExtensions = hiddenVulkanExtensions,
                onChangeHiddenVulkanExtensions = onChangeHiddenVulkanExtensions,
                onDismiss = onCloseSettings
            )
        }
    }

    if (pendingRoot != null && pendingExecutables.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onCancelExecutableChoice,
            title = { Text("Pilih executable game") },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(pendingExecutables, key = { it.absolutePath }) { executable ->
                        TextButton(
                            onClick = { onChooseExecutable(executable) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(executable.relativeTo(pendingRoot).path)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onCancelExecutableChoice) { Text("Batal") }
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("LauncherZ", style = MaterialTheme.typography.titleLarge)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { if (!busy) onAddGame() },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color(0xFF15171A)
            ) {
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
                    Text("Game", style = MaterialTheme.typography.headlineSmall)
                }
            }
            item {
                DeviceCapabilitiesCard(deviceCapabilities)
            }
            if (!runtimeReady) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Settings, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Runtime", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        if (busy) "Runtime sedang dipasang atau diverifikasi"
                                        else "Runtime belum siap",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = onInstallRuntime, enabled = !busy) {
                                    Text("Pasang")
                                }
                            }
                            if (busy || progressLabel.isNotBlank()) {
                                LinearProgressIndicator(
                                    progress = { progress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    "${progressLabel} • ${(progress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(message, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (runtimeReady && (
                    busy ||
                    progressLabel.startsWith("Memindai") ||
                    progressLabel.startsWith("Pemindaian") ||
                    progressLabel.startsWith("Menambahkan") ||
                    progressLabel.startsWith("Pendaftaran")
                )
            ) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Menambahkan game", style = MaterialTheme.typography.titleMedium)
                            if (busy && progressLabel.startsWith("Menambahkan")) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            }
                            Text("${progressLabel} • ${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (games.isEmpty()) {
                item {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.SportsEsports,
                                contentDescription = null,
                                modifier = Modifier.size(42.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text("Belum ada game", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Tekan + untuk memilih folder game.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(games, key = { it.id }) { game ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(46.dp).background(
                                    Color(0xFF262A31),
                                    RoundedCornerShape(12.dp)
                                ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(game.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    game.exeName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onOpenSettings(game) }, enabled = !busy) {
                                Icon(Icons.Default.Settings, contentDescription = "Pengaturan ${game.title}")
                            }
                            Button(
                                onClick = { onPlay(game) },
                                enabled = runtimeReady && !busy
                            ) {
                                Text("Play")
                            }
                        }
                    }
                }
            }
        }
    }
}
