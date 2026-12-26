package com.ayman.alazazi.videorecovery

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

data class RecoverableVideo(
    val file: File,
    val name: String,
    val sizeMb: String,
    val isHiddenOrTrashed: Boolean,
    val thumbnail: Bitmap? = null
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(
                    colorScheme = lightColorScheme(
                        primary = Color(0xFF0D47A1),
                        secondary = Color(0xFF00897B),
                        background = Color(0xFFF5F7FA)
                    )
                ) {
                    AymanVideoRecoveryApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AymanVideoRecoveryApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember { mutableStateOf(checkStoragePermission(context)) }
    var isScanning by remember { mutableStateOf(false) }
    var isRestoring by remember { mutableStateOf(false) }
    var scannedFoldersCount by remember { mutableStateOf(0) }
    var foundVideos by remember { mutableStateOf<List<RecoverableVideo>>(emptyList()) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var filterOnlyHidden by remember { mutableStateOf(false) }

    val legacyPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        hasPermission = permissions.values.all { it }
    }

    val manageStorageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasPermission = checkStoragePermission(context)
    }

    val displayedVideos = remember(foundVideos, filterOnlyHidden) {
        if (filterOnlyHidden) foundVideos.filter { it.isHiddenOrTrashed } else foundVideos
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "أيمن العزعزي",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            color = Color.White
                        )
                        Text(
                            text = "لاستعادة الفيديوهات المحذوفة والمخفية",
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            )
        },
        bottomBar = {
            if (selectedPaths.isNotEmpty()) {
                Surface(
                    shadowElevation = 8.dp,
                    color = Color.White
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "المحدد: ${selectedPaths.size} فيديو",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Button(
                            enabled = !isRestoring,
                            onClick = {
                                scope.launch {
                                    isRestoring = true
                                    val filesToRestore = foundVideos
                                        .filter { selectedPaths.contains(it.file.absolutePath) }
                                        .map { it.file }
                                    val restoredCount = restoreVideos(context, filesToRestore)
                                    isRestoring = false
                                    selectedPaths = emptySet()
                                    Toast.makeText(
                                        context,
                                        "تمت استعادة $restoredCount فيديو إلى مجلد Movies/AymanAlAzazi_Recovered",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary
                            )
                        ) {
                            Text(if (isRestoring) "جاري الاستعادة..." else "استعادة المحدد الآن")
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(paddingValues)
                .padding(16.dp)
        ) {
            if (!hasPermission) {
                PermissionCard(
                    onGrantClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            try {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                manageStorageLauncher.launch(intent)
                            } catch (e: Exception) {
                                val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                manageStorageLauncher.launch(intent)
                            }
                        } else {
                            legacyPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.READ_EXTERNAL_STORAGE,
                                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                                )
                            )
                        }
                    }
                )
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Button(
                            onClick = {
                                if (!isScanning) {
                                    scope.launch {
                                        isScanning = true
                                        foundVideos = emptyList()
                                        selectedPaths = emptySet()
                                        scannedFoldersCount = 0
                                        foundVideos = scanDeviceForVideos { folders ->
                                            scannedFoldersCount = folders
                                        }
                                        isScanning = false
                                    }
                                }
                            },
                            enabled = !isScanning,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = if (isScanning) Icons.Default.Refresh else Icons.Default.Search,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isScanning) "جاري الفحص العميق للذاكرة..." else "بدء الفحص العميق عن الفيديوهات",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (isScanning) {
                            Spacer(modifier = Modifier.height(12.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "تم فحص $scannedFoldersCount مجلد...",
                                fontSize = 12.sp,
                                color = Color.Gray
                            )
                        }

                        if (foundVideos.isNotEmpty() && !isScanning) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "تم العثور على ${foundVideos.size} فيديو",
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                FilterChip(
                                    selected = filterOnlyHidden,
                                    onClick = { filterOnlyHidden = !filterOnlyHidden },
                                    label = { Text("المحذوفة/المخفية فقط") }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (!isScanning && foundVideos.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "اضغط على زر الفحص العميق للبحث في الذاكرة والمجلدات المخفية",
                            color = Color.Gray,
                            fontSize = 14.sp
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(displayedVideos, key = { it.file.absolutePath }) { video ->
                            val isSelected = selectedPaths.contains(video.file.absolutePath)
                            VideoItemRow(
                                video = video,
                                isSelected = isSelected,
                                onToggleSelect = {
                                    selectedPaths = if (isSelected) {
                                        selectedPaths - video.file.absolutePath
                                    } else {
                                        selectedPaths + video.file.absolutePath
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionCard(onGrantClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "مطلوب إذن الوصول للملفات",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "ليتمكن تطبيق أيمن العزعزي من فحص المجلدات المخفية وسلة المحذوفات واستعادة الفيديوهات، يرجى منح صلاحية الوصول لجميع الملفات.",
                fontSize = 14.sp,
                color = Color.DarkGray
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onGrantClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("منح الصلاحية الآن")
            }
        }
    }
}

@Composable
fun VideoItemRow(
    video: RecoverableVideo,
    isSelected: Boolean,
    onToggleSelect: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isSelected) 2.dp else 0.dp,
                color = if (isSelected) MaterialTheme.colorScheme.secondary else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable { onToggleSelect() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF1E293B)),
                contentAlignment = Alignment.Center
            ) {
                if (video.thumbnail != null) {
                    Image(
                        bitmap = video.thumbnail.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "الحجم: ${video.sizeMb}",
                    fontSize = 12.sp,
                    color = Color.Gray
                )
                if (video.isHiddenOrTrashed) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "ملف محذوف / مخفي",
                        fontSize = 11.sp,
                        color = Color(0xFFD32F2F),
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.secondary else Color(0xFFE2E8F0)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

fun checkStoragePermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }
}

suspend fun scanDeviceForVideos(
    onFolderScanned: (Int) -> Unit
): List<RecoverableVideo> = withContext(Dispatchers.IO) {
    val results = mutableListOf<RecoverableVideo>()
    val videoExtensions = setOf("mp4", "mkv", "avi", "mov", "3gp", "webm", "m4v", "flv")
    val rootDir = Environment.getExternalStorageDirectory()
    val mainHandler = Handler(Looper.getMainLooper())
    var foldersCount = 0

    fun scanDir(dir: File) {
        if (!dir.exists() || !dir.isDirectory) return
        if (dir.name == "AymanAlAzazi_Recovered") return

        foldersCount++
        if (foldersCount % 15 == 0) {
            val current = foldersCount
            mainHandler.post { onFolderScanned(current) }
        }

        val files = try {
            dir.listFiles()
        } catch (e: Exception) {
            null
        } ?: return

        for (file in files) {
            if (file.isDirectory) {
                scanDir(file)
            } else if (file.isFile && file.length() > 10 * 1024) {
                val ext = file.extension.lowercase()
                if (ext in videoExtensions) {
                    val pathLower = file.absolutePath.lowercase()
                    val nameLower = file.name.lowercase()
                    val isTrashedOrHidden = nameLower.startsWith(".trashed") ||
                        nameLower.startsWith(".") ||
                        pathLower.contains("/.trash") ||
                        pathLower.contains("/.thumbnails") ||
                        pathLower.contains("/cache") ||
                        pathLower.contains("/.statuses")

                    val sizeMb = String.format(Locale.US, "%.2f MB", file.length() / (1024.0 * 1024.0))
                    val thumb = extractVideoThumbnail(file.absolutePath)

                    results.add(
                        RecoverableVideo(
                            file = file,
                            name = file.name.replace(Regex("^\\.trashed-\\d+-"), ""),
                            sizeMb = sizeMb,
                            isHiddenOrTrashed = isTrashedOrHidden,
                            thumbnail = thumb
                        )
                    )
                }
            }
        }
    }

    scanDir(rootDir)
    results.sortedByDescending { it.isHiddenOrTrashed }
}

fun extractVideoThumbnail(filePath: String): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(filePath)
        val raw = retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        if (raw != null) {
            val scaled = Bitmap.createScaledBitmap(raw, 180, 180, true)
            if (scaled != raw) raw.recycle()
            scaled
        } else {
            null
        }
    } catch (e: Exception) {
        null
    } finally {
        try {
            retriever.release()
        } catch (_: Exception) {
        }
    }
}

suspend fun restoreVideos(
    context: Context,
    files: List<File>
): Int = withContext(Dispatchers.IO) {
    val moviesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
    val restoreDir = File(moviesDir, "AymanAlAzazi_Recovered")
    if (!restoreDir.exists()) restoreDir.mkdirs()

    var restored = 0
    val restoredPaths = mutableListOf<String>()

    for (sourceFile in files) {
        try {
            val cleanName = sourceFile.name.replace(Regex("^\\.trashed-\\d+-"), "")
            var targetFile = File(restoreDir, cleanName)
            if (targetFile.exists()) {
                targetFile = File(restoreDir, "${System.currentTimeMillis()}_$cleanName")
            }

            FileInputStream(sourceFile).use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            }
            restoredPaths.add(targetFile.absolutePath)
            restored++
        } catch (_: Exception) {
        }
    }

    if (restoredPaths.isNotEmpty()) {
        MediaScannerConnection.scanFile(
            context,
            restoredPaths.toTypedArray(),
            null,
            null
        )
    }
    restored
}
