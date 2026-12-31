package com.darkverse.phoenix.patcher

data class HexPatchRule(
    val libraryName: String,
    val hexOffset: String,
    val hexBytes: String
)

object HexPatcher {

    /**
     * Applies a hex byte patch at a specific offset inside a native .so byte array.
     * Returns pair(patchedBytes, wasApplied).
     */
    fun applyPatch(soBytes: ByteArray, rule: HexPatchRule): Pair<ByteArray, Boolean> {
        val offsetClean = rule.hexOffset.trim().removePrefix("0x").removePrefix("0X")
        val offset = offsetClean.toIntOrNull(16) ?: return Pair(soBytes, false)

        val bytes = parseHexBytes(rule.hexBytes) ?: return Pair(soBytes, false)
        if (offset < 0 || offset + bytes.size > soBytes.size || bytes.isEmpty()) {
            return Pair(soBytes, false)
        }

        val patched = soBytes.copyOf()
        System.arraycopy(bytes, 0, patched, offset, bytes.size)
        return Pair(patched, true)
    }

    private fun parseHexBytes(hex: String): ByteArray? {
        val clean = hex.replace(" ", "").replace("0x", "", ignoreCase = true)
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        return try {
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (e: Exception) {
            null
        }
    }
}
