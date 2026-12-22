package com.example.data

import com.example.security.CryptoEngine
import java.io.File
import java.util.UUID

/**
 * Reads and writes AES-256-GCM encrypted card images and thumbnails strictly inside
 * internal app storage (filesDir/cards/). Never touches gallery, cache, or external storage.
 */
class CardImageStore(baseDir: File) {

    private val cardsDir: File = File(baseDir, CARDS_DIR_NAME).apply {
        if (!exists()) mkdirs()
    }

    fun newEncryptedFileName(): String = "${UUID.randomUUID()}.enc"

    fun writeEncrypted(fileName: String, plainJpegBytes: ByteArray, dek: ByteArray) {
        val target = resolveSafeFile(fileName)
        val encrypted = CryptoEngine.encrypt(plainJpegBytes, dek)
        val tmp = resolveSafeFile("${fileName}.tmp")
        try {
            tmp.writeBytes(encrypted)
            if (!tmp.renameTo(target)) {
                target.writeBytes(encrypted)
                tmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        } finally {
            CryptoEngine.wipe(encrypted)
        }
    }

    fun readDecrypted(fileName: String, dek: ByteArray): ByteArray? {
        val target = resolveSafeFile(fileName)
        if (!target.exists() || !target.isFile) return null
        val encrypted = target.readBytes()
        return runCatching { CryptoEngine.decrypt(encrypted, dek) }.getOrNull()
    }

    fun deleteFile(fileName: String?) {
        if (fileName.isNullOrBlank()) return
        runCatching {
            val target = resolveSafeFile(fileName)
            if (target.exists()) target.delete()
        }
    }

    fun deleteAllFiles() {
        runCatching {
            cardsDir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }

    private fun resolveSafeFile(fileName: String): File {
        require(fileName.isNotBlank() && !fileName.contains('/') && !fileName.contains('\\') && !fileName.contains("..")) {
            "Invalid file name"
        }
        val baseCanonical = cardsDir.canonicalFile
        val resolved = File(baseCanonical, fileName).canonicalFile
        val prefix = baseCanonical.path + File.separator
        require(resolved.path.startsWith(prefix)) {
            "Path outside cards directory"
        }
        return resolved
    }

    companion object {
        private const val CARDS_DIR_NAME = "cards"
    }
}
