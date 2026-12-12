import json
import os
import re
import shutil
import xml.etree.ElementTree as ET

ENGINE_DIR = "engine"
APP_GRADLE = os.path.join(ENGINE_DIR, "app", "build.gradle")
SETTINGS_GRADLE = os.path.join(ENGINE_DIR, "settings.gradle")
ROOT_GRADLE = os.path.join(ENGINE_DIR, "build.gradle")
RES_DIR = os.path.join(ENGINE_DIR, "app", "src", "main", "res")
ASSETS_DIR = os.path.join(ENGINE_DIR, "app", "src", "main", "assets")
JAVA_DIR = os.path.join(ENGINE_DIR, "app", "src", "main", "java")


def patch_maven_mirror(path: str):
    if not os.path.exists(path):
        return
    txt = open(path, encoding="utf-8").read()
    mirror = 'maven { url "https://maven-central.storage-download.googleapis.com/maven2" }'
    if mirror not in txt and "mavenCentral()" in txt:
        txt = txt.replace("mavenCentral()", f"{mirror}\n        mavenCentral()")
        open(path, "w", encoding="utf-8").write(txt)


patch_maven_mirror(SETTINGS_GRADLE)
patch_maven_mirror(ROOT_GRADLE)

# ---------------------------------------------------------------------------
# 1. Patch app/build.gradle (applicationId, versionCode 26, signing, flavor)
# ---------------------------------------------------------------------------
assert os.path.exists(APP_GRADLE), f"Missing {APP_GRADLE}"
gradle = open(APP_GRADLE, encoding="utf-8").read()

gradle = re.sub(r'applicationId\s*=?\s*["\'][^"\']+["\']', 'applicationId "com.emumpcg.launcher"', gradle)
gradle = re.sub(r'applicationIdSuffix\s*=?\s*["\'][^"\']+["\']', '// applicationIdSuffix removed for EmuMPCG', gradle)
gradle = re.sub(r'versionCode\s*=?\s*\d+', 'versionCode 26', gradle, count=1)
gradle = re.sub(r'versionName\s*=?\s*["\'][^"\']+["\']', 'versionName "2.6.0-EmuMPCG-Bionic"', gradle, count=1)

gradle = gradle.replace("Untitled.jks", "release-signing.jks")
gradle = re.sub(r'signingConfig\s*=?\s*signingConfigs\.\w+', '// replaced by EmuMPCG signingConfig', gradle)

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

open(APP_GRADLE, "w", encoding="utf-8").write(gradle)
print("Patched app/build.gradle -> v2.6.0-EmuMPCG-Bionic (versionCode 26)")

gradle_task = "assembleRelease"
pf_match = re.search(r'productFlavors\s*\{([\s\S]*?)\n\s*\}', gradle)
if pf_match:
    pf_body = pf_match.group(1)
    flavors = re.findall(r'^\s{4,12}([a-zA-Z0-9_]+)\s*\{', pf_body, flags=re.MULTILINE)
    flavors = [f for f in flavors if f not in ("dimension", "manifestPlaceholders", "resValue", "buildConfigField")]
    chosen = None
    for pref in ("standard", "vanilla", "normal", "ludashi", "banner", "default"):
        for f in flavors:
            if f.lower() == pref:
                chosen = f
                break
        if chosen:
            break
    if not chosen and flavors:
        chosen = flavors[0]
    if chosen:
        gradle_task = f"assemble{chosen[0].upper() + chosen[1:]}Release"

open(os.path.join(ENGINE_DIR, ".emumpcg_gradle_task"), "w", encoding="utf-8").write(gradle_task)
print("Selected Gradle task:", gradle_task)

# ---------------------------------------------------------------------------
# 2. Inject EmuMpcgHubActivity.java into engine/app/src/main/java/com/emumpcg/tools/
# ---------------------------------------------------------------------------
hub_src = "java/EmuMpcgHubActivity.java"
if os.path.exists(hub_src):
    hub_dst_dir = os.path.join(JAVA_DIR, "com", "emumpcg", "tools")
    os.makedirs(hub_dst_dir, exist_ok=True)
    shutil.copyfile(hub_src, os.path.join(hub_dst_dir, "EmuMpcgHubActivity.java"))
    print("Injected com.emumpcg.tools.EmuMpcgHubActivity v2.6 into engine sources")

