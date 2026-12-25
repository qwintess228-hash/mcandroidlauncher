package com.mcandroid.launcher.data.mojang

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Ошибка сетевой загрузки (включая HTTP-код ответа). */
class DownloadException(val httpCode: Int, message: String) : Exception(message)

/** Расхождение SHA-1 после загрузки — файл повреждён или устарел. */
class ChecksumMismatchException(
    val url: String,
    val expected: String,
    val actual: String
) : Exception("SHA-1 не совпал: ожидался $expected, получен $actual ($url)")

/**
 * Качает файлы с проверкой SHA-1 и атомарной записью (.part -> цель).
 * Повторно валидный файл не скачивается.
 */
class Downloader {

    private val progressLock = Any()

    /**
     * @return true — файл скачан; false — уже был на месте и валиден.
     * @throws DownloadException ошибка сети/HTTP
     * @throws ChecksumMismatchException расхождение контрольной суммы
     */
    suspend fun download(
        url: String,
        target: File,
        expectedSha1: String? = null,
        force: Boolean = false,
        onProgress: ((done: Long, total: Long) -> Unit)? = null
    ): Boolean = withContext(Dispatchers.IO) {
        if (!force && target.exists() && target.isFile) {
            val current = if (expectedSha1 != null) {
                runCatching { Checksums.sha1Hex(target) }.getOrNull()
            } else {
                ""
            }
            if (current != null && (expectedSha1 == null || current.equals(expectedSha1, ignoreCase = true))) {
                return@withContext false
            }
            target.delete()
        }

        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.part")
        if (tmp.exists()) tmp.delete()

        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", MojangEndpoints.USER_AGENT)

        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                throw DownloadException(code, "HTTP404: $url")
            }
            if (code !in 200..299) {
                throw DownloadException(code, "HTTP$code: $url")
            }

            val expectedTotal = connection.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-1")
            var done = 0L
            var lastEmit = 0L

            connection.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        done += read
                        val now = System.nanoTime()
                        if (onProgress != null && (now - lastEmit >= PROGRESS_INTERVAL_NS || done == expectedTotal)) {
                            lastEmit = now
                            onProgress(done, expectedTotal)
                        }
                    }
                    output.fd.sync()
                }
            }

            val actualSha1 = digest.digest().toHex()
            if (expectedSha1 != null && !actualSha1.equals(expectedSha1, ignoreCase = true)) {
                tmp.delete()
                throw ChecksumMismatchException(url, expectedSha1.lowercase(), actualSha1)
            }

            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            onProgress?.invoke(done, if (expectedTotal > 0) expectedTotal else done)
            true
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val BUFFER_SIZE = 128 * 1024
        const val PROGRESS_INTERVAL_NS = 100_000_000L
    }
}
