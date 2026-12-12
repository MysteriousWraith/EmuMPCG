import json
import os
import re
import shutil
import xml.etree.ElementTree as ET

ENGINE_DIR = "engine"
APP_GRADLE = os.path.join(ENGINE_DIR, "app", "build.gradle")
APP_GRADLE_KTS = os.path.join(ENGINE_DIR, "app", "build.gradle.kts")
SETTINGS_GRADLE = os.path.join(ENGINE_DIR, "settings.gradle")
SETTINGS_GRADLE_KTS = os.path.join(ENGINE_DIR, "settings.gradle.kts")
ROOT_GRADLE = os.path.join(ENGINE_DIR, "build.gradle")
ROOT_GRADLE_KTS = os.path.join(ENGINE_DIR, "build.gradle.kts")
RES_DIR = os.path.join(ENGINE_DIR, "app", "src", "main", "res")
ASSETS_DIR = os.path.join(ENGINE_DIR, "app", "src", "main", "assets")
JAVA_DIR = os.path.join(ENGINE_DIR, "app", "src", "main", "java")


def patch_maven_mirror(path: str):
    if not os.path.exists(path):
        return
    txt = open(path, encoding="utf-8").read()
    mirror = 'maven { url "https://maven-central.storage-download.googleapis.com/maven2" }'
    if path.endswith(".kts"):
        mirror = 'maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }'
    if "maven-central.storage-download.googleapis.com" not in txt and "mavenCentral()" in txt:
        txt = txt.replace("mavenCentral()", f"{mirror}\n        mavenCentral()")
        open(path, "w", encoding="utf-8").write(txt)


for p in (SETTINGS_GRADLE, SETTINGS_GRADLE_KTS, ROOT_GRADLE, ROOT_GRADLE_KTS):
    patch_maven_mirror(p)

# ---------------------------------------------------------------------------
# 1. Patch app/build.gradle (applicationId, versionCode 31, signing, flavor)
# ---------------------------------------------------------------------------
gradle_path = APP_GRADLE if os.path.exists(APP_GRADLE) else APP_GRADLE_KTS
assert os.path.exists(gradle_path), f"Missing app/build.gradle(.kts)"
is_kts = gradle_path.endswith(".kts")
gradle = open(gradle_path, encoding="utf-8").read()

if is_kts:
    gradle = re.sub(r'applicationId\s*=\s*"[^"]+"', 'applicationId = "com.emumpcg.launcher"', gradle)
    gradle = re.sub(r'applicationIdSuffix\s*=\s*"[^"]+"', '// applicationIdSuffix removed', gradle)
    gradle = re.sub(r'versionCode\s*=\s*\d+', 'versionCode = 31', gradle, count=1)
    gradle = re.sub(r'versionName\s*=\s*"[^"]+"', 'versionName = "3.1.0-EmuMPCG-Lite"', gradle, count=1)
else:
    gradle = re.sub(r'applicationId\s*=?\s*["\'][^"\']+["\']', 'applicationId "com.emumpcg.launcher"', gradle)
    gradle = re.sub(r'applicationIdSuffix\s*=?\s*["\'][^"\']+["\']', '// applicationIdSuffix removed for EmuMPCG', gradle)
    gradle = re.sub(r'versionCode\s*=?\s*\d+', 'versionCode 31', gradle, count=1)
    gradle = re.sub(r'versionName\s*=?\s*["\'][^"\']+["\']', 'versionName "3.1.0-EmuMPCG-Lite"', gradle, count=1)

gradle = gradle.replace("Untitled.jks", "release-signing.jks")
gradle = re.sub(r'signingConfig\s*=?\s*signingConfigs\.\w+', '// replaced by EmuMPCG signingConfig', gradle)

if not is_kts:
    signing_snippet = '''
    aaptOptions {
        cruncherEnabled = false
    }
    lintOptions {
        abortOnError false
        checkReleaseBuilds false
    }
    signingConfigs {
        emumpcgRelease {
            def ksFile = file("release-signing.jks")
            if (ksFile.exists()) {
                storeFile ksFile
                storePassword System.getenv("KEYSTORE_PASSWORD") ?: ""
                keyAlias System.getenv("KEY_ALIAS") ?: ""
                keyPassword System.getenv("KEY_PASSWORD") ?: ""
            }
        }
    }
'''
    if "emumpcgRelease" not in gradle:
        gradle = re.sub(r'(android\s*\{)', r'\1\n' + signing_snippet, gradle, count=1)

    if "buildTypes" in gradle:
        if re.search(r'release\s*\{', gradle):
            gradle = re.sub(
                r'(release\s*\{)',
                r'\1\n            crunchPngs false\n            if (file("release-signing.jks").exists()) { signingConfig signingConfigs.emumpcgRelease }',
                gradle,
                count=1
            )
        else:
            gradle = re.sub(
                r'(buildTypes\s*\{)',
                r'\1\n        release {\n            minifyEnabled false\n            crunchPngs false\n            if (file("release-signing.jks").exists()) { signingConfig signingConfigs.emumpcgRelease }\n        }',
                gradle,
                count=1
            )

open(gradle_path, "w", encoding="utf-8").write(gradle)
print("Patched", gradle_path, "-> v3.1.0-EmuMPCG-Lite (versionCode 31)")

