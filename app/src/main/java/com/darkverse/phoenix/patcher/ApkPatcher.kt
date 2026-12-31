package com.darkverse.phoenix.patcher

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.android.apksig.ApkSigner
import java.io.*
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class PatchResult(
    val success: Boolean,
    val message: String,
    val outputPath: String? = null,
    val engineDetected: String = "Unknown"
)

object ApkPatcher {

    fun inspectAndPatch(
        context: Context,
        apkUri: Uri,
        profileJson: String,
        onProgress: (String) -> Unit
    ): PatchResult {
        return try {
            onProgress("1/4 Reading source APK...")
            val cacheDir = File(context.cacheDir, "phoenix_patch").apply {
                if (exists()) deleteRecursively()
                mkdirs()
            }
            val unsignedApk = File(cacheDir, "unsigned.apk")
            val signedApkDir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                "PhoenixMods"
            ).apply { mkdirs() }
            val signedApk = File(signedApkDir, "phoenix_patched_${System.currentTimeMillis()}.apk")

            var engine = "Java / Kotlin / Web"
            val inputStream = context.contentResolver.openInputStream(apkUri)
                ?: return PatchResult(false, "Cannot open selected APK file.")

            onProgress("2/4 Injecting Phoenix config & stripping old signatures...")
            ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
                ZipOutputStream(BufferedOutputStream(FileOutputStream(unsignedApk))).use { zos ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name

                        // Detect engine while scanning
                        when {
                            name.contains("libil2cpp.so", ignoreCase = true) -> engine = "Unity (IL2CPP)"
                            name.contains("libunity.so", ignoreCase = true) && engine == "Java / Kotlin / Web" -> engine = "Unity (Mono)"
                            name.contains("libgodot", ignoreCase = true) -> engine = "Godot"
                            name.contains("libUE4.so", ignoreCase = true) || name.contains("libUnreal.so", ignoreCase = true) -> engine = "Unreal Engine"
                        }

                        // Skip old signatures and duplicate phoenix config
                        val isSignature = name.startsWith("META-INF/", ignoreCase = true) &&
                            (name.endsWith(".SF", true) ||
                             name.endsWith(".RSA", true) ||
                             name.endsWith(".DSA", true) ||
                             name.endsWith(".EC", true) ||
                             name.equals("META-INF/MANIFEST.MF", true))

                        if (!isSignature && name != "assets/phoenix_mod.json") {
                            val newEntry = ZipEntry(name)
                            zos.putNextEntry(newEntry)
                            zis.copyTo(zos)
                            zos.closeEntry()
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }

                    // Inject active .phoenix mod config inside APK assets
                    val modEntry = ZipEntry("assets/phoenix_mod.json")
                    zos.putNextEntry(modEntry)
                    zos.write(profileJson.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }

            onProgress("3/4 Signing patched APK (v1 + v2)...")
            // Generate a self-signed debug key & sign cleanly? No external keystore needed
            val keyPair = generateDebugKeyPair()
            val signerConfig = ApkSigner.SignerConfig.Builder(
                "PHOENIX_DEBUG",
                keyPair.first,
                listOf(keyPair.second)
            ).build()

            ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(unsignedApk)
                .setOutputApk(signedApk)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(false)
                .build()
                .sign()

            onProgress("4/4 Cleaning temp files...")
            unsignedApk.delete()

            PatchResult(
                success = true,
                message = "Patched & signed! Engine: $engine",
                outputPath = signedApk.absolutePath,
                engineDetected = engine
            )
        } catch (e: Exception) {
            PatchResult(false, "Patch failed: ${e.message}")
        }
    }

    private fun generateDebugKeyPair(): Pair<PrivateKey, X509Certificate> {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val kp = kpg.generateKeyPair()

        // Minimal self-signed X509 certificate via Android's built-in BouncyCastle/Conscrypt fallback
        val cert = SelfSignedCert.create(kp)
        return Pair(kp.private, cert)
    }
}
