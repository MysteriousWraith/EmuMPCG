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
# 1. Patch app/build.gradle (applicationId, versionCode 21, signing, flavor detection)
# ---------------------------------------------------------------------------
assert os.path.exists(APP_GRADLE), f"Missing {APP_GRADLE}"
gradle = open(APP_GRADLE, encoding="utf-8").read()

gradle = re.sub(r'applicationId\s*=?\s*["\'][^"\']+["\']', 'applicationId "com.emumpcg.launcher"', gradle)
gradle = re.sub(r'applicationIdSuffix\s*=?\s*["\'][^"\']+["\']', '// applicationIdSuffix removed for EmuMPCG', gradle)
gradle = re.sub(r'versionCode\s*=?\s*\d+', 'versionCode 21', gradle, count=1)
gradle = re.sub(r'versionName\s*=?\s*["\'][^"\']+["\']', 'versionName "2.1.0-EmuMPCG-Bionic"', gradle, count=1)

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
print("Patched app/build.gradle -> v2.1.0-EmuMPCG-Bionic (versionCode 21)")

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
# 2. Bundle EmuMPCG v2.1 POCO F6 Presets & Driver/WCP Hub Manifest in assets
# ---------------------------------------------------------------------------
os.makedirs(ASSETS_DIR, exist_ok=True)

