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
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val context = LocalContext.current
            PhoenixStudioV12(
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
                    Toast.makeText(context, "Profile Reloaded in Overlay!", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

data class ReconApp(val name: String, val pkg: String, val engineHint: String, val arch: String)

@SuppressLint("SetJavaScriptEnabled", "UnspecifiedRegisterReceiverFlag")
@Composable
fun PhoenixStudioV12(
    onLaunchOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onReloadOverlay: () -> Unit
) {
    val context = LocalContext.current
    val bgDark = Color(0xFF0D0F14)
    val cardDark = Color(0xFF171A23)
    val accent = Color(0xFFFF6D00)
    var selectedTab by remember { mutableStateOf(0) }

    // Profile Editor State
    val activeFile = remember { File(context.filesDir, "active.phoenix") }
    var jsonText by remember {
        mutableStateOf(
            if (activeFile.exists()) activeFile.readText()
            else context.assets.open("sample.phoenix").bufferedReader().use { it.readText() }
        )
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                val imported = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!imported.isNullOrBlank()) {
                    jsonText = imported
                    activeFile.writeText(imported)
                    onReloadOverlay()
                    Toast.makeText(context, "Profile Imported!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Import Error: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Web Runner State
    var webUrl by remember { mutableStateOf("https://sites.google.com/view/astralsurgedivyayuddha/full-page-embed") }
    var jsCode by remember { mutableStateOf("document.body.style.filter='contrast(1.2)';") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    // Receive live JS commands from Floating Bubble Menu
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgDark)
            .padding(14.dp)
    ) {
        Text("PROJECT PHOENIX", color = accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("v1.2 Live JS Bridge • Draggable FPS • Inspector", color = Color.Gray, fontSize = 12.sp)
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
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Profile", fontSize = 12.sp) })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Recon", fontSize = 12.sp) })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Web Mod", fontSize = 12.sp) })
        }

        Spacer(modifier = Modifier.height(10.dp))

        when (selectedTab) {
            0 -> {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                activeFile.writeText(jsonText)
                                onReloadOverlay()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            modifier = Modifier.weight(1f)
                        ) { Text("Save & Reload", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { filePicker.launch("*/*") },
                            modifier = Modifier.weight(1f)
                        ) { Text("Import File", color = Color.White, fontSize = 12.sp) }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = jsonText,
                        onValueChange = { jsonText = it },
                        modifier = Modifier.fillMaxWidth().height(360.dp),
                        textStyle = LocalTextStyle.current.copy(
                            color = Color(0xFF00FF88),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        ),
                        label = { Text("active.phoenix (JSON)", color = Color.Gray) }
                    )
                }
            }

            1 -> {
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
                        val arch = if (nativeDir.contains("64")) "arm64-v8a" else "32-bit / Universal"
                        ReconApp(name, app.packageName, engine, arch)
                    }.sortedBy { it.name.lowercase() }
                }

                val isShizukuInstalled = remember {
                    try {
                        context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
                        true
                    } catch (e: Exception) {
                        false
                    }
                }

                Column {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = if (isShizukuInstalled) Color(0xFF0E291E) else cardDark),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    ) {
                        Text(
                            text = if (isShizukuInstalled) "Shizuku: Detected (Ready for Bridge)" else "Shizuku: Not Installed (Optional)",
                            color = if (isShizukuInstalled) Color(0xFF00FF88) else Color.LightGray,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(scannedApps) { app ->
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
                                    Text("Engine: ${app.engineHint} • Arch: ${app.arch} (Tap to inspect)", color = accent, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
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
