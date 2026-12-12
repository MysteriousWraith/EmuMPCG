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
        print(f"Injected Google Maven mirror into {path}")


patch_maven_mirror(SETTINGS_GRADLE)
patch_maven_mirror(ROOT_GRADLE)

# ---------------------------------------------------------------------------
# 1. Patch app/build.gradle (applicationId, versionCode 22, signing, flavor detection)
# ---------------------------------------------------------------------------
assert os.path.exists(APP_GRADLE), f"Missing {APP_GRADLE}"
gradle = open(APP_GRADLE, encoding="utf-8").read()

gradle = re.sub(r'applicationId\s*=?\s*["\'][^"\']+["\']', 'applicationId "com.emumpcg.launcher"', gradle)
gradle = re.sub(r'applicationIdSuffix\s*=?\s*["\'][^"\']+["\']', '// applicationIdSuffix removed for EmuMPCG', gradle)
gradle = re.sub(r'versionCode\s*=?\s*\d+', 'versionCode 22', gradle, count=1)
gradle = re.sub(r'versionName\s*=?\s*["\'][^"\']+["\']', 'versionName "2.2.0-EmuMPCG-Bionic"', gradle, count=1)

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
print("Patched app/build.gradle -> v2.2.0-EmuMPCG-Bionic (versionCode 22)")

gradle_task = "assembleRelease"
pf_match = re.search(r'productFlavors\s*\{([\s\S]*?)\n\s*\}', gradle)
if pf_match:
    pf_body = pf_match.group(1)
    flavors = re.findall(r'^\s{4,12}([a-zA-Z0-9_]+)\s*\{', pf_body, flags=re.MULTILINE)
    flavors = [f for f in flavors if f not in ("dimension", "manifestPlaceholders", "resValue", "buildConfigField")]
    print("Detected productFlavors:", flavors)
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
# 2. Bundle EmuMPCG v2.2 POCO F6 Presets, Driver Hub, Game Configs & Crash Rules
# ---------------------------------------------------------------------------
os.makedirs(ASSETS_DIR, exist_ok=True)

pocof6_presets = {
    "device": "POCO F6 (Snapdragon 8s Gen 3 / Adreno 735 / 120Hz)",
    "version": "2.2.0",
    "presets": [
        {
            "id": "pocof6_cold_framegen",
            "name": "POCO F6 — Холодный FrameGen (45 -> 90 FPS)",
            "description": "Лок на 45 FPS + Win-FG 2x = плавные 90 FPS при низком нагреве",
            "screenSize": "1280x720", "graphicsDriver": "turnip", "dxWrapper": "dxvk",
            "frameGen": {"engine": "win-fg", "multiplier": 2, "flowScale": 0.75},
            "cpuList": "3,4,5,6,7",
            "envVars": {"DXVK_FRAME_RATE": "45", "DXVK_ASYNC": "1", "BOX64_DYNAREC_BIGBLOCK": "3", "TU_DEBUG": "noconform"}
        },
        {
            "id": "pocof6_max_120hz",
            "name": "POCO F6 — Max FPS (120 Гц)",
            "description": "Максимальная производительность на Adreno 735",
            "screenSize": "1280x720", "graphicsDriver": "turnip", "dxWrapper": "dxvk",
            "frameGen": {"engine": "win-fg", "multiplier": 2, "flowScale": 0.65},
            "cpuList": "3,4,5,6,7",
            "envVars": {"DXVK_ASYNC": "1", "BOX64_DYNAREC_BIGBLOCK": "3", "BOX64_DYNAREC_FASTROUND": "1", "BOX64_DYNAREC_CALLRET": "1"}
        },
        {
            "id": "pocof6_heavy_dx12",
            "name": "POCO F6 — Тяжёлые DX11/DX12 + NeuralScale",
            "description": "960x544 + апскейлинг и стабильный фреймтайм",
            "screenSize": "960x544", "graphicsDriver": "turnip", "dxWrapper": "vkd3d",
            "frameGen": {"engine": "win-fg", "multiplier": 2, "flowScale": 0.5},
            "cpuList": "4,5,6,7",
            "envVars": {"DXVK_FRAME_RATE": "40", "BOX64_DYNAREC_BIGBLOCK": "2", "VKD3D_CONFIG": "no_upload_hvv"}
        }
    ]
}
open(os.path.join(ASSETS_DIR, "emumpcg_presets_pocof6.json"), "w", encoding="utf-8").write(
    json.dumps(pocof6_presets, ensure_ascii=False, indent=2)
)

