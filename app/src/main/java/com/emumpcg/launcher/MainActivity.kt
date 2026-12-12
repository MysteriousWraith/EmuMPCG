package com.emumpcg.launcher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emumpcg.launcher.data.DeviceTelemetry
import com.emumpcg.launcher.data.LauncherStore
import com.emumpcg.launcher.ui.theme.*
import com.emumpcg.runtime.Box64Preset
import com.emumpcg.runtime.CpuAffinityPreset
import com.emumpcg.runtime.DriverCatalogFetcher
import com.emumpcg.runtime.GameEntry
import com.emumpcg.runtime.GameProfile
import com.emumpcg.runtime.GraphicsDriver
import com.emumpcg.runtime.PackageDownloader
import com.emumpcg.runtime.PackageType
import com.emumpcg.runtime.RuntimePackage
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = LauncherStore(applicationContext)

        setContent {
            EmuMpcgTheme {
                EmuLauncherApp(
                    store = store,
                    onLaunchGame = { game, profile ->
                        val intent = Intent(this, EmulationActivity::class.java).apply {
                            putExtra("game_id", game.id)
                            putExtra("game_title", game.title)
                            putExtra("game_exe", game.executablePath)
                            putExtra("profile_id", profile.id)
                        }
                        startActivity(intent)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmuLauncherApp(
    store: LauncherStore,
    onLaunchGame: (GameEntry, GameProfile) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var games by remember { mutableStateOf(store.loadGames()) }
    var profiles by remember { mutableStateOf(store.loadProfiles()) }
    var packages by remember { mutableStateOf(store.loadCatalogPackages()) }
    val telemetry = remember { store.readTelemetry() }

    var showAddGameDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<GameProfile?>(null) }
    var creatingProfile by remember { mutableStateOf(false) }

    var downloadStatus by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var activeDownloadId by remember { mutableStateOf<String?>(null) }
    var isRefreshingCatalog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = CyberBg,
        topBar = {
            GamingHeader(
                telemetry = telemetry,
                storageMb = store.containerManager.totalStorageMb()
            )
        },
        floatingActionButton = {
            when (selectedTab) {
                0 -> FloatingActionButton(
                    onClick = { showAddGameDialog = true },
                    containerColor = NeonCyan,
                    contentColor = Color(0xFF041C2C)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Добавить игру")
                }
                1 -> FloatingActionButton(
                    onClick = { creatingProfile = true },
                    containerColor = NeonPurple,
                    contentColor = Color.White
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Новый пресет")
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = CyberSurface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.List, contentDescription = null) },
                    label = { Text("Игры") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Пресеты") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Build, contentDescription = null) },
                    label = { Text("Драйверы") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> GamesTab(
                    games = games,
                    profiles = profiles,
                    onLaunch = onLaunchGame,
                    onDelete = { target ->
                        games = games.filterNot { it.id == target.id }
                        store.saveGames(games)
                    }
                )
                1 -> ProfilesTab(
                    profiles = profiles,
                    onEdit = { editingProfile = it },
                    onDelete = { target ->
                        if (profiles.size > 1) {
                            profiles = profiles.filterNot { it.id == target.id }
                            store.saveProfiles(profiles)
                        }
                    }
                )
                2 -> PackagesTab(
                    packages = packages,
                    activeDownloadId = activeDownloadId,
                    downloadProgress = downloadProgress,
                    downloadStatus = downloadStatus,
                    isRefreshing = isRefreshingCatalog,
                    onRefreshGitHub = {
                        isRefreshingCatalog = true
                        downloadStatus = "Загрузка свежих релизов Turnip / DXVK / VKD3D с GitHub..."
                        scope.launch {
                            val fetched = DriverCatalogFetcher.fetchLivePackages()
                            fetched.fold(
                                onSuccess = { list ->
                                    store.saveLiveCatalog(list)
                                    packages = store.loadCatalogPackages()
                                    downloadStatus = "Обновлено с GitHub: найдено ${list.size} драйверов и пакетов!"
                                },
                                onFailure = { err ->
                                    downloadStatus = "Ошибка GitHub API: ${err.message}"
                                }
                            )
                            isRefreshingCatalog = false
                        }
                    },
                    onDownload = { pkg, customUrl ->
                        val urlToUse = customUrl.ifBlank { pkg.downloadUrl }
                        activeDownloadId = pkg.id
                        downloadProgress = 0f
                        downloadStatus = "Запуск загрузки ${pkg.name}..."
                        scope.launch {
                            val res = PackageDownloader.downloadAndInstall(
                                urlString = urlToUse,
                                targetDir = store.containerManager.getPackageDir(pkg),
                                tmpDir = store.containerManager.tmpDir,
                                onProgress = { pct, msg ->
                                    downloadProgress = pct
                                    downloadStatus = msg
                                }
                            )
                            downloadStatus = res.fold(
                                onSuccess = { "Установлено: ${pkg.name}" },
                                onFailure = { "Ошибка: ${it.message ?: "не удалось скачать"}" }
                            )
                            activeDownloadId = null
                            packages = store.loadCatalogPackages()
                        }
                    },
                    onRemove = { pkg ->
                        store.containerManager.removePackage(pkg)
                        packages = store.loadCatalogPackages()
                        downloadStatus = "Удалено: ${pkg.name}"
                    }
                )
            }
        }
    }

    if (showAddGameDialog) {
        AddGameDialog(
            profiles = profiles,
            onDismiss = { showAddGameDialog = false },
            onAdd = { title, exePath, profileId ->
                val updated = games + GameEntry(
                    title = title,
                    executablePath = exePath,
                    profileId = profileId
                )
                games = updated
                store.saveGames(updated)
                showAddGameDialog = false
            }
        )
    }

    if (creatingProfile || editingProfile != null) {
        ProfileEditorDialog(
            initial = editingProfile ?: GameProfile(name = "Мой пресет FPS"),
            isNew = creatingProfile,
            onDismiss = {
                creatingProfile = false
                editingProfile = null
            },
            onSave = { saved ->
                profiles = if (creatingProfile) {
                    profiles + saved
                } else {
                    profiles.map { if (it.id == saved.id) saved else it }
                }
                store.saveProfiles(profiles)
                creatingProfile = false
                editingProfile = null
            }
        )
    }
}

@Composable
private fun GamingHeader(telemetry: DeviceTelemetry, storageMb: Long) {
    val gradient = Brush.horizontalGradient(listOf(Color(0xFF0E172A), Color(0xFF1A103C)))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(gradient)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "EmuMPCG",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
                Spacer(Modifier.width(8.dp))
                BadgeChip("v0.3", NeonPurple)
            }
            BadgeChip("${storageMb} МБ", NeonCyan)
        }
        Spacer(Modifier.height(6.dp))
        val ramStr = String.format(Locale.US, "%.1f / %.1f ГБ ОЗУ", telemetry.availRamGb, telemetry.totalRamGb)
        Text(
            text = "${telemetry.model} • ${telemetry.chip} • Свободно $ramStr",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF94A3B8)
        )
    }
}

