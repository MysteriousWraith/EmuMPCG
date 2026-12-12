package com.emumpcg.launcher

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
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
import java.io.File
import java.util.Locale
import java.util.UUID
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
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var games by remember { mutableStateOf(store.loadGames()) }
    var profiles by remember { mutableStateOf(store.loadProfiles()) }
    var packages by remember { mutableStateOf(store.loadCatalogPackages()) }
    val telemetry = remember { store.readTelemetry() }

    var showGameDialog by remember { mutableStateOf(false) }
    var editingGame by remember { mutableStateOf<GameEntry?>(null) }
    var editingProfile by remember { mutableStateOf<GameProfile?>(null) }
    var creatingProfile by remember { mutableStateOf(false) }

    var downloadStatus by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var activeDownloadId by remember { mutableStateOf<String?>(null) }
    var isRefreshingCatalog by remember { mutableStateOf(false) }
    var containerRefreshTick by remember { mutableIntStateOf(0) }
    var scriptPreviewText by remember { mutableStateOf<String?>(null) }
    var profileStatusMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val exportProfilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(store.exportProfilesJson(profiles).toByteArray())
                }
                profileStatusMsg = "Пресеты экспортированы (${profiles.size} шт.)"
            }.onFailure { profileStatusMsg = "Ошибка экспорта: ${it.message}" }
        }
    }

    val importProfilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val imported = store.importProfilesJson(raw).getOrThrow()
                if (imported.isNotEmpty()) {
                    profiles = (profiles + imported).distinctBy { it.id }
                    store.saveProfiles(profiles)
                    profileStatusMsg = "Импортировано пресетов: ${imported.size}"
                }
            }.onFailure { profileStatusMsg = "Ошибка импорта: ${it.message}" }
        }
    }

    val localPackageImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val fileName = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) c.getString(idx) else "local_driver.zip"
            } ?: "local_driver.zip"
            val lower = fileName.lowercase()
            val guessedType = when {
                "dxvk" in lower || "sarek" in lower -> PackageType.DXVK
                "vkd3d" in lower -> PackageType.VKD3D
                "box64" in lower || "fex" in lower -> PackageType.TRANSLATOR
                "wine" in lower || "proton" in lower -> PackageType.WINE
                else -> PackageType.DRIVER
            }
            val importedPkg = RuntimePackage(
                id = "local_${fileName.hashCode()}",
                name = fileName.substringBeforeLast("."),
                version = "local",
                author = "Локальный",
                type = guessedType,
                downloadUrl = "local://$fileName",
                sizeMb = 1
            )
            activeDownloadId = importedPkg.id
            downloadProgress = 0.2f
            downloadStatus = "Импорт $fileName..."
            scope.launch {
                val stream = context.contentResolver.openInputStream(uri)
                if (stream != null) {
                    val res = PackageDownloader.importLocalStream(
                        inputStream = stream,
                        fileName = fileName,
                        targetDir = store.containerManager.getPackageDir(importedPkg),
                        tmpDir = store.containerManager.tmpDir,
                        onProgress = { pct, msg ->
                            downloadProgress = pct
                            downloadStatus = msg
                        }
                    )
                    res.fold(
                        onSuccess = { meta ->
                            val updatedLive = (packages.filterNot { it.id == importedPkg.id }) + importedPkg.copy(installed = true, installedMeta = meta)
                            store.saveLiveCatalog(updatedLive)
                            packages = store.loadCatalogPackages()
                            downloadStatus = "Импортирован: $fileName ($meta)"
                        },
                        onFailure = { err -> downloadStatus = "Ошибка импорта: ${err.message}" }
                    )
                }
                activeDownloadId = null
            }
        }
    }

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
                    onClick = { editingGame = null; showGameDialog = true },
                    containerColor = NeonCyan,
                    contentColor = Color(0xFF041C2C)
                ) { Icon(Icons.Default.Add, contentDescription = "Добавить игру") }
                1 -> FloatingActionButton(
                    onClick = { creatingProfile = true },
                    containerColor = NeonPurple,
                    contentColor = Color.White
                ) { Icon(Icons.Default.Add, contentDescription = "Новый пресет") }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = CyberSurface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.List, contentDescription = null) },
                    label = { Text("Игры", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Пресеты", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Build, contentDescription = null) },
                    label = { Text("Драйверы", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3; containerRefreshTick++ },
                    icon = { Icon(Icons.Default.Info, contentDescription = null) },
                    label = { Text("Диск C:", fontSize = 11.sp) }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> GamesTab(
                    games = games,
                    profiles = profiles,
                    installedPackages = packages.filter { it.installed },
                    onLaunch = onLaunchGame,
                    onEdit = { editingGame = it; showGameDialog = true },
                    onDelete = { target ->
                        games = games.filterNot { it.id == target.id }
                        store.saveGames(games)
                    }
                )
                1 -> ProfilesTab(
                    profiles = profiles,
                    installedPackages = packages.filter { it.installed },
                    statusMsg = profileStatusMsg,
                    onExport = { exportProfilesLauncher.launch("emumpcg_profiles.json") },
                    onImport = { importProfilesLauncher.launch(arrayOf("application/json", "*/*")) },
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
                        downloadStatus = "Опрос 7 репозиториев (Mr. Purple, StevenMXZ, K11MCH1, Weab-chan, WCP Hub, DXVK, VKD3D)..."
                        scope.launch {
                            val fetched = DriverCatalogFetcher.fetchLivePackages()
                            fetched.fold(
                                onSuccess = { list ->
                                    store.saveLiveCatalog(list)
                                    packages = store.loadCatalogPackages()
                                    downloadStatus = "Обновлено с GitHub: ${list.size} драйверов и WCP-пакетов!"
                                },
                                onFailure = { err -> downloadStatus = "GitHub API: ${err.message}" }
                            )
                            isRefreshingCatalog = false
                        }
                    },
                    onImportLocal = { localPackageImporter.launch(arrayOf("*/*")) },
                    onDownload = { pkg, customUrl ->
                        val urlToUse = customUrl.ifBlank { pkg.downloadUrl }
                        activeDownloadId = pkg.id
                        downloadProgress = 0f
                        downloadStatus = "Скачивание ${pkg.name}..."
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
                                onSuccess = { meta -> "Установлено: ${pkg.name} ($meta)" },
                                onFailure = { err -> "Ошибка: ${err.message ?: "не удалось скачать"}" }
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
                3 -> ContainersTab(
                    games = games,
                    profiles = profiles,
                    store = store,
                    refreshTick = containerRefreshTick,
                    onDeployDlls = { game, profile ->
                        val count = store.containerManager.deployDllsToContainer(game.id, profile)
                        containerRefreshTick++
                        scriptPreviewText = "Внедрено DLL в drive_c/windows/ для «${game.title}»: $count шт.\n(Если 0 — выбери установленный DXVK/VKD3D в пресете игры.)"
                    },
                    onViewScript = { game, profile ->
                        val env = com.emumpcg.runtime.EnvBuilder.buildEnvironment(game, profile, store.containerManager)
                        val file = store.containerManager.writeLaunchScript(game, profile, env)
                        containerRefreshTick++
                        scriptPreviewText = file.readText()
                    },
                    onReset = { game ->
                        store.containerManager.resetContainer(game.id)
                        containerRefreshTick++
                    },
                    onOpenTermuxX11 = {
                        val launchIntent = context.packageManager.getLaunchIntentForPackage("com.termux.x11")
                        if (launchIntent != null) {
                            context.startActivity(launchIntent)
                        } else {
                            scriptPreviewText = "Приложение Termux:X11 (com.termux.x11) не найдено на телефоне.\nУстанови Termux:X11 с GitHub, чтобы выводить окно Wine напрямую."
                        }
                    }
                )
            }
        }
    }

    scriptPreviewText?.let { text ->
        AlertDialog(
            onDismissRequest = { scriptPreviewText = null },
            title = { Text("Контейнер / launch.sh") },
            text = {
                Box(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = NeonCyan)
                }
            },
            confirmButton = {
                Button(onClick = { scriptPreviewText = null }) { Text("Закрыть") }
            }
        )
    }

    if (showGameDialog) {
        GameEditorDialog(
            initial = editingGame,
            profiles = profiles,
            store = store,
            onDismiss = { showGameDialog = false; editingGame = null },
            onSave = { saved ->
                games = if (editingGame == null) {
                    games + saved
                } else {
                    games.map { if (it.id == saved.id) saved else it }
                }
                store.saveGames(games)
                showGameDialog = false
                editingGame = null
            }
        )
    }

    if (creatingProfile || editingProfile != null) {
        ProfileEditorDialog(
            initial = editingProfile ?: GameProfile(name = "Мой пресет FPS"),
            installedPackages = packages.filter { it.installed },
            isNew = creatingProfile,
            onDismiss = { creatingProfile = false; editingProfile = null },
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
    val gradient = Brush.horizontalGradient(listOf(Color(0xFF0E172A), Color(0xFF1F1147)))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(gradient)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("EmuMPCG", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                Spacer(Modifier.width(8.dp))
                BadgeChip("v0.5", NeonPurple)
            }
            BadgeChip("${storageMb} МБ", NeonCyan)
        }
        Spacer(Modifier.height(5.dp))
        Text(telemetry.gpuInfo, style = MaterialTheme.typography.labelSmall, color = NeonCyan, fontWeight = FontWeight.SemiBold)
        val ramStr = String.format(Locale.US, "%.1f / %.1f ГБ ОЗУ", telemetry.availRamGb, telemetry.totalRamGb)
        Text("${telemetry.model} • ${telemetry.cpuInfo} • $ramStr", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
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
    installedPackages: List<RuntimePackage>,
    onLaunch: (GameEntry, GameProfile) -> Unit,
    onEdit: (GameEntry) -> Unit,
    onDelete: (GameEntry) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(games, key = { it.id }) { game ->
            val profile = profiles.find { it.id == game.profileId } ?: profiles.first()
            val turnipName = installedPackages.find { it.id == profile.selectedTurnipId }?.name
            val coverBitmap = remember(game.coverPath) {
                if (game.coverPath.isNotBlank() && File(game.coverPath).exists()) {
                    BitmapFactory.decodeFile(game.coverPath)?.asImageBitmap()
                } else null
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CyberCard)
                    .border(1.dp, CyberBorder, RoundedCornerShape(16.dp))
            ) {
                if (coverBitmap != null) {
                    Box(modifier = Modifier.fillMaxWidth().height(124.dp)) {
                        Image(
                            bitmap = coverBitmap,
                            contentDescription = game.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Brush.verticalGradient(listOf(Color.Transparent, CyberCard)))
                        )
                    }
                }
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(game.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                        Row {
                            IconButton(onClick = { onEdit(game) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Изменить", tint = NeonCyan)
                            }
                            IconButton(onClick = { onDelete(game) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Color(0xFF94A3B8))
                            }
                        }
                    }
                    Text(game.executablePath, style = MaterialTheme.typography.bodySmall, color = Color(0xFF64748B))
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BadgeChip(profile.resolution, NeonCyan)
                        BadgeChip("${profile.fpsLimit} FPS", NeonGreen)
                        BadgeChip("BigBlock ${profile.bigBlock}", NeonPurple)
                        if (turnipName != null) BadgeChip(turnipName.take(22), NeonAmber)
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
}

@Composable
private fun ProfilesTab(
    profiles: List<GameProfile>,
    installedPackages: List<RuntimePackage>,
    statusMsg: String?,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onEdit: (GameProfile) -> Unit,
    onDelete: (GameProfile) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f)) {
                Text("Экспорт JSON", fontSize = 12.sp)
            }
            OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f)) {
                Text("Импорт JSON", fontSize = 12.sp)
            }
        }
        if (statusMsg != null) {
            Text(
                statusMsg,
                color = NeonGreen,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(profiles, key = { it.id }) { profile ->
                val turnipPkg = installedPackages.find { it.id == profile.selectedTurnipId }
                val dxvkPkg = installedPackages.find { it.id == profile.selectedDxvkId }
                val vkd3dPkg = installedPackages.find { it.id == profile.selectedVkd3dId }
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
                        Text(profile.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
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
                    Text("${profile.resolution} • ${profile.fpsLimit} FPS • ${profile.cpuAffinity.label}", style = MaterialTheme.typography.bodySmall, color = NeonCyan)
                    Text("GPU: ${turnipPkg?.name ?: profile.driver.label}", style = MaterialTheme.typography.bodySmall, color = NeonAmber)
                    Text("DXVK: ${dxvkPkg?.name ?: profile.dxvkVersion} | VKD3D: ${vkd3dPkg?.name ?: "Нет"}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
                }
            }
        }
    }
}