game_configs = {
    "version": "2.2.0",
    "targetGpu": "Adreno 735 (Snapdragon 8s Gen 3)",
    "games": [
        {"title": "GTA V", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Box64 Performance", "frameGen": "Win-FG 2x (45->90 FPS)", "notes": "Включить DXVK_ASYNC=1, тени на Standard"},
        {"title": "The Witcher 3", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+ (DX11)", "translator": "FEXCore 2609", "frameGen": "Win-FG 2x (40->80 FPS)", "notes": "Запускать DX11-версию (witcher3.exe в bin/x64)"},
        {"title": "Skyrim Special Edition", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "Box64 Performance", "frameGen": "Win-FG 2x (60->120 FPS)", "notes": "Если нет голосов — поставить xact в Win Components"},
        {"title": "Fallout 4", "resolution": "1280x720", "driver": "Turnip", "wrapper": "DXVK 2.4+", "translator": "FEXCore 2609", "frameGen": "Win-FG 2x (45->90 FPS)", "notes": "Отключить Weapon Debris для стабильности"},
        {"title": "Resident Evil 2 / 4 Remake", "resolution": "960x544 + NeuralScale", "driver": "Turnip", "wrapper": "VKD3D-Proton", "translator": "FEXCore 2609", "frameGen": "Win-FG 2x (40->80 FPS)", "notes": "Текстуры на 2-3 ГБ, DX12"},
        {"title": "Hollow Knight / Silksong", "resolution": "1600x720", "driver": "Turnip", "wrapper": "DXVK", "translator": "Box64 Intermediate", "frameGen": "Off (120 FPS нативно)", "notes": "Стабильные 120 FPS без нагрева"},
        {"title": "Dark Souls III / Elden Ring", "resolution": "960x544", "driver": "Turnip", "wrapper": "DXVK / VKD3D", "translator": "FEXCore 2609", "frameGen": "Win-FG 2x (35->70 FPS)", "notes": "Оффлайн-запуск без EAC"}
    ]
}
open(os.path.join(ASSETS_DIR, "emumpcg_game_configs.json"), "w", encoding="utf-8").write(
    json.dumps(game_configs, ensure_ascii=False, indent=2)
)

crash_rules = {
    "version": "2.2.0",
    "rules": [
        {"pattern": "vcruntime140|msvcp140|api-ms-win-crt", "cause": "Не установлен Visual C++ Redistributable", "fix": "Установите VC++ 2015-2022 в контейнере"},
        {"pattern": "d3dx9_|d3dx10_|d3dx11_|d3dcompiler", "cause": "Не хватает библиотек DirectX", "fix": "Включите DXVK или установите DirectX End-User Runtime"},
        {"pattern": "VK_ERROR_DEVICE_LOST|vkCreateDevice", "cause": "Сбой Vulkan-драйвера GPU", "fix": "Переключите драйвер на свежий Turnip (Adreno 735) и снизьте разрешение"},
        {"pattern": "Too many open files|EMFILE", "cause": "Исчерпан лимит открытых файлов Android", "fix": "Перезапустите контейнер или уменьшите число потоков кэша"},
        {"pattern": "Out of memory|bad_alloc", "cause": "Нехватка ОЗУ / видеопамяти", "fix": "Снизьте качество текстур и закройте фоновые приложения"}
    ]
}
open(os.path.join(ASSETS_DIR, "emumpcg_crash_rules.json"), "w", encoding="utf-8").write(
    json.dumps(crash_rules, ensure_ascii=False, indent=2)
)

driver_hub = {
    "hub": "EmuMPCG Driver & WCP Hub v2.2",
    "sources": [
        {"name": "Kimchi AdrenoTools (Turnip)", "type": "adrenotools", "repo": "K11MCH1/AdrenoToolsDrivers"},
        {"name": "Mr. Purple Turnip (Adreno 735)", "type": "adrenotools", "repo": "MrPurple666/purple-turnip"},
        {"name": "Weab-Chan Freedreno Turnip CI", "type": "adrenotools", "repo": "Weab-chan/freedreno_turnip-CI"},
        {"name": "Winlator Contents (Box64 / FEX / DXVK / VKD3D)", "type": "wcp", "repo": "StevenMXZ/Winlator-Contents"},
        {"name": "EmuMPCG Official Releases", "type": "app_update", "repo": "MysteriousWraith/EmuMPCG"}
    ]
}
open(os.path.join(ASSETS_DIR, "emumpcg_driver_hub.json"), "w", encoding="utf-8").write(
    json.dumps(driver_hub, ensure_ascii=False, indent=2)
)
print("Bundled POCO F6 presets, game configs, crash rules & driver hub into assets/")

# ---------------------------------------------------------------------------
# 3. Comprehensive Russian Dictionary (XML + Safe Compose UI literals)
# ---------------------------------------------------------------------------
RU_EXACT_TEXT = {
    # Navigation Drawer & Main Sections
    "Sign in / My account": "Войти / Мой аккаунт",
    "Optional — to manage your shared": "Необязательно — для общих профилей",
    "LIBRARY": "БИБЛИОТЕКА",
    "SYSTEM": "СИСТЕМА",
    "STORES": "МАГАЗИНЫ",
    "STORES · unchanged": "МАГАЗИНЫ",
    "Games": "Игры",
    "Containers": "Контейнеры",
    "Shortcuts": "Ярлыки",
    "Library": "Библиотека",
    "File Manager": "Файловый менеджер",
    "Save Manager": "Менеджер сохранений",
    "Settings": "Настройки",
    "Appearance": "Внешний вид",
    "Input Controls": "Управление",
    "Contents": "Компоненты",
    "About": "О приложении",
    "Adrenotools GPU Drivers": "Драйверы GPU (AdrenoTools)",
    "Adrenotools Drivers": "Драйверы AdrenoTools",
    "GPU Drivers": "Драйверы GPU",
    # Common Actions & Dialogs
    "No items to display": "Пока нет элементов",
    "No games yet": "Игр пока нет",
    "Add Game": "Добавить игру",
    "Create Container": "Создать контейнер",
    "Edit Container": "Изменить контейнер",
    "New Container": "Новый контейнер",
    "Delete Container": "Удалить контейнер",
    "Run": "Запустить",
    "Play": "Играть",
    "Launch": "Запуск",
    "Edit": "Изменить",
    "Rename": "Переименовать",
    "Duplicate": "Дублировать",
    "Copy": "Копировать",
    "Paste": "Вставить",
    "Move": "Переместить",
    "Remove": "Удалить",
    "Delete": "Удалить",
    "Clear": "Очистить",
    "Info": "Инфо",
    "Details": "Подробнее",
    "Export": "Экспорт",
    "Import": "Импорт",
    "Backup": "Бэкап",
    "Restore": "Восстановить",
    "Install": "Установить",
    "Uninstall": "Удалить",
    "Cancel": "Отмена",
    "OK": "ОК",
    "Save": "Сохранить",
    "Close": "Закрыть",
    "Done": "Готово",
    "Back": "Назад",
    "Next": "Далее",
    "Continue": "Продолжить",
    "Yes": "Да",
    "No": "Нет",
    "Apply": "Применить",
    "Reset": "Сбросить",
    "Reset to Defaults": "Сбросить по умолчанию",
    "Default": "По умолчанию",
    "Custom": "Свой",
    "Auto": "Авто",
    "None": "Нет",
    "Enabled": "Включено",
    "Disabled": "Выключено",
    "On": "Вкл",
    "Off": "Выкл",
    "Name": "Название",
    "Description": "Описание",
    "Search": "Поиск",
    "Filter": "Фильтр",
    "Sort": "Сортировка",
    "Refresh": "Обновить",
    "Download": "Скачать",
    "Downloading...": "Загрузка...",
    "Update": "Обновить",
    "Check for Updates": "Проверить обновления",
    "Check for updates": "Проверить обновления",
    "Installed": "Установлено",
    "Not installed": "Не установлено",
    "Version": "Версия",
    "Architecture": "Архитектура",
    "Size": "Размер",
    "Status": "Статус",
    # Graphics, FrameGen, Upscaling & Performance
    "General": "Основные",
    "Graphics": "Графика",
    "Display": "Экран",
    "Performance": "Производительность",
    "Compatibility": "Совместимость",
    "Intermediate": "Сбалансированный",
    "Stability": "Стабильность",
    "Quality": "Качество",
    "Advanced": "Дополнительно",
    "Screen Size": "Разрешение экрана",
    "Resolution": "Разрешение",
    "Refresh Rate": "Частота экрана",
    "Device Refresh Rate": "Частота устройства (120 Гц)",
    "Graphics Driver": "Графический драйвер",
    "DX Wrapper": "Обёртка DirectX (DXVK/VKD3D)",
    "Audio Driver": "Аудиодрайвер",
    "Graphics Pipeline": "Графический конвейер",
    "Frame Generation": "Генерация кадров (FrameGen)",
    "Frame Generation Engine": "Движок генерации кадров",
    "Frame Generation Multiplier": "Множитель кадров",
    "Flow Scale": "Масштаб оптического потока",
    "Upscaling": "Апскейлинг",
    "Sharpness": "Резкость",
    "FPS Limit": "Лимит FPS",
    "Show FPS": "Показывать FPS",
    "Show HUD": "Показывать HUD",
    "Performance HUD": "Игровой HUD",
    "HUD Style": "Стиль HUD",
    "Classic": "Классический",
    "Modern": "Современный",
    "Video Memory Size": "Объём видеопамяти",
    "Offscreen Rendering Mode": "Внеэкранный рендер",
    "Strict Shader Math": "Точная математика шейдеров",
    "Shader Cache": "Кэш шейдеров",
    "Clear Shader Cache": "Очистить кэш шейдеров",
    # Wine, Box64, FEXCore, System
    "Wine Version": "Версия Wine / Proton",
    "Box64 Preset": "Пресет Box64",
    "FEXCore Preset": "Пресет FEXCore",
    "Environment Variables": "Переменные окружения",
    "Drives": "Диски",
    "Win Components": "Компоненты Windows",
    "Startup Selection": "Автозапуск служб",
    "Processor Affinity": "Ядра процессора",
    "Processor Affinity (32-bit apps)": "Ядра CPU (32-бит)",
    "CPU Cores": "Ядра CPU",
    "Theme": "Тема оформления",
    "Dark Mode": "Тёмная тема",
    "Enable Dark Mode": "Тёмная тема",
    "Accent Color": "Цвет акцента",
    "Language": "Язык",
    "Sound": "Звук",
    "Audio": "Звук",
    "Path Settings": "Пути хранения",
    "Choose Path": "Выбрать папку",
    "Big Picture Mode": "Режим Big Picture",
    "Enable Big Picture Mode on App Launch": "Запускать Big Picture при старте",
    # Controls & In-Game Sidebar
    "Controls": "Управление",
    "Controller": "Геймпад",
    "Gamepad": "Геймпад",
    "Touch Controls": "Сенсорное управление",
    "Show Touch Controls": "Показать сенсорные кнопки",
    "Touchscreen Mode": "Режим сенсорного экрана",
    "Cursor Speed": "Скорость курсора",
    "Mouse Warp Override": "Захват мыши",
    "Keyboard": "Клавиатура",
    "Toggle Fullscreen": "Полный экран",
    "Force Fullscreen": "Принудительный полный экран",
    "Task Manager": "Диспетчер задач",
    "Magnifier": "Лупа",
    "Logs": "Логи",
    "Exit": "Выход",
    "Pause": "Пауза",
    "Resume": "Продолжить",
    "Start": "Пуск",
    "Profile": "Профиль",
    "Add": "Добавить",
    "Import Profile": "Импорт профиля",
    "Export Profile": "Экспорт профиля",
    "Shortcut": "Ярлык",
    "Shortcut Settings": "Настройки ярлыка",
    "Container": "Контейнер",
    "Container Settings": "Настройки контейнера",
    "Installing system files…": "Установка системных файлов…",
    "Installing system files...": "Установка системных файлов...",
    "Starting up…": "Запуск контейнера…",
    "Starting up...": "Запуск контейнера...",
    "Loading…": "Загрузка…",
    "Loading...": "Загрузка...",
    "Please wait…": "Подождите…",
    "Please wait...": "Подождите...",
}

# Safe Compose UI label replacements (ONLY inside UI text contexts: Text("..."), label = "...", title = "...", header = "...")
COMPOSE_UI_TRANSLATIONS = {
    "Sign in / My account": "Войти / Мой аккаунт",
    "Optional — to manage your shared": "Необязательно — для общих профилей",
    "LIBRARY": "БИБЛИОТЕКА",
    "SYSTEM": "СИСТЕМА",
    "STORES": "МАГАЗИНЫ",
    "Games": "Игры",
    "Containers": "Контейнеры",
    "File Manager": "Файловый менеджер",
    "Save Manager": "Менеджер сохранений",
    "Settings": "Настройки",
    "Appearance": "Внешний вид",
    "Input Controls": "Управление",
    "Contents": "Компоненты",
    "About": "О приложении",
    "Add Game": "Добавить игру",
    "Create Container": "Создать контейнер",
    "No items to display": "Пока нет элементов",
    "No games yet": "Игр пока нет",
    "Frame Generation": "Генерация кадров",
    "Performance HUD": "Игровой HUD",
    "Graphics Driver": "Графический драйвер",
    "DX Wrapper": "Обёртка DirectX",
    "Audio Driver": "Аудиодрайвер",
    "Screen Size": "Разрешение экрана",
    "Refresh Rate": "Частота экрана",
    "Environment Variables": "Переменные окружения",
    "Win Components": "Компоненты Windows",
    "Processor Affinity": "Ядра процессора",
    "Box64 Preset": "Пресет Box64",
    "FEXCore Preset": "Пресет FEXCore",
    "Check for Updates": "Проверить обновления",
    "Check for updates": "Проверить обновления",
    "Dark Mode": "Тёмная тема",
    "Accent Color": "Цвет акцента",
    "Language": "Язык",
    "General": "Основные",
    "Graphics": "Графика",
    "Advanced": "Дополнительно",
    "Drives": "Диски",
    "Controls": "Управление",
    "Shader Cache": "Кэш шейдеров",
    "Shortcuts": "Ярлыки",
}

# ---------------------------------------------------------------------------
# 4. Apply EmuMPCG Cyber-Neon theme in XML + Jetpack Compose + Translate Compose UI
# ---------------------------------------------------------------------------
os.makedirs(os.path.join(RES_DIR, "values"), exist_ok=True)
open(os.path.join(RES_DIR, "values", "emumpcg_colors.xml"), "w", encoding="utf-8").write(
    '''<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="emumpcg_icon_bg">#0B1020</color>
    <color name="emumpcg_obsidian">#060912</color>
    <color name="emumpcg_surface">#0F172A</color>
    <color name="emumpcg_cyan">#38BDF8</color>
    <color name="emumpcg_purple">#8B5CF6</color>
</resources>
'''
)

COLOR_OVERRIDES = {
    "colorPrimary": "#0F172A",
    "colorPrimaryDark": "#060912",
    "colorAccent": "#38BDF8",
    "colorPrimaryVariant": "#1E293B",
    "colorSecondary": "#8B5CF6",
    "colorSecondaryVariant": "#6D28D9",
    "window_background_color": "#060912",
    "window_background_color_dark": "#060912",
    "toolbar_color": "#0F172A",
}

for sub in ("values", "values-night"):
    colors_path = os.path.join(RES_DIR, sub, "colors.xml")
    if os.path.exists(colors_path):
        txt = open(colors_path, encoding="utf-8").read()
        for cname, cval in COLOR_OVERRIDES.items():
            txt = re.sub(
                rf'(<color\s+name="{re.escape(cname)}"[^>]*>)[^<]+(</color>)',
                rf'\g<1>{cval}\g<2>',
                txt
            )
        for old_hex, new_hex in [
            ("#0277bd", "#0F172A"), ("#0277BD", "#0F172A"),
            ("#01579b", "#060912"), ("#01579B", "#060912"),
            ("#03a9f4", "#38BDF8"), ("#03A9F4", "#38BDF8"),
            ("#2196f3", "#38BDF8"), ("#2196F3", "#38BDF8"),
            ("#1976d2", "#0F172A"), ("#1976D2", "#0F172A"),
            ("#2563eb", "#38BDF8"), ("#2563EB", "#38BDF8"),
            ("#3b82f6", "#38BDF8"), ("#3B82F6", "#38BDF8"),
            ("#2962ff", "#38BDF8"), ("#2962FF", "#38BDF8"),
        ]:
            txt = txt.replace(old_hex, new_hex)
        open(colors_path, "w", encoding="utf-8").write(txt)

# Precompile safe Compose UI label regexes (only inside Text(...), title = ..., label = ..., text = ..., subtitle = ...)
compose_patterns = []
for en, ru in COMPOSE_UI_TRANSLATIONS.items():
    esc = re.escape(en)
    compose_patterns.append((
        re.compile(rf'(Text\(\s*(?:text\s*=\s*)?)"{esc}"'),
        rf'\g<1>"{ru}"'
    ))
    compose_patterns.append((
        re.compile(rf'(\b(?:title|label|subtitle|header|sectionTitle|displayName)\s*=\s*)"{esc}"'),
        rf'\g<1>"{ru}"'
    ))

compose_color_patched = 0
compose_ru_patched = 0
updater_patched = 0

for root, _, files in os.walk(JAVA_DIR):
    for fn in files:
        if not (fn.endswith(".java") or fn.endswith(".kt")):
            continue
        fp = os.path.join(root, fn)
        src = open(fp, encoding="utf-8", errors="ignore").read()
        new_src = src

        new_src = re.sub(r'getBoolean\(\s*"dark_mode"\s*,\s*false\s*\)', 'getBoolean("dark_mode", true)', new_src)
        new_src = new_src.replace("/storage/emulated/0/Winlator", "/storage/emulated/0/EmuMPCG")
        new_src = new_src.replace("/storage/emulated/0/Bannerlator", "/storage/emulated/0/EmuMPCG")

        if "update.json" in new_src and "The412Banner/Bannerlator" in new_src:
            new_src = new_src.replace("The412Banner/Bannerlator", "MysteriousWraith/EmuMPCG")
            updater_patched += 1

        # Upgrade royal blue Compose accents across all Kotlin files to Cyber Cyan / Obsidian
        if fn.endswith(".kt"):
            for old_c, new_c in [
                ("0xFF0277BD", "0xFF0F172A"), ("0xFF01579B", "0xFF060912"),
                ("0xFF03A9F4", "0xFF38BDF8"), ("0xFF2196F3", "0xFF38BDF8"),
                ("0xFF1976D2", "0xFF38BDF8"), ("0xFF1E88E5", "0xFF38BDF8"),
                ("0xFF1565C0", "0xFF0F172A"), ("0xFF0D47A1", "0xFF060912"),
                ("0xFF2563EB", "0xFF38BDF8"), ("0xFF3B82F6", "0xFF38BDF8"),
                ("0xFF2962FF", "0xFF38BDF8"), ("0xFF2979FF", "0xFF38BDF8"),
                ("0xFF448AFF", "0xFF38BDF8"), ("0xFF1D4ED8", "0xFF38BDF8"),
                ("0xFF1A73E8", "0xFF38BDF8"), ("0xFF4285F4", "0xFF38BDF8"),
            ]:
                if old_c in new_src:
                    new_src = new_src.replace(old_c, new_c)
                    compose_color_patched += 1

            # Safely translate hardcoded English Compose UI strings
            for pat, repl in compose_patterns:
                new_src, n = pat.subn(repl, new_src)
                compose_ru_patched += n

        if new_src != src:
            open(fp, "w", encoding="utf-8").write(new_src)

print(f"Compose upgrades: Cyber-Neon colors ({compose_color_patched}), Russian UI literals ({compose_ru_patched}), Updater ({updater_patched})")

# ---------------------------------------------------------------------------
# 5. Generate crisp EmuMPCG Cyber-Neon launcher icons
# ---------------------------------------------------------------------------
try:
    from PIL import Image, ImageDraw

    def render_emumpcg_icon(size: int, round_mask: bool = False) -> Image.Image:
        s = size * 4
        img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        draw = ImageDraw.Draw(img)

        bg = (11, 16, 32, 255)
        border = (56, 189, 248, 255)
        purple = (139, 92, 246, 255)
        inner = (18, 27, 52, 255)

        pad = int(s * 0.04)
        if round_mask:
            draw.ellipse([pad, pad, s - pad, s - pad], fill=bg, outline=border, width=max(4, s // 28))
        else:
            r = int(s * 0.22)
            draw.rounded_rectangle([pad, pad, s - pad, s - pad], radius=r, fill=bg, outline=border, width=max(4, s // 28))

        cp = int(s * 0.18)
        cr = int(s * 0.12)
        draw.rounded_rectangle([cp, cp, s - cp, s - cp], radius=cr, fill=inner, outline=purple, width=max(3, s // 40))

        bar_w = int(s * 0.085)
        left = int(s * 0.30)
        right = int(s * 0.70)
        top = int(s * 0.30)
        mid = int(s * 0.50) - bar_w // 2
        bot = int(s * 0.70) - bar_w

        draw.rounded_rectangle([left, top, left + bar_w, int(s * 0.70)], radius=bar_w // 3, fill=border)
        draw.rounded_rectangle([left, top, right, top + bar_w], radius=bar_w // 3, fill=border)
        draw.rounded_rectangle([left, mid, int(s * 0.63), mid + bar_w], radius=bar_w // 3, fill=purple)
        draw.rounded_rectangle([left, bot, right, bot + bar_w], radius=bar_w // 3, fill=border)

        dot_r = int(s * 0.045)
        dx, dy = int(s * 0.68), int(s * 0.50)
        draw.ellipse([dx - dot_r, dy - dot_r, dx + dot_r, dy + dot_r], fill=(34, 211, 238, 255))

        return img.resize((size, size), Image.Resampling.LANCZOS)

    MIPMAP_SIZES = {
        "mipmap-mdpi": 48, "mipmap-hdpi": 72, "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144, "mipmap-xxxhdpi": 192,
    }
    icon_count = 0
    for folder, sz in MIPMAP_SIZES.items():
        mdir = os.path.join(RES_DIR, folder)
        if not os.path.isdir(mdir):
            continue
        for fn in os.listdir(mdir):
            low = fn.lower()
            if "ic_launcher" in low and (low.endswith(".png") or low.endswith(".webp")):
                out_img = render_emumpcg_icon(sz, round_mask=("round" in low))
                fmt = "WEBP" if low.endswith(".webp") else "PNG"
                out_img.save(os.path.join(mdir, fn), format=fmt)
                icon_count += 1

    anydpi_dir = os.path.join(RES_DIR, "mipmap-anydpi-v26")
    if os.path.isdir(anydpi_dir):
        fg_path = os.path.join(RES_DIR, "drawable", "ic_emumpcg_foreground.png")
        os.makedirs(os.path.dirname(fg_path), exist_ok=True)
        canvas = Image.new("RGBA", (432, 432), (11, 16, 32, 255))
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
                icon_count += 1

    print(f"Generated EmuMPCG Cyber-Neon icons ({icon_count} files updated)")
except Exception as e:
    print(f"Icon generation skipped ({e})")

# ---------------------------------------------------------------------------
# 6. Sanitize broken/non-PNG files for AAPT2
# ---------------------------------------------------------------------------
try:
    from PIL import Image
    fixed_pngs = 0
    for root, _, files in os.walk(RES_DIR):
        for fn in files:
            if fn.lower().endswith(".png") and not fn.lower().endswith(".9.png"):
                fp = os.path.join(root, fn)
                with open(fp, "rb") as f:
                    header = f.read(8)
                needs_fix = (header != b"\x89PNG\r\n\x1a\n") or fn.startswith("ab_gear_")
                if needs_fix:
                    try:
                        with Image.open(fp) as im:
                            im.convert("RGBA").save(fp, format="PNG")
                        fixed_pngs += 1
                    except Exception:
                        Image.new("RGBA", (1, 1), (0, 0, 0, 0)).save(fp, format="PNG")
                        fixed_pngs += 1
    print(f"Sanitized {fixed_pngs} drawable PNGs for AAPT2")
except ImportError:
    pass

# ---------------------------------------------------------------------------
# 7. Merge & expand Russian XML strings (preserve ALL existing values-ru keys!)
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

        # Preserve EVERY existing Russian translation in values-ru/strings.xml!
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
        print(f"Merged values-ru/strings.xml with {len(merged_ru)} total Russian strings (preserved upstream + added EmuMPCG)")
    except Exception as e:
        print(f"Russian XML merge skipped ({e})")

# ---------------------------------------------------------------------------
# 8. Rewrite ALL AndroidManifest provider authorities for side-by-side install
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
    m_new = re.sub(r'android:authorities="([^"]+)"', fix_auth, m)
    if m_new != m:
        open(manifest_path, "w", encoding="utf-8").write(m_new)
        print("Updated all AndroidManifest provider authorities to ${applicationId}.*")

print("EmuMPCG v2.2 Bionic customization complete!")
