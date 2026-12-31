package com.darkverse.phoenix

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.darkverse.phoenix.overlay.FloatingService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PhoenixStudioUI(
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
                }
            )
        }
    }
}

@Composable
fun PhoenixStudioUI(onLaunchOverlay: () -> Unit, onStopOverlay: () -> Unit) {
    val bgDark = Color(0xFF0D0F14)
    val cardDark = Color(0xFF171A23)
    val accent = Color(0xFFFF6D00)
    var selectedTab by remember { mutableStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgDark)
            .padding(16.dp)
    ) {
        Text("PROJECT PHOENIX", color = accent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("v1.0 Android Modding Studio", color = Color.Gray, fontSize = 13.sp)
        Spacer(modifier = Modifier.height(16.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onLaunchOverlay,
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                modifier = Modifier.weight(1f)
            ) {
                Text("Start Bubble", color = Color.White)
            }
            OutlinedButton(
                onClick = onStopOverlay,
                modifier = Modifier.weight(1f)
            ) {
                Text("Stop", color = Color.White)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        TabRow(selectedTabIndex = selectedTab, containerColor = cardDark, contentColor = accent) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Profile") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Guides") })
        }

        Spacer(modifier = Modifier.height(12.dp))

        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            if (selectedTab == 0) {
                Card(colors = CardDefaults.cardColors(containerColor = cardDark), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Loaded: sample.phoenix", color = Color.White, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("• God Mode (Test Flag)\n• Speed Boost 2x\n• Show FPS Counter\n• Multiplier Slider (1x–10x)", color = Color.LightGray, fontSize = 14.sp)
                    }
                }
            } else {
                val guides = listOf(
                    "Unity / IL2CPP" to "Check global-metadata.dat & libil2cpp.so for offsets, class hooks, and asset bundles.",
                    "Godot" to "Inspect .pck archive for scripts, scenes, and .webp/.png sprite swaps.",
                    "Native (C/C++)" to "Use game-recon workflow: identify engine, check architecture (arm64-v8a), verify memory regions.",
                    "Asset Pipeline" to "Keep textures power-of-two where needed and compress mobile assets to .webp."
                )
                guides.forEach { (title, desc) ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = cardDark),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(title, color = accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(desc, color = Color.LightGray, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}
