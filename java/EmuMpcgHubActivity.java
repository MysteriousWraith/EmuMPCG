package com.emumpcg.tools;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class EmuMpcgHubActivity extends Activity {

    // Console OLED Cyber-Neon Palette v2.5
    private static final int BG_OLED = Color.parseColor("#070B14");
    private static final int BG_CARD = Color.parseColor("#111827");
    private static final int BG_ELEVATED = Color.parseColor("#1A2336");
    private static final int NEON_CYAN = Color.parseColor("#00E5FF");
    private static final int NEON_PURPLE = Color.parseColor("#7C3AED");
    private static final int TEXT_PRIMARY = Color.parseColor("#F8FAFC");
    private static final int TEXT_MUTED = Color.parseColor("#94A3B8");
    private static final int GREEN_OK = Color.parseColor("#10B981");
    private static final int AMBER_WARN = Color.parseColor("#F59E0B");
    private static final int RED_HOT = Color.parseColor("#EF4444");
    private static final int CURRENT_VERSION_CODE = 25;

    private LinearLayout contentContainer;
    private LinearLayout bottomNavBar;
    private TextView thermalBadge;
    private int activeTab = 0;
    private int activeDxvkFps = 45;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG_OLED);
        root.setPadding(dp(12), dp(34), dp(12), dp(8));

        // Console Top Header Row
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout brandCol = new LinearLayout(this);
        brandCol.setOrientation(LinearLayout.VERTICAL);
        brandCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText("EmuMPCG v2.5");
        title.setTextColor(NEON_CYAN);
        title.setTextSize(21);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        brandCol.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Консольный Хаб • Adreno 735 Boost");
        subtitle.setTextColor(TEXT_MUTED);
        subtitle.setTextSize(11);
        brandCol.addView(subtitle);
        headerRow.addView(brandCol);

        Button launchEmuBtn = makePillButton("▶ Эмулятор", NEON_CYAN, BG_OLED);
        launchEmuBtn.setTextSize(12);
        launchEmuBtn.setPadding(dp(14), dp(6), dp(14), dp(6));
        launchEmuBtn.setOnClickListener(v -> launchMainEmulator());
        headerRow.addView(launchEmuBtn);
        root.addView(headerRow);

        // Color-coded Live Thermal & RAM Status Pill
        thermalBadge = new TextView(this);
        thermalBadge.setTextSize(11);
        thermalBadge.setTypeface(Typeface.DEFAULT_BOLD);
        thermalBadge.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(8);
        tlp.bottomMargin = dp(8);
        thermalBadge.setLayoutParams(tlp);
        updateThermalBadge();
        root.addView(thermalBadge);

        // Main Scroll Content
        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        scroll.setLayoutParams(slp);

        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(contentContainer);
        root.addView(scroll);

        // Thumb-friendly Bottom Navigation Bar
        bottomNavBar = new LinearLayout(this);
        bottomNavBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomNavBar.setBackground(makeRounded(BG_CARD, NEON_PURPLE, 1, 14));
        bottomNavBar.setPadding(dp(4), dp(5), dp(4), dp(5));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        bottomNavBar.setLayoutParams(blp);

        String[] tabs = {"Профили", "Игры", "Драйверы", "Моды", "Система"};
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            Button btn = makeButton(tabs[i], i == 0 ? NEON_CYAN : BG_CARD, i == 0 ? BG_OLED : TEXT_MUTED);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
            lp.setMargins(dp(2), 0, dp(2), 0);
            btn.setLayoutParams(lp);
            btn.setTextSize(10);
            btn.setPadding(dp(2), 0, dp(2), 0);
            btn.setOnClickListener(v -> switchTab(idx));
            bottomNavBar.addView(btn);
        }
        root.addView(bottomNavBar);

        setContentView(root);
        renderTab();
    }

    private void switchTab(int idx) {
        activeTab = idx;
        for (int j = 0; j < bottomNavBar.getChildCount(); j++) {
            Button b = (Button) bottomNavBar.getChildAt(j);
            styleButton(b, j == idx ? NEON_CYAN : BG_CARD, j == idx ? BG_OLED : TEXT_MUTED);
        }
        renderTab();
    }

    private void launchMainEmulator() {
        try {
            PackageManager pm = getPackageManager();
            Intent query = new Intent(Intent.ACTION_MAIN);
            query.addCategory(Intent.CATEGORY_LAUNCHER);
            query.setPackage(getPackageName());
            List<ResolveInfo> list = pm.queryIntentActivities(query, 0);
            for (ResolveInfo ri : list) {
                String cls = ri.activityInfo.name;
                if (!cls.equals(EmuMpcgHubActivity.class.getName())) {
                    Intent launch = new Intent(Intent.ACTION_MAIN);
                    launch.addCategory(Intent.CATEGORY_LAUNCHER);
                    launch.setClassName(getPackageName(), cls);
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    return;
                }
            }
            Toast.makeText(this, "Главный экран эмулятора не найден", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка запуска: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void updateThermalBadge() {
        float tempC = getBatteryTempC();
        int badgeColor = tempC >= 42.0f ? RED_HOT : (tempC >= 38.0f ? AMBER_WARN : GREEN_OK);
        String state = tempC >= 42.0f ? "ГОРЯЧО — нужен кулер" : (tempC >= 38.0f ? "ТЁПЛЫЙ — Баланс" : "ХОЛОДНЫЙ — Идеально");
        thermalBadge.setText(getDeviceTelemetry(tempC) + "  •  " + state);
        thermalBadge.setTextColor(badgeColor);
        thermalBadge.setBackground(makeRounded(BG_CARD, badgeColor, 1, 10));
    }

    private void renderTab() {
        contentContainer.removeAllViews();
        updateThermalBadge();
        switch (activeTab) {
            case 0: renderPresetsTab(); break;
            case 1: renderGamesTab(""); break;
            case 2: renderDriversAndFixPacksTab(); break;
            case 3: renderModsAndCacheTab(); break;
            default: renderSystemTab(); break;
        }
    }

    // -----------------------------------------------------------------------
    // TAB 0: First-Run Wizard + 3 POCO F6 Thermal Profiles + Presets
    // -----------------------------------------------------------------------
    private void renderPresetsTab() {
        // 3-Step First-Run Wizard
        LinearLayout wizCard = makeCard(NEON_PURPLE);
        wizCard.addView(makeTitle("Мастер первого запуска (3 шага)", NEON_CYAN));
        wizCard.addView(makeMuted("Быстрая настройка POCO F6 под максимальный FPS без копания в десятках меню."));

        LinearLayout wizRow = new LinearLayout(this);
        wizRow.setOrientation(LinearLayout.HORIZONTAL);
        Button s1 = makeButton("1. dxvk.conf", BG_ELEVATED, GREEN_OK);
        Button s2 = makeButton("2. Драйверы", BG_ELEVATED, NEON_CYAN);
        Button s3 = makeButton("3. Игры .exe", BG_ELEVATED, TEXT_PRIMARY);
        Button[] steps = {s1, s2, s3};
        for (Button b : steps) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            lp.setMargins(dp(2), dp(6), dp(2), 0);
            b.setLayoutParams(lp);
            b.setTextSize(10);
            wizRow.addView(b);
        }
        s1.setOnClickListener(v -> writeDxvkConfToDir(getStorageDir("Configs"), 45, "dxvk_45fps.conf"));
        s2.setOnClickListener(v -> switchTab(2));
        s3.setOnClickListener(v -> switchTab(1));
        wizCard.addView(wizRow);
        contentContainer.addView(wizCard);

        // 3 POCO F6 Thermal & Performance Profiles + dxvk.conf Generator
        LinearLayout thermCard = makeCard(GREEN_OK);
        thermCard.addView(makeTitle("Термо-профили POCO F6 (Adreno 735)", GREEN_OK));
        thermCard.addView(makeMuted("Выбирает режим нагрева, создаёт dxvk.conf в /EmuMPCG/Configs/ и копирует боевые переменные (sysmem + dmaheap + fast_yield + DXVK_HUD=none)."));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int[] fpsModes = {45, 60, 120};
        String[] labels = {"Тихий 45→90", "Баланс 60", "Турбо 120"};
        int[] colors = {GREEN_OK, NEON_CYAN, AMBER_WARN};
        for (int i = 0; i < fpsModes.length; i++) {
            final int fps = fpsModes[i];
            final String lbl = labels[i];
            Button b = makeButton(lbl, fps == activeDxvkFps ? colors[i] : BG_ELEVATED,
                    fps == activeDxvkFps ? BG_OLED : TEXT_PRIMARY);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
            lp.setMargins(dp(3), dp(6), dp(3), 0);
            b.setLayoutParams(lp);
            b.setTextSize(10);
            b.setOnClickListener(v -> {
                activeDxvkFps = fps;
                writeDxvkConfToDir(getStorageDir("Configs"), fps, "dxvk_" + fps + "fps.conf");
                String env = "TU_DEBUG=noconform,sysmem\nWRAPPER_DMAHEAP_CACHE=1\nWINE_FAST_YIELD=1\nDXVK_HUD=none\nDXVK_ASYNC=1"
                        + (fps < 120 ? "\nDXVK_FRAME_RATE=" + fps : "");
                copyToClipboard("POCO F6 " + lbl, env);
                renderTab();
            });
            row.addView(b);
        }
        thermCard.addView(row);
        contentContainer.addView(thermCard);

        // Detailed Presets from JSON
        try {
            JSONObject obj = new JSONObject(readAsset("emumpcg_presets_pocof6.json"));
            JSONArray arr = obj.getJSONArray("presets");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.getJSONObject(i);
                LinearLayout card = makeCard(NEON_CYAN);
                card.addView(makeTitle(p.getString("name"), NEON_CYAN));
                card.addView(makeMuted(p.optString("description", "")));

                StringBuilder envText = new StringBuilder();
                JSONObject envs = p.optJSONObject("envVars");
                if (envs != null) {
                    JSONArray names = envs.names();
                    if (names != null) {
                        for (int k = 0; k < names.length(); k++) {
                            String key = names.getString(k);
                            envText.append(key).append("=").append(envs.getString(key)).append("\n");
                        }
                    }
                }
                card.addView(makeBody("Экран: " + p.optString("screenSize")
                        + " | GPU: " + p.optString("graphicsDriver")
                        + "\nDX: " + p.optString("dxWrapper")
                        + " | Ядра: " + p.optString("cpuList")));
                if (envText.length() > 0) card.addView(makeMuted(envText.toString().trim()));

                final String payload = envText.toString().trim();
                Button copyBtn = makeButton("Скопировать переменные (env)", NEON_PURPLE, TEXT_PRIMARY);
                copyBtn.setOnClickListener(v -> copyToClipboard("EmuMPCG Preset", payload));
                card.addView(copyBtn);
                contentContainer.addView(card);
            }
        } catch (Exception e) {
            contentContainer.addView(makeBody("Ошибка пресетов: " + e.getMessage()));
        }
    }

    private void writeDxvkConfToDir(File dir, int maxFps, String fileName) {
        try {
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, fileName);
            String conf = "# EmuMPCG v2.5 POCO F6 (Snapdragon 8s Gen 3 / Adreno 735)\n"
                    + "dxvk.enableAsync = True\n"
                    + "dxvk.numCompilerThreads = 4\n"
                    + (maxFps < 120 ? "dxvk.maxFrameRate = " + maxFps + "\n" : "dxvk.maxFrameRate = 0\n")
                    + "d3d9.maxFrameLatency = 1\n"
                    + "dxgi.maxFrameLatency = 1\n"
                    + "dxvk.enableGraphicsPipelineLibrary = Auto\n";
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(conf.getBytes(StandardCharsets.UTF_8));
            }
            Toast.makeText(this, "✓ Записано: " + out.getAbsolutePath(), Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка записи: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // -----------------------------------------------------------------------
    // TAB 1: Auto .exe Scanner + Auto-Deploy dxvk.conf + Auto Steam Covers + 12-Game DB
    // -----------------------------------------------------------------------
    private void renderGamesTab(String query) {
        contentContainer.removeAllViews();

        LinearLayout scanCard = makeCard(GREEN_OK);
        scanCard.addView(makeTitle("Автосканер игр (.exe) + Обложки + dxvk.conf", GREEN_OK));
        scanCard.addView(makeMuted("Ищет .exe в Games, Download и EmuMPCG. Для каждой игры можно скачать обложку Steam и записать dxvk.conf прямо в её папку."));
        LinearLayout scanResults = new LinearLayout(this);
        scanResults.setOrientation(LinearLayout.VERTICAL);
        Button scanBtn = makeButton("Сканировать телефон на игры (.exe)", NEON_CYAN, BG_OLED);
        scanBtn.setOnClickListener(v -> {
            scanBtn.setEnabled(false);
            scanBtn.setText("Сканирование...");
            new Thread(() -> scanForExeGames(scanResults, scanBtn)).start();
        });
        scanCard.addView(scanBtn);
        scanCard.addView(scanResults);
        contentContainer.addView(scanCard);

        EditText search = new EditText(this);
        search.setHint("Поиск в базе конфигов (GTA, Witcher, Skyrim, RE, Elden...)");
        search.setHintTextColor(TEXT_MUTED);
        search.setTextColor(TEXT_PRIMARY);
        search.setBackground(makeRounded(BG_CARD, NEON_CYAN, 1, 10));
        search.setPadding(dp(12), dp(10), dp(12), dp(10));
        search.setText(query);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        search.setLayoutParams(lp);
        contentContainer.addView(search);

        LinearLayout listHolder = new LinearLayout(this);
        listHolder.setOrientation(LinearLayout.VERTICAL);
        contentContainer.addView(listHolder);

        Runnable populate = () -> {
            listHolder.removeAllViews();
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            try {
                JSONArray arr = new JSONObject(readAsset("emumpcg_game_configs.json")).getJSONArray("games");
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject g = arr.getJSONObject(i);
                    String title = g.getString("title");
                    if (!q.isEmpty() && !title.toLowerCase(Locale.ROOT).contains(q)) continue;
                    LinearLayout card = makeCard(NEON_CYAN);
                    card.addView(makeTitle(title, NEON_CYAN));
                    card.addView(makeBody("Экран: " + g.optString("resolution")
                            + "\nGPU: " + g.optString("driver") + " • " + g.optString("wrapper")
                            + "\nТранслятор: " + g.optString("translator")
                            + "\nFrameGen: " + g.optString("frameGen")));
                    card.addView(makeMuted("Совет: " + g.optString("notes")));
                    listHolder.addView(card);
                }
            } catch (Exception e) {
                listHolder.addView(makeBody("Ошибка базы игр: " + e.getMessage()));
            }
        };
        populate.run();

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { populate.run(); }
            public void afterTextChanged(Editable s) {}
        });
    }

    private void scanForExeGames(LinearLayout box, Button btn) {
        List<File> found = new ArrayList<>();
        File ext = Environment.getExternalStorageDirectory();
        File[] roots = {new File(ext, "Games"), new File(ext, "Download"), new File(ext, "EmuMPCG")};
        for (File r : roots) findExeRecursive(r, 0, found);

        runOnUiThread(() -> {
            box.removeAllViews();
            btn.setEnabled(true);
            btn.setText("Повторить сканирование (" + found.size() + ")");
            if (found.isEmpty()) {
                box.addView(makeMuted("Игровые .exe не найдены в Games / Download / EmuMPCG."));
                return;
            }
            for (int i = 0; i < Math.min(found.size(), 12); i++) {
                final File f = found.get(i);
                final File gameDir = f.getParentFile();
                final String gameName = gameDir != null ? gameDir.getName() : f.getName().replace(".exe", "");

                LinearLayout itemCard = new LinearLayout(this);
                itemCard.setOrientation(LinearLayout.VERTICAL);
                itemCard.setBackground(makeRounded(BG_ELEVATED, NEON_PURPLE, 1, 10));
                itemCard.setPadding(dp(10), dp(8), dp(10), dp(8));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                ilp.topMargin = dp(6);
                itemCard.setLayoutParams(ilp);

                itemCard.addView(makeTitle(gameName + " (" + f.getName() + ")", TEXT_PRIMARY));

                ImageView coverView = new ImageView(this);
                coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(120));
                clp.topMargin = dp(4);
                coverView.setLayoutParams(clp);
                coverView.setVisibility(ImageView.GONE);
                itemCard.addView(coverView);

                // Check cached cover
                File cachedCover = new File(getStorageDir("Covers"), safeFileName(gameName) + ".jpg");
                if (cachedCover.exists()) {
                    Bitmap bmp = BitmapFactory.decodeFile(cachedCover.getAbsolutePath());
                    if (bmp != null) {
                        coverView.setImageBitmap(bmp);
                        coverView.setVisibility(ImageView.VISIBLE);
                    }
                }

                LinearLayout actions = new LinearLayout(this);
                actions.setOrientation(LinearLayout.HORIZONTAL);
                Button bCopy = makeButton("Путь", BG_CARD, NEON_CYAN);
                Button bDxvk = makeButton("+dxvk.conf", BG_CARD, GREEN_OK);
                Button bCover = makeButton("Обложка", BG_CARD, AMBER_WARN);
                Button[] actBtns = {bCopy, bDxvk, bCover};
                for (Button ab : actBtns) {
                    LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, dp(34), 1f);
                    alp.setMargins(dp(2), dp(6), dp(2), 0);
                    ab.setLayoutParams(alp);
                    ab.setTextSize(10);
                    actions.addView(ab);
                }
                bCopy.setOnClickListener(v -> copyToClipboard("Game EXE", f.getAbsolutePath()));
                bDxvk.setOnClickListener(v -> writeDxvkConfToDir(gameDir, activeDxvkFps, "dxvk.conf"));
                bCover.setOnClickListener(v -> fetchSteamCover(gameName, coverView, bCover));

                itemCard.addView(actions);
                box.addView(itemCard);
            }
        });
    }

    private void fetchSteamCover(String gameName, ImageView coverView, Button btn) {
        btn.setEnabled(false);
        btn.setText("Поиск...");
        new Thread(() -> {
            try {
                String q = URLEncoder.encode(gameName.replace("_", " ").replace("-", " "), "UTF-8");
                String resp = httpGet("https://store.steampowered.com/api/storesearch/?term=" + q + "&l=russian&cc=us");
                JSONArray items = new JSONObject(resp).optJSONArray("items");
                if (items == null || items.length() == 0) {
                    runOnUiThread(() -> {
                        btn.setEnabled(true);
                        btn.setText("Не найдено");
                    });
                    return;
                }
                int appId = items.getJSONObject(0).getInt("id");
                String imgUrl = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/" + appId + "/header.jpg";
                File out = new File(getStorageDir("Covers"), safeFileName(gameName) + ".jpg");
                HttpURLConnection conn = (HttpURLConnection) new URL(imgUrl).openConnection();
                conn.setRequestProperty("User-Agent", "EmuMPCG-Hub/2.5");
                try (InputStream in = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                }
                Bitmap bmp = BitmapFactory.decodeFile(out.getAbsolutePath());
                runOnUiThread(() -> {
                    btn.setEnabled(true);
                    if (bmp != null) {
                        coverView.setImageBitmap(bmp);
                        coverView.setVisibility(ImageView.VISIBLE);
                        btn.setText("✓ Обложка");
                    } else {
                        btn.setText("Ошибка");
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btn.setEnabled(true);
                    btn.setText("Повторить");
                });
            }
        }).start();
    }

    private void findExeRecursive(File dir, int depth, List<File> out) {
        if (dir == null || !dir.exists() || !dir.isDirectory() || depth > 3 || out.size() >= 25) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) {
                if (!f.getName().startsWith(".") && !f.getName().equals("Android")) {
                    findExeRecursive(f, depth + 1, out);
                }
            } else {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (n.endsWith(".exe") && !n.contains("unins") && !n.contains("crash")
                        && !n.contains("redist") && !n.contains("prereq") && !n.contains("vcredist")
                        && !n.contains("dxsetup") && f.length() > 500_000) {
                    out.add(f);
                }
            }
        }
    }

    // -----------------------------------------------------------------------
    // TAB 2: 1-Click Fix-Packs (.reg) + Redists + 6 Open-Source Driver Repos
    // -----------------------------------------------------------------------
    private void renderDriversAndFixPacksTab() {
        // 1-Click Fix-Pack (.reg) Library
        LinearLayout fixCard = makeCard(NEON_PURPLE);
        fixCard.addView(makeTitle("Библиотека Fix-Pack (.reg в 1 клик)", NEON_CYAN));
        fixCard.addView(makeMuted("Генерирует готовые файлы реестра в /EmuMPCG/FixPacks/ — запусти через regedit в контейнере."));

        String[][] fixPacks = {
                {"8GB VRAM + CSMT Буст", "8GB_VRAM_CSMT_Boost.reg",
                        "Windows Registry Editor Version 5.00\r\n\r\n[HKEY_CURRENT_USER\\Software\\Wine\\Direct3D]\r\n\"VideoMemorySize\"=\"8192\"\r\n\"csmt\"=dword:00000001\r\n\"StrictDrawOrdering\"=\"disabled\"\r\n\"OffscreenRenderingMode\"=\"fbo\"\r\n"},
                {"Фикс звука / голосов (XAudio)", "XAudio_Voice_Fix.reg",
                        "Windows Registry Editor Version 5.00\r\n\r\n[HKEY_CURRENT_USER\\Software\\Wine\\DllOverrides]\r\n\"xaudio2_7\"=\"native,builtin\"\r\n\"xactengine3_7\"=\"native,builtin\"\r\n\"x3daudio1_7\"=\"native,builtin\"\r\n"},
                {"Фикс геймпада (XInput / DInput)", "Gamepad_XInput_Fix.reg",
                        "Windows Registry Editor Version 5.00\r\n\r\n[HKEY_CURRENT_USER\\Software\\Wine\\DllOverrides]\r\n\"xinput1_3\"=\"native,builtin\"\r\n\"xinput1_4\"=\"native,builtin\"\r\n\"dinput8\"=\"native,builtin\"\r\n"},
                {"Фикс чёрного экрана (D3D)", "BlackScreen_D3D_Fix.reg",
                        "Windows Registry Editor Version 5.00\r\n\r\n[HKEY_CURRENT_USER\\Software\\Wine\\DllOverrides]\r\n\"d3dcompiler_47\"=\"native,builtin\"\r\n\"d3dx9_43\"=\"native,builtin\"\r\n"}
        };
        for (String[] fp : fixPacks) {
            Button b = makeButton("⚙ " + fp[0], BG_ELEVATED, GREEN_OK);
            b.setTextSize(11);
            b.setOnClickListener(v -> writeFixPack(fp[1], fp[2]));
            fixCard.addView(b);
        }
        contentContainer.addView(fixCard);

        // 1-Click Redistributables
        LinearLayout redistCard = makeCard(GREEN_OK);
        redistCard.addView(makeTitle("Библиотеки в 1 клик (VC++ / Mono)", GREEN_OK));
        redistCard.addView(makeMuted("Скачивает официальные установщики в /EmuMPCG/Redists/."));
        String[][] redists = {
                {"VC++ 2015–2022 (x64)", "vc_redist.x64.exe", "https://aka.ms/vs/17/release/vc_redist.x64.exe"},
                {"VC++ 2015–2022 (x86)", "vc_redist.x86.exe", "https://aka.ms/vs/17/release/vc_redist.x86.exe"},
                {"Wine Mono 9.3.0 (.msi)", "wine-mono-9.3.0-x86.msi", "https://dl.winehq.org/wine/wine-mono/9.3.0/wine-mono-9.3.0-x86.msi"}
        };
        for (String[] r : redists) {
            Button b = makeButton("↓ " + r[0], BG_ELEVATED, NEON_CYAN);
            b.setTextSize(11);
            b.setOnClickListener(v -> downloadFile(r[2], r[1], "Redists", b));
            redistCard.addView(b);
        }
        contentContainer.addView(redistCard);

        // 6 Open-Source GitHub Driver & WCP Repos
        try {
            JSONArray sources = new JSONObject(readAsset("emumpcg_driver_hub.json")).getJSONArray("sources");
            for (int i = 0; i < sources.length(); i++) {
                JSONObject s = sources.getJSONObject(i);
                if ("app_update".equals(s.optString("type"))) continue;
                final String name = s.getString("name");
                final String repo = s.getString("repo");

                LinearLayout card = makeCard(NEON_CYAN);
                card.addView(makeTitle(name, NEON_CYAN));
                card.addView(makeMuted("GitHub: " + repo));

                LinearLayout resultsBox = new LinearLayout(this);
                resultsBox.setOrientation(LinearLayout.VERTICAL);

                Button loadBtn = makeButton("Загрузить свежие релизы", NEON_PURPLE, TEXT_PRIMARY);
                loadBtn.setOnClickListener(v -> {
                    loadBtn.setEnabled(false);
                    loadBtn.setText("Загрузка с GitHub...");
                    new Thread(() -> fetchGitHubReleases(repo, resultsBox, loadBtn)).start();
                });
                card.addView(loadBtn);
                card.addView(resultsBox);
                contentContainer.addView(card);
            }
        } catch (Exception e) {
            contentContainer.addView(makeBody("Ошибка каталога: " + e.getMessage()));
        }
    }

    private void writeFixPack(String fileName, String regContent) {
        try {
            File out = new File(getStorageDir("FixPacks"), fileName);
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(regContent.getBytes(StandardCharsets.UTF_8));
            }
            Toast.makeText(this, "✓ Fix-Pack готов: " + out.getAbsolutePath(), Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка Fix-Pack: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void fetchGitHubReleases(String repo, LinearLayout box, Button triggerBtn) {
        try {
            String json = httpGet("https://api.github.com/repos/" + repo + "/releases?per_page=3");
            JSONArray rels = new JSONArray(json);
            runOnUiThread(() -> {
                box.removeAllViews();
                triggerBtn.setEnabled(true);
                triggerBtn.setText("Обновить список");
                for (int i = 0; i < rels.length(); i++) {
                    try {
                        JSONArray assets = rels.getJSONObject(i).optJSONArray("assets");
                        if (assets == null) continue;
                        for (int j = 0; j < Math.min(assets.length(), 4); j++) {
                            JSONObject a = assets.getJSONObject(j);
                            String fn = a.getString("name");
                            String url = a.getString("browser_download_url");
                            long mb = Math.max(1, a.optLong("size", 0) / (1024 * 1024));
                            Button dl = makeButton("↓ " + fn + " (" + mb + " МБ)", BG_ELEVATED, GREEN_OK);
                            dl.setTextSize(11);
                            dl.setOnClickListener(v -> downloadFile(url, fn, "Drivers", dl));
                            box.addView(dl);
                        }
                    } catch (Exception ignored) {}
                }
            });
        } catch (Exception e) {
            runOnUiThread(() -> {
                triggerBtn.setEnabled(true);
                triggerBtn.setText("Повторить");
                Toast.makeText(this, "GitHub: " + e.getMessage(), Toast.LENGTH_LONG).show();
            });
        }
    }

    // -----------------------------------------------------------------------
    // TAB 3: Mod & Localization Manager (with Rollback) + Shader Cache Manager
    // -----------------------------------------------------------------------
    private void renderModsAndCacheTab() {
        LinearLayout modCard = makeCard(NEON_CYAN);
        modCard.addView(makeTitle("Менеджер модов и русификаторов", NEON_CYAN));
        modCard.addView(makeMuted("Распаковывает .zip мод в папку игры и автоматически сохраняет оригиналы в .emumpcg_backup для отката."));

        EditText zipInput = new EditText(this);
        zipInput.setHint("Путь к .zip моду (/storage/emulated/0/Download/mod.zip)");
        zipInput.setHintTextColor(TEXT_MUTED);
        zipInput.setTextColor(TEXT_PRIMARY);
        zipInput.setTextSize(12);
        zipInput.setBackground(makeRounded(BG_OLED, NEON_CYAN, 1, 8));
        zipInput.setPadding(dp(10), dp(8), dp(10), dp(8));
        modCard.addView(zipInput);

        EditText gameDirInput = new EditText(this);
        gameDirInput.setHint("Папка игры (/storage/emulated/0/Games/MyGame)");
        gameDirInput.setHintTextColor(TEXT_MUTED);
        gameDirInput.setTextColor(TEXT_PRIMARY);
        gameDirInput.setTextSize(12);
        gameDirInput.setBackground(makeRounded(BG_OLED, NEON_CYAN, 1, 8));
        gameDirInput.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(6);
        gameDirInput.setLayoutParams(glp);
        modCard.addView(gameDirInput);

        TextView modStatus = makeMuted("");
        Button installModBtn = makeButton("Установить мод (с бэкапом)", GREEN_OK, BG_OLED);
        installModBtn.setOnClickListener(v -> installModWithBackup(
                zipInput.getText().toString().trim(),
                gameDirInput.getText().toString().trim(),
                modStatus));

        Button rollbackBtn = makeButton("Откатить последний мод", RED_HOT, TEXT_PRIMARY);
        rollbackBtn.setOnClickListener(v -> rollbackMod(gameDirInput.getText().toString().trim(), modStatus));

        modCard.addView(installModBtn);
        modCard.addView(rollbackBtn);
        modCard.addView(modStatus);
        contentContainer.addView(modCard);

        LinearLayout cacheCard = makeCard(NEON_PURPLE);
        cacheCard.addView(makeTitle("Менеджер шейдер-кэша (DXVK / Vulkan)", NEON_CYAN));
        cacheCard.addView(makeMuted("Очистка кэша шейдеров (*.dxvk-cache, *.foz, mesa_shader_cache) после обновления драйвера Turnip."));
        TextView cacheInfo = makeBody("Нажми «Проверить кэш», чтобы оценить размер.");
        Button scanCacheBtn = makeButton("Проверить кэш шейдеров", NEON_PURPLE, TEXT_PRIMARY);
        Button clearCacheBtn = makeButton("Очистить кэш шейдеров", RED_HOT, TEXT_PRIMARY);

        scanCacheBtn.setOnClickListener(v -> {
            List<File> files = findShaderCaches();
            long bytes = 0;
            for (File f : files) bytes += f.length();
            cacheInfo.setText("Найдено файлов кэша: " + files.size()
                    + String.format(Locale.US, " (%.1f МБ)", bytes / (1024.0 * 1024.0)));
        });
        clearCacheBtn.setOnClickListener(v -> {
            List<File> files = findShaderCaches();
            int del = 0;
            for (File f : files) if (f.delete()) del++;
            cacheInfo.setText("✓ Удалено файлов кэша: " + del);
        });

        cacheCard.addView(scanCacheBtn);
        cacheCard.addView(clearCacheBtn);
        cacheCard.addView(cacheInfo);
        contentContainer.addView(cacheCard);
    }

    private void installModWithBackup(String zipPath, String gameDirPath, TextView status) {
        if (zipPath.isEmpty() || gameDirPath.isEmpty()) {
            status.setText("Укажи оба пути: к .zip архиву и к папке игры.");
            return;
        }
        status.setText("Установка мода...");
        new Thread(() -> {
            try {
                File zipFile = new File(zipPath);
                File gameDir = new File(gameDirPath);
                if (!zipFile.exists() || !gameDir.isDirectory()) {
                    runOnUiThread(() -> status.setText("Файл ZIP или папка игры не найдены."));
                    return;
                }
                File backupDir = new File(gameDir, ".emumpcg_backup");
                backupDir.mkdirs();
                int extracted = 0, backedUp = 0;
                try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
                    ZipEntry entry;
                    while ((entry = zis.getNextEntry()) != null) {
                        if (entry.isDirectory()) continue;
                        File dest = new File(gameDir, entry.getName());
                        if (!dest.getCanonicalPath().startsWith(gameDir.getCanonicalPath())) continue;
                        if (dest.exists()) {
                            File bk = new File(backupDir, entry.getName());
                            bk.getParentFile().mkdirs();
                            copyFile(dest, bk);
                            backedUp++;
                        }
                        dest.getParentFile().mkdirs();
                        try (FileOutputStream fos = new FileOutputStream(dest)) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                        }
                        extracted++;
                    }
                }
                final int ex = extracted, bk = backedUp;
                runOnUiThread(() -> status.setText("✓ Мод установлен! Файлов: " + ex + ", в бэкапе: " + bk));
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Ошибка установки: " + e.getMessage()));
            }
        }).start();
    }

    private void rollbackMod(String gameDirPath, TextView status) {
        if (gameDirPath.isEmpty()) {
            status.setText("Укажи папку игры для отката.");
            return;
        }
        new Thread(() -> {
            try {
                File gameDir = new File(gameDirPath);
                File backupDir = new File(gameDir, ".emumpcg_backup");
                if (!backupDir.exists()) {
                    runOnUiThread(() -> status.setText("Бэкап .emumpcg_backup не найден."));
                    return;
                }
                int restored = restoreDir(backupDir, backupDir, gameDir);
                runOnUiThread(() -> status.setText("✓ Откат выполнен! Восстановлено файлов: " + restored));
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Ошибка отката: " + e.getMessage()));
            }
        }).start();
    }

    private int restoreDir(File root, File cur, File destRoot) throws Exception {
        int c = 0;
        File[] list = cur.listFiles();
        if (list == null) return 0;
        for (File f : list) {
            if (f.isDirectory()) c += restoreDir(root, f, destRoot);
            else {
                String rel = root.toURI().relativize(f.toURI()).getPath();
                File target = new File(destRoot, rel);
                target.getParentFile().mkdirs();
                copyFile(f, target);
                c++;
            }
        }
        return c;
    }

    private List<File> findShaderCaches() {
        List<File> out = new ArrayList<>();
        File[] roots = {
                new File(Environment.getExternalStorageDirectory(), "EmuMPCG"),
                getExternalFilesDir(null),
                getCacheDir()
        };
        for (File r : roots) collectCacheFiles(r, 0, out);
        return out;
    }

    private void collectCacheFiles(File dir, int depth, List<File> out) {
        if (dir == null || !dir.exists() || !dir.isDirectory() || depth > 4) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) collectCacheFiles(f, depth + 1, out);
            else {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (n.endsWith(".dxvk-cache") || n.endsWith(".foz") || n.contains("shader_cache")) out.add(f);
            }
        }
    }

    // -----------------------------------------------------------------------
    // TAB 4: Crash Diagnostics + 1-Tap Backup + Auto-Updater
    // -----------------------------------------------------------------------
    private void renderSystemTab() {
        LinearLayout diagCard = makeCard(NEON_CYAN);
        diagCard.addView(makeTitle("Автодиагностика вылетов", NEON_CYAN));
        diagCard.addView(makeMuted("Ищет причины крашей в логах (VC++, DirectX, Vulkan, EMFILE, OOM, XAudio)."));
        TextView diagOut = makeBody("Нажми кнопку ниже для анализа.");
        Button diagBtn = makeButton("Проверить логи на ошибки", NEON_PURPLE, TEXT_PRIMARY);
        diagBtn.setOnClickListener(v -> runCrashDiagnostics(diagOut));
        diagCard.addView(diagBtn);
        diagCard.addView(diagOut);
        contentContainer.addView(diagCard);

        LinearLayout backupCard = makeCard(GREEN_OK);
        backupCard.addView(makeTitle("Бэкап папки EmuMPCG", GREEN_OK));
        backupCard.addView(makeMuted("Упаковывает конфиги, ярлыки, Fix-Packs и сейвы в ZIP в /EmuMPCG/Backups/."));
        TextView backupOut = makeMuted("");
        Button backupBtn = makeButton("Создать ZIP-бэкап", NEON_CYAN, BG_OLED);
        backupBtn.setOnClickListener(v -> runBackup(backupOut));
        backupCard.addView(backupBtn);
        backupCard.addView(backupOut);
        contentContainer.addView(backupCard);

        LinearLayout updCard = makeCard(NEON_PURPLE);
        updCard.addView(makeTitle("Обновления EmuMPCG (v2.5)", NEON_CYAN));
        updCard.addView(makeMuted("Проверяет свежий релиз на GitHub MysteriousWraith/EmuMPCG."));
        TextView updOut = makeBody("Текущая сборка: v2.5.0 (build " + CURRENT_VERSION_CODE + ")");
        Button updBtn = makeButton("Проверить обновления", NEON_PURPLE, TEXT_PRIMARY);
        updBtn.setOnClickListener(v -> checkUpdates(updOut, updCard));
        updCard.addView(updBtn);
        updCard.addView(updOut);
        contentContainer.addView(updCard);
    }

    private void runCrashDiagnostics(TextView out) {
        StringBuilder report = new StringBuilder();
        try {
            JSONArray rules = new JSONObject(readAsset("emumpcg_crash_rules.json")).getJSONArray("rules");
            File[] searchRoots = {
                    new File(Environment.getExternalStorageDirectory(), "EmuMPCG"),
                    getExternalFilesDir(null),
                    getCacheDir()
            };
            StringBuilder combinedLogs = new StringBuilder();
            int filesScanned = 0;
            for (File root : searchRoots) {
                if (root == null || !root.exists()) continue;
                File[] list = root.listFiles();
                if (list == null) continue;
                for (File f : list) {
                    if (f.isFile() && (f.getName().endsWith(".log") || f.getName().endsWith(".txt")) && f.length() < 2_000_000) {
                        filesScanned++;
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f)))) {
                            String line;
                            while ((line = br.readLine()) != null) combinedLogs.append(line).append('\n');
                        } catch (Exception ignored) {}
                    }
                }
            }
            String text = combinedLogs.toString();
            int matches = 0;
            for (int i = 0; i < rules.length(); i++) {
                JSONObject r = rules.getJSONObject(i);
                if (Pattern.compile(r.getString("pattern"), Pattern.CASE_INSENSITIVE).matcher(text).find()) {
                    matches++;
                    report.append("• Причина: ").append(r.getString("cause"))
                          .append("\n  Решение: ").append(r.getString("fix")).append("\n\n");
                }
            }
            if (filesScanned == 0) out.setText("Логи не найдены. Включи запись логов в настройках, запусти игру и повтори.");
            else if (matches == 0) out.setText("Проверено файлов: " + filesScanned + ". Критических ошибок не найдено.");
            else out.setText("Проверено файлов: " + filesScanned + "\n\n" + report.toString().trim());
        } catch (Exception e) {
            out.setText("Ошибка анализа: " + e.getMessage());
        }
    }

    private void runBackup(TextView out) {
        out.setText("Создание архива...");
        new Thread(() -> {
            try {
                File src = new File(Environment.getExternalStorageDirectory(), "EmuMPCG");
                if (!src.exists()) src = getExternalFilesDir(null);
                File backupDir = getStorageDir("Backups");
                String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
                File zipFile = new File(backupDir, "EmuMPCG_Backup_" + stamp + ".zip");
                int count;
                try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
                    count = zipDir(src, src, zos);
                }
                final int finalCount = count;
                runOnUiThread(() -> out.setText("✓ Бэкап готов (" + finalCount + " файлов): " + zipFile.getAbsolutePath()));
            } catch (Exception e) {
                runOnUiThread(() -> out.setText("Ошибка бэкапа: " + e.getMessage()));
            }
        }).start();
    }

    private int zipDir(File root, File cur, ZipOutputStream zos) throws Exception {
        if (cur == null || !cur.exists()) return 0;
        if (cur.getName().equals("Backups") || cur.getName().equals("Drivers") || cur.getName().equals("Redists")) return 0;
        int c = 0;
        File[] files = cur.listFiles();
        if (files == null) return 0;
        for (File f : files) {
            if (f.isDirectory()) c += zipDir(root, f, zos);
            else if (f.length() < 50_000_000) {
                String rel = root.toURI().relativize(f.toURI()).getPath();
                zos.putNextEntry(new ZipEntry(rel));
                try (FileInputStream fis = new FileInputStream(f)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = fis.read(buf)) > 0) zos.write(buf, 0, n);
                }
                zos.closeEntry();
                c++;
            }
        }
        return c;
    }

    private void checkUpdates(TextView out, LinearLayout card) {
        out.setText("Проверка GitHub Releases...");
        new Thread(() -> {
            try {
                JSONObject u = new JSONObject(httpGet("https://github.com/MysteriousWraith/EmuMPCG/releases/latest/download/update.json"));
                int remoteCode = u.optInt("versionCode", 0);
                String remoteName = u.optString("versionName", "unknown");
                String apkUrl = u.optString("apkUrl", "https://github.com/MysteriousWraith/EmuMPCG/releases/latest");
                String notes = u.optString("notes", "");
                runOnUiThread(() -> {
                    if (remoteCode > CURRENT_VERSION_CODE) {
                        out.setText("Доступна новая версия: " + remoteName + "\n" + notes);
                        Button open = makeButton("Скачать " + remoteName, GREEN_OK, BG_OLED);
                        open.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))));
                        card.addView(open);
                    } else {
                        out.setText("✓ Установлена актуальная версия (" + remoteName + ").");
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> out.setText("Не удалось проверить: " + e.getMessage()));
            }
        }).start();
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------
    private void downloadFile(String urlStr, String fileName, String subDir, Button btn) {
        btn.setEnabled(false);
        btn.setText("Скачивание " + fileName + "...");
        new Thread(() -> {
            try {
                File out = new File(getStorageDir(subDir), fileName);
                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestProperty("User-Agent", "EmuMPCG-Hub/2.5");
                conn.setInstanceFollowRedirects(true);
                try (InputStream in = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                }
                runOnUiThread(() -> {
                    btn.setEnabled(true);
                    btn.setText("✓ Сохранено: " + fileName);
                    Toast.makeText(this, "Сохранено в " + out.getAbsolutePath(), Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btn.setEnabled(true);
                    btn.setText("Ошибка — повторить");
                    Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void copyFile(File src, File dst) throws Exception {
        try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private File getStorageDir(String sub) {
        File dir = new File(Environment.getExternalStorageDirectory(), "EmuMPCG/" + sub);
        if (!dir.exists() && !dir.mkdirs()) {
            dir = new File(getExternalFilesDir(null), sub);
            dir.mkdirs();
        }
        return dir;
    }

    private String safeFileName(String s) {
        return s.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private float getBatteryTempC() {
        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return bat != null ? bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) / 10f : 30.0f;
    }

    private String getDeviceTelemetry(float tempC) {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        long freeGb = mi.availMem / (1024L * 1024L * 1024L);
        long totalGb = Math.max(1, mi.totalMem / (1024L * 1024L * 1024L));
        return Build.MODEL + " | RAM: " + freeGb + "/" + totalGb + " ГБ | " + String.format(Locale.US, "%.1f°C", tempC);
    }

    private String readAsset(String name) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(getAssets().open(name), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString();
    }

    private String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestProperty("User-Agent", "EmuMPCG-Hub/2.5");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(12000);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString();
    }

    private void copyToClipboard(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            Toast.makeText(this, "Скопировано в буфер обмена!", Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout makeCard(int borderColor) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(makeRounded(BG_CARD, borderColor, 1, 14));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView makeTitle(String text, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private TextView makeBody(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(13);
        tv.setPadding(0, dp(4), 0, dp(4));
        return tv;
    }

    private TextView makeMuted(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_MUTED);
        tv.setTextSize(12);
        tv.setPadding(0, dp(2), 0, dp(4));
        return tv;
    }

    private Button makeButton(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setGravity(Gravity.CENTER);
        styleButton(b, bg, fg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private Button makePillButton(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        b.setBackground(makeRounded(bg, bg, 0, 20));
        return b;
    }

    private void styleButton(Button b, int bg, int fg) {
        b.setTextColor(fg);
        b.setBackground(makeRounded(bg, NEON_CYAN, 1, 10));
    }

    private GradientDrawable makeRounded(int fill, int stroke, int strokeDp, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) gd.setStroke(dp(strokeDp), stroke);
        return gd;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