gradle_task = ":app:assembleRelease"
pf_match = re.search(r'productFlavors\s*\{([\s\S]*?)\n\s*\}', gradle)
if pf_match:
    pf_body = pf_match.group(1)
    flavors = re.findall(r'^\s{4,12}([a-zA-Z0-9_]+)\s*\{', pf_body, flags=re.MULTILINE)
    flavors = [f for f in flavors if f not in ("dimension", "manifestPlaceholders", "resValue", "buildConfigField")]
    chosen = None
    for pref in ("standard", "vanilla", "normal", "ludashi", "neuralscale", "default"):
        for f in flavors:
            if f.lower() == pref:
                chosen = f
                break
        if chosen:
            break
    if not chosen and flavors:
        chosen = flavors[0]
    if chosen:
        gradle_task = f":app:assemble{chosen[0].upper() + chosen[1:]}Release"

open(os.path.join(ENGINE_DIR, ".emumpcg_gradle_task"), "w", encoding="utf-8").write(gradle_task)
print("Selected Gradle task:", gradle_task)


# ---------------------------------------------------------------------------
# 1B. LITE MODE: Extract Runtime URLs from Gradle & Disable 780MB Bundling
# ---------------------------------------------------------------------------
runtime_urls = []
seen_files = set()
url_re = re.compile(r'https://[^\s"\'\)\]]+\.(?:tar\.zst|tzst|txz|tar\.xz|wcp)')
for g_candidate in (APP_GRADLE, APP_GRADLE_KTS, ROOT_GRADLE, ROOT_GRADLE_KTS):
    if os.path.exists(g_candidate):
        g_txt = open(g_candidate, encoding="utf-8", errors="ignore").read()
        for url in url_re.findall(g_txt):
            fn = url.rsplit("/", 1)[-1]
            if fn not in seen_files:
                seen_files.add(fn)
                runtime_urls.append({"filename": fn, "url": url})

os.makedirs(ASSETS_DIR, exist_ok=True)
open(os.path.join(ASSETS_DIR, "emumpcg_runtime_urls.json"), "w", encoding="utf-8").write(
    json.dumps({"mode": "lite", "version": "3.1.0", "files": runtime_urls}, ensure_ascii=False, indent=2)
)
print(f"Lite Mode: Extracted {len(runtime_urls)} runtime download URL(s):", [x["filename"] for x in runtime_urls])

# Disable Gradle auto-download tasks for imagefs/proton so APK stays ~35-50MB
if not is_kts:
    disable_dl_snippet = """
// EmuMPCG v3.1 Lite Mode: skip bundling 780MB imagefs/proton into APK
tasks.configureEach { t ->
    def n = t.name.toLowerCase()
    if (n.contains("download") && (n.contains("imagefs") || n.contains("proton") || n.contains("asset") || n.contains("runtime") || n.contains("wine") || n.contains("zst"))) {
        t.enabled = false
    }
}
"""
    g_now = open(gradle_path, encoding="utf-8").read()
    if "EmuMPCG v3.1 Lite Mode" not in g_now:
        open(gradle_path, "w", encoding="utf-8").write(g_now + "\n" + disable_dl_snippet)
        print("Lite Mode: Disabled heavy Gradle asset download tasks")

# Remove any large (>20MB) pre-existing runtime archives in assets/
for r_root, _, r_files in os.walk(ASSETS_DIR):
    for r_fn in r_files:
        if r_fn.endswith((".tar.zst", ".tzst", ".txz", ".tar.xz")):
            r_fp = os.path.join(r_root, r_fn)
            if os.path.getsize(r_fp) > 20 * 1024 * 1024:
                os.remove(r_fp)
                print("Lite Mode: Removed large bundled asset:", r_fn)

# ---------------------------------------------------------------------------
# 1C. LITE MODE: Patch TarCompressorUtils / ImageFsInstaller to read runtime/
# ---------------------------------------------------------------------------
helper_method = """
    private static java.io.InputStream emumpcgOpenAssetOrRuntime(android.content.Context ctx, String name) throws java.io.IOException {
        if (ctx != null && name != null) {
            java.io.File appDir = ctx.getExternalFilesDir("runtime");
            if (appDir != null) {
                java.io.File f1 = new java.io.File(appDir, name);
                if (f1.exists() && f1.length() > 1024) return new java.io.FileInputStream(f1);
            }
            java.io.File f2 = new java.io.File(android.os.Environment.getExternalStorageDirectory(), "EmuMPCG/Runtime/" + name);
            if (f2.exists() && f2.length() > 1024) return new java.io.FileInputStream(f2);
        }
        return ctx.getAssets().open(name);
    }
"""

patched_runtime_loaders = 0
for r_root, _, r_files in os.walk(JAVA_DIR):
    for r_fn in r_files:
        if r_fn in ("TarCompressorUtils.java", "ImageFsInstaller.java"):
            r_fp = os.path.join(r_root, r_fn)
            j_src = open(r_fp, encoding="utf-8", errors="ignore").read()
            if ".getAssets().open(" in j_src and "emumpcgOpenAssetOrRuntime" not in j_src:
                j_new = re.sub(r'(\b[a-zA-Z0-9_]+)\.getAssets\(\)\.open\(', r'emumpcgOpenAssetOrRuntime(\1, ', j_src)
                last_brace = j_new.rfind("}")
                if last_brace != -1:
                    j_new = j_new[:last_brace] + helper_method + "\n}\n"
                    open(r_fp, "w", encoding="utf-8").write(j_new)
                    patched_runtime_loaders += 1
                    print("Lite Mode: Patched external runtime loader in", r_fn)
