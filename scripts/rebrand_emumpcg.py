import os
import re
import shutil
import xml.etree.ElementTree as ET

ENGINE_DIR = "engine"
APP_GRADLE = os.path.join(ENGINE_DIR, "app", "build.gradle")
SETTINGS_GRADLE = os.path.join(ENGINE_DIR, "settings.gradle")
ROOT_GRADLE = os.path.join(ENGINE_DIR, "build.gradle")
RES_DIR = os.path.join(ENGINE_DIR, "app", "src", "main", "res")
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
# 1. Patch app/build.gradle (applicationId, versionCode 20, signing, flavor detection)
# ---------------------------------------------------------------------------
assert os.path.exists(APP_GRADLE), f"Missing {APP_GRADLE}"
gradle = open(APP_GRADLE, encoding="utf-8").read()

# Force applicationId -> com.emumpcg.launcher across defaultConfig and all flavors
gradle = re.sub(
    r'applicationId\s*=?\s*["\'][^"\']+["\']',
    'applicationId "com.emumpcg.launcher"',
    gradle
)
gradle = re.sub(r'applicationIdSuffix\s*=?\s*["\'][^"\']+["\']', '// applicationIdSuffix removed for EmuMPCG', gradle)

gradle = re.sub(r'versionCode\s*=?\s*\d+', 'versionCode 20', gradle, count=1)
gradle = re.sub(r'versionName\s*=?\s*["\'][^"\']+["\']', 'versionName "2.0.0-EmuMPCG-Bionic"', gradle, count=1)

# Replace any upstream keystore / release signingConfig references safely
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
print("Patched app/build.gradle -> v2.0.0-EmuMPCG-Bionic (versionCode 20)")

# Detect productFlavors so we run the exact right assemble*Release task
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
        cap = chosen[0].upper() + chosen[1:]
        gradle_task = f"assemble{cap}Release"

open(os.path.join(ENGINE_DIR, ".emumpcg_gradle_task"), "w", encoding="utf-8").write(gradle_task)
print("Selected Gradle task:", gradle_task)

# ---------------------------------------------------------------------------
# 2. Apply EmuMPCG Cyber-Neon theme colors + safe icon background resource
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
        ]:
            if old_hex in txt:
                txt = txt.replace(old_hex, new_hex)
                changed += 1
        open(colors_path, "w", encoding="utf-8").write(txt)
        print(f"Applied EmuMPCG Cyber-Neon theme to {sub}/colors.xml ({changed} updates)")

# ---------------------------------------------------------------------------
# 3. Generate crisp EmuMPCG Cyber-Neon launcher icons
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
# 4. Sanitize broken/non-PNG files for AAPT2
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
# 5. Rebrand strings & generate Russian UI (values-ru/strings.xml)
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
        print(f"Generated values-ru/strings.xml with {translated} Russian UI strings")
    except Exception as e:
        print(f"Russian strings skipped ({e})")

# ---------------------------------------------------------------------------
# 6. Dark mode default + isolated /EmuMPCG storage path + Manifest authorities
# ---------------------------------------------------------------------------
for root, _, files in os.walk(JAVA_DIR):
    for fn in files:
        if not (fn.endswith(".java") or fn.endswith(".kt")):
            continue
        fp = os.path.join(root, fn)
        src = open(fp, encoding="utf-8", errors="ignore").read()
        new_src = re.sub(r'getBoolean\(\s*"dark_mode"\s*,\s*false\s*\)', 'getBoolean("dark_mode", true)', src)
        new_src = new_src.replace("/storage/emulated/0/Winlator", "/storage/emulated/0/EmuMPCG")
        new_src = new_src.replace("/storage/emulated/0/Bannerlator", "/storage/emulated/0/EmuMPCG")
        if new_src != src:
            open(fp, "w", encoding="utf-8").write(new_src)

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

print("EmuMPCG v2.0 Bionic customization complete!")
