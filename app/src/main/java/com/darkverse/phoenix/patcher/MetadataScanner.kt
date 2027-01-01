package com.darkverse.phoenix.patcher

import java.io.File
import java.util.zip.ZipFile

object MetadataScanner {

    private val KEYWORDS = listOf(
        "Coin", "Money", "Cash", "Gold", "Gem", "Diamond",
        "Health", "HP", "Damage", "God", "Speed", "Jump", "Ammo"
    )

    fun scanApkForKeywords(apkFile: File, limit: Int = 60): List<String> {
        val found = LinkedHashSet<String>()
        return try {
            ZipFile(apkFile).use { zip ->
                val entry = zip.getEntry("assets/bin/Data/Managed/Metadata/global-metadata.dat")
                    ?: return emptyList()

                val bytes = zip.getInputStream(entry).readBytes()
                val text = StringBuilder()
                for (b in bytes) {
                    val c = b.toInt().toChar()
                    if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '_') {
                        text.append(c)
                    } else {
                        if (text.length in 5..40) {
                            val word = text.toString()
                            if (KEYWORDS.any { word.contains(it, ignoreCase = true) }) {
                                found.add(word)
                                if (found.size >= limit) return found.toList()
                            }
                        }
                        text.setLength(0)
                    }
                }
            }
            found.toList()
        } catch (e: Exception) {
            emptyList()
        }
    }
}
