package com.launcherz

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import android.view.Display
import java.util.Locale
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

/** Read-only Android hardware snapshot. Does not change driver selection or device performance policy. */
internal data class DeviceCapabilities(
    val manufacturer: String,
    val model: String,
    val soc: String?,
    val gpuRenderer: String?,
    val glVersion: String?,
    val vulkanLevel: Int?,
    val vulkanVersion: Int?,
    val totalRamBytes: Long,
    val currentRefreshRate: Float?,
    val supportedRefreshRates: List<Float>,
    val backendRoute: String,
) {
    companion object {
        fun probe(context: Context): DeviceCapabilities {
            val (renderer, glVersion) = probeEgl()
            val gpu = renderer.orEmpty()
            val adreno = Regex("""Adreno\D*(\d{3})""", RegexOption.IGNORE_CASE)
                .find(gpu)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val route = if (adreno != null && adreno in 700..899) {
                "Mesa Turnip"
            } else {
                "Vulkan Wrapper"
            }

            val features = context.packageManager.systemAvailableFeatures
                .filter { it.name != null }
                .associateBy { it.name }
            val level = features[PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL]?.version
            val version = features[PackageManager.FEATURE_VULKAN_HARDWARE_VERSION]?.version

            val display = context.getSystemService(DisplayManager::class.java)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
            val rates = display?.supportedModes
                ?.map { it.refreshRate }
                ?.filter { it.isFinite() && it > 0f }
                ?.distinct()
                ?.sorted()
                .orEmpty()

            val memory = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)

            return DeviceCapabilities(
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.takeUnless { it == Build.UNKNOWN } else null,
                gpuRenderer = renderer,
                glVersion = glVersion,
                vulkanLevel = level,
                vulkanVersion = version,
                totalRamBytes = memory.totalMem,
                currentRefreshRate = display?.refreshRate?.takeIf { it.isFinite() && it > 0f },
                supportedRefreshRates = rates,
                backendRoute = route,
            )
        }

        private fun probeEgl(): Pair<String?, String?> {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return null to null
            val versions = IntArray(2)
            if (!EGL14.eglInitialize(display, versions, 0, versions, 1)) return null to null

            var surface = EGL14.EGL_NO_SURFACE
            var context = EGL14.EGL_NO_CONTEXT
            try {
                val attributes = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val count = IntArray(1)
                if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) || count[0] == 0) {
                    return null to null
                }
                val config = configs[0] ?: return null to null
                context = EGL14.eglCreateContext(
                    display, config, EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
                )
                if (context == EGL14.EGL_NO_CONTEXT) return null to null
                surface = EGL14.eglCreatePbufferSurface(
                    display, config,
                    intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
                )
                if (surface == EGL14.EGL_NO_SURFACE ||
                    !EGL14.eglMakeCurrent(display, surface, surface, context)
                ) return null to null

                return GLES20.glGetString(GLES20.GL_RENDERER) to
                    GLES20.glGetString(GLES20.GL_VERSION)
            } catch (_: RuntimeException) {
                return null to null
            } finally {
                EGL14.eglMakeCurrent(
                    display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
                )
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
        }

        fun formatRam(bytes: Long): String =
            String.format(Locale.ROOT, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }
}


@androidx.compose.runtime.Composable
internal fun DeviceCapabilitiesCard(info: DeviceCapabilities?) {
    androidx.compose.material3.Card(
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
        ),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = androidx.compose.ui.Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(5.dp)
        ) {
            androidx.compose.material3.Text(
                "Perangkat & GPU",
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium
            )
            if (info == null) {
                androidx.compose.material3.Text(
                    "Mendeteksi kemampuan perangkat...",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val gpuName = info.gpuRenderer ?: "GPU tidak terdeteksi melalui EGL"
                val refresh = info.currentRefreshRate?.let { String.format(Locale.ROOT, "%.1f Hz", it) } ?: "Tidak tersedia"
                val modes = info.supportedRefreshRates.joinToString(" / ") {
                    String.format(Locale.ROOT, "%.0f Hz", it)
                }.ifBlank { "Tidak tersedia" }
                androidx.compose.material3.Text(
                    "${info.manufacturer} ${info.model}" + (info.soc?.let { " · $it" } ?: ""),
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium
                )
                androidx.compose.material3.Text(
                    "GPU: $gpuName",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                )
                androidx.compose.material3.Text(
                    "Backend otomatis: ${info.backendRoute}",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                )
                androidx.compose.material3.Text(
                    "RAM: ${DeviceCapabilities.formatRam(info.totalRamBytes)} · Layar: $refresh",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                )
                androidx.compose.material3.Text(
                    "Mode layar: $modes",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                )
                val vulkan = when {
                    info.vulkanLevel != null && info.vulkanVersion != null ->
                        "Vulkan hardware level ${info.vulkanLevel} · version code ${info.vulkanVersion}"
                    info.vulkanLevel != null -> "Vulkan hardware level ${info.vulkanLevel}"
                    else -> "Fitur Vulkan tidak dilaporkan PackageManager"
                }
                androidx.compose.material3.Text(
                    vulkan,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                )
                info.glVersion?.let {
                    androidx.compose.material3.Text(
                        "OpenGL ES: $it",
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
