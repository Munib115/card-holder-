package com.example.data

import com.example.security.CryptoEngine
import com.example.security.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

data class BackupCardPayload(
    val metadataJson: ByteArray,
    val frontJpeg: ByteArray,
    val frontThumbJpeg: ByteArray,
    val backJpeg: ByteArray?,
    val backThumbJpeg: ByteArray?,
)

/**
 * Exports and restores all cards as one password-encrypted archive.
 * File format:
 *   MAGIC (6 bytes: "CRBK01")
 *   SALT (16 bytes)
 *   AES-256-GCM BLOB (version(1) | iv(12) | ciphertext+tag)
 * Key derivation: PBKDF2WithHmacSHA256, 200,000 iterations, random 16-byte salt.
 */
object BackupCrypto {
    private val MAGIC = "CRBK01".toByteArray(Charsets.US_ASCII)
    private const val ARCHIVE_FORMAT_VERSION = 1
    private const val MAX_CARDS = 2_000
    private const val MAX_ENTRY_BYTES = 12 * 1024 * 1024 // 12 MB safety bound per image

    fun encryptArchive(cards: List<BackupCardPayload>, password: CharArray): ByteArray {
        val plainOut = ByteArrayOutputStream()
        DataOutputStream(plainOut).use { dos ->
            dos.writeInt(ARCHIVE_FORMAT_VERSION)
            dos.writeInt(cards.size)
            for (card in cards) {
                writeByteArray(dos, card.metadataJson)
                writeByteArray(dos, card.frontJpeg)
                writeByteArray(dos, card.frontThumbJpeg)
                writeNullableByteArray(dos, card.backJpeg)
                writeNullableByteArray(dos, card.backThumbJpeg)
            }
        }
        val plainBytes = plainOut.toByteArray()
        val salt = CryptoEngine.generateSalt()
        val key = CryptoEngine.deriveKey(password, salt, CryptoEngine.BACKUP_PBKDF2_ITERATIONS)
        val encryptedBlob = try {
            CryptoEngine.encryptWithKey(plainBytes, key)
        } finally {
            CryptoEngine.wipe(plainBytes)
        }

        val archiveOut = ByteArrayOutputStream(MAGIC.size + salt.size + encryptedBlob.size)
        archiveOut.write(MAGIC)
        archiveOut.write(salt)
        archiveOut.write(encryptedBlob)
        return archiveOut.toByteArray()
    }

    fun decryptArchive(archiveBytes: ByteArray, password: CharArray): List<BackupCardPayload> {
        require(archiveBytes.size > MAGIC.size + CryptoEngine.SALT_BYTES + CryptoEngine.GCM_IV_BYTES + 17) {
            "Backup file is invalid or too short"
        }
        val header = archiveBytes.copyOfRange(0, MAGIC.size)
        require(header.contentEquals(MAGIC)) { "Unsupported backup file format" }

        val saltStart = MAGIC.size
        val blobStart = saltStart + CryptoEngine.SALT_BYTES
        val salt = archiveBytes.copyOfRange(saltStart, blobStart)
        val blob = archiveBytes.copyOfRange(blobStart, archiveBytes.size)

        val key = CryptoEngine.deriveKey(password, salt, CryptoEngine.BACKUP_PBKDF2_ITERATIONS)
        val plainBytes = CryptoEngine.decryptWithKey(blob, key)

        return try {
            DataInputStream(ByteArrayInputStream(plainBytes)).use { dis ->
                val formatVersion = dis.readInt()
                require(formatVersion == ARCHIVE_FORMAT_VERSION) { "Unsupported backup version" }
                val count = dis.readInt()
                require(count in 0..MAX_CARDS) { "Invalid card count in backup" }

                buildList(count) {
                    repeat(count) {
                        val meta = readByteArray(dis, 64 * 1024)
                        val front = readByteArray(dis, MAX_ENTRY_BYTES)
                        val frontThumb = readByteArray(dis, MAX_ENTRY_BYTES)
                        val back = readNullableByteArray(dis, MAX_ENTRY_BYTES)
                        val backThumb = readNullableByteArray(dis, MAX_ENTRY_BYTES)
                        add(
                            BackupCardPayload(
                                metadataJson = meta,
                                frontJpeg = front,
                                frontThumbJpeg = frontThumb,
                                backJpeg = back,
                                backThumbJpeg = backThumb,
                            )
                        )
                    }
                }
            }
        } finally {
            CryptoEngine.wipe(plainBytes)
        }
    }

