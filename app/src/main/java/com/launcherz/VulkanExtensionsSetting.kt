package com.launcherz

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun VulkanExtensionsSettingRow(
    snapshot: VulkanExtensionSnapshot?,
    hiddenExtensions: Set<String>,
    onHiddenExtensionsChanged: (Set<String>) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("Exposed Vulkan Extensions", style = MaterialTheme.typography.labelLarge)
        val available = snapshot?.deviceExtensions.orEmpty()
        Text(
            when {
                snapshot == null -> "Memuat daftar extension dari driver Vulkan..."
                snapshot.error != null -> "Enumerasi gagal: ${snapshot.error}"
                else -> "${available.size} device extensions tersedia · ${hiddenExtensions.size} disembunyikan"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = { showDialog = true },
            enabled = snapshot != null && snapshot.error == null && available.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Atur extension", modifier = Modifier.weight(1f))
            Text("${(available.size - hiddenExtensions.size).coerceAtLeast(0)} aktif")
        }
    }

    if (showDialog) {
        val available = snapshot?.deviceExtensions.orEmpty()
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("Exposed Vulkan Extensions") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Extension yang dicentang akan diekspos melalui wrapper. Matikan centang untuk memasukkannya ke blacklist. Default: semua extension driver diekspos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    snapshot?.let {
                        Text(
                            "GPU: ${it.gpuName ?: "Tidak diketahui"} · Vulkan ${it.apiVersion ?: "?"}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            "Instance extensions: ${it.instanceExtensions.size} (hanya informasi; tidak difilter)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 390.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(available, key = { it }) { extension ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = extension !in hiddenExtensions,
                                    onCheckedChange = { expose ->
                                        onHiddenExtensionsChanged(
                                            if (expose) hiddenExtensions - extension
                                            else hiddenExtensions + extension,
                                        )
                                    },
                                )
                                Text(
                                    extension,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) { Text("Selesai") }
            },
            dismissButton = {
                TextButton(onClick = { onHiddenExtensionsChanged(emptySet()) }) {
                    Text("Reset semua")
                }
            },
        )
    }
}
