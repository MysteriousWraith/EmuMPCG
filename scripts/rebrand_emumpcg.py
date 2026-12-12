import os
import re
import shutil

ENGINE_DIR = "engine"
APP_GRADLE = os.path.join(ENGINE_DIR, "app", "build.gradle")
SETTINGS_GRADLE = os.path.join(ENGINE_DIR, "settings.gradle")
ROOT_GRADLE = os.path.join(ENGINE_DIR, "build.gradle")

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

# 1. Patch app/build.gradle: applicationId -> com.emumpcg.launcher, versionCode/Name, signingConfigs
assert os.path.exists(APP_GRADLE), f"Missing {APP_GRADLE}"
gradle = open(APP_GRADLE, encoding="utf-8").read()

# Keep namespace intact for JNI symbols, only change applicationId!
gradle = re.sub(
    r'applicationId\s+["\'][^"\']+["\']',
    'applicationId "com.emumpcg.launcher"',
    gradle,
    count=1
)

# Bump versionCode >= 10 so it cleanly updates over v0.7 (versionCode 7)
gradle = re.sub(r'versionCode\s+\d+', 'versionCode 10', gradle, count=1)
gradle = re.sub(r'versionName\s+["\'][^"\']+["\']', 'versionName "1.0.0-EmuMPCG-Bionic"', gradle, count=1)

# Guard against upstream Untitled.jks or hardcoded release signingConfig
gradle = gradle.replace("Untitled.jks", "release-signing.jks")
gradle = re.sub(r'signingConfig\s+signingConfigs\.release\b', '// replaced by EmuMPCG signingConfig', gradle)

# Inject permanent EmuMPCG signingConfig into android { ... }
signing_snippet = '''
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

# Attach signingConfig to release buildType
if "buildTypes" in gradle:
    if re.search(r'release\s*\{', gradle):
        gradle = re.sub(
            r'(release\s*\{)',
            r'\1\n            if (file("release-signing.jks").exists()) { signingConfig signingConfigs.emumpcgRelease }',
            gradle,
            count=1
        )
    else:
        gradle = re.sub(
            r'(buildTypes\s*\{)',
            r'\1\n        release {\n            minifyEnabled false\n            if (file("release-signing.jks").exists()) { signingConfig signingConfigs.emumpcgRelease }\n        }',
            gradle,
            count=1
        )

open(APP_GRADLE, "w", encoding="utf-8").write(gradle)
print("Patched app/build.gradle for EmuMPCG (com.emumpcg.launcher, versionCode 10, permanent signing)")

# 2. Rebrand app_name -> EmuMPCG across all strings.xml
res_dir = os.path.join(ENGINE_DIR, "app", "src", "main", "res")
renamed_count = 0
for root, _, files in os.walk(res_dir):
    for fn in files:
        if fn == "strings.xml":
            fp = os.path.join(root, fn)
            t = open(fp, encoding="utf-8").read()
            new_t = re.sub(
                r'(<string\s+name="app_name"[^>]*>)[^<]+(</string>)',
                r'\1EmuMPCG\2',
                t
            )
            if new_t != t:
                open(fp, "w", encoding="utf-8").write(new_t)
                renamed_count += 1
print(f"Rebranded app_name -> EmuMPCG in {renamed_count} strings.xml files")

# 3. Copy EmuMPCG custom cyber-neon icon into drawable
icon_src = "branding/ic_launcher.xml"
if os.path.exists(icon_src):
    drawable_dir = os.path.join(res_dir, "drawable")
    os.makedirs(drawable_dir, exist_ok=True)
    shutil.copyfile(icon_src, os.path.join(drawable_dir, "ic_emumpcg_logo.xml"))
    print("Copied EmuMPCG vector logo into engine resources")

# 4. Ensure AndroidManifest uses ${applicationId} for FileProvider authorities (prevents install conflict with Winlator)
manifest_path = os.path.join(ENGINE_DIR, "app", "src", "main", "AndroidManifest.xml")
if os.path.exists(manifest_path):
    m = open(manifest_path, encoding="utf-8").read()
    m_new = re.sub(
        r'android:authorities="[^"]*\.fileprovider"',
        'android:authorities="${applicationId}.fileprovider"',
        m
    )
    if m_new != m:
        open(manifest_path, "w", encoding="utf-8").write(m_new)
        print("Updated FileProvider authorities to ${applicationId}.fileprovider")

print("Rebrand complete!")
