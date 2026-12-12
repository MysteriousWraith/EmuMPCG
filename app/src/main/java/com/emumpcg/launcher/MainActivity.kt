package com.emumpcg.launcher

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.clickable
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
import com.emumpcg.runtime.ContainerManager
import com.emumpcg.runtime.CpuAffinityPreset
import com.emumpcg.runtime.DriverCatalogFetcher
import com.emumpcg.runtime.EnvBuilder
import com.emumpcg.runtime.GameEntry
import com.emumpcg.runtime.GameProfile
import com.emumpcg.runtime.GraphicsDriver
import com.emumpcg.runtime.PackageDownloader
import com.emumpcg.runtime.PackageType
import com.emumpcg.runtime.RuntimePackage
import com.emumpcg.x11.NativeCoreBridge
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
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

private fun cleanDisplayPath(raw: String): String {
    if (!raw.startsWith("content://")) return raw
    val decoded = Uri.decode(raw)
    val afterColon = decoded.substringAfterLast(":")
    return if (afterColon.isNotBlank() && afterColon != decoded) {
        "Файл: $afterColon"
    } else {
        decoded.substringAfterLast("/")
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmuLauncherApp(
    store: LauncherStore,
    onLaunchGame: (GameEntry, GameProfile) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var games by remember { mutableStateOf(store.loadGames()) }
    var profiles by remember { mutableStateOf(store.loadProfiles()) }
    var packages by remember { mutableStateOf(store.loadCatalogPackages()) }
    var telemetry by remember { mutableStateOf(store.readTelemetry()) }
    var storageMb by remember { mutableLongStateOf(store.containerManager.totalStorageMb()) }

    var showAddGameDialog by remember { mutableStateOf(false) }
    var editingGame by remember { mutableStateOf<GameEntry?>(null) }
    var editingProfile by remember { mutableStateOf<GameProfile?>(null) }
    var customUrlPkg by remember { mutableStateOf<RuntimePackage?>(null) }
    var infoDialogTitle by remember { mutableStateOf<String?>(null) }
    var infoDialogBody by remember { mutableStateOf<String?>(null) }
    var explorerGame by remember { mutableStateOf<GameEntry?>(null) }

    var activeDownloadId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadStatus by remember { mutableStateOf("") }
    var isRefreshingCatalog by remember { mutableStateOf(false) }
    var catalogBanner by remember { mutableStateOf<String?>(null) }

    var driverFilter by remember { mutableStateOf<PackageType?>(null) }
    var driverSearch by remember { mutableStateOf("") }
    var containerRefreshTick by remember { mutableIntStateOf(0) }

    var pendingExePath by remember { mutableStateOf("") }
    var pendingExeTitle by remember { mutableStateOf("") }
    var pendingExeDisplayPath by remember { mutableStateOf("") }
    var pendingCoverGameId by remember { mutableStateOf<String?>(null) }

    val exePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val fileName = resolveFileName(context, uri)
            pendingExePath = uri.toString()
            pendingExeDisplayPath = "Файл: $fileName"
            pendingExeTitle = fileName.substringBeforeLast(".")
            showAddGameDialog = true
        }
    }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val gid = pendingCoverGameId
        if (uri != null && gid != null) {
            val savedPath = store.copyCoverImage(uri, gid)
            if (savedPath != null) {
                games = games.map { if (it.id == gid) it.copy(coverPath = savedPath) else it }
                store.saveGames(games)
            }
        }
        pendingCoverGameId = null
    }

    val localPkgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null && activeDownloadId == null) {
            val fileName = resolveFileName(context, uri)
            val lower = fileName.lowercase()
            val guessedType = when {
                "vkd3d" in lower -> PackageType.VKD3D
                "dxvk" in lower || "sarek" in lower -> PackageType.DXVK
                "box64" in lower || "fex" in lower -> PackageType.TRANSLATOR
                "wine" in lower || "proton" in lower -> PackageType.WINE
                else -> PackageType.DRIVER
            }
            val importedPkg = RuntimePackage(
                id = "local_${System.currentTimeMillis()}",
                name = fileName.substringBeforeLast("."),
                version = "Local",
                author = "Локальный файл",
                type = guessedType,
                downloadUrl = uri.toString(),
                sizeMb = 1
            )
            activeDownloadId = importedPkg.id
            downloadProgress = 0.1f
            downloadStatus = "Импорт $fileName..."
            scope.launch {
                val stream = context.contentResolver.openInputStream(uri)
                if (stream == null) {
                    catalogBanner = "Не удалось открыть файл $fileName"
                } else {
                    val res = PackageDownloader.importLocalStream(
                        inputStream = stream,
                        fileName = fileName,
                        targetDir = store.containerManager.getPackageDir(importedPkg),
                        tmpDir = store.containerManager.tmpDir
                    ) { p, msg ->
                        downloadProgress = p
                        downloadStatus = msg
                    }
                    res.onSuccess { meta ->
                        val updated = listOf(importedPkg.copy(installed = true, installedMeta = meta)) + packages
                        store.saveLiveCatalog(updated)
                        packages = store.loadCatalogPackages()
                        storageMb = store.containerManager.totalStorageMb()
                        catalogBanner = "Импортировано: ${importedPkg.name} ($meta)"
                    }.onFailure { err ->
                        catalogBanner = "Ошибка импорта: ${err.message}"
                    }
                }
                activeDownloadId = null
            }
        }
    }

    val exportProfilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(store.exportProfilesJson(profiles).toByteArray())
                }
                catalogBanner = "Пресеты экспортированы в JSON (${profiles.size} шт.)"
            }.onFailure { catalogBanner = "Ошибка экспорта: ${it.message}" }
        }
    }

    val importProfilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                store.importProfilesJson(raw).onSuccess { imported ->
                    if (imported.isNotEmpty()) {
                        profiles = (profiles + imported).distinctBy { it.id }
                        store.saveProfiles(profiles)
                        catalogBanner = "Импортировано пресетов: ${imported.size}"
                    }
                }.onFailure { catalogBanner = "Ошибка JSON: ${it.message}" }
            }
        }
    }

    Scaffold(
        containerColor = DeepObsidian,
        topBar = { EmuTopTelemetryBar(telemetry = telemetry, storageMb = storageMb) },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = { exePicker.launch(arrayOf("*/*")) },
                    containerColor = NeonCyan,
                    contentColor = DeepObsidian
                ) { Icon(Icons.Default.Add, contentDescription = "Добавить игру") }
            } else if (selectedTab == 1) {
                FloatingActionButton(
                    onClick = { editingProfile = GameProfile(name = "Новый пресет ${profiles.size + 1}") },
                    containerColor = NeonPurple,
                    contentColor = Color.White
                ) { Icon(Icons.Default.Add, contentDescription = "Новый пресет") }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = SurfaceDark) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0; telemetry = store.readTelemetry() },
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
                    onClick = { selectedTab = 2; packages = store.loadCatalogPackages() },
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
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (catalogBanner != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(NeonCyan.copy(alpha = 0.14f))
                        .border(1.dp, NeonCyan.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(catalogBanner!!, color = NeonCyan, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { catalogBanner = null }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("OK", color = Color.White, fontSize = 11.sp)
                    }
                }
            }

            when (selectedTab) {
                0 -> GamesTab(
                    games = games,
                    profiles = profiles,
                    onLaunch = onLaunchGame,
                    onEdit = { editingGame = it },
                    onPickCover = { game ->
                        pendingCoverGameId = game.id
                        coverPicker.launch(arrayOf("image/*"))
                    },
                    onDelete = { game ->
                        games = games.filterNot { it.id == game.id }
                        store.saveGames(games)
                    }
                )
                1 -> ProfilesTab(
                    profiles = profiles,
                    installedPackages = packages.filter { it.installed },
                    onEdit = { editingProfile = it },
                    onDelete = { profile ->
                        if (profiles.size > 1) {
                            profiles = profiles.filterNot { it.id == profile.id }
                            store.saveProfiles(profiles)
                        }
                    },
                    onExportJson = { exportProfilesLauncher.launch("emumpcg_profiles.json") },
                    onImportJson = { importProfilesLauncher.launch(arrayOf("application/json", "*/*")) }
                )
                2 -> DriversTab(
                    packages = packages,
                    selectedFilter = driverFilter,
                    searchQuery = driverSearch,
                    onFilterChange = { driverFilter = it },
                    onSearchChange = { driverSearch = it },
                    activeDownloadId = activeDownloadId,
                    downloadProgress = downloadProgress,
                    downloadStatus = downloadStatus,
                    isRefreshing = isRefreshingCatalog,
                    onRefreshLive = {
                        if (!isRefreshingCatalog) {
                            isRefreshingCatalog = true
                            catalogBanner = "Опрашиваю 7 репозиториев (Mr. Purple, StevenMXZ, K11MCH1, WCP Hub)..."
                            scope.launch {
                                val res = DriverCatalogFetcher.fetchLivePackages()
                                res.onSuccess { liveList ->
                                    store.saveLiveCatalog(liveList)
                                    packages = store.loadCatalogPackages()
                                    catalogBanner = "Загружено ${liveList.size} свежих пакетов с GitHub!"
                                }.onFailure { err ->
                                    catalogBanner = err.message ?: "Ошибка обновления каталога"
                                }
                                isRefreshingCatalog = false
                            }
                        }
                    },
                    onImportLocal = { localPkgPicker.launch(arrayOf("*/*")) },
                    onDownload = { pkg ->
                        if (activeDownloadId == null) {
                            activeDownloadId = pkg.id
                            downloadProgress = 0f
                            downloadStatus = "Старт загрузки..."
                            scope.launch {
                                val res = PackageDownloader.downloadAndInstall(
                                    urlString = pkg.downloadUrl,
                                    targetDir = store.containerManager.getPackageDir(pkg),
                                    tmpDir = store.containerManager.tmpDir
                                ) { p, msg ->
                                    downloadProgress = p
                                    downloadStatus = msg
                                }
                                res.onSuccess { meta ->
                                    catalogBanner = "Установлено: ${pkg.name} ($meta)"
                                }.onFailure { err ->
                                    catalogBanner = "Ошибка: ${err.message}"
                                }
                                packages = store.loadCatalogPackages()
                                storageMb = store.containerManager.totalStorageMb()
                                activeDownloadId = null
                            }
                        }
                    },
                    onTestDriver = { pkg ->
                        val dir = store.containerManager.getPackageDir(pkg)
                        val soPath = store.containerManager.findPrimarySoPath(dir)
                        val extInfo = NativeCoreBridge.probeVulkanExtensions()
                        val gpuInfo = NativeCoreBridge.probeGpu()
                        val soTest = if (soPath != null) {
                            NativeCoreBridge.testDriverSo(soPath)
                        } else {
                            "Внутри пакета не найден .so файл"
                        }
                        infoDialogTitle = "Тест NDK: ${pkg.name}"
                        infoDialogBody = buildString {
                            appendLine("GPU: $gpuInfo")
                            appendLine("Система: $extInfo")
                            appendLine()
                            appendLine("Файл: ${soPath?.substringAfterLast("/") ?: "нет"}")
                            appendLine("Результат dlopen: $soTest")
                        }
                    },
                    onDelete = { pkg ->
                        store.containerManager.removePackage(pkg)
                        packages = store.loadCatalogPackages()
                        storageMb = store.containerManager.totalStorageMb()
                    },
                    onCustomUrl = { customUrlPkg = it }
                )
                3 -> ContainersTab(
                    games = games,
                    profiles = profiles,
                    store = store,
                    refreshTick = containerRefreshTick,
                    isInstallingEngine = activeDownloadId == "engine_bundle",
                    engineProgress = downloadProgress,
                    engineStatus = downloadStatus,
                    onInstallEngine = {
                        if (activeDownloadId == null) {
                            activeDownloadId = "engine_bundle"
                            downloadProgress = 0.05f
                            downloadStatus = "Поиск свежего Wine/Proton и Box64/FEX в WCP Hub..."
                            scope.launch {
                                val currentCatalog = packages.ifEmpty { store.loadCatalogPackages() }
                                val fetched = if (currentCatalog.none { it.type == PackageType.WINE }) {
                                    DriverCatalogFetcher.fetchLivePackages().getOrDefault(currentCatalog).also {
                                        if (it.isNotEmpty()) store.saveLiveCatalog(it)
                                    }
                                } else currentCatalog
                                val winePkg = fetched.firstOrNull { it.type == PackageType.WINE }
                                val transPkg = fetched.firstOrNull { it.type == PackageType.TRANSLATOR }
                                val targets = listOfNotNull(winePkg, transPkg)
                                if (targets.isEmpty()) {
                                    catalogBanner = "WCP-пакеты Wine/Box64 не найдены — обнови каталог на вкладке «Драйверы»."
                                } else {
                                    var okCount = 0
                                    for (pkg in targets) {
                                        downloadStatus = "Установка ${pkg.name}..."
                                        val res = PackageDownloader.downloadAndInstall(
                                            urlString = pkg.downloadUrl,
                                            targetDir = store.containerManager.getPackageDir(pkg),
                                            tmpDir = store.containerManager.tmpDir
                                        ) { pr, msg ->
                                            downloadProgress = pr
                                            downloadStatus = "${pkg.name}: $msg"
                                        }
                                        if (res.isSuccess) okCount++
                                    }
                                    val chmods = store.containerManager.makeRuntimeBinariesExecutable()
                                    packages = store.loadCatalogPackages()
                                    storageMb = store.containerManager.totalStorageMb()
                                    containerRefreshTick++
                                    catalogBanner = "Движок установлен ($okCount пак., +x выдано для $chmods бинарников)!"
                                }
                                activeDownloadId = null
                            }
                        }
                    },
                    onOpenExplorer = { explorerGame = it },
                    onDeployDlls = { game, profile ->
                        val count = store.containerManager.deployDllsToContainer(game.id, profile)
                        containerRefreshTick++
                        storageMb = store.containerManager.totalStorageMb()
                        infoDialogTitle = "Внедрение DLL"
                        infoDialogBody = "Внедрено DLL в drive_c/windows/ для «${game.title}»: $count шт.\n(Если 0 — выбери установленный DXVK/VKD3D в пресете игры.)"
                    },
                    onBackupSaves = { game ->
                        val res = store.containerManager.backupSavesToDownloads(game.id, game.title)
                        res.onSuccess { savedPath ->
                            infoDialogTitle = "Бэкап сохранений готов"
                            infoDialogBody = "Архив сохранён:\n$savedPath"
                        }.onFailure { err ->
                            infoDialogTitle = "Ошибка бэкапа"
                            infoDialogBody = err.message ?: "Не удалось создать архив"
                        }
                    },
                    onClearCache = { game ->
                        val freed = store.containerManager.clearShaderCache(game.id)
                        containerRefreshTick++
                        storageMb = store.containerManager.totalStorageMb()
                        catalogBanner = "Кэш шейдеров «${game.title}» очищен (освобождено $freed МБ)"
                    },
                    onCopyTermuxCmd = { game, profile ->
                        val env = EnvBuilder.buildEnvironment(game, profile, store.containerManager)
                        val scriptFile = store.containerManager.writeLaunchScript(game, profile, env)
                        val cmd = "sh \"${scriptFile.absolutePath}\""
                        copyToClipboard(context, "EmuMPCG launch.sh", cmd)
                        containerRefreshTick++
                        catalogBanner = "Команда для Termux скопирована в буфер обмена!"
                    },
                    onPreviewScript = { game, profile ->
                        val env = EnvBuilder.buildEnvironment(game, profile, store.containerManager)
                        val scriptFile = store.containerManager.writeLaunchScript(game, profile, env)
                        containerRefreshTick++
                        infoDialogTitle = "launch.sh — ${game.title}"
                        infoDialogBody = scriptFile.readText()
                    },
                    onResetContainer = { game ->
                        store.containerManager.resetContainer(game.id)
                        containerRefreshTick++
                        storageMb = store.containerManager.totalStorageMb()
                        catalogBanner = "Контейнер «${game.title}» пересоздан с нуля"
                    },
                    onOpenTermuxX11 = {
                        val launchIntent = context.packageManager.getLaunchIntentForPackage("com.termux.x11")
                        if (launchIntent != null) {
                            context.startActivity(launchIntent)
                        } else {
                            infoDialogTitle = "Termux:X11 не установлен"
                            infoDialogBody = "Для вывода 3D-картинки Windows-игр установи приложение Termux:X11 (com.termux.x11) с GitHub Releases и запусти его перед стартом игры."
                        }
                    }
                )
            }
        }
    }

    if (showAddGameDialog) {
        AddOrEditGameDialog(
            initialTitle = pendingExeTitle,
            initialPath = pendingExePath,
            initialDisplayPath = pendingExeDisplayPath,
            initialProfileId = profiles.first().id,
            profiles = profiles,
            isEdit = false,
            onDismiss = { showAddGameDialog = false },
            onConfirm = { title, path, displayPath, profileId ->
                val newGame = GameEntry(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    executablePath = path,
                    displayPath = displayPath,
                    profileId = profileId
                )
                games = games + newGame
                store.saveGames(games)
                showAddGameDialog = false
            }
        )
    }

    editingGame?.let { g ->
        AddOrEditGameDialog(
            initialTitle = g.title,
            initialPath = g.executablePath,
            initialDisplayPath = g.displayPath.ifBlank { cleanDisplayPath(g.executablePath) },
            initialProfileId = g.profileId,
            profiles = profiles,
            isEdit = true,
            onDismiss = { editingGame = null },
            onConfirm = { title, path, displayPath, profileId ->
                games = games.map {
                    if (it.id == g.id) it.copy(title = title, executablePath = path, displayPath = displayPath, profileId = profileId) else it
                }
                store.saveGames(games)
                editingGame = null
            }
        )
    }

    editingProfile?.let { profile ->
        ProfileEditorDialog(
            initial = profile,
            installedTurnip = packages.filter { it.installed && it.type == PackageType.DRIVER },
            installedDxvk = packages.filter { it.installed && it.type == PackageType.DXVK },
            installedVkd3d = packages.filter { it.installed && it.type == PackageType.VKD3D },
            onDismiss = { editingProfile = null },
            onSave = { updated ->
                val exists = profiles.any { it.id == updated.id }
                profiles = if (exists) profiles.map { if (it.id == updated.id) updated else it } else profiles + updated
                store.saveProfiles(profiles)
                editingProfile = null
            }
        )
    }

    customUrlPkg?.let { pkg ->
        CustomUrlDialog(
            pkg = pkg,
            onDismiss = { customUrlPkg = null },
            onConfirm = { newUrl ->
                val updatedList = packages.map { if (it.id == pkg.id) it.copy(downloadUrl = newUrl) else it }
                store.saveLiveCatalog(updatedList)
                packages = store.loadCatalogPackages()
                customUrlPkg = null
            }
        )
    }

    explorerGame?.let { game ->
        DriveCExplorerDialog(
            game = game,
            containerManager = store.containerManager,
            onDismiss = {
                explorerGame = null
                containerRefreshTick++
                storageMb = store.containerManager.totalStorageMb()
            }
        )
    }

    if (infoDialogTitle != null && infoDialogBody != null) {
        AlertDialog(
            onDismissRequest = { infoDialogTitle = null; infoDialogBody = null },
            title = { Text(infoDialogTitle!!) },
            text = {
                Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(infoDialogBody!!, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = NeonCyan)
                }
            },
            confirmButton = {
                Button(onClick = { infoDialogTitle = null; infoDialogBody = null }) { Text("Закрыть") }
            }
        )
    }
}

