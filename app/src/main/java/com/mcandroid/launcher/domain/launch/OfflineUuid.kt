package com.mcandroid.launcher.domain.launch

import java.security.MessageDigest

/**
 * Оффлайн-UUID по схеме Mojang (UUID v3):
 * MD5("OfflinePlayer:<никнейм>") с установкой битов версии3 и варианта IETF.
 * Именно такой UUID использует ванильный лаунчер для неавторизованных игроков.
 */
object OfflineUuid {

    fun generate(nickname: String): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest("OfflinePlayer:$nickname".toByteArray(Charsets.UTF_8))
        digest[6] = ((digest[6].toInt() and 0x0F) or 0x30).toByte()
        digest[8] = ((digest[8].toInt() and 0x3F) or 0x80).toByte()
        val hex = digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        return buildString(36) {
            append(hex, 0, 8); append('-')
            append(hex, 8, 12); append('-')
            append(hex, 12, 16); append('-')
            append(hex, 16, 20); append('-')
            append(hex, 20, 32)
        }
    }
}
