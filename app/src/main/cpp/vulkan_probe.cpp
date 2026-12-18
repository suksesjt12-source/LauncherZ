#include <jni.h>
#include <vulkan/vulkan.h>

#include <dlfcn.h>
#include <string>
#include <vector>

namespace {

void append(JNIEnv* env, std::vector<std::string>& records, const std::string& value) {
    (void)env;
    records.push_back(value);
}

template <typename T>
bool enumerateVector(T enumerate, std::vector<T>&) = delete;

std::string versionString(uint32_t version) {
    return std::to_string(VK_VERSION_MAJOR(version)) + "." +
           std::to_string(VK_VERSION_MINOR(version)) + "." +
           std::to_string(VK_VERSION_PATCH(version));
}

jobjectArray toJavaArray(JNIEnv* env, const std::vector<std::string>& records) {
    jclass stringClass = env->FindClass("java/lang/String");
    if (stringClass == nullptr) return nullptr;
    jobjectArray result = env->NewObjectArray(static_cast<jsize>(records.size()), stringClass, nullptr);
    if (result == nullptr) return nullptr;
    for (jsize i = 0; i < static_cast<jsize>(records.size()); ++i) {
        jstring value = env->NewStringUTF(records[static_cast<size_t>(i)].c_str());
        if (value == nullptr) return nullptr;
        env->SetObjectArrayElement(result, i, value);
        env->DeleteLocalRef(value);
    }
    return result;
}

}  // namespace

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_launcherz_VulkanExtensionProbe_enumerateNative(JNIEnv* env, jclass) {
    std::vector<std::string> records;
    void* loader = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (loader == nullptr) {
        records.emplace_back("E|Android Vulkan loader libvulkan.so tidak dapat dibuka");
        return toJavaArray(env, records);
    }

    auto getInstanceProcAddr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(
        dlsym(loader, "vkGetInstanceProcAddr"));
    if (getInstanceProcAddr == nullptr) {
        records.emplace_back("E|vkGetInstanceProcAddr tidak tersedia pada Vulkan loader");
        dlclose(loader);
        return toJavaArray(env, records);
    }

    auto enumerateInstanceExtensions =
        reinterpret_cast<PFN_vkEnumerateInstanceExtensionProperties>(
            getInstanceProcAddr(VK_NULL_HANDLE, "vkEnumerateInstanceExtensionProperties"));
    auto createInstance = reinterpret_cast<PFN_vkCreateInstance>(
        getInstanceProcAddr(VK_NULL_HANDLE, "vkCreateInstance"));

    if (enumerateInstanceExtensions == nullptr || createInstance == nullptr) {
        records.emplace_back("E|Fungsi enumerasi atau pembuatan Vulkan instance tidak tersedia");
        dlclose(loader);
        return toJavaArray(env, records);
    }

    uint32_t instanceCount = 0;
    VkResult result = enumerateInstanceExtensions(nullptr, &instanceCount, nullptr);
    if (result == VK_SUCCESS && instanceCount > 0) {
        std::vector<VkExtensionProperties> extensions(instanceCount);
        result = enumerateInstanceExtensions(nullptr, &instanceCount, extensions.data());
        if (result == VK_SUCCESS || result == VK_INCOMPLETE) {
            for (uint32_t i = 0; i < instanceCount; ++i)
                append(env, records, "I|" + std::string(extensions[i].extensionName));
        }
    }

    VkApplicationInfo appInfo{};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "LauncherZ Vulkan Capability Probe";
    appInfo.applicationVersion = 1;
    appInfo.pEngineName = "LauncherZ";
    appInfo.engineVersion = 1;
    appInfo.apiVersion = VK_API_VERSION_1_0;

    VkInstanceCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    createInfo.pApplicationInfo = &appInfo;

    VkInstance instance = VK_NULL_HANDLE;
    result = createInstance(&createInfo, nullptr, &instance);
    if (result != VK_SUCCESS || instance == VK_NULL_HANDLE) {
        records.emplace_back("E|vkCreateInstance gagal dengan VkResult " + std::to_string(result));
        dlclose(loader);
        return toJavaArray(env, records);
    }

    auto enumeratePhysicalDevices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(
        getInstanceProcAddr(instance, "vkEnumeratePhysicalDevices"));
    auto getPhysicalDeviceProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(
        getInstanceProcAddr(instance, "vkGetPhysicalDeviceProperties"));
    auto enumerateDeviceExtensions = reinterpret_cast<PFN_vkEnumerateDeviceExtensionProperties>(
        getInstanceProcAddr(instance, "vkEnumerateDeviceExtensionProperties"));
    auto destroyInstance = reinterpret_cast<PFN_vkDestroyInstance>(
        getInstanceProcAddr(instance, "vkDestroyInstance"));

    if (enumeratePhysicalDevices == nullptr || getPhysicalDeviceProperties == nullptr ||
        enumerateDeviceExtensions == nullptr) {
        records.emplace_back("E|Fungsi physical-device Vulkan tidak lengkap");
    } else {
        uint32_t physicalDeviceCount = 0;
        result = enumeratePhysicalDevices(instance, &physicalDeviceCount, nullptr);
        if (result == VK_SUCCESS && physicalDeviceCount > 0) {
            std::vector<VkPhysicalDevice> physicalDevices(physicalDeviceCount);
            result = enumeratePhysicalDevices(instance, &physicalDeviceCount, physicalDevices.data());
            if (result == VK_SUCCESS || result == VK_INCOMPLETE) {
                // LauncherZ currently exposes the primary Vulkan physical device.
                VkPhysicalDevice physicalDevice = physicalDevices.front();
                VkPhysicalDeviceProperties properties{};
                getPhysicalDeviceProperties(physicalDevice, &properties);
                records.emplace_back(
                    "GPU|" + std::string(properties.deviceName) + "|" +
                    std::to_string(properties.vendorID) + "|" +
                    std::to_string(properties.deviceID) + "|" +
                    versionString(properties.apiVersion));

                uint32_t deviceExtensionCount = 0;
                result = enumerateDeviceExtensions(physicalDevice, nullptr, &deviceExtensionCount, nullptr);
                if (result == VK_SUCCESS && deviceExtensionCount > 0) {
                    std::vector<VkExtensionProperties> extensions(deviceExtensionCount);
                    result = enumerateDeviceExtensions(
                        physicalDevice, nullptr, &deviceExtensionCount, extensions.data());
                    if (result == VK_SUCCESS || result == VK_INCOMPLETE) {
                        for (uint32_t i = 0; i < deviceExtensionCount; ++i)
                            append(env, records, "D|" + std::string(extensions[i].extensionName));
                    }
                }
            } else {
                records.emplace_back("E|vkEnumeratePhysicalDevices gagal dengan VkResult " +
                                     std::to_string(result));
            }
        } else {
            records.emplace_back("E|Tidak ditemukan Vulkan physical device (VkResult " +
                                 std::to_string(result) + ")");
        }
    }

    if (destroyInstance != nullptr) destroyInstance(instance, nullptr);
    dlclose(loader);
    return toJavaArray(env, records);
}
