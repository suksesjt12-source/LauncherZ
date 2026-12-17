package com.launcherz

import android.content.Intent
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
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import build.amphora.sdk.AmphoraSdk
import build.amphora.sdk.engine.RuntimeState
import build.amphora.sdk.library.AddResult
import build.amphora.sdk.library.Game
import build.amphora.sdk.session.LaunchResult
import build.amphora.sdk.session.LaunchTarget
import build.amphora.sdk.settings.ResolvedSettings
import build.amphora.sdk.settings.SettingType
import build.amphora.sdk.settings.SettingGroup
import build.amphora.sdk.settings.SettingsCatalog
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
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
    private var message by mutableStateOf("Pilih folder game PC untuk mengimpornya.")
    private var pendingExecutables by mutableStateOf<List<File>>(emptyList())
    private var pendingGameRoot by mutableStateOf<File?>(null)
    private var settingsGame by mutableStateOf<Game?>(null)
    private var gameSettings by mutableStateOf<ResolvedSettings?>(null)
    private var globalSettings by mutableStateOf<ResolvedSettings?>(null)
    private var showGlobalSettings by mutableStateOf(false)
    private var manualDriveFolderName by mutableStateOf("Belum dipilih")

    private val gameFolderPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) importGameFolder(uri)
        }
    private val manualDrivePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) importManualDriveFolder(uri)
        }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        manualDriveFolderName = getSharedPreferences(
            "amphora_manual_drive",
            MODE_PRIVATE
        ).getString("y_label", null) ?: "Belum dipilih"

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
                                message = "Runtime terintegrasi dengan LauncherZ. Jangan tutup aplikasi selama proses berlangsung."
                            }
                            is RuntimeState.Ready -> {
                                busy = false
                                progress = 1f
                                progressLabel = "Runtime siap • 100%"
                                message = "Runtime bawaan LauncherZ terverifikasi dan siap digunakan."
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
                    pendingExecutables = pendingExecutables,
                    pendingRoot = pendingGameRoot,
                    onAddGame = { if (!busy) gameFolderPicker.launch(null) },
                    manualDriveFolderName = manualDriveFolderName,
                    onChooseManualDrive = { if (!busy) manualDrivePicker.launch(null) },
                    onInstallRuntime = { if (!busy && runtimeArchiveReady) sdk.runtime.install() },
                    onChooseExecutable = ::registerExecutable,
                    onCancelExecutableChoice = {
                        pendingExecutables = emptyList()
                        pendingGameRoot = null
                    },
                    onPlay = ::playGame,
                    settingsGame = settingsGame,
                    gameSettings = gameSettings,
                    globalSettings = globalSettings,
                    showGlobalSettings = showGlobalSettings,
                    onOpenGlobalSettings = ::openGlobalSettings,
                    onCloseGlobalSettings = {
                        showGlobalSettings = false
                        globalSettings = null
                    },
                    onOpenSettings = ::openGameSettings,
                    onChangeSetting = ::changeGameSetting,
                    onChangeGlobalSetting = ::changeGlobalSetting,
                    onCloseSettings = {
                        settingsGame = null
                        gameSettings = null
                    }
                )
            }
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
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // The provider may not offer persistable access; the active import can still proceed.
        }

        val source = DocumentFile.fromTreeUri(this, uri)
        if (source == null || !source.isDirectory) {
            message = "Folder game tidak dapat dibaca."
            return
        }

        busy = true
        progress = 0f
        progressLabel = "Menghitung isi folder game"
        message = "Menyalin folder game ke penyimpanan aplikasi agar dapat dipakai SDK Amphora."
        lifecycleScope.launch {
            try {
                val destination = withContext(Dispatchers.IO) {
                    val gameRoot = File(filesDir, "games/${UUID.randomUUID()}")
                    gameRoot.mkdirs()
                    val total = measureDocumentTree(source).coerceAtLeast(1L)
                    var copied = 0L
                    copyDocumentTree(source, gameRoot) { delta ->
                        copied += delta
                        val value = (copied.toFloat() / total * 0.98f).coerceIn(0f, 0.98f)
                        runOnUiThread {
                            progress = value
                            progressLabel = "Menyalin folder game"
                        }
                    }
                    gameRoot
                }
                val executables = withContext(Dispatchers.IO) {
                    destination.walkTopDown()
                        .filter { it.isFile && it.extension.equals("exe", ignoreCase = true) }
                        .sortedBy { it.relativeTo(destination).path.lowercase() }
                        .toList()
                }
                busy = false
                progress = 1f
                progressLabel = "Impor folder selesai • 100%"
                if (executables.isEmpty()) {
                    message = "Folder disalin, tetapi tidak ditemukan file .exe."
                    return@launch
                }
                pendingGameRoot = destination
                pendingExecutables = executables
                message = "Pilih executable utama game yang akan didaftarkan."
            } catch (error: Exception) {
                busy = false
                progressLabel = ""
                message = "Impor game gagal: ${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    private fun importManualDriveFolder(uri: Uri) {
        if (busy) return
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val source = DocumentFile.fromTreeUri(this, uri)
        if (source == null || !source.isDirectory) {
            message = "Folder untuk Drive Y: tidak dapat dibaca."
            return
        }

        busy = true
        progress = 0f
        progressLabel = "Menyalin folder Drive Y:"
        message = "Menyalin folder SAF ke penyimpanan aplikasi. Drive Y: memakai salinan lokal ini."
        lifecycleScope.launch {
            try {
                val mountedDirectory = withContext(Dispatchers.IO) {
                    val parent = File(filesDir, "manual-drives")
                    parent.mkdirs()
                    val staging = File(parent, "Y.pending")
                    val destination = File(parent, "Y")
                    val backup = File(parent, "Y.previous")
                    staging.deleteRecursively()
                    backup.deleteRecursively()
                    val total = measureDocumentTree(source).coerceAtLeast(1L)
                    var copied = 0L
                    copyDocumentTree(source, staging) { delta ->
                        copied += delta
                        val value = (copied.toFloat() / total).coerceIn(0f, 1f)
                        runOnUiThread {
                            progress = value
                            progressLabel = "Menyalin folder Drive Y:"
                        }
                    }
                    check(staging.isDirectory) { "Salinan folder Drive Y: gagal dibuat" }
                    if (destination.exists()) {
                        check(destination.renameTo(backup)) { "Tidak dapat mencadangkan Drive Y: sebelumnya" }
                    }
                    if (!staging.renameTo(destination)) {
                        if (backup.exists()) backup.renameTo(destination)
                        error("Tidak dapat mengaktifkan salinan Drive Y:")
                    }
                    backup.deleteRecursively()
                    destination
                }
                getSharedPreferences(
                    "amphora_manual_drive",
                    MODE_PRIVATE
                ).edit()
                    .putString("y_path", mountedDirectory.absolutePath)
                    .putString("y_label", source.name ?: mountedDirectory.name)
                    .commit()
                manualDriveFolderName = source.name ?: mountedDirectory.name
                busy = false
                progress = 1f
                progressLabel = "Drive Y: siap • salinan lokal"
                message = "Drive Y: terdaftar. Perubahan pada folder sumber tidak disinkronkan otomatis; pilih ulang folder untuk memperbarui salinan."
            } catch (error: Exception) {
                busy = false
                progressLabel = ""
                message = "Pemasangan folder Drive Y: gagal: ${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    private fun measureDocumentTree(document: DocumentFile): Long {
        if (document.isFile) return document.length().coerceAtLeast(0L)
        return document.listFiles().sumOf(::measureDocumentTree)
    }

    private fun copyDocumentTree(
        source: DocumentFile,
        destination: File,
        onBytesCopied: (Long) -> Unit
    ) {
        if (source.isDirectory) {
            destination.mkdirs()
            source.listFiles().forEach { child ->
                val safeName = safeFileName(child.name ?: "item")
                copyDocumentTree(child, File(destination, safeName), onBytesCopied)
            }
        } else {
            destination.parentFile?.mkdirs()
            contentResolver.openInputStream(source.uri)?.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        onBytesCopied(count.toLong())
                    }
                }
            } ?: error("Tidak dapat membaca ${source.name ?: "file"}")
        }
    }

    private fun safeFileName(name: String): String {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return clean.takeIf { it.isNotBlank() && it != "." && it != ".." } ?: "item"
    }

    private fun registerExecutable(executable: File) {
        val root = pendingGameRoot ?: return
        pendingExecutables = emptyList()
        pendingGameRoot = null
        busy = true
        progress = 0f
        progressLabel = "Mendaftarkan game ke Amphora"
        message = "Mendaftarkan game ke Amphora..."
        lifecycleScope.launch {
            when (val result = sdk.library.add(executable, rootDir = root, title = root.name)) {
                is AddResult.Added -> message = "Game '${result.game.title}' berhasil diimpor."
                is AddResult.AlreadyAdded -> message = "Game '${result.game.title}' sudah ada di pustaka."
                is AddResult.Rejected -> message = "Game tidak dapat didaftarkan: ${result.reason}"
            }
            busy = false
            progress = 1f
            progressLabel = "Pendaftaran selesai • 100%"
        }
    }

    private fun openGameSettings(game: Game) {
        settingsGame = game
        gameSettings = null
        lifecycleScope.launch {
            gameSettings = sdk.settings.game(game).first()
        }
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

    private fun openGlobalSettings() {
        showGlobalSettings = true
        globalSettings = null
        lifecycleScope.launch {
            globalSettings = sdk.settings.global().first()
        }
    }

    private fun changeGlobalSetting(id: String, value: String) {
        lifecycleScope.launch {
            val error = sdk.settings.setGlobal(id, value)
            if (error != null) {
                message = error
            } else {
                globalSettings = sdk.settings.global().first()
            }
        }
    }

    private fun playGame(game: Game) {
        if (busy || runtimeState !is RuntimeState.Ready) {
            message = "Pasang dan verifikasi runtime Amphora sebelum menjalankan game."
            return
        }
        busy = true
        message = "Menyiapkan sesi game..."
        lifecycleScope.launch {
            when (val result = sdk.sessions.launch(LaunchTarget.Play(game))) {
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
private fun RuntimeSettingsDialog(
    title: String,
    globalOnly: Boolean,
    settings: ResolvedSettings,
    onChange: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val groups = SettingGroup.entries
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 540.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                groups.forEach { group ->
                    val specs = SettingsCatalog.all.filter {
                        it.group == group && (if (globalOnly) it.scope.global else it.scope.game)
                    }
                    if (specs.isNotEmpty()) {
                        item(key = "group_${group.name}") {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(group.title, style = MaterialTheme.typography.titleMedium)
                                Text(group.summary, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        specs.forEach { spec ->
                            val visible = spec.visibleWhen?.let { (otherId, expected) ->
                                settings.value(otherId) == expected
                            } ?: true
                            // Keep conditional catalog entries visible so advanced controls are discoverable.
                            // Their condition is shown in the row metadata instead of hiding the setting.
                            if (true) {
                                item(key = spec.id) {
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            spec.level.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            "Sumber nilai: ${settings[spec.id].source.label}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        spec.visibleWhen?.let { (dependencyId, expectedValue) ->
                                            val dependencyActive = settings.value(dependencyId) == expectedValue
                                            Text(
                                                if (dependencyActive) "Kondisi aktif: $dependencyId = $expectedValue"
                                                else "Kondisi belum aktif: $dependencyId harus bernilai $expectedValue",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (dependencyActive) MaterialTheme.colorScheme.tertiary
                                                else MaterialTheme.colorScheme.error
                                            )
                                        }
                                        when (val availability = settings[spec.id].availability) {
                                            is build.amphora.sdk.settings.Availability.Available -> Unit
                                            is build.amphora.sdk.settings.Availability.NeedsComponent -> Text(
                                                "Tidak aktif: memerlukan komponen ${availability.component.name}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                            is build.amphora.sdk.settings.Availability.Planned -> Text(
                                                "Belum didukung runtime: ${availability.note}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                        settings[spec.id].invalid.forEach { invalidSource ->
                                            Text(
                                                "Nilai dari ${invalidSource.label} ditolak karena validasi",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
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
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 2.dp, bottom = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            spec.doc.rationale(context),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            "ID: ${spec.id} · Default: ${spec.default}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            "Tujuan: ${spec.targets(context).joinToString()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        spec.requires?.let {
                                            Text(
                                                "Memerlukan komponen: ${it.name}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.tertiary
                                            )
                                        }
                                        spec.planned(context)?.let {
                                            Text(
                                                "Belum diimplementasikan: $it",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                        spec.doc.verify(context)?.let {
                                            Text(
                                                "Verifikasi: $it",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Text(
                        "Opsi yang memerlukan komponen runtime tertentu hanya berfungsi jika komponen tersebut tersedia.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Selesai") } }
    )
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
    games: List<Game>,
    runtimeReady: Boolean,
    progress: Float,
    progressLabel: String,
    busy: Boolean,
    message: String,
    pendingExecutables: List<File>,
    pendingRoot: File?,
    manualDriveFolderName: String,
    onChooseManualDrive: () -> Unit,
    onAddGame: () -> Unit,
    onInstallRuntime: () -> Unit,
    onChooseExecutable: (File) -> Unit,
    onCancelExecutableChoice: () -> Unit,
    onPlay: (Game) -> Unit,
    settingsGame: Game?,
    gameSettings: ResolvedSettings?,
    globalSettings: ResolvedSettings?,
    showGlobalSettings: Boolean,
    onOpenGlobalSettings: () -> Unit,
    onCloseGlobalSettings: () -> Unit,
    onOpenSettings: (Game) -> Unit,
    onChangeSetting: (String, String) -> Unit,
    onChangeGlobalSetting: (String, String) -> Unit,
    onCloseSettings: () -> Unit
) {
    if (showGlobalSettings) {
        if (globalSettings == null) {
            AlertDialog(
                onDismissRequest = onCloseGlobalSettings,
                title = { Text("Pengaturan Runtime Global") },
                text = { CircularProgressIndicator() },
                confirmButton = { TextButton(onClick = onCloseGlobalSettings) { Text("Tutup") } }
            )
        } else {
            RuntimeSettingsDialog(
                title = "Pengaturan Runtime Global",
                globalOnly = true,
                settings = globalSettings,
                onChange = onChangeGlobalSetting,
                onDismiss = onCloseGlobalSettings
            )
        }
    }

    if (settingsGame != null) {
        if (gameSettings == null) {
            AlertDialog(
                onDismissRequest = onCloseSettings,
                title = { Text("Pengaturan ${settingsGame.title}") },
                text = { CircularProgressIndicator() },
                confirmButton = { TextButton(onClick = onCloseSettings) { Text("Tutup") } }
            )
        } else {
            RuntimeSettingsDialog(
                title = "Pengaturan game · ${settingsGame.title}",
                globalOnly = false,
                settings = gameSettings,
                onChange = onChangeSetting,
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
                        Text(
                            "PC game library",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                IconButton(onClick = onOpenGlobalSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Pengaturan runtime global")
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
                    Text("Pustaka game", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Folder game akan disalin, lalu executable didaftarkan ke SDK Amphora.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Drive Wine manual · Y:", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Folder: $manualDriveFolderName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Folder SAF disalin ke penyimpanan aplikasi. Ini bukan mount langsung; perubahan pada folder asal tidak otomatis ikut.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = onChooseManualDrive, enabled = !busy) {
                            Icon(Icons.Default.Folder, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (manualDriveFolderName == "Belum dipilih") "Pilih folder Drive Y:" else "Ganti folder Drive Y:")
                        }
                    }
                }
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
                    progressLabel.startsWith("Menghitung") ||
                    progressLabel.startsWith("Menyalin") ||
                    progressLabel.startsWith("Impor") ||
                    progressLabel.startsWith("Mendaftarkan") ||
                    progressLabel.startsWith("Pendaftaran")
                )
            ) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Impor game", style = MaterialTheme.typography.titleMedium)
                            if (busy && progressLabel.startsWith("Mendaftarkan")) {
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
