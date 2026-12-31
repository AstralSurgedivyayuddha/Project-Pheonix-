package com.darkverse.phoenix.patcher

import java.nio.ByteBuffer
import java.nio.ByteOrder

object ManifestFixer {

    fun stripSplitFlags(axmlBytes: ByteArray): ByteArray {
        val data = axmlBytes.copyOf()
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

        // Check AXML magic header (0x00080003)
        if (data.size < 36 || buf.getInt(0) != 0x00080003) {
            return data
        }

        // Same-length replacements to preserve binary string-pool offsets
        replaceUtf16Literal(data, "isSplitRequired", "isSplitDisabled")
        replaceUtf16Literal(data, "requiredSplitTypes", "optionalSplitTypes")
        replaceUtf16Literal(data, "splitTypes", "dummyTypes")
        replaceUtf8Literal(data, "isSplitRequired", "isSplitDisabled")
        replaceUtf8Literal(data, "requiredSplitTypes", "optionalSplitTypes")
        replaceUtf8Literal(data, "splitTypes", "dummyTypes")

        return data
    }

    private fun replaceUtf16Literal(data: ByteArray, target: String, replacement: String) {
        if (target.length != replacement.length) return
        replaceBytes(data, target.toByteArray(Charsets.UTF_16LE), replacement.toByteArray(Charsets.UTF_16LE))
    }

    private fun replaceUtf8Literal(data: ByteArray, target: String, replacement: String) {
        if (target.length != replacement.length) return
        replaceBytes(data, target.toByteArray(Charsets.UTF_8), replacement.toByteArray(Charsets.UTF_8))
    }

    private fun replaceBytes(data: ByteArray, target: ByteArray, replacement: ByteArray) {
        var i = 0
        while (i <= data.size - target.size) {
            var match = true
            for (j in target.indices) {
                if (data[i + j] != target[j]) {
                    match = false
                    break
                }
            }
            if (match) {
                System.arraycopy(replacement, 0, data, i, replacement.size)
                i += target.size
            } else {
                i++
            }
        }
    }
}
