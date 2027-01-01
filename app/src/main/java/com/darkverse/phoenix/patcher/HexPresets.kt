package com.darkverse.phoenix.patcher

data class HexPreset(
    val name: String,
    val description: String,
    val arm64Bytes: String
)

object HexPresets {
    val ALL = listOf(
        HexPreset(
            name = "Return True (Unlock / Premium)",
            description = "Function hamesha true (1) return karega",
            arm64Bytes = "20 00 80 D2 C0 03 5F D6"
        ),
        HexPreset(
            name = "Return False (Disable Check)",
            description = "Function hamesha false (0) return karega",
            arm64Bytes = "00 00 80 D2 C0 03 5F D6"
        ),
        HexPreset(
            name = "God Mode / Do Nothing (RET)",
            description = "TakeDamage / Die jaise void functions ko block karega",
            arm64Bytes = "C0 03 5F D6"
        ),
        HexPreset(
            name = "Return Max Int (999999 Coins/Gems)",
            description = "Integer functions se 999999 return karwayega (ARM64)",
            arm64Bytes = "E0 84 89 D2 00 01 A0 F2 C0 03 5F D6"
        )
    )
}
