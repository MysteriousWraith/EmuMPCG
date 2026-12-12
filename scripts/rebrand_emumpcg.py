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
# 1. Patch app/build.gradle (package, versionCode 11, signing, crunchPngs=false)
# ---------------------------------------------------------------------------
assert os.path.exists(APP_GRADLE), f"Missing {APP_GRADLE}"
gradle = open(APP_GRADLE, encoding="utf-8").read()

gradle = re.sub(
    r'applicationId\s+["\'][^"\']+["\']',
    'applicationId "com.emumpcg.launcher"',
    gradle,
    count=1
)
gradle = re.sub(r'versionCode\s+\d+', 'versionCode 11', gradle, count=1)
gradle = re.sub(r'versionName\s+["\'][^"\']+["\']', 'versionName "1.1.0-EmuMPCG-Bionic"', gradle, count=1)

gradle = gradle.replace("Untitled.jks", "release-signing.jks")
gradle = re.sub(r'signingConfig\s+signingConfigs\.release\b', '// replaced by EmuMPCG signingConfig', gradle)

signing_snippet = '''
    aaptOptions {
        cruncherEnabled = false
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
print("Patched app/build.gradle -> v1.1.0-EmuMPCG-Bionic (versionCode 11)")

# ---------------------------------------------------------------------------
# 2. Apply EmuMPCG Cyber-Neon color palette (Deep Obsidian + Electric Cyan)
# ---------------------------------------------------------------------------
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
    "blue_500": "#38BDF8",
    "blue_700": "#0F172A",
    "light_blue_500": "#38BDF8",
    "light_blue_700": "#0EA5E9",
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
        # Also replace stock Winlator bright blue hexes if defined under custom names
        for old_hex, new_hex in [
            ("#0277bd", "#0F172A"),
            ("#0277BD", "#0F172A"),
            ("#01579b", "#060912"),
            ("#01579B", "#060912"),
            ("#03a9f4", "#38BDF8"),
            ("#03A9F4", "#38BDF8"),
            ("#2196f3", "#38BDF8"),
            ("#2196F3", "#38BDF8"),
            ("#1976d2", "#0F172A"),
            ("#1976D2", "#0F172A"),
            ("#0d47a1", "#060912"),
            ("#0D47A1", "#060912"),
        ]:
            if old_hex in txt:
                txt = txt.replace(old_hex, new_hex)
                changed += 1
        open(colors_path, "w", encoding="utf-8").write(txt)
        print(f"Applied EmuMPCG Cyber-Neon theme to {sub}/colors.xml ({changed} updates)")

# ---------------------------------------------------------------------------
# 3. Generate crisp EmuMPCG Cyber-Neon launcher icons in all mipmap-* folders
# ---------------------------------------------------------------------------
try:
    from PIL import Image, ImageDraw

    def render_emumpcg_icon(size: int, round_mask: bool = False) -> Image.Image:
        # Render at 4x for crisp anti-aliasing
        s = size * 4
        img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        draw = ImageDraw.Draw(img)

        # Deep obsidian background with rounded square or circle
        bg = (11, 16, 32, 255)       # #0B1020
        border = (56, 189, 248, 255) # #38BDF8 Cyber Cyan
        purple = (139, 92, 246, 255) # #8B5CF6 Neon Purple
        inner = (18, 27, 52, 255)    # #121B34

        pad = int(s * 0.04)
        if round_mask:
            draw.ellipse([pad, pad, s - pad, s - pad], fill=bg, outline=border, width=max(4, s // 28))
        else:
            r = int(s * 0.22)
            draw.rounded_rectangle([pad, pad, s - pad, s - pad], radius=r, fill=bg, outline=border, width=max(4, s // 28))

        # Inner glowing chip frame
        cp = int(s * 0.18)
        cr = int(s * 0.12)
        draw.rounded_rectangle([cp, cp, s - cp, s - cp], radius=cr, fill=inner, outline=purple, width=max(3, s // 40))

        # Stylized geometric "E" + play arrow in Cyber Cyan
        bar_w = int(s * 0.085)
        left = int(s * 0.30)
        right = int(s * 0.70)
        top = int(s * 0.30)
        mid = int(s * 0.50) - bar_w // 2
        bot = int(s * 0.70) - bar_w

        # Vertical spine of E
        draw.rounded_rectangle([left, top, left + bar_w, int(s * 0.70)], radius=bar_w // 3, fill=border)
        # Top bar
        draw.rounded_rectangle([left, top, right, top + bar_w], radius=bar_w // 3, fill=border)
        # Middle bar (neon purple highlight)
        draw.rounded_rectangle([left, mid, int(s * 0.63), mid + bar_w], radius=bar_w // 3, fill=purple)
        # Bottom bar
        draw.rounded_rectangle([left, bot, right, bot + bar_w], radius=bar_w // 3, fill=border)

        # Tiny glowing status dot in bottom-right of chip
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

    # Also update adaptive icon XML if present so Android 8+ uses our icon cleanly
    anydpi_dir = os.path.join(RES_DIR, "mipmap-anydpi-v26")
    if os.path.isdir(anydpi_dir):
        fg_path = os.path.join(RES_DIR, "drawable", "ic_emumpcg_foreground.png")
        os.makedirs(os.path.dirname(fg_path), exist_ok=True)
        # Adaptive icon foreground (432x432 with safe-zone padding)
        canvas = Image.new("RGBA", (432, 432), (11, 16, 32, 255))
        fg_core = render_emumpcg_icon(288, round_mask=False)
        canvas.paste(fg_core, (72, 72), fg_core)
        canvas.save(fg_path, format="PNG")

        adaptive_xml = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/colorPrimaryDark" />
    <foreground android:drawable="@drawable/ic_emumpcg_foreground" />
</adaptive-icon>
'''
        for fn in os.listdir(anydpi_dir):
            if "ic_launcher" in fn.lower() and fn.lower().endswith(".xml"):
                open(os.path.join(anydpi_dir, fn), "w", encoding="utf-8").write(adaptive_xml)
                icon_count += 1

    print(f"Generated EmuMPCG Cyber-Neon launcher icons ({icon_count} files updated)")
