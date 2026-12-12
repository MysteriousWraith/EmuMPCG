package com.emumpcg.launcher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.emumpcg.launcher.data.LauncherStore
import com.emumpcg.launcher.ui.theme.EmuMpcgTheme
import com.emumpcg.runtime.Box64Preset
import com.emumpcg.runtime.GameEntry
import com.emumpcg.runtime.GameProfile
import com.emumpcg.runtime.GraphicsDriver
import com.emumpcg.runtime.PackageDownloader
import com.emumpcg.runtime.RuntimePackage
import kotlinx.coroutines.launch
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
    var showAddGameDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<GameProfile?>(null) }
    var creatingProfile by remember { mutableStateOf(false) }

    var downloadStatus by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var activeDownloadId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("EmuMPCG", fontWeight = FontWeight.Bold)
                        Text(
                            "v0.2-alpha • Память: ${store.containerManager.totalStorageMb()} МБ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            when (selectedTab) {
                0 -> FloatingActionButton(onClick = { showAddGameDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Добавить игру")
                }
                1 -> FloatingActionButton(onClick = { creatingProfile = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Новый пресет")
                }
            }
        },
        bottomBar = {
            NavigationBar {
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
                    label = { Text("Пакеты") }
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
                    onDownload = { pkg, customUrl ->
                        val urlToUse = customUrl.ifBlank { pkg.downloadUrl }
                        activeDownloadId = pkg.id
                        downloadProgress = 0f
                        downloadStatus = "Старт загрузки..."
                        scope.launch {
                            val res = PackageDownloader.downloadAndInstallZip(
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
            initial = editingProfile ?: GameProfile(name = "Мой пресет"),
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
private fun GamesTab(
    games: List<GameEntry>,
    profiles: List<GameProfile>,
    onLaunch: (GameEntry, GameProfile) -> Unit,
    onDelete: (GameEntry) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(games, key = { it.id }) { game ->
            val profile = profiles.find { it.id == game.profileId } ?: profiles.first()
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(game.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = { onDelete(game) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Удалить")
                        }
                    }
                    Text(
                        game.executablePath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${profile.name} • ${profile.resolution} • ${profile.fpsLimit} FPS",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { onLaunch(game, profile) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Запустить")
                    }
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
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(profile.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Row {
                            IconButton(onClick = { onEdit(profile) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Изменить")
                            }
                            if (profiles.size > 1) {
                                IconButton(onClick = { onDelete(profile) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Удалить")
                                }
                            }
                        }
                    }
                    Text("Разрешение: ${profile.resolution} | Лимит FPS: ${profile.fpsLimit}", style = MaterialTheme.typography.bodySmall)
                    Text("Драйвер: ${profile.driver.label}", style = MaterialTheme.typography.bodySmall)
                    Text("DXVK: ${profile.dxvkVersion} | Box64: ${profile.box64Preset.label}", style = MaterialTheme.typography.bodySmall)
                    Text("HUD: ${if (profile.showHud) "Вкл" else "Выкл"}", style = MaterialTheme.typography.bodySmall)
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
    onDownload: (RuntimePackage, String) -> Unit,
    onRemove: (RuntimePackage) -> Unit
) {
    var customUrlPkg by remember { mutableStateOf<RuntimePackage?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        if (downloadStatus != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(downloadStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    if (activeDownloadId != null) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(packages, key = { it.id }) { pkg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(pkg.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${pkg.type.label} • v${pkg.version} • ~${pkg.sizeMb} МБ",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                Text("Своя ссылка .zip")
                            }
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
            val profileId = profiles.getOrNull(selectedProfileIndex)?.id ?: "snapdragon_balanced"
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
    var name by remember { mutableStateOf(initial.name) }
    var resolution by remember { mutableStateOf(initial.resolution) }
    var driver by remember { mutableStateOf(initial.driver) }
    var box64 by remember { mutableStateOf(initial.box64Preset) }
    var dxvk by remember { mutableStateOf(initial.dxvkVersion) }
    var fps by remember { mutableFloatStateOf(initial.fpsLimit.toFloat()) }
    var showHud by remember { mutableStateOf(initial.showHud) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Новый пресет" else "Редактировать пресет") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название") },
                    singleLine = true
                )
                OutlinedButton(
                    onClick = {
                        val nextIdx = (resolutions.indexOf(resolution) + 1) % resolutions.size
                        resolution = resolutions[nextIdx]
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Разрешение: $resolution")
                }
                OutlinedButton(
                    onClick = {
                        val values = GraphicsDriver.entries
                        driver = values[(values.indexOf(driver) + 1) % values.size]
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Драйвер: ${driver.label}")
                }
                OutlinedButton(
                    onClick = {
                        val values = Box64Preset.entries
                        box64 = values[(values.indexOf(box64) + 1) % values.size]
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Box64: ${box64.label}")
                }
                OutlinedTextField(
                    value = dxvk,
                    onValueChange = { dxvk = it },
                    label = { Text("Версия DXVK") },
                    singleLine = true
                )
                Text("Лимит FPS: ${fps.roundToInt()}", style = MaterialTheme.typography.labelMedium)
                Slider(value = fps, onValueChange = { fps = it }, valueRange = 30f..120f, steps = 8)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Показывать DXVK HUD")
                    Switch(checked = showHud, onCheckedChange = { showHud = it })
                }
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
                            dxvkVersion = dxvk.trim(),
                            fpsLimit = fps.roundToInt(),
                            showHud = showHud
                        )
                    )
                }
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}
