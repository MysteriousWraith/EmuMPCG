#include <jni.h>
#include <dlfcn.h>
#include <sched.h>
#include <unistd.h>
#include <vulkan/vulkan.h>
#include <android/log.h>
#include <string>
#include <sstream>
#include <fstream>
#include <vector>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "EmuMPCGCore", __VA_ARGS__)

static std::string probeVulkanDevice() {
    void* lib = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) return "Vulkan: недоступен";

    auto pCreateInstance = reinterpret_cast<PFN_vkCreateInstance>(dlsym(lib, "vkCreateInstance"));
    auto pEnumDevices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(dlsym(lib, "vkEnumeratePhysicalDevices"));
    auto pGetProps = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(dlsym(lib, "vkGetPhysicalDeviceProperties"));
    auto pDestroyInstance = reinterpret_cast<PFN_vkDestroyInstance>(dlsym(lib, "vkDestroyInstance"));

    if (!pCreateInstance || !pEnumDevices || !pGetProps || !pDestroyInstance) {
        dlclose(lib);
        return "Vulkan: символы не найдены";
    }

    VkApplicationInfo appInfo{};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "EmuMPCG";
    appInfo.apiVersion = VK_API_VERSION_1_1;

    VkInstanceCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    createInfo.pApplicationInfo = &appInfo;

    VkInstance instance = VK_NULL_HANDLE;
    if (pCreateInstance(&createInfo, nullptr, &instance) != VK_SUCCESS) {
        dlclose(lib);
        return "Vulkan: ошибка инициализации";
    }

    uint32_t devCount = 0;
    pEnumDevices(instance, &devCount, nullptr);
    std::string summary = "Vulkan GPU не найден";

    if (devCount > 0) {
        VkPhysicalDevice device = VK_NULL_HANDLE;
        uint32_t one = 1;
        pEnumDevices(instance, &one, &device);
        VkPhysicalDeviceProperties props{};
        pGetProps(device, &props);

        uint32_t major = VK_VERSION_MAJOR(props.apiVersion);
        uint32_t minor = VK_VERSION_MINOR(props.apiVersion);
        uint32_t patch = VK_VERSION_PATCH(props.apiVersion);

        std::ostringstream oss;
        oss << props.deviceName << " • Vulkan " << major << "." << minor << "." << patch;
        summary = oss.str();
    }

    pDestroyInstance(instance, nullptr);
    dlclose(lib);
    return summary;
}

static std::string probeVulkanExtensionsCount() {
    void* lib = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) return "0 расширений";

    auto pCreateInstance = reinterpret_cast<PFN_vkCreateInstance>(dlsym(lib, "vkCreateInstance"));
    auto pEnumDevices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(dlsym(lib, "vkEnumeratePhysicalDevices"));
    auto pEnumExt = reinterpret_cast<PFN_vkEnumerateDeviceExtensionProperties>(dlsym(lib, "vkEnumerateDeviceExtensionProperties"));
    auto pDestroyInstance = reinterpret_cast<PFN_vkDestroyInstance>(dlsym(lib, "vkDestroyInstance"));

    if (!pCreateInstance || !pEnumDevices || !pEnumExt || !pDestroyInstance) {
        dlclose(lib);
        return "N/A";
    }

    VkApplicationInfo appInfo{};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "EmuMPCG";
    appInfo.apiVersion = VK_API_VERSION_1_1;

    VkInstanceCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    createInfo.pApplicationInfo = &appInfo;

    VkInstance instance = VK_NULL_HANDLE;
    if (pCreateInstance(&createInfo, nullptr, &instance) != VK_SUCCESS) {
        dlclose(lib);
        return "N/A";
    }

    uint32_t devCount = 0;
    pEnumDevices(instance, &devCount, nullptr);
    std::string out = "0 расширений";
    if (devCount > 0) {
        VkPhysicalDevice device = VK_NULL_HANDLE;
        uint32_t one = 1;
        pEnumDevices(instance, &one, &device);
        uint32_t extCount = 0;
        if (pEnumExt(device, nullptr, &extCount, nullptr) == VK_SUCCESS) {
            out = std::to_string(extCount) + " Vulkan расширений";
        }
    }

    pDestroyInstance(instance, nullptr);
    dlclose(lib);
    return out;
}