@Composable
private fun ContainersTab(
    games: List<GameEntry>,
    profiles: List<GameProfile>,
    store: LauncherStore,
    refreshTick: Int,
    onDeployDlls: (GameEntry, GameProfile) -> Unit,
    onViewScript: (GameEntry, GameProfile) -> Unit,
    onReset: (GameEntry) -> Unit,
    onOpenTermuxX11: () -> Unit
) {
    val wineBin = remember(refreshTick) { store.containerManager.findInstalledWineBinary() }
    val transBin = remember(refreshTick) { store.containerManager.findInstalledTranslatorBinary() }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CyberSurface)
                    .border(1.dp, NeonPurple.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Text("Статус нативного рантайма", fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(4.dp))
                Text("Wine / Proton: ${wineBin?.let { File(it).name } ?: "не установлен"}", fontSize = 12.sp, color = if (wineBin != null) NeonGreen else NeonAmber)
                Text("Box64 / FEX: ${transBin?.let { File(it).name } ?: "не установлен"}", fontSize = 12.sp, color = if (transBin != null) NeonGreen else NeonAmber)
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(onClick = onOpenTermuxX11, modifier = Modifier.fillMaxWidth()) {
                    Text("Открыть Termux:X11 (вывод экрана)")
                }
            }
        }

        items(games, key = { "${it.id}_$refreshTick" }) { game ->
            val profile = profiles.find { it.id == game.profileId } ?: profiles.first()
            val summary = remember(game.id, refreshTick) { store.containerManager.inspectContainer(game.id) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CyberCard)
                    .border(1.dp, CyberBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Text(game.title, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Диск C: ${summary.sizeMb} МБ • system32: ${summary.system32DllCount} DLL • syswow64: ${summary.syswow64DllCount} DLL",
                    fontSize = 12.sp,
                    color = NeonCyan
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onDeployDlls(game, profile) }, modifier = Modifier.weight(1f)) {
                        Text("Внедрить DLL", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = { onViewScript(game, profile) }) {
                        Text("launch.sh", fontSize = 11.sp)
                    }
                    IconButton(onClick = { onReset(game) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Очистить диск C:", tint = Color(0xFFEF4444))
                    }
                }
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
    onImportLocal: () -> Unit,
    onDownload: (RuntimePackage, String) -> Unit,
    onRemove: (RuntimePackage) -> Unit
) {
    var selectedFilter by remember { mutableStateOf<PackageType?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var customUrlPkg by remember { mutableStateOf<RuntimePackage?>(null) }

    val filtered = remember(packages, selectedFilter, searchQuery) {
        packages.filter { pkg ->
            val matchType = selectedFilter == null || pkg.type == selectedFilter
            val matchQuery = searchQuery.isBlank() ||
                pkg.name.contains(searchQuery, ignoreCase = true) ||
                pkg.author.contains(searchQuery, ignoreCase = true)
            matchType && matchQuery
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onRefreshGitHub,
                enabled = !isRefreshing && activeDownloadId == null,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isRefreshing) "Обновление..." else "GitHub (7 репо)", fontSize = 12.sp)
            }
            OutlinedButton(onClick = onImportLocal, enabled = activeDownloadId == null) {
                Text("Импорт .zip/.wcp", fontSize = 12.sp)
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Поиск (Purple, StevenMXZ, DXVK, Sarek, FEX...)", fontSize = 13.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = selectedFilter == null, onClick = { selectedFilter = null }, label = { Text("Все (${packages.size})") })
            PackageType.entries.forEach { type ->
                FilterChip(selected = selectedFilter == type, onClick = { selectedFilter = type }, label = { Text(type.label) })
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
                    if (isRefreshing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(filtered, key = { it.id }) { pkg ->
                val authorColor = when (pkg.author) {
                    "Mr. Purple" -> NeonPurple
                    "StevenMXZ", "K11MCH1" -> NeonCyan
                    "WCP Hub" -> NeonAmber
                    else -> NeonGreen
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CyberCard)
                        .border(1.dp, if (pkg.installed) NeonGreen.copy(alpha = 0.55f) else CyberBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BadgeChip(pkg.author, authorColor)
                        if (pkg.installed) BadgeChip("УСТАНОВЛЕН", NeonGreen)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(pkg.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("${pkg.type.label} • v${pkg.version} • ~${pkg.sizeMb} МБ", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
                    if (pkg.installed && pkg.installedMeta.isNotBlank()) {
                        Text(pkg.installedMeta, style = MaterialTheme.typography.labelSmall, color = NeonGreen)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (pkg.installed) {
                            OutlinedButton(onClick = { onRemove(pkg) }, enabled = activeDownloadId == null) { Text("Удалить") }
                        } else {
                            Button(onClick = { onDownload(pkg, "") }, enabled = activeDownloadId == null) { Text("Скачать") }
                        }
                        TextButton(onClick = { customUrlPkg = pkg }, enabled = activeDownloadId == null) { Text("Своя ссылка") }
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
                OutlinedTextField(value = urlText, onValueChange = { urlText = it }, label = { Text("Прямой URL (.zip / .tar.gz / .wcp)") }, singleLine = true)
            },
            confirmButton = {
                Button(enabled = urlText.startsWith("http"), onClick = { onDownload(pkg, urlText.trim()); customUrlPkg = null }) { Text("Загрузить") }
            },
            dismissButton = { TextButton(onClick = { customUrlPkg = null }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun GameEditorDialog(
    initial: GameEntry?,
    profiles: List<GameProfile>,
    store: LauncherStore,
    onDismiss: () -> Unit,
    onSave: (GameEntry) -> Unit
) {
    val context = LocalContext.current
    val tempId = remember { initial?.id ?: UUID.randomUUID().toString() }
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var exePath by remember { mutableStateOf(initial?.executablePath ?: "/sdcard/Download/Game/game.exe") }
    var coverPath by remember { mutableStateOf(initial?.coverPath ?: "") }
    var selectedProfileIndex by remember {
        mutableIntStateOf(profiles.indexOfFirst { it.id == initial?.profileId }.coerceAtLeast(0))
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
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

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            store.copyCoverImage(uri, tempId)?.let { coverPath = it }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Добавить ПК-игру" else "Настройка игры") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Название игры") }, singleLine = true)
                OutlinedTextField(value = exePath, onValueChange = { exePath = it }, label = { Text("Путь или URI к .exe") }, singleLine = true)
                FilledTonalButton(onClick = { filePicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Выбрать .exe в проводнике")
                }
                OutlinedButton(onClick = { coverPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (coverPath.isNotBlank()) "Обложка выбрана (сменить)" else "Выбрать обложку из галереи")
                }
                if (profiles.isNotEmpty()) {
                    val current = profiles[selectedProfileIndex.coerceIn(0, profiles.lastIndex)]
                    OutlinedButton(
                        onClick = { selectedProfileIndex = (selectedProfileIndex + 1) % profiles.size },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Пресет: ${current.name}") }
                }
            }
        },
        confirmButton = {
            val profileId = profiles.getOrNull(selectedProfileIndex)?.id ?: "snapdragon_max_fps"
            Button(
                enabled = title.isNotBlank() && exePath.isNotBlank(),
                onClick = {
                    val entry = initial?.copy(
                        title = title.trim(),
                        executablePath = exePath.trim(),
                        profileId = profileId,
                        coverPath = coverPath
                    ) ?: GameEntry(
                        id = tempId,
                        title = title.trim(),
                        executablePath = exePath.trim(),
                        profileId = profileId,
                        coverPath = coverPath
                    )
                    onSave(entry)
                }
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun ProfileEditorDialog(
    initial: GameProfile,
    installedPackages: List<RuntimePackage>,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (GameProfile) -> Unit
) {
    val resolutions = listOf("800x600", "960x544", "1280x720", "1600x900")
    val tuOptions = listOf("noconform", "noconform,sysmem", "noconform,gmem")
    val installedDrivers = listOf<RuntimePackage?>(null) + installedPackages.filter { it.type == PackageType.DRIVER }
    val installedDxvks = listOf<RuntimePackage?>(null) + installedPackages.filter { it.type == PackageType.DXVK }
    val installedVkd3ds = listOf<RuntimePackage?>(null) + installedPackages.filter { it.type == PackageType.VKD3D }

    var name by remember { mutableStateOf(initial.name) }
    var resolution by remember { mutableStateOf(initial.resolution) }
    var driver by remember { mutableStateOf(initial.driver) }
    var selectedTurnipId by remember { mutableStateOf(initial.selectedTurnipId) }
    var selectedDxvkId by remember { mutableStateOf(initial.selectedDxvkId) }
    var selectedVkd3dId by remember { mutableStateOf(initial.selectedVkd3dId) }
    var box64 by remember { mutableStateOf(initial.box64Preset) }
    var bigBlock by remember { mutableIntStateOf(initial.bigBlock) }
    var fastNan by remember { mutableStateOf(initial.fastNan) }
    var fastRound by remember { mutableStateOf(initial.fastRound) }
    var esync by remember { mutableStateOf(initial.esync) }
    var cpuAffinity by remember { mutableStateOf(initial.cpuAffinity) }
    var tuDebug by remember { mutableStateOf(initial.tuDebug) }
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

                val currentTurnip = installedDrivers.find { it?.id == selectedTurnipId }
                OutlinedButton(
                    onClick = {
                        val idx = (installedDrivers.indexOf(currentTurnip) + 1) % installedDrivers.size
                        selectedTurnipId = installedDrivers[idx]?.id ?: ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Turnip: ${currentTurnip?.name?.take(24) ?: "Системный"}") }

                val currentDxvk = installedDxvks.find { it?.id == selectedDxvkId }
                OutlinedButton(
                    onClick = {
                        val idx = (installedDxvks.indexOf(currentDxvk) + 1) % installedDxvks.size
                        selectedDxvkId = installedDxvks[idx]?.id ?: ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("DXVK: ${currentDxvk?.name?.take(24) ?: "По умолчанию"}") }

                val currentVkd3d = installedVkd3ds.find { it?.id == selectedVkd3dId }
                OutlinedButton(
                    onClick = {
                        val idx = (installedVkd3ds.indexOf(currentVkd3d) + 1) % installedVkd3ds.size
                        selectedVkd3dId = installedVkd3ds[idx]?.id ?: ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("VKD3D (DX12): ${currentVkd3d?.name?.take(20) ?: "Не выбран"}") }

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
                ) { Text("Box64 BigBlock: $bigBlock") }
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

                Text("Лимит FPS: ${fps.roundToInt()}", style = MaterialTheme.typography.labelMedium)
                Slider(value = fps, onValueChange = { fps = it }, valueRange = 30f..120f, steps = 8)

                ToggleRow("FastNaN (Box64)", fastNan) { fastNan = it }
                ToggleRow("FastRound (Box64)", fastRound) { fastRound = it }
                ToggleRow("WINEESYNC", esync) { esync = it }
                ToggleRow("HUD счётчик FPS", showHud) { showHud = it }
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
                            selectedTurnipId = selectedTurnipId,
                            selectedDxvkId = selectedDxvkId,
                            selectedVkd3dId = selectedVkd3dId,
                            box64Preset = box64,
                            bigBlock = bigBlock,
                            fastNan = fastNan,
                            fastRound = fastRound,
                            esync = esync,
                            cpuAffinity = cpuAffinity,
                            tuDebug = tuDebug,
                            fpsLimit = fps.roundToInt(),
                            showHud = showHud
                        )
                    )
                }
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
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
