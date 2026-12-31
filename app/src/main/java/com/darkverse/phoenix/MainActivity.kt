package com.darkverse.phoenix

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.darkverse.phoenix.overlay.FloatingService
import com.darkverse.phoenix.patcher.ApkPatcher
import com.darkverse.phoenix.patcher.HexPatchRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val context = LocalContext.current
            PhoenixStudioV41(
                onLaunchOverlay = {
                    if (!Settings.canDrawOverlays(this)) {
                        Toast.makeText(this, "Overlay permission ON karo", Toast.LENGTH_SHORT).show()
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    } else {
                        startService(Intent(this, FloatingService::class.java))
                        Toast.makeText(this, "Phoenix Overlay Active!", Toast.LENGTH_SHORT).show()
                    }
                },
                onStopOverlay = {
                    stopService(Intent(this, FloatingService::class.java))
                },
                onReloadOverlay = {
                    val intent = Intent(this, FloatingService::class.java).apply {
                        action = "RELOAD_PROFILE"
                    }
                    startService(intent)
                    Toast.makeText(context, "Floating Menu Updated!", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

data class ReconApp(
    val name: String,
    val pkg: String,
    val engineHint: String,
    val arch: String,
    val isNativeOrEngine: Boolean,
    val isSplitApk: Boolean
)

@SuppressLint("SetJavaScriptEnabled", "UnspecifiedRegisterReceiverFlag")
@Composable
fun PhoenixStudioV41(
    onLaunchOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onReloadOverlay: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bgDark = Color(0xFF0D0F14)
    val cardDark = Color(0xFF171A23)
    val accent = Color(0xFFFF6D00)
    var selectedTab by remember { mutableStateOf(0) }

    val activeFile = remember { File(context.filesDir, "active.phoenix") }
    var jsonText by remember {
        mutableStateOf(
            if (activeFile.exists()) activeFile.readText()
            else context.assets.open("sample.phoenix").bufferedReader().use { it.readText() }
        )
    }

    val scannedApps = remember {
        val pm = context.packageManager
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
        apps.map { app ->
            val name = pm.getApplicationLabel(app).toString()
            val nativeDir = app.nativeLibraryDir ?: ""
            val libs = File(nativeDir).list()?.toList() ?: emptyList()
            val engine = when {
                libs.any { it.contains("il2cpp", true) } -> "Unity (IL2CPP)"
                libs.any { it.contains("unity", true) } -> "Unity (Mono)"
                libs.any { it.contains("godot", true) } -> "Godot"
                libs.any { it.contains("UE4", true) || it.contains("Unreal", true) } -> "Unreal"
                libs.isNotEmpty() -> "Native (${libs.size} libs)"
                else -> "Java / Web / Kotlin"
            }
            val isEngine = libs.isNotEmpty()
            val arch = if (nativeDir.contains("64")) "arm64-v8a" else "32-bit / Universal"
            val hasSplits = !app.splitSourceDirs.isNullOrEmpty()
            ReconApp(name, app.packageName, engine, arch, isEngine, hasSplits)
        }.sortedBy { it.name.lowercase() }
    }

    var newModLabel by remember { mutableStateOf("") }
    var newModJs by remember { mutableStateOf("document.body.style.filter='invert(1)';") }
    var showRawJson by remember { mutableStateOf(false) }

    var reconSearch by remember { mutableStateOf("") }
    var onlyGamesNative by remember { mutableStateOf(false) }

    var patchAppSearch by remember { mutableStateOf("") }
    var patchStatus by remember { mutableStateOf("Select any installed game below OR pick an .apk file.") }
    var patchedOutputPath by remember { mutableStateOf<String?>(null) }
    var isPatching by remember { mutableStateOf(false) }

    // Optional Native .so Hex Patch fields
    var hexLibName by remember { mutableStateOf("libil2cpp.so") }
    var hexOffset by remember { mutableStateOf("") }
    var hexBytes by remember { mutableStateOf("") }

    fun currentHexRule(): HexPatchRule? {
        return if (hexOffset.isNotBlank() && hexBytes.isNotBlank()) {
            HexPatchRule(hexLibName.trim(), hexOffset.trim(), hexBytes.trim())
        } else null
    }

    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            isPatching = true
            patchedOutputPath = null
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    ApkPatcher.inspectAndPatch(
                        context = context,
                        apkUri = uri,
                        profileJson = jsonText,
                        hexRule = currentHexRule(),
                        onProgress = { msg -> patchStatus = msg }
                    )
                }
                isPatching = false
                patchStatus = result.message
                patchedOutputPath = result.outputPath
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                val imported = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!imported.isNullOrBlank()) {
                    jsonText = imported
                    activeFile.writeText(imported)
                    onReloadOverlay()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Import Error: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    var webUrl by remember { mutableStateOf("https://sites.google.com/view/astralsurgedivyayuddha/full-page-embed") }
    var jsCode by remember { mutableStateOf("document.body.style.filter='contrast(1.2)';") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val code = intent?.getStringExtra(FloatingService.EXTRA_JS_CODE) ?: return
                webViewRef?.evaluateJavascript(code, null)
            }
        }
        val filter = IntentFilter(FloatingService.ACTION_EXEC_JS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose { context.unregisterReceiver(receiver) }
    }

    fun applyPreset(name: String, mods: JSONArray) {
        val root = JSONObject().apply {
            put("profileName", name)
            put("target", "Universal")
            put("mods", mods)
        }
        jsonText = root.toString(2)
        activeFile.writeText(jsonText)
        onReloadOverlay()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgDark)
            .padding(14.dp)
    ) {
        Text("PROJECT PHOENIX", color = accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("v4.1 Auto-Hook • Split-Fix • .so Hex Patcher", color = Color.Gray, fontSize = 12.sp)
        Spacer(modifier = Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onLaunchOverlay,
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                modifier = Modifier.weight(1f)
            ) { Text("Start Bubble", color = Color.White, fontSize = 13.sp) }
            OutlinedButton(
                onClick = onStopOverlay,
                modifier = Modifier.weight(1f)
            ) { Text("Stop", color = Color.White, fontSize = 13.sp) }
        }

        Spacer(modifier = Modifier.height(10.dp))

        TabRow(selectedTabIndex = selectedTab, containerColor = cardDark, contentColor = accent) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Builder", fontSize = 11.sp) })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Patcher", fontSize = 11.sp) })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Recon", fontSize = 11.sp) })
            Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Web", fontSize = 11.sp) })
        }

        Spacer(modifier = Modifier.height(10.dp))

        when (selectedTab) {
            0 -> {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Quick Presets (1-Tap)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val arr = JSONArray().apply {
                                    put(JSONObject().put("id", "fps_overlay").put("type", "toggle").put("label", "Show FPS & RAM").put("default", true))
                                }
                                applyPreset("FPS Monitor", arr)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = cardDark),
                            modifier = Modifier.weight(1f)
                        ) { Text("FPS Only", color = Color(0xFF00FF88), fontSize = 11.sp) }

                        Button(
                            onClick = {
                                val arr = JSONArray().apply {
                                    put(JSONObject().put("id", "fps_overlay").put("type", "toggle").put("label", "Show FPS & RAM").put("default", true))
                                    put(JSONObject().put("id", "boost").put("type", "toggle").put("label", "Visual Boost").put("default", false).put("jsOn", "document.body.style.filter='contrast(1.25) saturate(1.3)';").put("jsOff", "document.body.style.filter='none';"))
                                    put(JSONObject().put("id", "zoom").put("type", "slider").put("label", "Zoom").put("min", 1).put("max", 3).put("default", 1).put("js", "document.body.style.zoom='\${val}';"))
                                }
                                applyPreset("Web Game Pack", arr)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = cardDark),
                            modifier = Modifier.weight(1f)
                        ) { Text("Web Pack", color = accent, fontSize = 11.sp) }
                    }

                    Card(colors = CardDefaults.cardColors(containerColor = cardDark), shape = RoundedCornerShape(12.dp)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Add New Toggle Button (No Code)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            OutlinedTextField(
                                value = newModLabel,
                                onValueChange = { newModLabel = it },
                                label = { Text("Button Name (e.g. God Mode)", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 13.sp)
                            )
                            OutlinedTextField(
                                value = newModJs,
                                onValueChange = { newModJs = it },
                                label = { Text("JS Action (Optional)", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                textStyle = LocalTextStyle.current.copy(color = Color(0xFF00FF88), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                            )
                            Button(
                                onClick = {
                                    if (newModLabel.isBlank()) {
                                        Toast.makeText(context, "Pehle button ka naam likho", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    try {
                                        val root = JSONObject(jsonText)
                                        val mods = root.optJSONArray("mods") ?: JSONArray()
                                        mods.put(JSONObject().apply {
                                            put("id", "custom_${System.currentTimeMillis()}")
                                            put("type", "toggle")
                                            put("label", newModLabel.trim())
                                            put("default", false)
                                            put("jsOn", newModJs.trim())
                                            put("jsOff", "document.body.style.filter='none';")
                                        })
                                        root.put("mods", mods)
                                        jsonText = root.toString(2)
                                        activeFile.writeText(jsonText)
                                        newModLabel = ""
                                        onReloadOverlay()
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = accent),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("+ Add to Mod Menu", color = Color.White) }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { filePicker.launch("*/*") }, modifier = Modifier.weight(1f)) {
                            Text("Import .phoenix", color = Color.White, fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { showRawJson = !showRawJson }, modifier = Modifier.weight(1f)) {
                            Text(if (showRawJson) "Hide JSON" else "Edit JSON", color = Color.LightGray, fontSize = 12.sp)
                        }
                    }

                    if (showRawJson) {
                        OutlinedTextField(
                            value = jsonText,
                            onValueChange = { jsonText = it },
                            modifier = Modifier.fillMaxWidth().height(240.dp),
                            textStyle = LocalTextStyle.current.copy(color = Color(0xFF00FF88), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        )
                        Button(
                            onClick = {
                                activeFile.writeText(jsonText)
                                onReloadOverlay()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save & Reload JSON") }
                    }
                }
            }

            1 -> {
                val matchingApps = scannedApps.filter {
                    patchAppSearch.isBlank() ||
                    it.name.contains(patchAppSearch, ignoreCase = true) ||
                    it.pkg.contains(patchAppSearch, ignoreCase = true)
                }

                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(colors = CardDefaults.cardColors(containerColor = cardDark), shape = RoundedCornerShape(12.dp)) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("1-Tap Extract, Hook & Hex Patch", color = accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("Status: $patchStatus", color = Color(0xFF00FF88), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            if (isPatching) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = accent)
                            }
                            if (patchedOutputPath != null) {
                                Text(
                                    "Saved:\n$patchedOutputPath",
                                    color = Color.LightGray,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }

                            // Optional Native .so Hex Patch fields
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = hexLibName,
                                    onValueChange = { hexLibName = it },
                                    singleLine = true,
                                    label = { Text("Lib (.so)", fontSize = 10.sp) },
                                    modifier = Modifier.weight(1f),
                                    textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 11.sp)
                                )
                                OutlinedTextField(
                                    value = hexOffset,
                                    onValueChange = { hexOffset = it },
                                    singleLine = true,
                                    label = { Text("Offset (0x..)", fontSize = 10.sp) },
                                    modifier = Modifier.weight(1f),
                                    textStyle = LocalTextStyle.current.copy(color = Color(0xFF00FF88), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                )
                            }
                            OutlinedTextField(
                                value = hexBytes,
                                onValueChange = { hexBytes = it },
                                singleLine = true,
                                label = { Text("Patch Hex Bytes (Optional, e.g. 00 00 A0 E3)", fontSize = 10.sp) },
                                modifier = Modifier.fillMaxWidth(),
                                textStyle = LocalTextStyle.current.copy(color = Color(0xFF00FF88), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                            )

                            OutlinedButton(
                                onClick = { apkPicker.launch("application/vnd.android.package-archive") },
                                enabled = !isPatching,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Or Pick External .apk File", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = patchAppSearch,
                        onValueChange = { patchAppSearch = it },
                        singleLine = true,
                        label = { Text("Search installed game to patch...", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 13.sp)
                    )

                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
                        items(matchingApps) { app ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = cardDark),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isPatching) {
                                        isPatching = true
                                        patchedOutputPath = null
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                ApkPatcher.extractMergeAndPatchInstalledApp(
                                                    context = context,
                                                    packageName = app.pkg,
                                                    profileJson = jsonText,
                                                    hexRule = currentHexRule(),
                                                    onProgress = { msg -> patchStatus = msg }
                                                )
                                            }
                                            isPatching = false
                                            patchStatus = result.message
                                            patchedOutputPath = result.outputPath
                                        }
                                    }
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(app.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(
                                        "${app.engineHint} • ${if (app.isSplitApk) "Split APKs (Auto-Merge)" else "Single APK"} • Tap to Patch",
                                        color = accent,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                val filtered = scannedApps.filter { app ->
                    val matchSearch = reconSearch.isBlank() ||
                        app.name.contains(reconSearch, ignoreCase = true) ||
                        app.pkg.contains(reconSearch, ignoreCase = true)
                    val matchFilter = !onlyGamesNative || app.isNativeOrEngine
                    matchSearch && matchFilter
                }

                Column {
                    OutlinedTextField(
                        value = reconSearch,
                        onValueChange = { reconSearch = it },
                        singleLine = true,
                        label = { Text("Search app or package...", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 13.sp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !onlyGamesNative,
                            onClick = { onlyGamesNative = false },
                            label = { Text("All (${scannedApps.size})", fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = onlyGamesNative,
                            onClick = { onlyGamesNative = true },
                            label = { Text("Games / Native", fontSize = 12.sp) }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))

                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered) { app ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = cardDark),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.parse("package:${app.pkg}")
                                        }
                                        context.startActivity(intent)
                                    }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(app.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(app.pkg, color = Color.Gray, fontSize = 11.sp)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text("Engine: ${app.engineHint} • ${app.arch}", color = accent, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            3 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = webUrl,
                            onValueChange = { webUrl = it },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 12.sp)
                        )
                        Button(
                            onClick = { webViewRef?.loadUrl(webUrl) },
                            colors = ButtonDefaults.buttonColors(containerColor = accent)
                        ) { Text("Load", fontSize = 12.sp) }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = jsCode,
                            onValueChange = { jsCode = it },
                            singleLine = true,
                            label = { Text("JS Inject", fontSize = 11.sp) },
                            modifier = Modifier.weight(1f),
                            textStyle = LocalTextStyle.current.copy(color = Color(0xFF00FF88), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        )
                        Button(
                            onClick = {
                                webViewRef?.evaluateJavascript(jsCode) { res ->
                                    Toast.makeText(context, "JS Run: $res", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00B86B))
                        ) { Text("Run JS", fontSize = 12.sp) }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                webViewClient = WebViewClient()
                                loadUrl(webUrl)
                                webViewRef = this
                            }
                        }
                    )
                }
            }
        }
    }
}
