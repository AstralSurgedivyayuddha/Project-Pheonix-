package com.darkverse.phoenix.patcher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Environment
import com.android.apksig.ApkSigner
import org.json.JSONObject
import java.io.*
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class PatchResult(
    val success: Boolean,
    val message: String,
    val outputPath: String? = null,
    val engineDetected: String = "Unknown"
)

private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
    var count: Long = 0L
        private set

    override fun write(b: Int) {
        out.write(b)
        count++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        count += len
    }
}

object ApkPatcher {

    fun extractMergeAndPatchInstalledApp(
        context: Context,
        packageName: String,
        profileJson: String,
        hexRule: HexPatchRule? = null,
        onProgress: (String) -> Unit
    ): PatchResult {
        return try {
            onProgress("1/4 Locating installed APK & splits...")
            val pm = context.packageManager
            val appInfo: ApplicationInfo = pm.getApplicationInfo(packageName, 0)

            val apkFiles = mutableListOf<File>()
            apkFiles.add(File(appInfo.sourceDir))
            appInfo.splitSourceDirs?.forEach { splitPath ->
                apkFiles.add(File(splitPath))
            }

            val isSplit = apkFiles.size > 1
            onProgress(
                if (isSplit) "2/4 Merging ${apkFiles.size} splits + multi-patching..."
                else "2/4 Extracting base APK + multi-patching..."
            )

            val streams = apkFiles.map { FileInputStream(it) }
            val result = mergeStreamsPatchAndSign(
                context = context,
                apkStreams = streams,
                outputPrefix = packageName.substringAfterLast('.'),
                profileJson = profileJson,
                isMergedSplit = isSplit,
                hexRule = hexRule,
                onProgress = onProgress
            )
            streams.forEach { runCatching { it.close() } }
            result
        } catch (e: Exception) {
            PatchResult(false, "Extract/Merge failed: ${e.message}")
        }
    }

    fun inspectAndPatch(
        context: Context,
        apkUri: Uri,
        profileJson: String,
        hexRule: HexPatchRule? = null,
        onProgress: (String) -> Unit
    ): PatchResult {
        return try {
            onProgress("1/4 Reading selected APK file...")
            val inputStream = context.contentResolver.openInputStream(apkUri)
                ?: return PatchResult(false, "Cannot open selected APK file.")

            onProgress("2/4 Fixing manifest + multi-patching...")
            val result = mergeStreamsPatchAndSign(
                context = context,
                apkStreams = listOf(inputStream),
                outputPrefix = "custom",
                profileJson = profileJson,
                isMergedSplit = false,
                hexRule = hexRule,
                onProgress = onProgress
            )
            runCatching { inputStream.close() }
            result
        } catch (e: Exception) {
            PatchResult(false, "Patch failed: ${e.message}")
        }
    }

    private fun parseRulesFromJson(profileJson: String, singleRule: HexPatchRule?): List<HexPatchRule> {
        val rules = mutableListOf<HexPatchRule>()
        if (singleRule != null && singleRule.libraryName.isNotBlank()) {
            rules.add(singleRule)
        }
        runCatching {
            val root = JSONObject(profileJson)
            val mods = root.optJSONArray("mods") ?: return@runCatching
            for (i in 0 until mods.length()) {
                val mod = mods.optJSONObject(i) ?: continue
                val lib = mod.optString("lib", "").trim()
                val offset = mod.optString("offset", "").trim()
                val hex = mod.optString("hex", "").trim()
                if (lib.isNotBlank() && offset.isNotBlank() && hex.isNotBlank()) {
                    rules.add(HexPatchRule(libraryName = lib, offsetHex = offset, patchBytesHex = hex))
                }
            }
        }
        return rules
    }