except Exception as e:
    print(f"Icon generation skipped ({e})")

# ---------------------------------------------------------------------------
# 4. Sanitize broken/non-PNG files (e.g. ab_gear_*.png) for AAPT2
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
                    except Exception as e:
                        print(f"Replacing unreadable PNG {fp} ({e}) with transparent 1x1 PNG")
                        Image.new("RGBA", (1, 1), (0, 0, 0, 0)).save(fp, format="PNG")
                        fixed_pngs += 1
    print(f"Sanitized {fixed_pngs} drawable PNG resources for AAPT2")
except ImportError:
    print("Pillow not installed; relying on crunchPngs=false")

# ---------------------------------------------------------------------------
# 5. Rebrand app_name & Winlator display strings + generate Russian UI (values-ru)
# ---------------------------------------------------------------------------
RU_EXACT_TEXT = {
    "Containers": "Контейнеры",
    "Shortcuts": "Ярлыки",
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
    "Graphics Pipeline": "Графический конвейер (DAC)",
    "Show FPS": "Показывать FPS",
    "Enable Dark Mode": "Тёмная тема",
    "Theme": "Тема оформления",
    "Sound": "Звук",
    "Path Settings": "Пути хранения",
    "Choose Path": "Выбрать папку",
    "Big Picture Mode": "Режим Big Picture",
    "Enable Big Picture Mode on App Launch": "Запускать Big Picture при старте",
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
    "Processor Affinity (32-bit apps)": "Ядра CPU (32-бит)",
    "Wine Version": "Версия Wine / Proton",
    "Video Memory Size": "Объём видеопамяти",
    "Offscreen Rendering Mode": "Режим внеэкранного рендера",
    "Strict Shader Math": "Точная математика шейдеров",
    "Mouse Warp Override": "Захват мыши",
    "Desktop Theme": "Тема рабочего стола",
    "Desktop Background": "Фон рабочего стола",
    "Refresh Rate": "Частота экрана",
    "Device Refresh Rate": "Частота устройства (120 Гц)",
    "Keyboard": "Клавиатура",
    "Toggle Fullscreen": "Полный экран",
    "Task Manager": "Диспетчер задач",
    "Magnifier": "Лупа",
    "Logs": "Логи",
    "Exit": "Выход",
    "Pause": "Пауза",
    "Resume": "Продолжить",
    "Start": "Пуск",
    "Installing system files…": "Установка системных файлов…",
    "Installing system files...": "Установка системных файлов...",
    "Starting up…": "Запуск контейнера…",
    "Starting up...": "Запуск контейнера...",
    "Loading…": "Загрузка…",
    "Loading...": "Загрузка...",
    "Please wait…": "Подождите…",
    "Please wait...": "Подождите...",
    "Container": "Контейнер",
    "Shortcut": "Ярлык",
    "Shortcut Settings": "Настройки ярлыка",
    "General": "Основные",
    "Graphics": "Графика",
    "Controls": "Управление",
    "Controller": "Геймпад",
    "Touchscreen Mode": "Режим сенсорного экрана",
    "Cursor Speed": "Скорость курсора",
    "Force Fullscreen": "Принудительный полный экран",
    "Disable Mouse Input": "Отключить мышь",
    "Enable Wine Debug": "Отладка Wine",
    "Enable Box64 Logs": "Логи Box64",
    "Show Touch Controls": "Показать сенсорные кнопки",
    "Profile": "Профиль",
    "Add": "Добавить",
    "Import Profile": "Импорт профиля",
    "Export Profile": "Экспорт профиля",
    "Download": "Скачать",
    "Update": "Обновить",
    "Search": "Поиск",
    "Filter": "Фильтр",
    "Version": "Версия",
    "Architecture": "Архитектура",
    "Size": "Размер",
    "Status": "Статус",
    "Installed": "Установлено",
    "Not installed": "Не установлено",
    "Winlator Path": "Папка EmuMPCG",
    "Shortcut Export Path": "Папка экспорта ярлыков",
    "Latency (DAC)": "Задержка (DAC)",
    "Quality (Direct-Render)": "Качество (Direct-Render)",
    "Performance (Trojan-Blit)": "Производительность (Trojan-Blit)",
    "Native (X11)": "Нативный (X11)",
}