@Composable
private fun EmuTopTelemetryBar(telemetry: DeviceTelemetry, storageMb: Long) {
    val tempStr = if (telemetry.tempC > 0f) String.format(Locale.US, " • %.0f°C", telemetry.tempC) else ""
    val tempColor = when {
        telemetry.tempC >= 44f -> Color(0xFFEF4444)
        telemetry.tempC >= 40f -> NeonAmber
        else -> Color(0xFF94A3B8)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.horizontalGradient(listOf(Color(0xFF0A1020), Color(0xFF15102E))))
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("EmuMPCG", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(NeonPurple.copy(alpha = 0.25f))
                        .border(1.dp, NeonPurple, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text("v0.7", fontSize = 11.sp, color = NeonPurple, fontWeight = FontWeight.Bold)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(NeonCyan.copy(alpha = 0.14f))
                    .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("$storageMb МБ", fontSize = 11.sp, color = NeonCyan, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(text = telemetry.gpuInfo, fontSize = 11.sp, color = NeonCyan, fontWeight = FontWeight.SemiBold)
        Text(
            text = String.format(
                Locale.US,
                "%s • %s%s • %.1f/%.1f ГБ ОЗУ",
                telemetry.model, telemetry.cpuInfo, tempStr, telemetry.availRamGb, telemetry.totalRamGb
            ),
            fontSize = 11.sp,
            color = tempColor
        )
    }
}

@Composable
private fun GamesTab(
    games: List<GameEntry>,
    profiles: List<GameProfile>,
    onLaunch: (GameEntry, GameProfile) -> Unit,
    onEdit: (GameEntry) -> Unit,
    onPickCover: (GameEntry) -> Unit,
    onDelete: (GameEntry) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(games, key = { it.id }) { game ->
            val profile = profiles.find { it.id == game.profileId } ?: profiles.first()
            val coverBitmap = remember(game.coverPath) {
                if (game.coverPath.isNotBlank() && File(game.coverPath).exists()) {
                    runCatching { BitmapFactory.decodeFile(game.coverPath)?.asImageBitmap() }.getOrNull()
                } else null
            }
            val shownPath = game.displayPath.ifBlank { cleanDisplayPath(game.executablePath) }

            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF1F2B47), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap,
                            contentDescription = game.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(game.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onPickCover(game) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text("Обложка", fontSize = 11.sp, color = NeonPurple)
                        }
                        IconButton(onClick = { onEdit(game) }) {
                            Icon(Icons.Default.Edit, contentDescription = "Редактировать", tint = NeonCyan)
                        }
                        IconButton(onClick = { onDelete(game) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Color(0xFF94A3B8))
                        }
                    }
                    Text(shownPath, fontSize = 11.sp, color = Color(0xFF64748B), maxLines = 2)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SpecChip(profile.resolution, NeonCyan)
                        SpecChip("${profile.fpsLimit} FPS", NeonGreen)
                        SpecChip("BB${profile.bigBlock}", NeonPurple)
                        if (profile.dxvkAsync) SpecChip("Async", NeonAmber)
                    }
                    Button(
                        onClick = { onLaunch(game, profile) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("ИГРАТЬ", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun SpecChip(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text, fontSize = 11.sp, color = accent, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ProfilesTab(
    profiles: List<GameProfile>,
    installedPackages: List<RuntimePackage>,
    onEdit: (GameProfile) -> Unit,
    onDelete: (GameProfile) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onExportJson, modifier = Modifier.weight(1f)) {
                    Text("Экспорт JSON", fontSize = 12.sp)
                }
                OutlinedButton(onClick = onImportJson, modifier = Modifier.weight(1f)) {
                    Text("Импорт JSON", fontSize = 12.sp)
                }
            }
        }
        items(profiles, key = { it.id }) { p ->
            val turnipName = installedPackages.find { it.id == p.selectedTurnipId }?.name ?: p.driver.label
            val dxvkName = installedPackages.find { it.id == p.selectedDxvkId }?.name ?: p.dxvkVersion
            val vkd3dName = installedPackages.find { it.id == p.selectedVkd3dId }?.name ?: "Нет"
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF1F2B47), RoundedCornerShape(14.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(p.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onEdit(p) }) {
                            Icon(Icons.Default.Edit, contentDescription = "Изменить", tint = NeonCyan)
                        }
                        IconButton(onClick = { onDelete(p) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Color(0xFF94A3B8))
                        }
                    }
                    Text("${p.resolution} • ${p.fpsLimit} FPS • ${p.cpuAffinity.label}", fontSize = 12.sp, color = NeonCyan)
                    Text("GPU: $turnipName", fontSize = 11.sp, color = NeonAmber, maxLines = 1)
                    Text("DXVK: $dxvkName | VKD3D: $vkd3dName", fontSize = 11.sp, color = Color(0xFF94A3B8), maxLines = 1)
                    Text(
                        "WSI: ${p.presentMode} | Async: ${if (p.dxvkAsync) "ON" else "OFF"} | CallRet: ${if (p.box64CallRet) "ON" else "OFF"} | Кэш: ${if (p.shaderCacheEnabled) "ON" else "OFF"}",
                        fontSize = 10.sp,
                        color = NeonGreen
                    )
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun DriversTab(
    packages: List<RuntimePackage>,
    selectedFilter: PackageType?,
    searchQuery: String,
    onFilterChange: (PackageType?) -> Unit,
    onSearchChange: (String) -> Unit,
    activeDownloadId: String?,
    downloadProgress: Float,
    downloadStatus: String,
    isRefreshing: Boolean,
    onRefreshLive: () -> Unit,
    onImportLocal: () -> Unit,
    onDownload: (RuntimePackage) -> Unit,
    onTestDriver: (RuntimePackage) -> Unit,
    onDelete: (RuntimePackage) -> Unit,
    onCustomUrl: (RuntimePackage) -> Unit
) {
    val filtered = packages.filter { pkg ->
        (selectedFilter == null || pkg.type == selectedFilter) &&
            (searchQuery.isBlank() || pkg.name.contains(searchQuery, ignoreCase = true) || pkg.author.contains(searchQuery, ignoreCase = true))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onRefreshLive,
                    enabled = !isRefreshing,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (isRefreshing) "Поиск..." else "GitHub (7 репо)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = onImportLocal, modifier = Modifier.weight(1f)) {
                    Text("Импорт .zip/.wcp", fontSize = 12.sp)
                }
            }
        }
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Поиск (Purple, Wine, Box64, DXVK, FEX...)", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(selected = selectedFilter == null, onClick = { onFilterChange(null) }, label = { Text("Все (${packages.size})", fontSize = 11.sp) })
                PackageType.entries.forEach { t ->
                    FilterChip(selected = selectedFilter == t, onClick = { onFilterChange(t) }, label = { Text(t.label, fontSize = 11.sp) })
                }
            }
        }
        items(filtered, key = { it.id }) { pkg ->
            val isDownloading = activeDownloadId == pkg.id
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, if (pkg.installed) NeonGreen.copy(alpha = 0.55f) else Color(0xFF1F2B47), RoundedCornerShape(14.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SpecChip(pkg.author, if (pkg.author.contains("Purple")) NeonPurple else NeonGreen)
                        if (pkg.installed) SpecChip("УСТАНОВЛЕН", NeonGreen)
                    }
                    Text(pkg.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("${pkg.type.label} • v${pkg.version} • ~${pkg.sizeMb} МБ", fontSize = 11.sp, color = Color(0xFF94A3B8))
                    if (pkg.installedMeta.isNotBlank()) {
                        Text(pkg.installedMeta, fontSize = 11.sp, color = NeonGreen)
                    }
                    if (isDownloading) {
                        LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth(), color = NeonCyan)
                        Text(downloadStatus, fontSize = 11.sp, color = NeonCyan)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!pkg.installed) {
                            Button(
                                onClick = { onDownload(pkg) },
                                enabled = activeDownloadId == null,
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                            ) { Text("Скачать", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                        } else {
                            if (pkg.type == PackageType.DRIVER) {
                                Button(
                                    onClick = { onTestDriver(pkg) },
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonPurple, contentColor = Color.White)
                                ) { Text("Тест NDK", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            }
                            OutlinedButton(onClick = { onDelete(pkg) }) { Text("Удалить", fontSize = 12.sp) }
                        }
                        TextButton(onClick = { onCustomUrl(pkg) }) { Text("Своя ссылка", color = NeonCyan, fontSize = 12.sp) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ContainersTab(
    games: List<GameEntry>,
    profiles: List<GameProfile>,
    store: LauncherStore,
    refreshTick: Int,
    isInstallingEngine: Boolean,
    engineProgress: Float,
    engineStatus: String,
    onInstallEngine: () -> Unit,
    onOpenExplorer: (GameEntry) -> Unit,
    onDeployDlls: (GameEntry, GameProfile) -> Unit,
    onBackupSaves: (GameEntry) -> Unit,
    onClearCache: (GameEntry) -> Unit,
    onCopyTermuxCmd: (GameEntry, GameProfile) -> Unit,
    onPreviewScript: (GameEntry, GameProfile) -> Unit,
    onResetContainer: (GameEntry) -> Unit,
    onOpenTermuxX11: () -> Unit
) {
    val context = LocalContext.current
    val wineBin = remember(refreshTick) { store.containerManager.findInstalledWineBinary() }
    val transBin = remember(refreshTick) { store.containerManager.findInstalledTranslatorBinary() }
    val hasTermuxX11 = remember(refreshTick) {
        context.packageManager.getLaunchIntentForPackage("com.termux.x11") != null
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, NeonPurple.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Статус нативного рантайма", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    val wineElf = remember(wineBin) { wineBin?.let { NativeCoreBridge.inspectElf(it) } }
                    val transElf = remember(transBin) { transBin?.let { NativeCoreBridge.inspectElf(it) } }
                    Text(
                        "Wine / Proton: ${if (wineBin != null) "${wineBin.substringAfterLast("/")} ($wineElf)" else "не установлен"}",
                        fontSize = 12.sp,
                        color = if (wineBin != null) NeonGreen else NeonAmber
                    )
                    Text(
                        "Box64 / FEX: ${if (transBin != null) "${transBin.substringAfterLast("/")} ($transElf)" else "не установлен"}",
                        fontSize = 12.sp,
                        color = if (transBin != null) NeonGreen else NeonAmber
                    )
                    Text(
                        "Встроенный X11-мост: Активен (127.0.0.1:0) • Termux:X11: ${if (hasTermuxX11) "есть" else "не обязателен"}",
                        fontSize = 11.sp,
                        color = NeonCyan
                    )
                    if (isInstallingEngine) {
                        LinearProgressIndicator(progress = { engineProgress }, modifier = Modifier.fillMaxWidth(), color = NeonCyan)
                        Text(engineStatus, fontSize = 11.sp, color = NeonCyan)
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onInstallEngine,
                        enabled = !isInstallingEngine,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                    ) {
                        Text(
                            if (wineBin != null) "Обновить движок (Wine + Box64/FEX)" else "Установить движок (Wine + Box64/FEX)",
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenTermuxX11,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Открыть Termux:X11 (внешний экран)", fontSize = 12.sp)
                    }
                }
            }
        }

        items(games, key = { it.id }) { game ->
            val profile = profiles.find { it.id == game.profileId } ?: profiles.first()
            val summary = remember(game.id, refreshTick) { store.containerManager.inspectContainer(game.id) }
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF1F2B47), RoundedCornerShape(14.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(game.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(
                        "Диск C: ${summary.sizeMb} МБ • Кэш: ${summary.shaderCacheMb} МБ • sys32: ${summary.system32DllCount} • sys64: ${summary.syswow64DllCount} • ICD: ${if (summary.hasVulkanIcd) "ON" else "OFF"}",
                        fontSize = 11.sp,
                        color = NeonCyan
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onDeployDlls(game, profile) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = DeepObsidian)
                        ) { Text("Внедрить DLL", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            onClick = { onOpenExplorer(game) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text("Файлы C:", fontSize = 11.sp, color = NeonGreen) }
                        OutlinedButton(
                            onClick = { onPreviewScript(game, profile) },
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) { Text("sh", fontSize = 11.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { onBackupSaves(game) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text("Бэкап сейвов", fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = { onCopyTermuxCmd(game, profile) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text("Команда Termux", fontSize = 11.sp, color = NeonAmber) }
                        TextButton(onClick = { onClearCache(game) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text("Кэш×", fontSize = 11.sp, color = Color(0xFF94A3B8))
                        }
                        IconButton(onClick = { onResetContainer(game) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Сбросить префикс", tint = Color(0xFFEF4444))
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun DriveCExplorerDialog(
    game: GameEntry,
    containerManager: ContainerManager,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val rootDriveC = remember(game.id) { containerManager.getDriveCDir(game.id) }
    var currentDir by remember(game.id) { mutableStateOf(rootDriveC) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var editingTextFile by remember { mutableStateOf<File?>(null) }
    var editingTextContent by remember { mutableStateOf("") }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val importFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val fileName = resolveFileName(context, uri)
                val dest = File(currentDir, fileName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
                statusMsg = "Скопировано: $fileName"
                refreshKey++
            }.onFailure { statusMsg = "Ошибка: ${it.message}" }
        }
    }

    val entries = remember(currentDir, refreshKey) {
        (currentDir.listFiles()?.toList() ?: emptyList())
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
    }
    val relPath = remember(currentDir) {
        val rel = currentDir.relativeTo(rootDriveC).path.replace("/", "\\")
        if (rel.isBlank()) "C:\\" else "C:\\$rel"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Проводник: ${game.title}", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(relPath, fontSize = 11.sp, color = NeonCyan, fontFamily = FontFamily.Monospace)
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    if (currentDir.canonicalPath != rootDriveC.canonicalPath) {
                        OutlinedButton(
                            onClick = { currentDir = currentDir.parentFile ?: rootDriveC },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) { Text("⬆ Назад", fontSize = 11.sp) }
                    }
                    OutlinedButton(
                        onClick = { showNewFolderDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("+ Папка", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = { importFileLauncher.launch(arrayOf("*/*")) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("+ Файл", fontSize = 11.sp, color = NeonGreen) }
                }
                if (statusMsg != null) {
                    Text(statusMsg!!, fontSize = 11.sp, color = NeonGreen)
                }
                LazyColumn(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (entries.isEmpty()) {
                        item { Text("Папка пуста", fontSize = 12.sp, color = Color(0xFF64748B), modifier = Modifier.padding(8.dp)) }
                    }
                    items(entries, key = { it.absolutePath }) { f ->
                        val isTextEditable = !f.isDirectory && listOf(".ini", ".cfg", ".txt", ".json", ".sh", ".log", ".xml")
                            .any { f.name.endsWith(it, ignoreCase = true) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(CardDark)
                                .clickable {
                                    if (f.isDirectory) {
                                        currentDir = f
                                    } else if (isTextEditable) {
                                        editingTextContent = runCatching { f.readText() }.getOrDefault("")
                                        editingTextFile = f
                                    } else {
                                        statusMsg = "${f.name} (${f.length() / 1024} КБ)"
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (f.isDirectory) "[DIR] ${f.name}" else f.name,
                                    fontSize = 12.sp,
                                    color = if (f.isDirectory) NeonCyan else if (isTextEditable) NeonGreen else Color.White,
                                    fontWeight = if (f.isDirectory) FontWeight.Bold else FontWeight.Normal
                                )
                                if (!f.isDirectory) {
                                    Text(
                                        text = "${(f.length() / 1024L).coerceAtLeast(1)} КБ" + if (isTextEditable) " • нажми для правки" else "",
                                        fontSize = 10.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    f.deleteRecursively()
                                    refreshKey++
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Закрыть") } }
    )

    if (showNewFolderDialog) {
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Новая папка") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Имя папки") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    val clean = newFolderName.trim()
                    if (clean.isNotBlank()) {
                        File(currentDir, clean).mkdirs()
                        newFolderName = ""
                        refreshKey++
                    }
                    showNewFolderDialog = false
                }) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { showNewFolderDialog = false }) { Text("Отмена") } }
        )
    }

    editingTextFile?.let { file ->
        AlertDialog(
            onDismissRequest = { editingTextFile = null },
            title = { Text("Редактор: ${file.name}", fontSize = 14.sp) },
            text = {
                OutlinedTextField(
                    value = editingTextContent,
                    onValueChange = { editingTextContent = it },
                    modifier = Modifier.fillMaxWidth().height(260.dp),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                )
            },
            confirmButton = {
                Button(onClick = {
                    runCatching { file.writeText(editingTextContent) }
                    statusMsg = "Сохранено: ${file.name}"
                    editingTextFile = null
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { editingTextFile = null }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun AddOrEditGameDialog(
    initialTitle: String,
    initialPath: String,
    initialDisplayPath: String,
    initialProfileId: String,
    profiles: List<GameProfile>,
    isEdit: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, String) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var path by remember { mutableStateOf(initialPath) }
    var displayPath by remember { mutableStateOf(initialDisplayPath) }
    var selectedProfileId by remember { mutableStateOf(initialProfileId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "Редактировать игру" else "Добавить ПК-игру") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Название игры") }, singleLine = true)
                OutlinedTextField(value = displayPath, onValueChange = { displayPath = it }, label = { Text("Отображаемый путь / имя") }, singleLine = true)
                OutlinedTextField(value = path, onValueChange = { path = it }, label = { Text("Путь к .exe / URI") }, maxLines = 2)
                Text("Пресет производительности:", fontSize = 12.sp, color = NeonCyan)
                profiles.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = p.id == selectedProfileId, onClick = { selectedProfileId = p.id })
                        Text(p.name, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (title.isNotBlank() && path.isNotBlank()) {
                    onConfirm(title.trim(), path.trim(), displayPath.trim(), selectedProfileId)
                }
            }) { Text(if (isEdit) "Сохранить" else "Добавить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun ProfileEditorDialog(
    initial: GameProfile,
    installedTurnip: List<RuntimePackage>,
    installedDxvk: List<RuntimePackage>,
    installedVkd3d: List<RuntimePackage>,
    onDismiss: () -> Unit,
    onSave: (GameProfile) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var resolution by remember { mutableStateOf(initial.resolution) }
    var driver by remember { mutableStateOf(initial.driver) }
    var selectedTurnipId by remember { mutableStateOf(initial.selectedTurnipId) }
    var selectedDxvkId by remember { mutableStateOf(initial.selectedDxvkId) }
    var selectedVkd3dId by remember { mutableStateOf(initial.selectedVkd3dId) }
    var box64 by remember { mutableStateOf(initial.box64Preset) }
    var bigBlock by remember { mutableIntStateOf(initial.bigBlock) }
    var cpuAffinity by remember { mutableStateOf(initial.cpuAffinity) }
    var tuDebug by remember { mutableStateOf(initial.tuDebug) }
    var fpsLimit by remember { mutableFloatStateOf(initial.fpsLimit.toFloat()) }
    var fastNan by remember { mutableStateOf(initial.fastNan) }
    var fastRound by remember { mutableStateOf(initial.fastRound) }
    var dxvkAsync by remember { mutableStateOf(initial.dxvkAsync) }
    var presentMode by remember { mutableStateOf(initial.presentMode) }
    var box64CallRet by remember { mutableStateOf(initial.box64CallRet) }
    var shaderCache by remember { mutableStateOf(initial.shaderCacheEnabled) }
    var showHud by remember { mutableStateOf(initial.showHud) }

    val resolutions = listOf("800x600", "960x544", "1280x720", "1600x900", "1920x1080")
    val tuOptions = listOf("noconform", "noconform,sysmem", "noconform,gmem", "sysmem")
    val presentModes = listOf("mailbox", "fifo", "immediate")

    val turnipChoices = listOf("" to "Системный / ${driver.label}") + installedTurnip.map { it.id to it.name }
    val dxvkChoices = listOf("" to "По умолчанию (${initial.dxvkVersion})") + installedDxvk.map { it.id to it.name }
    val vkd3dChoices = listOf("" to "Отключён (DX9–DX11)") + installedVkd3d.map { it.id to it.name }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройка пресета") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, singleLine = true)

                Text("Быстрые шаблоны под движок:", fontSize = 11.sp, color = NeonCyan)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(onClick = {
                        resolution = "1280x720"; bigBlock = 3; fastNan = true; fastRound = true; dxvkAsync = true; box64CallRet = true; presentMode = "mailbox"; fpsLimit = 120f; tuDebug = "noconform"
                    }, label = { Text("Max FPS", fontSize = 11.sp) })
                    AssistChip(onClick = {
                        resolution = "1280x720"; bigBlock = 2; fastNan = false; fastRound = false; dxvkAsync = true; box64CallRet = false; presentMode = "fifo"; fpsLimit = 60f; tuDebug = "noconform"
                    }, label = { Text("Unity", fontSize = 11.sp) })
                    AssistChip(onClick = {
                        resolution = "960x544"; bigBlock = 3; fastNan = true; fastRound = true; dxvkAsync = true; box64CallRet = true; presentMode = "mailbox"; fpsLimit = 60f; tuDebug = "noconform,sysmem"
                    }, label = { Text("Unreal", fontSize = 11.sp) })
                    AssistChip(onClick = {
                        resolution = "1280x720"; bigBlock = 1; fastNan = false; fastRound = false; dxvkAsync = false; box64CallRet = false; presentMode = "fifo"; fpsLimit = 60f; tuDebug = "noconform"
                    }, label = { Text("DX9", fontSize = 11.sp) })
                }

                OutlinedButton(
                    onClick = { resolution = resolutions[(resolutions.indexOf(resolution) + 1) % resolutions.size] },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Разрешение: $resolution") }

                OutlinedButton(
                    onClick = {
                        val idx = turnipChoices.indexOfFirst { it.first == selectedTurnipId }.coerceAtLeast(0)
                        selectedTurnipId = turnipChoices[(idx + 1) % turnipChoices.size].first
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val label = turnipChoices.find { it.first == selectedTurnipId }?.second ?: driver.label
                    Text("Turnip: $label", maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        val idx = dxvkChoices.indexOfFirst { it.first == selectedDxvkId }.coerceAtLeast(0)
                        selectedDxvkId = dxvkChoices[(idx + 1) % dxvkChoices.size].first
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val label = dxvkChoices.find { it.first == selectedDxvkId }?.second ?: initial.dxvkVersion
                    Text("DXVK: $label", maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        val idx = vkd3dChoices.indexOfFirst { it.first == selectedVkd3dId }.coerceAtLeast(0)
                        selectedVkd3dId = vkd3dChoices[(idx + 1) % vkd3dChoices.size].first
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val label = vkd3dChoices.find { it.first == selectedVkd3dId }?.second ?: "Отключён"
                    Text("VKD3D (DX12): $label", maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        val list = Box64Preset.entries
                        box64 = list[(list.indexOf(box64) + 1) % list.size]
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
                        val list = CpuAffinityPreset.entries
                        cpuAffinity = list[(list.indexOf(cpuAffinity) + 1) % list.size]
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("CPU: ${cpuAffinity.label}") }

                OutlinedButton(
                    onClick = { tuDebug = tuOptions[(tuOptions.indexOf(tuDebug) + 1) % tuOptions.size] },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("TU_DEBUG: $tuDebug") }

                OutlinedButton(
                    onClick = { presentMode = presentModes[(presentModes.indexOf(presentMode) + 1) % presentModes.size] },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("WSI Present Mode: $presentMode") }

                Text("Лимит FPS: ${fpsLimit.roundToInt()}", fontSize = 12.sp)
                Slider(value = fpsLimit, onValueChange = { fpsLimit = it }, valueRange = 30f..120f, steps = 8)

                ToggleRow("DXVK Async (меньше фризов)", dxvkAsync) { dxvkAsync = it }
                ToggleRow("Box64 CallRet (ускорение)", box64CallRet) { box64CallRet = it }
                ToggleRow("Кэш шейдеров (Shader Cache)", shaderCache) { shaderCache = it }
                ToggleRow("FastNaN (ускорение Box64)", fastNan) { fastNan = it }
                ToggleRow("FastRound (ускорение Box64)", fastRound) { fastRound = it }
                ToggleRow("Показывать Термо-HUD", showHud) { showHud = it }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    initial.copy(
                        name = name.ifBlank { "Пресет" },
                        resolution = resolution,
                        driver = driver,
                        selectedTurnipId = selectedTurnipId,
                        selectedDxvkId = selectedDxvkId,
                        selectedVkd3dId = selectedVkd3dId,
                        box64Preset = box64,
                        bigBlock = bigBlock,
                        cpuAffinity = cpuAffinity,
                        tuDebug = tuDebug,
                        fpsLimit = fpsLimit.roundToInt(),
                        fastNan = fastNan,
                        fastRound = fastRound,
                        dxvkAsync = dxvkAsync,
                        presentMode = presentMode,
                        box64CallRet = box64CallRet,
                        shaderCacheEnabled = shaderCache,
                        showHud = showHud
                    )
                )
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun CustomUrlDialog(pkg: RuntimePackage, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var url by remember { mutableStateOf(pkg.downloadUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ссылка для ${pkg.name}") },
        text = { OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("URL (.zip / .tar.gz / .wcp)") }) },
        confirmButton = { Button(onClick = { if (url.isNotBlank()) onConfirm(url.trim()) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

private fun resolveFileName(context: android.content.Context, uri: Uri): String {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) return cursor.getString(idx)
    }
    return uri.lastPathSegment?.substringAfterLast("/") ?: "file.bin"
}