    private fun mergeStreamsPatchAndSign(
        context: Context,
        apkStreams: List<InputStream>,
        outputPrefix: String,
        profileJson: String,
        isMergedSplit: Boolean,
        hexRule: HexPatchRule?,
        onProgress: (String) -> Unit
    ): PatchResult {
        val cacheDir = File(context.cacheDir, "phoenix_patch").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val unsignedApk = File(cacheDir, "unsigned.apk")

        val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val signedApkDir = File(publicDownloads, "PhoenixMods").apply {
            if (!exists()) mkdirs()
        }
        val signedApk = File(signedApkDir, "phoenix_${outputPrefix}_${System.currentTimeMillis()}.apk")

        val allRules = parseRulesFromJson(profileJson, hexRule)
        var engine = "Java / Kotlin / Web"
        val addedEntries = HashSet<String>()
        var maxDexIndex = 1
        var hookedDexCount = 0
        var hexPatchCount = 0
        var wasNativeInjected = false

        CountingOutputStream(BufferedOutputStream(FileOutputStream(unsignedApk))).use { cos ->
            ZipOutputStream(cos).use { zos ->
                for (stream in apkStreams) {
                    ZipInputStream(BufferedInputStream(stream)).use { zis ->
                        var entry: ZipEntry? = zis.nextEntry
                        while (entry != null) {
                            val name = entry.name

                            when {
                                name.contains("libil2cpp.so", ignoreCase = true) -> engine = "Unity (IL2CPP)"
                                name.contains("libunity.so", ignoreCase = true) && engine == "Java / Kotlin / Web" -> engine = "Unity (Mono)"
                                name.contains("libgodot", ignoreCase = true) -> engine = "Godot"
                                name.contains("libUE4.so", ignoreCase = true) || name.contains("libUnreal.so", ignoreCase = true) -> engine = "Unreal Engine"
                            }

                            val isDex = name.matches(Regex("classes\\d*\\.dex"))
                            if (isDex) {
                                val numPart = name.removePrefix("classes").removeSuffix(".dex")
                                val idx = if (numPart.isEmpty()) 1 else (numPart.toIntOrNull() ?: 1)
                                if (idx > maxDexIndex) maxDexIndex = idx
                            }

                            val isSignature = name.startsWith("META-INF/", ignoreCase = true) &&
                                (name.endsWith(".SF", true) ||
                                 name.endsWith(".RSA", true) ||
                                 name.endsWith(".DSA", true) ||
                                 name.endsWith(".EC", true) ||
                                 name.equals("META-INF/MANIFEST.MF", true))

                            if (!isSignature &&
                                name != "assets/phoenix_mod.json" &&
                                name != "lib/arm64-v8a/libphoenix_mod.so" &&
                                !entry.isDirectory
                            ) {
                                if (addedEntries.add(name)) {
                                    var bytes = zis.readBytes()

                                    if (name == "AndroidManifest.xml") {
                                        bytes = ManifestFixer.stripSplitFlags(bytes)
                                    }

                                    // Apply ALL matching Hex Patches from JSON
                                    if (name.endsWith(".so", ignoreCase = true)) {
                                        for (rule in allRules) {
                                            if (name.endsWith(rule.libraryName.trim(), ignoreCase = true)) {
                                                val (patchedBytes, applied) = HexPatcher.applyPatch(bytes, rule)
                                                if (applied) {
                                                    bytes = patchedBytes
                                                    hexPatchCount++
                                                }
                                            }
                                        }
                                    }

                                    if (isDex) {
                                        val (hookedBytes, success) = DexHooker.hookActivityOnCreate(bytes, cacheDir)
                                        if (success) {
                                            bytes = hookedBytes
                                            hookedDexCount++
                                        }
                                    }

                                    val mustStore = name == "resources.arsc" || name.endsWith(".so", ignoreCase = true)
                                    val newEntry = ZipEntry(name)
                                    if (mustStore) {
                                        newEntry.method = ZipEntry.STORED
                                        newEntry.size = bytes.size.toLong()
                                        newEntry.compressedSize = bytes.size.toLong()
                                        newEntry.crc = CRC32().apply { update(bytes) }.value

                                        val align = if (name.endsWith(".so", ignoreCase = true)) 4
