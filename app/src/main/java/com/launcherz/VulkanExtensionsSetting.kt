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
        val effectiveHidden = hiddenExtensions.intersect(available.toSet())
        Text(
            when {
                snapshot == null -> "Memuat daftar extension dari ICD Vulkan Android..."
                snapshot.error != null -> "Enumerasi gagal: ${snapshot.error}"
                else -> "${available.size} extension dilaporkan driver · ${effectiveHidden.size} masuk blacklist"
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
            Text("${(available.size - effectiveHidden.size).coerceAtLeast(0)} aktif")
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
                        "Daftar ini berasal dari ICD Vulkan Android (driver dasar), bukan hasil enumerasi setelah wrapper. Wrapper hanya mengekspos extension yang tersedia di tabel kompatibilitasnya. Matikan centang untuk memasukkan nama extension ke blacklist wrapper. Extension instance dan fitur core/promoted tidak difilter oleh daftar ini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    snapshot?.let {
                        Text(
                            "GPU: ${it.gpuName ?: "Tidak diketahui"} · Vulkan ${it.apiVersion ?: "?"}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            "Instance extensions: ${it.instanceExtensions.size} (informasi saja; tidak difilter)",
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
                                    checked = extension !in effectiveHidden,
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