renamed_count = 0
for root, _, files in os.walk(RES_DIR):
    for fn in files:
        if fn == "strings.xml":
            fp = os.path.join(root, fn)
            t = open(fp, encoding="utf-8").read()
            new_t = re.sub(
                r'(<string\s+name="app_name"[^>]*>)[^<]+(</string>)',
                r'\1EmuMPCG\2',
                t
            )
            # Rebrand visible Winlator labels inside strings.xml
            new_t = new_t.replace("Winlator Path", "EmuMPCG Path")
            new_t = new_t.replace("/Winlator", "/EmuMPCG")
            if new_t != t:
                open(fp, "w", encoding="utf-8").write(new_t)
                renamed_count += 1
print(f"Rebranded strings.xml in {renamed_count} locale files")

# Generate/merge values-ru/strings.xml from base values/strings.xml
base_strings = os.path.join(RES_DIR, "values", "strings.xml")
ru_dir = os.path.join(RES_DIR, "values-ru")
ru_strings = os.path.join(ru_dir, "strings.xml")
if os.path.exists(base_strings):
    try:
        base_tree = ET.parse(base_strings)
        base_root = base_tree.getroot()
        existing_ru = {}
        if os.path.exists(ru_strings):
            try:
                ru_tree = ET.parse(ru_strings)
                for elem in ru_tree.getroot().findall("string"):
                    k = elem.attrib.get("name")
                    if k and elem.text:
                        existing_ru[k] = elem.text
            except Exception:
                pass

        ru_root = ET.Element("resources")
        translated = 0
        for elem in base_root.findall("string"):
            key = elem.attrib.get("name")
            if not key or elem.attrib.get("translatable") == "false":
                continue
            val = (elem.text or "").strip()
            if key == "app_name":
                ru_val = "EmuMPCG"
            elif val in RU_EXACT_TEXT:
                ru_val = RU_EXACT_TEXT[val]
            elif key in existing_ru:
                ru_val = existing_ru[key].replace("Winlator", "EmuMPCG")
            else:
                continue
            item = ET.SubElement(ru_root, "string", {"name": key})
            item.text = ru_val
            translated += 1

        os.makedirs(ru_dir, exist_ok=True)
        ET.ElementTree(ru_root).write(ru_strings, encoding="utf-8", xml_declaration=True)
        print(f"Generated values-ru/strings.xml with {translated} Russian UI strings")
    except Exception as e:
        print(f"Skipped Russian localization generation ({e})")

# ---------------------------------------------------------------------------
# 6. Enable Dark Mode by default + separate /EmuMPCG external folder path
# ---------------------------------------------------------------------------
java_dark_patched = 0
java_path_patched = 0
if os.path.isdir(JAVA_DIR):
    for root, _, files in os.walk(JAVA_DIR):
        for fn in files:
            if not fn.endswith(".java"):
                continue
            fp = os.path.join(root, fn)
            src = open(fp, encoding="utf-8", errors="ignore").read()
            new_src = src

            # Dark mode default -> true
            new_src, n1 = re.subn(
                r'getBoolean\(\s*"dark_mode"\s*,\s*false\s*\)',
                'getBoolean("dark_mode", true)',
                new_src
            )
            java_dark_patched += n1

            # Separate external storage folder: /storage/emulated/0/Winlator -> /storage/emulated/0/EmuMPCG
            if "/storage/emulated/0/Winlator" in new_src:
                new_src = new_src.replace("/storage/emulated/0/Winlator", "/storage/emulated/0/EmuMPCG")
                java_path_patched += 1

            if new_src != src:
                open(fp, "w", encoding="utf-8").write(new_src)

print(f"Patched Java defaults: dark_mode->true ({java_dark_patched}), external EmuMPCG path ({java_path_patched})")

# ---------------------------------------------------------------------------
# 7. Copy vector logo & rewrite ALL AndroidManifest provider authorities
# ---------------------------------------------------------------------------
icon_src = "branding/ic_launcher.xml"
if os.path.exists(icon_src):
    drawable_dir = os.path.join(RES_DIR, "drawable")
    os.makedirs(drawable_dir, exist_ok=True)
    shutil.copyfile(icon_src, os.path.join(drawable_dir, "ic_emumpcg_logo.xml"))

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

print("EmuMPCG v1.1 Bionic customization complete!")