pocof6_presets = {
    "device": "POCO F6 (Snapdragon 8s Gen 3 / Adreno 735 / 120Hz)",
    "version": "2.1.0",
    "presets": [
        {
            "id": "pocof6_cold_framegen",
            "name": "POCO F6 — Холодный FrameGen (45 -> 90 FPS)",
            "description": "Лок на 45 FPS + Win-FG 2x = плавные 90 FPS при низком нагреве и экономной батарее",
            "screenSize": "1280x720",
            "graphicsDriver": "turnip",
            "dxWrapper": "dxvk",
            "frameGen": {"engine": "win-fg", "multiplier": 2, "flowScale": 0.75},
            "cpuList": "3,4,5,6,7",
            "envVars": {
                "DXVK_FRAME_RATE": "45",
                "DXVK_ASYNC": "1",
                "BOX64_DYNAREC_BIGBLOCK": "3",
                "BOX64_DYNAREC_STRONGMEM": "0",
                "BOX64_DYNAREC_FASTROUND": "1",
                "TU_DEBUG": "noconform"
            }
        },
        {
            "id": "pocof6_max_120hz",
            "name": "POCO F6 — Max FPS (120 Гц)",
            "description": "Максимальная производительность для шутеров и экшенов на Adreno 735",
            "screenSize": "1280x720",
            "graphicsDriver": "turnip",
            "dxWrapper": "dxvk",
            "frameGen": {"engine": "win-fg", "multiplier": 2, "flowScale": 0.65},
            "cpuList": "3,4,5,6,7",
            "envVars": {
                "DXVK_ASYNC": "1",
                "BOX64_DYNAREC_BIGBLOCK": "3",
                "BOX64_DYNAREC_STRONGMEM": "0",
                "BOX64_DYNAREC_FASTNAN": "1",
                "BOX64_DYNAREC_FASTROUND": "1",
                "BOX64_DYNAREC_CALLRET": "1"
            }
        },
        {
            "id": "pocof6_heavy_dx12",
            "name": "POCO F6 — Тяжёлые DX11/DX12 + NeuralScale",
            "description": "Баланс разрешения 960x544 с апскейлингом и стабильным фреймтаймом",
            "screenSize": "960x544",
            "graphicsDriver": "turnip",
            "dxWrapper": "vkd3d",
            "frameGen": {"engine": "win-fg", "multiplier": 2, "flowScale": 0.5},
            "cpuList": "4,5,6,7",
            "envVars": {
                "DXVK_FRAME_RATE": "40",
                "BOX64_DYNAREC_BIGBLOCK": "2",
                "BOX64_DYNAREC_STRONGMEM": "1",
                "VKD3D_CONFIG": "no_upload_hvv"
            }
        },
        {
            "id": "pocof6_classic_dx9",
            "name": "POCO F6 — Классика DX9 (Стабильность)",
            "description": "Максимальная совместимость для старых игр 2000-2015 годов",
            "screenSize": "1280x720",
            "graphicsDriver": "turnip",
            "dxWrapper": "dxvk",
            "frameGen": {"engine": "off", "multiplier": 1},
            "cpuList": "0,1,2,3,4,5,6,7",
            "envVars": {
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

driver_hub = {
    "hub": "EmuMPCG Driver & WCP Hub v2.1",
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
print("Bundled POCO F6 presets & EmuMPCG Driver/WCP Hub manifests into assets/")

# ---------------------------------------------------------------------------
# 3. Apply EmuMPCG Cyber-Neon theme in XML + Jetpack Compose (Kotlin/Java)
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
        changed = 0
        for cname, cval in COLOR_OVERRIDES.items():
            new_txt, n = re.subn(
                rf'(<color\s+name="{re.escape(cname)}"[^>]*>)[^<]+(</color>)',
                rf'\g<1>{cval}\g<2>',
                txt
            )
            if n > 0:
                txt = new_txt
                changed += n
        for old_hex, new_hex in [
            ("#0277bd", "#0F172A"), ("#0277BD", "#0F172A"),
            ("#01579b", "#060912"), ("#01579B", "#060912"),
            ("#03a9f4", "#38BDF8"), ("#03A9F4", "#38BDF8"),
            ("#2196f3", "#38BDF8"), ("#2196F3", "#38BDF8"),
            ("#1976d2", "#0F172A"), ("#1976D2", "#0F172A"),
            ("#1565c0", "#0F172A"), ("#1565C0", "#0F172A"),
            ("#0d47a1", "#060912"), ("#0D47A1", "#060912"),
        ]:
            if old_hex in txt:
                txt = txt.replace(old_hex, new_hex)
                changed += 1
        open(colors_path, "w", encoding="utf-8").write(txt)
        print(f"Applied Cyber-Neon theme to {sub}/colors.xml ({changed} updates)")

# Deep Compose Cyber-Neon palette upgrade + In-App Updater repoint + defaults
compose_patched = 0
updater_patched = 0
for root, _, files in os.walk(JAVA_DIR):
    for fn in files:
        if not (fn.endswith(".java") or fn.endswith(".kt")):
            continue
        fp = os.path.join(root, fn)
        src = open(fp, encoding="utf-8", errors="ignore").read()
        new_src = src

        # 1) Dark mode default -> true
        new_src = re.sub(r'getBoolean\(\s*"dark_mode"\s*,\s*false\s*\)', 'getBoolean("dark_mode", true)', new_src)

        # 2) Separate external storage folder -> /storage/emulated/0/EmuMPCG
        new_src = new_src.replace("/storage/emulated/0/Winlator", "/storage/emulated/0/EmuMPCG")
        new_src = new_src.replace("/storage/emulated/0/Bannerlator", "/storage/emulated/0/EmuMPCG")

        # 3) Repoint in-app updater (UpdateManager) to MysteriousWraith/EmuMPCG Releases
        if "update.json" in new_src and "The412Banner/Bannerlator" in new_src:
            new_src = new_src.replace("The412Banner/Bannerlator", "MysteriousWraith/EmuMPCG")
            updater_patched += 1

        # 4) Deep Cyber-Neon palette inside Kotlin Compose Theme/Color files
        if fn.endswith(".kt") and any(k in fn.lower() for k in ("theme", "color")):
            for old_c, new_c in [
                ("0xFF0277BD", "0xFF0F172A"), ("0xFF01579B", "0xFF060912"),
                ("0xFF03A9F4", "0xFF38BDF8"), ("0xFF2196F3", "0xFF38BDF8"),
                ("0xFF1976D2", "0xFF0F172A"), ("0xFF1E88E5", "0xFF38BDF8"),
                ("0xFF1565C0", "0xFF0F172A"), ("0xFF0D47A1", "0xFF060912"),
                ("0xFF121212", "0xFF060912"), ("0xFF1E1E1E", "0xFF0F172A"),
            ]:
                if old_c in new_src:
                    new_src = new_src.replace(old_c, new_c)
                    compose_patched += 1

        if new_src != src:
            open(fp, "w", encoding="utf-8").write(new_src)

print(f"Patched Compose Cyber-Neon tokens ({compose_patched}) & In-App Updater ({updater_patched} files)")

# ---------------------------------------------------------------------------
# 4. Generate crisp EmuMPCG Cyber-Neon launcher icons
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
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 72,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144,
        "mipmap-xxxhdpi": 192,
    }
    icon_count = 0
    for folder, sz in MIPMAP_SIZES.items():
        mdir = os.path.join(RES_DIR, folder)
        if not os.path.isdir(mdir):
            continue
        for fn in os.listdir(mdir):
            low = fn.lower()
            if "ic_launcher" in low and (low.endswith(".png") or low.endswith(".webp")):
                is_round = "round" in low
                out_img = render_emumpcg_icon(sz, round_mask=is_round)
                target = os.path.join(mdir, fn)
                fmt = "WEBP" if low.endswith(".webp") else "PNG"
                out_img.save(target, format=fmt)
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
# 5. Sanitize broken/non-PNG files for AAPT2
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
# 6. Rebrand strings & safely merge values-ru/strings.xml (skip keys in other values-ru/*.xml)
# ---------------------------------------------------------------------------
RU_EXACT_TEXT = {
    "Containers": "Контейнеры",
    "Shortcuts": "Ярлыки",
    "Games": "Игры",
    "Library": "Библиотека",
    "Input Controls": "Управление",
    "Settings": "Настройки",
    "Contents": "Компоненты",
    "Adrenotools GPU Drivers": "Драйверы GPU (AdrenoTools)",
    "Adrenotools Drivers": "Драйверы AdrenoTools",
    "About": "О приложении",
    "No items to display": "Пока нет элементов",
    "Create Container": "Создать контейнер",
    "Edit Container": "Изменить контейнер",
    "New Container": "Новый контейнер",
    "Run": "Запустить",
    "Play": "Играть",
    "Edit": "Изменить",
    "Duplicate": "Дублировать",
    "Remove": "Удалить",
    "Delete": "Удалить",
    "Info": "Инфо",
    "Export": "Экспорт",
    "Import": "Импорт",
    "Install": "Установить",
    "Uninstall": "Удалить",
    "Cancel": "Отмена",
    "OK": "ОК",
    "Save": "Сохранить",
    "Close": "Закрыть",
    "Yes": "Да",
    "No": "Нет",
    "Apply": "Применить",
    "Reset": "Сбросить",
    "Default": "По умолчанию",
    "Custom": "Свой",
    "Name": "Название",
    "Screen Size": "Разрешение экрана",
    "Graphics Driver": "Графический драйвер",
    "DX Wrapper": "Обёртка DirectX (DXVK/VKD3D)",
    "Audio Driver": "Аудиодрайвер",
    "Graphics Pipeline": "Графический конвейер",
    "Frame Generation": "Генерация кадров (FrameGen)",
    "Frame Generation Multiplier": "Множитель кадров",
    "Flow Scale": "Масштаб оптического потока",
    "FPS Limit": "Лимит FPS",
    "Show FPS": "Показывать FPS",
    "Enable Dark Mode": "Тёмная тема",
    "Theme": "Тема оформления",
    "Sound": "Звук",
    "Path Settings": "Пути хранения",
    "Choose Path": "Выбрать папку",
    "Big Picture Mode": "Режим Big Picture",
    "Box64 Preset": "Пресет Box64",
    "FEXCore Preset": "Пресет FEXCore",
    "Compatibility": "Совместимость",
    "Intermediate": "Сбалансированный",
    "Performance": "Производительность",
    "Stability": "Стабильность",
    "Advanced": "Дополнительно",
    "Environment Variables": "Переменные окружения",
    "Drives": "Диски",
    "Win Components": "Компоненты Windows",
    "Startup Selection": "Автозапуск служб",
    "Processor Affinity": "Ядра процессора",
    "Wine Version": "Версия Wine / Proton",
    "Video Memory Size": "Объём видеопамяти",
    "Refresh Rate": "Частота экрана",
    "Keyboard": "Клавиатура",
    "Toggle Fullscreen": "Полный экран",
    "Task Manager": "Диспетчер задач",
    "Magnifier": "Лупа",
    "Logs": "Логи",
    "Exit": "Выход",
    "Pause": "Пауза",
    "Resume": "Продолжить",
    "Start": "Пуск",
    "General": "Основные",
    "Graphics": "Графика",
    "Controls": "Управление",
    "Controller": "Геймпад",
    "Download": "Скачать",
    "Update": "Обновить",
    "Check for Updates": "Проверить обновления",
    "Search": "Поиск",
    "Installed": "Установлено",
    "Not installed": "Не установлено",
}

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
        existing_ru = {}
        if os.path.exists(ru_strings):
            try:
                for elem in ET.parse(ru_strings).getroot().findall("string"):
                    if elem.attrib.get("name") and elem.text:
                        existing_ru[elem.attrib["name"]] = elem.text
            except Exception:
                pass
        ru_root = ET.Element("resources")
        translated = 0
        for elem in base_root.findall("string"):
            key = elem.attrib.get("name")
            if not key or elem.attrib.get("translatable") == "false" or key in other_ru_keys:
                continue
            val = (elem.text or "").strip()
            if key == "app_name":
                ru_val = "EmuMPCG"
            elif val in RU_EXACT_TEXT:
                ru_val = RU_EXACT_TEXT[val]
            elif key in existing_ru:
                ru_val = existing_ru[key].replace("Bannerlator", "EmuMPCG").replace("Winlator", "EmuMPCG")
            else:
                continue
            item = ET.SubElement(ru_root, "string", {"name": key})
            item.text = ru_val
            translated += 1
        os.makedirs(ru_dir, exist_ok=True)
        ET.ElementTree(ru_root).write(ru_strings, encoding="utf-8", xml_declaration=True)
        print(f"Generated values-ru/strings.xml with {translated} Russian UI strings (skipped {len(other_ru_keys)} keys in companion files)")
    except Exception as e:
        print(f"Russian strings skipped ({e})")

# ---------------------------------------------------------------------------
# 7. Rewrite ALL AndroidManifest provider authorities for side-by-side install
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

print("EmuMPCG v2.1 Bionic customization complete!")
