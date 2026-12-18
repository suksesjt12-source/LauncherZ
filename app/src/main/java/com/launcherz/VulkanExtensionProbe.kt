package com.launcherz

import android.util.Log

internal data class VulkanExtensionSnapshot(
    val gpuName: String?,
    val vendorId: Long?,
    val deviceId: Long?,
    val apiVersion: String?,
    val instanceExtensions: List<String>,
    val deviceExtensions: List<String>,
    val error: String? = null,
) {
    companion object {
        fun read(): VulkanExtensionSnapshot {
            return try {
                val records = VulkanExtensionProbe.enumerateNative()
                var gpuName: String? = null
                var vendorId: Long? = null
                var deviceId: Long? = null
                var apiVersion: String? = null
                val instance = mutableListOf<String>()
                val device = mutableListOf<String>()
                var error: String? = null

                records.forEach { record ->
                    val fields = record.split('|', limit = 5)
                    when (fields.firstOrNull()) {
                        "GPU" -> if (fields.size >= 5) {
                            gpuName = fields[1]
                            vendorId = fields[2].toLongOrNull()
                            deviceId = fields[3].toLongOrNull()
                            apiVersion = fields[4]
                        }
                        "I" -> fields.getOrNull(1)?.takeIf { it.isNotBlank() }?.let(instance::add)
                        "D" -> fields.getOrNull(1)?.takeIf { it.isNotBlank() }?.let(device::add)
                        "E" -> error = fields.getOrNull(1) ?: "Enumerasi Vulkan gagal"
                    }
                }

                VulkanExtensionSnapshot(
                    gpuName = gpuName,
                    vendorId = vendorId,
                    deviceId = deviceId,
                    apiVersion = apiVersion,
                    instanceExtensions = instance.distinct().sorted(),
                    deviceExtensions = device.distinct().sorted(),
                    error = error ?: if (gpuName == null) "Tidak ada physical device Vulkan yang terdeteksi" else null,
                )
            } catch (t: Throwable) {
                Log.w("LauncherZ-Vulkan", "Vulkan extension enumeration failed", t)
                VulkanExtensionSnapshot(null, null, null, null, emptyList(), emptyList(),
                    t.message ?: t.javaClass.simpleName)
            }
        }
    }
}

internal object VulkanExtensionProbe {
    init {
        System.loadLibrary("launcherz_vulkan_probe")
    }

    @JvmStatic
    external fun enumerateNative(): Array<String>
}