    private fun writeByteArray(dos: DataOutputStream, bytes: ByteArray) {
        dos.writeInt(bytes.size)
        dos.write(bytes)
    }

    private fun writeNullableByteArray(dos: DataOutputStream, bytes: ByteArray?) {
        if (bytes == null) {
            dos.writeInt(-1)
        } else {
            writeByteArray(dos, bytes)
        }
    }

    private fun readByteArray(dis: DataInputStream, maxBytes: Int): ByteArray {
        val len = dis.readInt()
        require(len in 0..maxBytes) { "Invalid field size in backup" }
        return ByteArray(len).also { dis.readFully(it) }
    }

    private fun readNullableByteArray(dis: DataInputStream, maxBytes: Int): ByteArray? {
        val len = dis.readInt()
        if (len == -1) return null
        require(len in 0..maxBytes) { "Invalid field size in backup" }
        return ByteArray(len).also { dis.readFully(it) }
    }
}

class BackupManager(
    private val repository: CardRepository,
    private val imageStore: CardImageStore,
    private val session: VaultSession,
) {
    suspend fun exportToStream(outputStream: OutputStream, password: CharArray): Result<Int> =
        withContext(Dispatchers.IO) {
            val dek = session.getDekOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Vault is locked"))
            try {
                val entities = repository.getAllEntities()
                val payloads = mutableListOf<BackupCardPayload>()
                for (entity in entities) {
                    val record = repository.decryptEntity(entity, dek) ?: continue
                    val meta = repository.encodeMetadataJson(record)
                    val front = imageStore.readDecrypted(entity.frontImageFile, dek) ?: continue
                    val frontThumb = imageStore.readDecrypted(entity.frontThumbFile, dek) ?: continue
                    val back = entity.backImageFile?.let { imageStore.readDecrypted(it, dek) }
                    val backThumb = entity.backThumbFile?.let { imageStore.readDecrypted(it, dek) }
                    payloads.add(
                        BackupCardPayload(
                            metadataJson = meta,
                            frontJpeg = front,
                            frontThumbJpeg = frontThumb,
                            backJpeg = back,
                            backThumbJpeg = backThumb,
                        )
                    )
                }

                val archiveBytes = BackupCrypto.encryptArchive(payloads, password)
                try {
                    outputStream.write(archiveBytes)
                    outputStream.flush()
                } finally {
                    CryptoEngine.wipe(archiveBytes)
                    payloads.forEach {
                        CryptoEngine.wipe(it.metadataJson)
                        CryptoEngine.wipe(it.frontJpeg)
                        CryptoEngine.wipe(it.frontThumbJpeg)
                        CryptoEngine.wipe(it.backJpeg)
                        CryptoEngine.wipe(it.backThumbJpeg)
                    }
                }
                Result.success(payloads.size)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                CryptoEngine.wipe(dek)
                CryptoEngine.wipe(password)
            }
        }

    suspend fun importFromStream(
        inputStream: InputStream,
        password: CharArray,
        replaceExisting: Boolean,
    ): Result<Int> = withContext(Dispatchers.IO) {
        val dek = session.getDekOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Vault is locked"))
        try {
            val archiveBytes = inputStream.readBytes()
            val payloads = try {
                BackupCrypto.decryptArchive(archiveBytes, password)
            } finally {
                CryptoEngine.wipe(archiveBytes)
            }

            if (replaceExisting) {
                repository.eraseAllCards()
            }

            var restored = 0
            for (item in payloads) {
                val ok = repository.importRestoredCard(
                    metadataJson = item.metadataJson,
                    frontJpeg = item.frontJpeg,
                    frontThumbJpeg = item.frontThumbJpeg,
                    backJpeg = item.backJpeg,
                    backThumbJpeg = item.backThumbJpeg,
                    dek = dek,
                )
                if (ok) restored++
                CryptoEngine.wipe(item.metadataJson)
                CryptoEngine.wipe(item.frontJpeg)
                CryptoEngine.wipe(item.frontThumbJpeg)
                CryptoEngine.wipe(item.backJpeg)
                CryptoEngine.wipe(item.backThumbJpeg)
            }
            Result.success(restored)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            CryptoEngine.wipe(dek)
            CryptoEngine.wipe(password)
        }
    }
}