static std::string testCustomDriverSo(const std::string& path) {
    if (path.empty()) return "Путь к .so не задан";
    dlerror();
    void* handle = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!handle) {
        const char* err = dlerror();
        return std::string("Ошибка загрузки: ") + (err ? err : "неизвестная ошибка");
    }
    void* icdSym = dlsym(handle, "vk_icdGetInstanceProcAddr");
    void* vkSym = dlsym(handle, "vkGetInstanceProcAddr");
    void* negSym = dlsym(handle, "vk_icdNegotiateLoaderICDInterfaceVersion");
    dlclose(handle);

    std::ostringstream oss;
    oss << "OK: ARM64 .so загружен! ";
    if (icdSym) oss << "[vk_icdGetInstanceProcAddr] ";
    if (vkSym) oss << "[vkGetInstanceProcAddr] ";
    if (negSym) oss << "[ICD Negotiate]";
    if (!icdSym && !vkSym) oss << "(символы Vulkan ICD не найдены — возможно вспомогательная библиотека)";
    return oss.str();
}

static std::string probeCpuTopology() {
    long cores = sysconf(_SC_NPROCESSORS_ONLN);
    long maxMhz = 0;
    for (long i = 0; i < cores; ++i) {
        std::string path = "/sys/devices/system/cpu/cpu" + std::to_string(i) + "/cpufreq/cpuinfo_max_freq";
        std::ifstream f(path);
        long khz = 0;
        if (f >> khz) {
            if (khz / 1000 > maxMhz) maxMhz = khz / 1000;
        }
    }
    std::ostringstream oss;
    oss << cores << " ядер";
    if (maxMhz > 0) oss << " (до " << maxMhz << " МГц)";
    return oss.str();
}

static float probeThermalZoneC() {
    float best = -1.0f;
    for (int i = 0; i < 40; ++i) {
        std::string path = "/sys/class/thermal/thermal_zone" + std::to_string(i) + "/temp";
        std::ifstream f(path);
        long raw = 0;
        if (f >> raw) {
            float c = (raw > 1000) ? (raw / 1000.0f) : static_cast<float>(raw);
            if (c >= 18.0f && c <= 95.0f && c > best) {
                best = c;
            }
        }
    }
    return best;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_emumpcg_x11_NativeCoreBridge_nativeProbeGpu(JNIEnv* env, jobject) {
    std::string info = probeVulkanDevice();
    LOGI("GPU Probe: %s", info.c_str());
    return env->NewStringUTF(info.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_emumpcg_x11_NativeCoreBridge_nativeProbeCpu(JNIEnv* env, jobject) {
    std::string info = probeCpuTopology();
    return env->NewStringUTF(info.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_emumpcg_x11_NativeCoreBridge_nativeProbeVulkanExtensions(JNIEnv* env, jobject) {
    std::string info = probeVulkanExtensionsCount();
    return env->NewStringUTF(info.c_str());
}

extern "C" JNIEXPORT jfloat JNICALL
Java_com_emumpcg_x11_NativeCoreBridge_nativeProbeThermalC(JNIEnv*, jobject) {
    return probeThermalZoneC();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_emumpcg_x11_NativeCoreBridge_nativeTestDriverSo(JNIEnv* env, jobject, jstring jPath) {
    if (!jPath) return env->NewStringUTF("Пустой путь");
    const char* cPath = env->GetStringUTFChars(jPath, nullptr);
    std::string res = testCustomDriverSo(cPath ? std::string(cPath) : "");
    env->ReleaseStringUTFChars(jPath, cPath);
    return env->NewStringUTF(res.c_str());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_emumpcg_x11_NativeCoreBridge_nativePinCores(JNIEnv*, jobject, jint startCore, jint endCore) {
    cpu_set_t set;
    CPU_ZERO(&set);
    long total = sysconf(_SC_NPROCESSORS_ONLN);
    for (int c = startCore; c <= endCore && c < total; ++c) {
        if (c >= 0) CPU_SET(c, &set);
    }
    int res = sched_setaffinity(0, sizeof(set), &set);
    return res == 0 ? JNI_TRUE : JNI_FALSE;
}