print(f"Lite Mode: Total runtime loaders patched: {patched_runtime_loaders}")

# ---------------------------------------------------------------------------
# 2. Inject EmuMpcgHubActivity.java into engine/app/src/main/java/com/emumpcg/tools/
# ---------------------------------------------------------------------------
hub_src = "java/EmuMpcgHubActivity.java"
if os.path.exists(hub_src):
    hub_dst_dir = os.path.join(JAVA_DIR, "com", "emumpcg", "tools")
    os.makedirs(hub_dst_dir, exist_ok=True)
    shutil.copyfile(hub_src, os.path.join(hub_dst_dir, "EmuMpcgHubActivity.java"))
    print("Injected com.emumpcg.tools.EmuMpcgHubActivity v3.1 Lite into engine sources")

# ---------------------------------------------------------------------------
# 3. Bundle EmuMPCG v3.0 POCO F6 + NeuralScale Presets, 20-Game DB, Rules & Hub
# ---------------------------------------------------------------------------
os.makedirs(ASSETS_DIR, exist_ok=True)

pocof6_presets = {
    "device": "POCO F6 (Snapdragon 8s Gen 3 / Adreno 735 / 120Hz) + NeuralScale",
    "version": "3.1.0-lite",
    "presets": [
        {
            "id": "pocof6_ns_sgsr2_cold",
            "name": "POCO F6 — Холодный SGSR 2 + Reflex 45/60 FPS",
            "description": "Snapdragon GSR 2 + Reflex FPS-лимитер + Rootless Anti-Throttling. Минимальный нагрев и идеально ровный фреймтайм.",
            "screenSize": "1280x720",
            "graphicsDriver": "Turnip (Adreno 735)",
            "dxWrapper": "DXVK 2.4+ Async",
            "cpuList": "3-7",
            "envVars": {
                "TU_DEBUG": "noconform,sysmem",
                "WRAPPER_DMAHEAP_CACHE": "1",
                "WINE_FAST_YIELD": "1",
                "DXVK_HUD": "none",
                "DXVK_ASYNC": "1",
                "DXVK_FRAME_RATE": "45",
                "FEX_TSOENABLED": "0"
            }
        },
        {
            "id": "pocof6_ns_fsr31_xess",
            "name": "POCO F6 — Баланс FSR 3.1 / XeSS 3.0 (60 FPS)",
            "description": "Оптимальный режим для Snapdragon 8s Gen 3 по рекомендации NeuralScale: чёткая картинка, Proton 11 ARM64EC, быстрые ядра 3-7.",
            "screenSize": "1280x720",
            "graphicsDriver": "Turnip (Adreno 735)",
            "dxWrapper": "DXVK 2.4+ Async",
            "cpuList": "3-7",
            "envVars": {
                "TU_DEBUG": "noconform,sysmem",
                "WRAPPER_DMAHEAP_CACHE": "1",
                "WINE_FAST_YIELD": "1",
                "DXVK_HUD": "none",
                "DXVK_ASYNC": "1",
                "DXVK_FRAME_RATE": "60",
                "BOX64_DYNAREC_BIGBLOCK": "3",
                "BOX64_DYNAREC_CALLRET": "1"
            }
        },
        {
            "id": "pocof6_ns_fsr41_lite",
            "name": "POCO F6 — Качество FSR 4.1.2 Lite GPU (Adreno DP4a)",
            "description": "Максимальное качество апскейлинга с RTX 2060 DLSS Spoof + 8GB VRAM Fix для Cyberpunk 2077, RDR2, God of War.",
            "screenSize": "960x544",
            "graphicsDriver": "Turnip (Adreno 735)",
            "dxWrapper": "VKD3D-Proton / DXVK",
            "cpuList": "4-7",
            "envVars": {
                "TU_DEBUG": "noconform,sysmem",
                "WRAPPER_DMAHEAP_CACHE": "1",
                "WINE_FAST_YIELD": "1",
                "DXVK_HUD": "none",
                "DXVK_FRAME_RATE": "40",
                "VKD3D_CONFIG": "no_upload_hvv",
                "FEX_TSOENABLED": "0"
            }
        },
        {
            "id": "pocof6_ns_turbo_120",
            "name": "POCO F6 — Турбо с кулером (120 Гц + SGSR 2)",
            "description": "Разблокированный FPS для шутеров и экшенов с внешним кулером.",
            "screenSize": "1280x720",
            "graphicsDriver": "Turnip (Adreno 735)",
            "dxWrapper": "DXVK 2.4+ Async",
            "cpuList": "3-7",
            "envVars": {
                "TU_DEBUG": "noconform,sysmem",
                "WRAPPER_DMAHEAP_CACHE": "1",
                "WINE_FAST_YIELD": "1",
                "DXVK_HUD": "none",
                "DXVK_ASYNC": "1",
                "BOX64_DYNAREC_BIGBLOCK": "3",
                "BOX64_DYNAREC_FASTROUND": "1",
                "BOX64_DYNAREC_CALLRET": "1"
            }
        },
        {
            "id": "pocof6_classic_dx9",
            "name": "Классика DX9 (Максимальная совместимость)",
            "description": "Для игр 2000–2015 годов (Skyrim LE, NFS, Gothic, Mafia II, S.T.A.L.K.E.R.).",
            "screenSize": "1280x720",
            "graphicsDriver": "Turnip",
            "dxWrapper": "DXVK 1.10 / 2.x",
            "cpuList": "0-7",
            "envVars": {
                "TU_DEBUG": "noconform,sysmem",
                "DXVK_HUD": "none",
                "MESA_EXTENSION_MAX_YEAR": "2003",
                "BOX64_DYNAREC_BIGBLOCK": "1",
                "BOX64_DYNAREC_STRONGMEM": "1"
            }
        }
    ]
}
open(os.path.join(ASSETS_DIR, "emumpcg_presets_pocof6.json"), "w", encoding="utf-8").write(
    json.dumps(pocof6_presets, ensure_ascii=False, indent=2)
)