@Composable
private fun BadgeChip(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
    }
}

@Composable
private fun GamesTab(
    games: List<GameEntry>,
    profiles: List<GameProfile>,
    onLaunch: (GameEntry, GameProfile) -> Unit,
    onDelete: (GameEntry) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(games, key = { it.id }) { game ->
            val profile = profiles.find { it.id == game.profileId } ?: profiles.first()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CyberCard)
                    .border(1.dp, CyberBorder, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(game.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                    IconButton(onClick = { onDelete(game) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Color(0xFF94A3B8))
                    }
                }
                Text(
                    game.executablePath,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF64748B)
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BadgeChip(profile.resolution, NeonCyan)
                    BadgeChip("${profile.fpsLimit} FPS", NeonGreen)
                    BadgeChip("BigBlock ${profile.bigBlock}", NeonPurple)
                }
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { onLaunch(game, profile) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color(0xFF041C2C)),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("ИГРАТЬ", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

@Composable
private fun ProfilesTab(
    profiles: List<GameProfile>,
    onEdit: (GameProfile) -> Unit,
    onDelete: (GameProfile) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(profiles, key = { it.id }) { profile ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CyberCard)
                    .border(1.dp, CyberBorder, RoundedCornerShape(14.dp))
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(profile.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                    Row {
                        IconButton(onClick = { onEdit(profile) }) {
                            Icon(Icons.Default.Edit, contentDescription = "Изменить", tint = NeonCyan)
                        }
                        if (profiles.size > 1) {
                            IconButton(onClick = { onDelete(profile) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Color(0xFF94A3B8))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("${profile.resolution} • ${profile.driver.label} • ${profile.fpsLimit} FPS", style = MaterialTheme.typography.bodySmall, color = NeonCyan)
                Text("Box64: ${profile.box64Preset.label} | BigBlock=${profile.bigBlock} | FastNaN=${if (profile.fastNan) "ON" else "OFF"}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
                Text("CPU: ${profile.cpuAffinity.label} | DXVK ${profile.dxvkVersion} | TU_DEBUG=${profile.tuDebug}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
            }
        }
    }
}

@Composable
private fun PackagesTab(
    packages: List<RuntimePackage>,
    activeDownloadId: String?,
    downloadProgress: Float,
    downloadStatus: String?,
    isRefreshing: Boolean,
    onRefreshGitHub: () -> Unit,
    onDownload: (RuntimePackage, String) -> Unit,
    onRemove: (RuntimePackage) -> Unit
) {
    var selectedFilter by remember { mutableStateOf<PackageType?>(null) }
    var customUrlPkg by remember { mutableStateOf<RuntimePackage?>(null) }

    val filtered = remember(packages, selectedFilter) {
        if (selectedFilter == null) packages else packages.filter { it.type == selectedFilter }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Каталог драйверов (${filtered.size})", fontWeight = FontWeight.Bold, color = Color.White)
            FilledTonalButton(
                onClick = onRefreshGitHub,
                enabled = !isRefreshing && activeDownloadId == null
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isRefreshing) "Загрузка..." else "Обновить с GitHub")
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedFilter == null,
                onClick = { selectedFilter = null },
                label = { Text("Все") }
            )
            PackageType.entries.forEach { type ->
                FilterChip(
                    selected = selectedFilter == type,
                    onClick = { selectedFilter = type },
                    label = { Text(type.label) }
                )
            }
        }

        if (downloadStatus != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CyberSurface)
                    .border(1.dp, NeonCyan.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .padding(12.dp)
            ) {
                Text(downloadStatus, style = MaterialTheme.typography.bodySmall, color = NeonCyan)
                if (activeDownloadId != null || isRefreshing) {
                    Spacer(Modifier.height(6.dp))
                    if (isRefreshing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(filtered, key = { it.id }) { pkg ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CyberCard)
                        .border(1.dp, if (pkg.installed) NeonGreen.copy(alpha = 0.5f) else CyberBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(pkg.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                        if (pkg.installed) {
                            Spacer(Modifier.width(8.dp))
                            BadgeChip("УСТАНОВЛЕН", NeonGreen)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${pkg.type.label} • v${pkg.version} • ~${pkg.sizeMb} МБ",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8)
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (pkg.installed) {
                            OutlinedButton(
                                onClick = { onRemove(pkg) },
                                enabled = activeDownloadId == null
                            ) {
                                Text("Удалить")
                            }
                        } else {
                            Button(
                                onClick = { onDownload(pkg, "") },
                                enabled = activeDownloadId == null
                            ) {
                                Text("Скачать")
                            }
                        }
                        TextButton(
                            onClick = { customUrlPkg = pkg },
                            enabled = activeDownloadId == null
                        ) {
                            Text("Своя ссылка")
                        }
                    }
                }
            }
        }
    }

    customUrlPkg?.let { pkg ->
        var urlText by remember { mutableStateOf(pkg.downloadUrl) }
        AlertDialog(
            onDismissRequest = { customUrlPkg = null },
            title = { Text("Ссылка для ${pkg.name}") },
            text = {
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    label = { Text("Прямой URL (.zip / .tar.gz)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    enabled = urlText.startsWith("http"),
                    onClick = {
                        onDownload(pkg, urlText.trim())
                        customUrlPkg = null
                    }
                ) {
                    Text("Загрузить")
                }
            },
            dismissButton = {
                TextButton(onClick = { customUrlPkg = null }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun AddGameDialog(
    profiles: List<GameProfile>,
    onDismiss: () -> Unit,
    onAdd: (String, String, String) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var exePath by remember { mutableStateOf("/sdcard/Download/Game/game.exe") }
    var selectedProfileIndex by remember { mutableIntStateOf(0) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            exePath = uri.toString()
            val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && idx >= 0) cursor.getString(idx) else null
            }
            if (!displayName.isNullOrBlank() && title.isBlank()) {
                title = displayName.substringBeforeLast(".")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Добавить ПК-игру") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Название игры") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = exePath,
                    onValueChange = { exePath = it },
                    label = { Text("Путь или URI к .exe") },
                    singleLine = true
                )
                FilledTonalButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Выбрать .exe в проводнике")
                }
                if (profiles.isNotEmpty()) {
                    val current = profiles[selectedProfileIndex.coerceIn(0, profiles.lastIndex)]
                    OutlinedButton(
                        onClick = { selectedProfileIndex = (selectedProfileIndex + 1) % profiles.size },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Пресет: ${current.name}")
                    }
                }
            }
        },
        confirmButton = {
            val profileId = profiles.getOrNull(selectedProfileIndex)?.id ?: "snapdragon_max_fps"
            Button(
                enabled = title.isNotBlank() && exePath.isNotBlank(),
                onClick = { onAdd(title.trim(), exePath.trim(), profileId) }
            ) {
                Text("Добавить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun ProfileEditorDialog(
    initial: GameProfile,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (GameProfile) -> Unit
) {
    val resolutions = listOf("800x600", "960x544", "1280x720", "1600x900")
    val tuOptions = listOf("noconform", "noconform,sysmem", "noconform,gmem")

    var name by remember { mutableStateOf(initial.name) }
    var resolution by remember { mutableStateOf(initial.resolution) }
    var driver by remember { mutableStateOf(initial.driver) }
    var box64 by remember { mutableStateOf(initial.box64Preset) }
    var bigBlock by remember { mutableIntStateOf(initial.bigBlock) }
    var fastNan by remember { mutableStateOf(initial.fastNan) }
    var fastRound by remember { mutableStateOf(initial.fastRound) }
    var esync by remember { mutableStateOf(initial.esync) }
    var cpuAffinity by remember { mutableStateOf(initial.cpuAffinity) }
    var tuDebug by remember { mutableStateOf(initial.tuDebug) }
    var dxvk by remember { mutableStateOf(initial.dxvkVersion) }
    var fps by remember { mutableFloatStateOf(initial.fpsLimit.toFloat()) }
    var showHud by remember { mutableStateOf(initial.showHud) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Новый пресет" else "Настройка пресета") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, singleLine = true)
                OutlinedButton(
                    onClick = { resolution = resolutions[(resolutions.indexOf(resolution) + 1) % resolutions.size] },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Разрешение: $resolution") }
                OutlinedButton(
                    onClick = {
                        val v = GraphicsDriver.entries
                        driver = v[(v.indexOf(driver) + 1) % v.size]
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Драйвер: ${driver.label}") }
                OutlinedButton(
                    onClick = {
                        val v = Box64Preset.entries
                        box64 = v[(v.indexOf(box64) + 1) % v.size]
                        bigBlock = box64.defaultBigBlock
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Box64: ${box64.label}") }
                OutlinedButton(
                    onClick = { bigBlock = (bigBlock + 1) % 4 },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Box64 BigBlock: $bigBlock (выше = быстрее)") }
                OutlinedButton(
                    onClick = {
                        val v = CpuAffinityPreset.entries
                        cpuAffinity = v[(v.indexOf(cpuAffinity) + 1) % v.size]
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("CPU: ${cpuAffinity.label}") }
                OutlinedButton(
                    onClick = { tuDebug = tuOptions[(tuOptions.indexOf(tuDebug).coerceAtLeast(0) + 1) % tuOptions.size] },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("TU_DEBUG: $tuDebug") }
                OutlinedTextField(value = dxvk, onValueChange = { dxvk = it }, label = { Text("Версия DXVK") }, singleLine = true)
                Text("Лимит FPS: ${fps.roundToInt()}", style = MaterialTheme.typography.labelMedium)
                Slider(value = fps, onValueChange = { fps = it }, valueRange = 30f..120f, steps = 8)

                ToggleRow("FastNaN (ускорение Box64)", fastNan) { fastNan = it }
                ToggleRow("FastRound (ускорение Box64)", fastRound) { fastRound = it }
                ToggleRow("WINEESYNC (производительность)", esync) { esync = it }
                ToggleRow("DXVK FPS HUD", showHud) { showHud = it }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(),
                            resolution = resolution,
                            driver = driver,
                            box64Preset = box64,
                            bigBlock = bigBlock,
                            fastNan = fastNan,
                            fastRound = fastRound,
                            esync = esync,
                            cpuAffinity = cpuAffinity,
                            tuDebug = tuDebug,
                            dxvkVersion = dxvk.trim(),
                            fpsLimit = fps.roundToInt(),
                            showHud = showHud
                        )
                    )
                }
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
