package com.mcandroid.launcher.data.mojang

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Расчёты контрольных сумм SHA-1 (формат Mojang: нижний регистр, hex). */
object Checksums {

    private const val BUFFER_SIZE = 128 * 1024

    fun sha1Hex(file: File): String {
        file.inputStream().use { input ->
            return sha1Hex(input)
        }
    }

    fun sha1Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-1")
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read > 0) digest.update(buffer, 0, read)
        }
        return digest.digest().toHex()
    }
}

internal fun ByteArray.toHex(): String {
    val out = CharArray(size * 2)
    val digits = "0123456789abcdef"
    for (i in indices) {
        val b = this[i].toInt() and 0xFF
        out[i * 2] = digits[b ushr 4]
        out[i * 2 + 1] = digits[b and 0x0F]
    }
    return String(out)
}