game_configs = {
    "version": "3.1.0-lite",
    "games": [
        {"title": "Cyberpunk 2077", "resolution": "854x480 → NeuralScale", "driver": "Turnip", "wrapper": "VKD3D-Proton", "translator": "Proton 11 ARM64EC", "frameGen": "FSR 3.1 / XeSS 3.0 + Reflex 40", "notes": "Включить RTX 2060 DLSS Spoof + Rootless Anti-Throttling"},
        {"title": "Red Dead Redemption 2", "resolution": "960x544 → NeuralScale", "driver": "Turnip", "wrapper": "Vulkan Native", "translator": "Proton 11 ARM64EC", "frameGen": "FSR 3.1 / SGSR 2 + Reflex 40", "notes": "API Vulkan, VRAM Fix-Pack, текстуры Medium"},
        {"title": "GTA V", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Proton 11 ARM64EC", "frameGen": "SGSR 2 + Reflex 60 FPS", "notes": "TU_DEBUG=noconform,sysmem, тени Standard, население 50%"},
        {"title": "GTA IV Complete Edition", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+ (DX9)", "translator": "Box64 Performance", "frameGen": "SGSR 2 + Reflex 60 FPS", "notes": "Создать commandline.txt: -nomemrestrict -norestrictions"},
        {"title": "The Witcher 3", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+ (DX11)", "translator": "Proton 11 ARM64EC", "frameGen": "FSR 3.1 + Reflex 45 FPS", "notes": "Запускать DX11-exe (bin/x64/witcher3.exe), HairWorks Off"},
        {"title": "God of War (2018)", "resolution": "960x544 → NeuralScale", "driver": "Turnip", "wrapper": "DXVK 2.4+ (DX11)", "translator": "Proton 11 ARM64EC", "frameGen": "FSR 3.1 / XeSS 3.0 + Reflex 40", "notes": "Текстуры Original, 8GB VRAM Fix-Pack"},
        {"title": "Marvel's Spider-Man Remastered", "resolution": "854x480 → NeuralScale", "driver": "Turnip", "wrapper": "VKD3D-Proton", "translator": "Proton 11 ARM64EC", "frameGen": "XeSS 3.0 + Anti-Throttle", "notes": "Текстуры Low/Med, толпа Very Low, кулер желателен"},
        {"title": "Skyrim Special Edition", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Box64 Performance", "frameGen": "SGSR 2 + Reflex 60 FPS", "notes": "Если нет голосов — применить XAudio Fix-Pack"},
        {"title": "Fallout 4", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Proton 11 ARM64EC", "frameGen": "FSR 3.1 + Reflex 60 FPS", "notes": "Выключить Weapon Debris"},
        {"title": "Resident Evil 2 / 4 Remake", "resolution": "960x544 → NeuralScale", "driver": "Turnip", "wrapper": "VKD3D-Proton", "translator": "Proton 11 ARM64EC", "frameGen": "FSR 4.1 Lite GPU / FSR 3.1", "notes": "Текстуры 2–3 ГБ, DX12, ядра 4-7"},
        {"title": "Metro Exodus", "resolution": "960x544", "driver": "Turnip", "wrapper": "DXVK (DX11)", "translator": "Proton 11 ARM64EC", "frameGen": "FSR 3.1 + Reflex 45 FPS", "notes": "Выбрать DirectX 11 в настройках игры"},
        {"title": "Dark Souls III / Elden Ring", "resolution": "960x544", "driver": "Turnip", "wrapper": "DXVK / VKD3D", "translator": "Proton 11 ARM64EC", "frameGen": "SGSR 2 + Reflex 40 FPS", "notes": "Запускать оффлайн без EasyAntiCheat"},
        {"title": "Need for Speed: Most Wanted (2005)", "resolution": "1600x720", "driver": "Turnip", "wrapper": "DXVK (DX9)", "translator": "Box64 Performance", "frameGen": "Нативно 120 FPS", "notes": "Поставить Widescreen Fix, тени Medium"},
        {"title": "Mafia II Classic", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Box64 Performance", "frameGen": "Нативно 60–90 FPS", "notes": "APEX PhysX выключить для 60+ FPS"},
        {"title": "Dishonored", "resolution": "1600x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Box64 Performance", "frameGen": "Нативно 90–120 FPS", "notes": "Идеальная оптимизация на Unreal Engine 3"},
        {"title": "Subnautica", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+ (DX11)", "translator": "Proton 11 ARM64EC", "frameGen": "SGSR 2 + Reflex 60 FPS", "notes": "Качество воды Medium, тени Low"},
        {"title": "S.T.A.L.K.E.R. Anomaly / Gamma", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK (DX11)", "translator": "Box64 Performance", "frameGen": "FSR 3.1 + Reflex 60 FPS", "notes": "DX11 AVX, тени на средние"},
        {"title": "Far Cry 5", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Proton 11 ARM64EC", "frameGen": "FSR 3.1 + Reflex 45 FPS", "notes": "Качество воды и теней Low/Normal"},
        {"title": "Hollow Knight / Silksong", "resolution": "1600x720", "driver": "Turnip", "wrapper": "DXVK", "translator": "Box64 Intermediate", "frameGen": "Нативно 120 FPS", "notes": "Идёт в 120 FPS без нагрева"},
        {"title": "Terraria / Stardew Valley", "resolution": "1600x720", "driver": "Turnip", "wrapper": "DXVK / WineD3D", "translator": "Box64 Intermediate", "frameGen": "Нативно 120 FPS", "notes": "Нужен Wine Mono из вкладки «Драйверы»"}
    ]
}
open(os.path.join(ASSETS_DIR, "emumpcg_game_configs.json"), "w", encoding="utf-8").write(
    json.dumps(game_configs, ensure_ascii=False, indent=2)
)

crash_rules = {
    "version": "3.1.0-lite",
    "rules": [
        {"pattern": "vcruntime140|msvcp140|api-ms-win-crt", "cause": "Не установлен Visual C++ Redistributable", "fix": "Скачай VC++ 2015–2022 во вкладке «Драйверы» и запусти в контейнере"},
        {"pattern": "d3dx9_|d3dx10_|d3dx11_|d3dcompiler", "cause": "Не хватает библиотек DirectX", "fix": "Включи DXVK 2.4+ и примени D3D Fix-Pack"},
        {"pattern": "VK_ERROR_DEVICE_LOST|vkCreateDevice", "cause": "Сбой Vulkan-драйвера GPU", "fix": "Обнови Turnip (Kimchi/Mr. Purple) во вкладке «Драйверы» и переключи апскейлер на SGSR 2 / FSR 3.1"},
        {"pattern": "Too many open files|EMFILE", "cause": "Исчерпан лимит открытых файлов Android", "fix": "Перезапусти контейнер или очисти шейдер-кэш"},
        {"pattern": "Out of memory|bad_alloc", "cause": "Нехватка ОЗУ / видеопамяти", "fix": "Примени 8GB VRAM Fix-Pack, снизь текстуры и закрой фоновые приложения"},
        {"pattern": "xact|xaudio2", "cause": "Проблема с аудиобиблиотекой XAudio/XACT", "fix": "Примени XAudio/Звук Fix-Pack во вкладке «Драйверы»"}
    ]
}
open(os.path.join(ASSETS_DIR, "emumpcg_crash_rules.json"), "w", encoding="utf-8").write(
    json.dumps(crash_rules, ensure_ascii=False, indent=2)
)

driver_hub = {
    "hub": "EmuMPCG Driver & WCP Hub v3.1 Lite",
    "sources": [
        {"name": "Kimchi AdrenoTools (Turnip)", "type": "adrenotools", "repo": "K11MCH1/AdrenoToolsDrivers"},
        {"name": "Mr. Purple Turnip (Adreno 735)", "type": "adrenotools", "repo": "MrPurple666/purple-turnip"},
        {"name": "Weab-Chan Freedreno Turnip CI", "type": "adrenotools", "repo": "Weab-chan/freedreno_turnip-CI"},
        {"name": "Winlator Contents (Box64 / FEX / DXVK / VKD3D)", "type": "wcp", "repo": "StevenMXZ/Winlator-Contents"},
        {"name": "DXVK Official (DX9–DX11)", "type": "dxvk", "repo": "doitsujin/dxvk"},
        {"name": "VKD3D-Proton Official (DX12)", "type": "vkd3d", "repo": "HansKristian-Work/vkd3d-proton"},
        {"name": "EmuMPCG Official Releases", "type": "app_update", "repo": "MysteriousWraith/EmuMPCG"}
    ]
}
open(os.path.join(ASSETS_DIR, "emumpcg_driver_hub.json"), "w", encoding="utf-8").write(
    json.dumps(driver_hub, ensure_ascii=False, indent=2)
)

# ---------------------------------------------------------------------------
# 4. Russian Localization + OLED Cyber-Neon Theme + Adreno 735 Core Env Boost
# ---------------------------------------------------------------------------
RU_EXACT_TEXT = {
    "Games": "Игры", "Containers": "Контейнеры", "Shortcuts": "Ярлыки",
    "Library": "Библиотека", "File Manager": "Файловый менеджер",
    "Save Manager": "Менеджер сохранений", "Settings": "Настройки",
    "Appearance": "Внешний вид", "Input Controls": "Управление",
    "Contents": "Компоненты", "About": "О приложении",
    "Adrenotools GPU Drivers": "Драйверы GPU (AdrenoTools)",
    "Adrenotools Drivers": "Драйверы AdrenoTools", "GPU Drivers": "Драйверы GPU",
    "No items to display": "Пока нет элементов", "No games yet": "Игр пока нет",
    "Add Game": "Добавить игру", "Create Container": "Создать контейнер",
    "Edit Container": "Изменить контейнер", "New Container": "Новый контейнер",
    "Delete Container": "Удалить контейнер", "Run": "Запустить", "Play": "Играть",
    "Launch": "Запуск", "Edit": "Изменить", "Rename": "Переименовать",
    "Duplicate": "Дублировать", "Copy": "Копировать", "Paste": "Вставить",
    "Move": "Переместить", "Remove": "Удалить", "Delete": "Удалить",
    "Clear": "Очистить", "Info": "Инфо", "Details": "Подробнее",
    "Export": "Экспорт", "Import": "Импорт", "Backup": "Бэкап",
    "Restore": "Восстановить", "Install": "Установить", "Uninstall": "Удалить",
    "Cancel": "Отмена", "OK": "ОК", "Save": "Сохранить", "Close": "Закрыть",
    "Done": "Готово", "Back": "Назад", "Next": "Далее", "Continue": "Продолжить",
    "Yes": "Да", "No": "Нет", "Apply": "Применить", "Reset": "Сбросить",
    "Default": "По умолчанию", "Custom": "Свой", "Auto": "Авто", "None": "Нет",
    "Enabled": "Включено", "Disabled": "Выключено", "On": "Вкл", "Off": "Выкл",
    "Name": "Название", "Search": "Поиск", "Filter": "Фильтр", "Sort": "Сортировка",
    "Refresh": "Обновить", "Download": "Скачать", "Update": "Обновить",
    "General": "Основные", "Graphics": "Графика", "Display": "Экран",
    "Performance": "Производительность", "Compatibility": "Совместимость",
    "Intermediate": "Сбалансированный", "Stability": "Стабильность",
    "Quality": "Качество", "Advanced": "Дополнительно",
    "Screen Size": "Разрешение экрана", "Resolution": "Разрешение",
    "Refresh Rate": "Частота экрана", "Graphics Driver": "Графический драйвер",
    "DX Wrapper": "Обёртка DirectX (DXVK/VKD3D)", "Audio Driver": "Аудиодрайвер",
    "Upscaling": "Апскейлинг (NeuralScale)", "Sharpness": "Резкость",
    "FPS Limit": "Лимит FPS (Reflex)", "Show FPS": "Показывать FPS",
    "Performance HUD": "Игровой HUD", "Shader Cache": "Кэш шейдеров",
    "Wine Version": "Версия Wine / Proton", "Box64 Preset": "Пресет Box64",
    "FEXCore Preset": "Пресет FEXCore", "Environment Variables": "Переменные окружения",
    "Drives": "Диски", "Win Components": "Компоненты Windows",
    "Processor Affinity": "Ядра процессора", "Theme": "Тема оформления",
    "Dark Mode": "Тёмная тема", "Enable Dark Mode": "Тёмная тема",
    "Language": "Язык", "Sound": "Звук", "Audio": "Звук",
    "Controls": "Управление", "Controller": "Геймпад", "Gamepad": "Геймпад",
    "Keyboard": "Клавиатура", "Toggle Fullscreen": "Полный экран",
    "Task Manager": "Диспетчер задач", "Magnifier": "Лупа", "Logs": "Логи",
    "Exit": "Выход", "Pause": "Пауза", "Resume": "Продолжить",
    "Profiles": "Профили", "Import Profile": "Импорт профиля",
    "Export Profile": "Экспорт профиля", "Controls Editor": "Редактор управления",
    "Video Memory Size": "Объём видеопамяти", "Offscreen Rendering Mode": "Внеэкранный рендер",
    "Startup Selection": "Запуск служб", "Anti-Throttling": "Анти-троттлинг",
}

os.makedirs(os.path.join(RES_DIR, "values"), exist_ok=True)
open(os.path.join(RES_DIR, "values", "emumpcg_colors.xml"), "w", encoding="utf-8").write(
    '''<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="emumpcg_icon_bg">#070B14</color>
    <color name="emumpcg_obsidian">#070B14</color>
    <color name="emumpcg_surface">#111827</color>
    <color name="emumpcg_cyan">#00E5FF</color>
    <color name="emumpcg_purple">#7C3AED</color>
</resources>
'''
)

for sub in ("values", "values-night"):
    colors_path = os.path.join(RES_DIR, sub, "colors.xml")
    if os.path.exists(colors_path):
        txt = open(colors_path, encoding="utf-8").read()
        for old_hex, new_hex in [
            ("#0277bd", "#111827"), ("#0277BD", "#111827"),
            ("#01579b", "#070B14"), ("#01579B", "#070B14"),
            ("#03a9f4", "#00E5FF"), ("#03A9F4", "#00E5FF"),
            ("#2196f3", "#00E5FF"), ("#2196F3", "#00E5FF"),
            ("#1976d2", "#111827"), ("#1976D2", "#111827"),
            ("#2563eb", "#00E5FF"), ("#2563EB", "#00E5FF"),
            ("#3b82f6", "#00E5FF"), ("#3B82F6", "#00E5FF"),
            ("#2962ff", "#00E5FF"), ("#2962FF", "#00E5FF"),
            ("#007aff", "#00E5FF"), ("#007AFF", "#00E5FF"),
        ]:
            txt = txt.replace(old_hex, new_hex)
        open(colors_path, "w", encoding="utf-8").write(txt)

core_env_patched = 0
for root, _, files in os.walk(JAVA_DIR):
    for fn in files:
        if not (fn.endswith(".java") or fn.endswith(".kt")):
            continue
        if fn == "EmuMpcgHubActivity.java":
            continue
        fp = os.path.join(root, fn)
        src = open(fp, encoding="utf-8", errors="ignore").read()
        new_src = re.sub(r'getBoolean\(\s*"dark_mode"\s*,\s*false\s*\)', 'getBoolean("dark_mode", true)', src)
        if fn in ("Container.java", "Container.kt", "GuestProgramLauncherComponent.java"):
            if "DXVK_HUD=devinfo,fps,frametimes,gpuload,version,api" in new_src:
                new_src = new_src.replace(
                    "DXVK_HUD=devinfo,fps,frametimes,gpuload,version,api",
                    "DXVK_HUD=none TU_DEBUG=noconform,sysmem WRAPPER_DMAHEAP_CACHE=1 WINE_FAST_YIELD=1"
                )
                core_env_patched += 1
            elif "ZINK_DESCRIPTORS=lazy" in new_src and "WRAPPER_DMAHEAP_CACHE=1" not in new_src:
                new_src = new_src.replace(
                    "ZINK_DESCRIPTORS=lazy",
                    "ZINK_DESCRIPTORS=lazy TU_DEBUG=noconform,sysmem WRAPPER_DMAHEAP_CACHE=1 WINE_FAST_YIELD=1 DXVK_HUD=none"
                )
                core_env_patched += 1
        if new_src != src:
            open(fp, "w", encoding="utf-8").write(new_src)

print(f"Adreno 735 Core Env patches applied: {core_env_patched}")

# ---------------------------------------------------------------------------
# 5. Generate EmuMPCG v3.0 Cyber-Neon Icons & Sanitize PNGs
# ---------------------------------------------------------------------------
try:
    from PIL import Image, ImageDraw

    def render_emumpcg_icon(size: int, round_mask: bool = False) -> Image.Image:
        s = size * 4
        img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        draw = ImageDraw.Draw(img)
        bg = (7, 11, 20, 255)
        border = (0, 229, 255, 255)
        purple = (124, 58, 237, 255)
        inner = (17, 24, 39, 255)
        pad = int(s * 0.04)
        if round_mask:
            draw.ellipse([pad, pad, s - pad, s - pad], fill=bg, outline=border, width=max(4, s // 24))
        else:
            draw.rounded_rectangle([pad, pad, s - pad, s - pad], radius=int(s * 0.22), fill=bg, outline=border, width=max(4, s // 24))
        cp = int(s * 0.16)
        draw.rounded_rectangle([cp, cp, s - cp, s - cp], radius=int(s * 0.13), fill=inner, outline=purple, width=max(3, s // 34))
        bar_w = int(s * 0.09)
        left, right, top = int(s * 0.29), int(s * 0.71), int(s * 0.29)
        mid, bot = int(s * 0.50) - bar_w // 2, int(s * 0.71) - bar_w
        draw.rounded_rectangle([left, top, left + bar_w, int(s * 0.71)], radius=bar_w // 3, fill=border)
        draw.rounded_rectangle([left, top, right, top + bar_w], radius=bar_w // 3, fill=border)
        draw.rounded_rectangle([left, mid, int(s * 0.64), mid + bar_w], radius=bar_w // 3, fill=purple)
        draw.rounded_rectangle([left, bot, right, bot + bar_w], radius=bar_w // 3, fill=border)
        dot_r = int(s * 0.05)
        dx, dy = int(s * 0.68), int(s * 0.50)
        draw.ellipse([dx - dot_r, dy - dot_r, dx + dot_r, dy + dot_r], fill=(0, 229, 255, 255))
        return img.resize((size, size), Image.Resampling.LANCZOS)

    for folder, sz in {"mipmap-mdpi": 48, "mipmap-hdpi": 72, "mipmap-xhdpi": 96, "mipmap-xxhdpi": 144, "mipmap-xxxhdpi": 192}.items():
        mdir = os.path.join(RES_DIR, folder)
        if os.path.isdir(mdir):
            for fn in os.listdir(mdir):
                low = fn.lower()
                if "ic_launcher" in low and (low.endswith(".png") or low.endswith(".webp")):
                    out_img = render_emumpcg_icon(sz, round_mask=("round" in low))
                    out_img.save(os.path.join(mdir, fn), format=("WEBP" if low.endswith(".webp") else "PNG"))

    anydpi_dir = os.path.join(RES_DIR, "mipmap-anydpi-v26")
    if os.path.isdir(anydpi_dir):
        fg_path = os.path.join(RES_DIR, "drawable", "ic_emumpcg_foreground.png")
        os.makedirs(os.path.dirname(fg_path), exist_ok=True)
        canvas = Image.new("RGBA", (432, 432), (7, 11, 20, 255))
        fg_core = render_emumpcg_icon(288, round_mask=False)
        canvas.paste(fg_core, (72, 72), fg_core)
        canvas.save(fg_path, format="PNG")
        adaptive_xml = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/emumpcg_icon_bg" />
    <foreground android:drawable="@drawable/ic_emumpcg_foreground" />
</adaptive-icon>
'''
        for fn in os.listdir(anydpi_dir):
            if "ic_launcher" in fn.lower() and fn.lower().endswith(".xml"):
                open(os.path.join(anydpi_dir, fn), "w", encoding="utf-8").write(adaptive_xml)

    for root, _, files in os.walk(RES_DIR):
        for fn in files:
            if fn.lower().endswith(".png") and not fn.lower().endswith(".9.png"):
                fp = os.path.join(root, fn)
                with open(fp, "rb") as f:
                    header = f.read(8)
                if (header != b"\x89PNG\r\n\x1a\n") or fn.startswith("ab_gear_"):
                    try:
                        with Image.open(fp) as im:
                            im.convert("RGBA").save(fp, format="PNG")
                    except Exception:
                        Image.new("RGBA", (1, 1), (0, 0, 0, 0)).save(fp, format="PNG")
except Exception as e:
    print(f"Pillow step note: {e}")

# ---------------------------------------------------------------------------
# 6. Merge Russian XML strings safely (preserving companion values-ru/*.xml)
# ---------------------------------------------------------------------------
for root, _, files in os.walk(RES_DIR):
    for fn in files:
        if fn == "strings.xml":
            fp = os.path.join(root, fn)
            t = open(fp, encoding="utf-8").read()
            new_t = re.sub(r'(<string\s+name="app_name"[^>]*>)[^<]+(</string>)', r'\1EmuMPCG\2', t)
            new_t = new_t.replace("Winlator NeuralScale", "EmuMPCG NeuralScale").replace("Winlator Ludashi", "EmuMPCG")
            if new_t != t:
                open(fp, "w", encoding="utf-8").write(new_t)

base_strings = os.path.join(RES_DIR, "values", "strings.xml")
ru_dir = os.path.join(RES_DIR, "values-ru")
ru_strings = os.path.join(ru_dir, "strings.xml")
if os.path.exists(base_strings):
    try:
        base_root = ET.parse(base_strings).getroot()
        other_ru_keys = set()
        if os.path.isdir(ru_dir):
            for other_fn in os.listdir(ru_dir):
                if other_fn.endswith(".xml") and other_fn != "strings.xml":
                    try:
                        for elem in ET.parse(os.path.join(ru_dir, other_fn)).getroot().findall("string"):
                            if elem.attrib.get("name"):
                                other_ru_keys.add(elem.attrib["name"])
                    except Exception:
                        pass
        merged_ru = {}
        if os.path.exists(ru_strings):
            try:
                for elem in ET.parse(ru_strings).getroot().findall("string"):
                    k = elem.attrib.get("name")
                    if k and elem.text and k not in other_ru_keys:
                        merged_ru[k] = elem.text.replace("Winlator NeuralScale", "EmuMPCG NeuralScale").replace("Winlator", "EmuMPCG")
            except Exception:
                pass
        for elem in base_root.findall("string"):
            key = elem.attrib.get("name")
            if not key or elem.attrib.get("translatable") == "false" or key in other_ru_keys:
                continue
            val = (elem.text or "").strip()
            if key == "app_name":
                merged_ru[key] = "EmuMPCG"
            elif val in RU_EXACT_TEXT:
                merged_ru[key] = RU_EXACT_TEXT[val]
        ru_root = ET.Element("resources")
        for k, v in merged_ru.items():
            item = ET.SubElement(ru_root, "string", {"name": k})
            item.text = v
        os.makedirs(ru_dir, exist_ok=True)
        ET.ElementTree(ru_root).write(ru_strings, encoding="utf-8", xml_declaration=True)
    except Exception as e:
        print(f"Russian XML merge skipped ({e})")

# ---------------------------------------------------------------------------
# 7. Register EmuMpcgHubActivity & rewrite ALL AndroidManifest provider authorities
# ---------------------------------------------------------------------------
manifest_path = os.path.join(ENGINE_DIR, "app", "src", "main", "AndroidManifest.xml")
if os.path.exists(manifest_path):
    m = open(manifest_path, encoding="utf-8").read()
    def fix_auth(match):
        val = match.group(1)
        if "${applicationId}" in val:
            return match.group(0)
        suffix = val.rsplit(".", 1)[-1] if "." in val else val
        return f'android:authorities="${{applicationId}}.{suffix}"'
    m = re.sub(r'android:authorities="([^"]+)"', fix_auth, m)

    hub_activity_xml = '''
        <activity
            android:name="com.emumpcg.tools.EmuMpcgHubActivity"
            android:label="EmuMPCG Хаб"
            android:exported="true"
            android:theme="@android:style/Theme.Material.NoActionBar">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>'''

    if "com.emumpcg.tools.EmuMpcgHubActivity" not in m and "</application>" in m:
        m = m.replace("</application>", hub_activity_xml, 1)
        print("Registered EmuMpcgHubActivity in AndroidManifest.xml")

    open(manifest_path, "w", encoding="utf-8").write(m)

print("EmuMPCG v3.1 Lite customization complete!")