# ---------------------------------------------------------------------------
# 3. Bundle EmuMPCG v2.6 POCO F6 Presets, 20-Game DB, Crash Rules & Driver Hub
# ---------------------------------------------------------------------------
os.makedirs(ASSETS_DIR, exist_ok=True)

pocof6_presets = {
    "device": "POCO F6 (Snapdragon 8s Gen 3 / Adreno 735 / 120Hz)",
    "version": "2.6.0",
    "presets": [
        {
            "id": "pocof6_quiet_framegen",
            "name": "Тихий FrameGen (до 38°C • 45 → 90 FPS)",
            "description": "Лок 45 FPS + Win-FG 2x = плавные 90 FPS без троттлинга. Proton ARM64EC + FEXCore Fastest TSO + быстрые ядра X4/A720.",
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
                "FEX_TSOENABLED": "0",
                "BOX64_DYNAREC_BIGBLOCK": "3"
            }
        },
        {
            "id": "pocof6_balance_60",
            "name": "Баланс (Стабильные 60 FPS • ARM64EC)",
            "description": "Оптимальный режим без кулера: стабильный фреймтайм, минимум статтеров и умеренный нагрев.",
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
            "id": "pocof6_turbo_120",
            "name": "Турбо с кулером (Максимум • 120 Гц)",
            "description": "Разблокированный FPS для шутеров и экшенов на Adreno 735 при использовании кулера.",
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
            "id": "pocof6_heavy_dx12",
            "name": "Тяжёлые DX12 + NeuralScale (40 → 80 FPS)",
            "description": "960x544 + апскейлинг NeuralScale и VKD3D-Proton для Cyberpunk 2077, God of War, RE4 Remake, Elden Ring.",
            "screenSize": "960x544",
            "graphicsDriver": "Turnip (Adreno 735)",
            "dxWrapper": "VKD3D-Proton",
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
    "version": "2.6.0",
    "games": [
        {"title": "GTA V", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "ARM64EC + FEXCore", "frameGen": "Win-FG 2x (45→90 FPS)", "notes": "TU_DEBUG=noconform,sysmem, тени Standard, население 50%"},
        {"title": "GTA IV Complete Edition", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+ (DX9)", "translator": "Box64 Performance", "frameGen": "Win-FG 2x (45→90 FPS)", "notes": "Создать commandline.txt: -nomemrestrict -norestrictions"},
        {"title": "The Witcher 3", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+ (DX11)", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (40→80 FPS)", "notes": "Запускать DX11-exe (bin/x64/witcher3.exe), HairWorks Off"},
        {"title": "God of War (2018)", "resolution": "960x544 + NeuralScale", "driver": "Turnip", "wrapper": "DXVK 2.4+ (DX11)", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (35→70 FPS)", "notes": "FSR 2.0 Performance, текстуры Original, 8GB VRAM Fix-Pack"},
        {"title": "Marvel's Spider-Man Remastered", "resolution": "854x480 + NeuralScale", "driver": "Turnip", "wrapper": "VKD3D-Proton", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (30→60 FPS)", "notes": "Текстуры Low/Med, толпа Very Low, кулер желателен"},
        {"title": "Skyrim Special Edition", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Box64 Performance", "frameGen": "Win-FG 2x (60→120 FPS)", "notes": "Если нет голосов — применить XAudio Fix-Pack"},
        {"title": "Fallout 4", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (45→90 FPS)", "notes": "Выключить Weapon Debris, включить NTsync"},
        {"title": "Resident Evil 2 / 4 Remake", "resolution": "960x544 + NeuralScale", "driver": "Turnip", "wrapper": "VKD3D-Proton", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (40→80 FPS)", "notes": "Текстуры 2–3 ГБ, DX12, ядра 4-7"},
        {"title": "Cyberpunk 2077", "resolution": "854x480 + NeuralScale", "driver": "Turnip", "wrapper": "VKD3D-Proton", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (30→60 FPS)", "notes": "FSR 2.1 Performance, толпа Low, кулер желателен"},
        {"title": "Metro Exodus", "resolution": "960x544", "driver": "Turnip", "wrapper": "DXVK (DX11)", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (40→80 FPS)", "notes": "Выбрать DirectX 11 в настройках игры"},
        {"title": "Dark Souls III / Elden Ring", "resolution": "960x544", "driver": "Turnip", "wrapper": "DXVK / VKD3D", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (35→70 FPS)", "notes": "Запускать оффлайн без EasyAntiCheat"},
        {"title": "Red Dead Redemption 2", "resolution": "854x480 + NeuralScale", "driver": "Turnip", "wrapper": "Vulkan Native", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (30→60 FPS)", "notes": "API Vulkan, текстуры Medium, 8GB VRAM Fix-Pack"},
        {"title": "Need for Speed: Most Wanted (2005)", "resolution": "1600x720", "driver": "Turnip", "wrapper": "DXVK (DX9)", "translator": "Box64 Performance", "frameGen": "Off (120 FPS нативно)", "notes": "Поставить Widescreen Fix, тени Medium"},
        {"title": "Mafia II Classic", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Box64 Performance", "frameGen": "Win-FG 2x (60→120 FPS)", "notes": "APEX PhysX выключить для 60+ FPS"},
        {"title": "Dishonored", "resolution": "1600x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Box64 Performance", "frameGen": "Off (90–120 FPS)", "notes": "Идеальная оптимизация на Unreal Engine 3"},
        {"title": "Subnautica", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+ (DX11)", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (45→90 FPS)", "notes": "Качество воды Medium, тени Low"},
        {"title": "S.T.A.L.K.E.R. Anomaly / Gamma", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK (DX11)", "translator": "Box64 Performance", "frameGen": "Win-FG 2x (45→90 FPS)", "notes": "DX11 AVX, тени на средние"},
        {"title": "Far Cry 5", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "FEXCore Fastest TSO", "frameGen": "Win-FG 2x (40→80 FPS)", "notes": "Качество воды и теней Low/Normal"},
        {"title": "Hollow Knight / Silksong", "resolution": "1600x720", "driver": "Turnip", "wrapper": "DXVK", "translator": "Box64 Intermediate", "frameGen": "Off (120 FPS нативно)", "notes": "Идёт в 120 FPS без нагрева"},
        {"title": "Terraria / Stardew Valley", "resolution": "1600x720", "driver": "Turnip", "wrapper": "DXVK / WineD3D", "translator": "Box64 Intermediate", "frameGen": "Off (120 FPS нативно)", "notes": "Нужен Wine Mono из вкладки «Драйверы»"}
    ]
}
open(os.path.join(ASSETS_DIR, "emumpcg_game_configs.json"), "w", encoding="utf-8").write(
    json.dumps(game_configs, ensure_ascii=False, indent=2)
)

crash_rules = {
    "version": "2.6.0",
    "rules": [
        {"pattern": "vcruntime140|msvcp140|api-ms-win-crt", "cause": "Не установлен Visual C++ Redistributable", "fix": "Скачай VC++ 2015–2022 во вкладке «Драйверы» и запусти в контейнере"},
        {"pattern": "d3dx9_|d3dx10_|d3dx11_|d3dcompiler", "cause": "Не хватает библиотек DirectX", "fix": "Включи DXVK 2.4+ и примени D3D Fix-Pack"},
        {"pattern": "VK_ERROR_DEVICE_LOST|vkCreateDevice", "cause": "Сбой Vulkan-драйвера GPU", "fix": "Обнови Turnip (Kimchi/Mr. Purple) во вкладке «Драйверы» и проверь TU_DEBUG=noconform,sysmem"},
        {"pattern": "Too many open files|EMFILE", "cause": "Исчерпан лимит открытых файлов Android", "fix": "Перезапусти контейнер или очисти шейдер-кэш"},
        {"pattern": "Out of memory|bad_alloc", "cause": "Нехватка ОЗУ / видеопамяти", "fix": "Примени 8GB VRAM Fix-Pack, снизь текстуры и закрой фоновые приложения"},
        {"pattern": "xact|xaudio2", "cause": "Проблема с аудиобиблиотекой XAudio/XACT", "fix": "Примени XAudio/Звук Fix-Pack во вкладке «Драйверы»"}
    ]
}
open(os.path.join(ASSETS_DIR, "emumpcg_crash_rules.json"), "w", encoding="utf-8").write(
    json.dumps(crash_rules, ensure_ascii=False, indent=2)
)

driver_hub = {
    "hub": "EmuMPCG Driver & WCP Hub v2.6",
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
    "Sign in / My account": "EmuMPCG v2.6 • Аккаунт",
    "Optional — to manage your shared": "POCO F6 • Adreno 735 • Общие профили",
    "LIBRARY": "БИБЛИОТЕКА", "SYSTEM": "СИСТЕМА", "STORES": "МАГАЗИНЫ",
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
    "Check for Updates": "Проверить обновления", "Check for updates": "Проверить обновления",
    "Installed": "Установлено", "Not installed": "Не установлено",
    "General": "Основные", "Graphics": "Графика", "Display": "Экран",
    "Performance": "Производительность", "Compatibility": "Совместимость",
    "Intermediate": "Сбалансированный", "Stability": "Стабильность",
    "Quality": "Качество", "Advanced": "Дополнительно",
    "Screen Size": "Разрешение экрана", "Resolution": "Разрешение",
    "Refresh Rate": "Частота экрана", "Graphics Driver": "Графический драйвер",
    "DX Wrapper": "Обёртка DirectX (DXVK/VKD3D)", "Audio Driver": "Аудиодрайвер",
    "Graphics Pipeline": "Графический конвейер",
    "Frame Generation": "Генерация кадров (FrameGen)",
    "Frame Generation Multiplier": "Множитель кадров",
    "Flow Scale": "Масштаб оптического потока", "Upscaling": "Апскейлинг",
    "Sharpness": "Резкость", "FPS Limit": "Лимит FPS",
    "Show FPS": "Показывать FPS", "Performance HUD": "Игровой HUD",
    "Shader Cache": "Кэш шейдеров", "Wine Version": "Версия Wine / Proton",
    "Box64 Preset": "Пресет Box64", "FEXCore Preset": "Пресет FEXCore",
    "Environment Variables": "Переменные окружения", "Drives": "Диски",
    "Win Components": "Компоненты Windows", "Processor Affinity": "Ядра процессора",
    "Theme": "Тема оформления", "Dark Mode": "Тёмная тема",
    "Enable Dark Mode": "Тёмная тема", "Accent Color": "Цвет акцента",
    "Language": "Язык", "Sound": "Звук", "Audio": "Звук",
    "Controls": "Управление", "Controller": "Геймпад", "Gamepad": "Геймпад",
    "Keyboard": "Клавиатура", "Toggle Fullscreen": "Полный экран",
    "Task Manager": "Диспетчер задач", "Magnifier": "Лупа", "Logs": "Логи",
    "Exit": "Выход", "Pause": "Пауза", "Resume": "Продолжить",
    "Profiles": "Профили", "Import Profile": "Импорт профиля",
    "Export Profile": "Экспорт профиля", "Controls Editor": "Редактор управления",
    "Touchscreen": "Сенсорный экран", "External Controllers": "Внешние геймпады",
    "Mouse Warp": "Режим мыши", "Cursor Lock": "Захват курсора",
    "Sync": "Синхронизация", "Startup Selection": "Запуск служб",
    "Video Memory Size": "Объём видеопамяти", "Offscreen Rendering Mode": "Внеэкранный рендер",
}

COMPOSE_UI_TRANSLATIONS = {
    "Sign in / My account": "EmuMPCG v2.6 • Аккаунт",
    "Optional — to manage your shared": "POCO F6 • Adreno 735 • Общие профили",
    "LIBRARY": "БИБЛИОТЕКА", "SYSTEM": "СИСТЕМА", "STORES": "МАГАЗИНЫ",
    "Games": "Игры", "Containers": "Контейнеры",
    "File Manager": "Файловый менеджер", "Save Manager": "Менеджер сохранений",
    "Settings": "Настройки", "Appearance": "Внешний вид",
    "Input Controls": "Управление", "Contents": "Компоненты",
    "About": "О приложении", "Add Game": "Добавить игру",
    "Create Container": "Создать контейнер", "No items to display": "Пока нет элементов",
    "No games yet": "Игр пока нет", "Frame Generation": "Генерация кадров",
    "Performance HUD": "Игровой HUD", "Graphics Driver": "Графический драйвер",
    "DX Wrapper": "Обёртка DirectX", "Audio Driver": "Аудиодрайвер",
    "Screen Size": "Разрешение экрана", "Refresh Rate": "Частота экрана",
    "Environment Variables": "Переменные окружения", "Win Components": "Компоненты Windows",
    "Processor Affinity": "Ядра процессора", "Box64 Preset": "Пресет Box64",
    "FEXCore Preset": "Пресет FEXCore", "Check for Updates": "Проверить обновления",
    "Check for updates": "Проверить обновления", "Dark Mode": "Тёмная тема",
    "Accent Color": "Цвет акцента", "Language": "Язык", "General": "Основные",
    "Graphics": "Графика", "Advanced": "Дополнительно", "Drives": "Диски",
    "Controls": "Управление", "Shader Cache": "Кэш шейдеров", "Shortcuts": "Ярлыки",
    "Performance": "Производительность", "Compatibility": "Совместимость",
    "Audio": "Звук", "Display": "Экран", "Upscaling": "Апскейлинг",
    "Profiles": "Профили", "Import Profile": "Импорт профиля",
    "Export Profile": "Экспорт профиля", "Controls Editor": "Редактор управления",
    "Video Memory Size": "Объём видеопамяти", "Mouse Warp": "Режим мыши",
    "External Controllers": "Внешние геймпады",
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

compose_patterns = []
for en, ru in COMPOSE_UI_TRANSLATIONS.items():
    esc = re.escape(en)
    compose_patterns.append((re.compile(rf'(Text\(\s*(?:text\s*=\s*)?)"{esc}"'), rf'\g<1>"{ru}"'))
    compose_patterns.append((re.compile(rf'(\b(?:title|label|subtitle|header|sectionTitle|displayName|text)\s*=\s*)"{esc}"'), rf'\g<1>"{ru}"'))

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
        new_src = new_src.replace("/storage/emulated/0/Winlator", "/storage/emulated/0/EmuMPCG")
        new_src = new_src.replace("/storage/emulated/0/Bannerlator", "/storage/emulated/0/EmuMPCG")
        if "update.json" in new_src and "The412Banner/Bannerlator" in new_src:
            new_src = new_src.replace("The412Banner/Bannerlator", "MysteriousWraith/EmuMPCG")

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

        if fn.endswith(".kt"):
            for old_c, new_c in [
                ("0xFF0277BD", "0xFF111827"), ("0xFF01579B", "0xFF070B14"),
                ("0xFF03A9F4", "0xFF00E5FF"), ("0xFF2196F3", "0xFF00E5FF"),
                ("0xFF1976D2", "0xFF00E5FF"), ("0xFF1E88E5", "0xFF00E5FF"),
                ("0xFF1565C0", "0xFF111827"), ("0xFF0D47A1", "0xFF070B14"),
                ("0xFF2563EB", "0xFF00E5FF"), ("0xFF3B82F6", "0xFF00E5FF"),
                ("0xFF2962FF", "0xFF00E5FF"), ("0xFF2979FF", "0xFF00E5FF"),
                ("0xFF448AFF", "0xFF00E5FF"), ("0xFF1D4ED8", "0xFF00E5FF"),
                ("0xFF1A73E8", "0xFF00E5FF"), ("0xFF4285F4", "0xFF00E5FF"),
                ("0xFF007AFF", "0xFF00E5FF"), ("0xFF0A84FF", "0xFF00E5FF"),
            ]:
                new_src = new_src.replace(old_c, new_c)
            for pat, repl in compose_patterns:
                new_src = pat.sub(repl, new_src)
        if new_src != src:
            open(fp, "w", encoding="utf-8").write(new_src)

print(f"Adreno 735 Core Env patches applied: {core_env_patched}")

# ---------------------------------------------------------------------------
# 5. Generate EmuMPCG Cyber-Neon Icons & Sanitize PNGs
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
# 6. Merge Russian XML strings safely
# ---------------------------------------------------------------------------
for root, _, files in os.walk(RES_DIR):
    for fn in files:
        if fn == "strings.xml":
            fp = os.path.join(root, fn)
            t = open(fp, encoding="utf-8").read()
            new_t = re.sub(r'(<string\s+name="app_name"[^>]*>)[^<]+(</string>)', r'\1EmuMPCG\2', t)
            new_t = new_t.replace("Bannerlator", "EmuMPCG").replace("Winlator Path", "EmuMPCG Path")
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
                        merged_ru[k] = elem.text.replace("Bannerlator", "EmuMPCG").replace("Winlator", "EmuMPCG")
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

print("EmuMPCG v2.6 Bionic customization complete!")
