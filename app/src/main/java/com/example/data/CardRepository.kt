package com.example.data

import com.example.security.CryptoEngine
import com.example.security.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

data class CardSaveRequest(
    val existingId: String? = null,
    val type: CardType,
    val customTypeName: String,
    val title: String,
    val holderName: String,
    val cardNumber: String,
    val expiryDateIso: String?,
    val isPinned: Boolean,
    /** New front image JPEG bytes (null when editing and keeping existing front photo). */
    val newFrontJpeg: ByteArray?,
    val newFrontThumbJpeg: ByteArray?,
    /** New back image JPEG bytes (null when unchanged or removed). */
    val newBackJpeg: ByteArray?,
    val newBackThumbJpeg: ByteArray?,
    val removeBackImage: Boolean = false,
)

/**
 * Encrypts and decrypts all card fields and images using the active in-memory DEK.
 * Never logs any card fields or image content.
 */
class CardRepository(
    private val dao: CardDao,
    private val imageStore: CardImageStore,
    private val session: VaultSession,
) {
    /**
     * Reactive stream of decrypted cards, sorted with pinned cards on top, then most recently updated.
     * Emits an empty list whenever the vault is locked.
     */
    fun observeCards(): Flow<List<CardRecord>> =
        combine(dao.observeAll(), session.isUnlocked) { entities, unlocked ->
            if (!unlocked) return@combine emptyList()
            val dek = session.getDekOrNull() ?: return@combine emptyList()
            try {
                entities.mapNotNull { entity -> decryptEntity(entity, dek) }
                    .sortedWith(
                        compareByDescending<CardRecord> { it.isPinned }
                            .thenByDescending { it.updatedAtEpochMs }
                    )
            } finally {
                CryptoEngine.wipe(dek)
            }
        }.flowOn(Dispatchers.Default)

    suspend fun getCardById(id: String): CardRecord? = withContext(Dispatchers.IO) {
        val dek = session.getDekOrNull() ?: return@withContext null
        try {
            val entity = dao.getById(id) ?: return@withContext null
            decryptEntity(entity, dek)
        } finally {
            CryptoEngine.wipe(dek)
        }
    }

    suspend fun saveCard(request: CardSaveRequest): Result<CardRecord> = withContext(Dispatchers.IO) {
        val dek = session.getDekOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Vault is locked"))
        try {
            val now = System.currentTimeMillis()
            val existing = request.existingId?.let { dao.getById(it) }
            val id = existing?.id ?: UUID.randomUUID().toString()
            val createdAt = existing?.createdAtEpochMs ?: now

            val frontFile: String
            val frontThumbFile: String
            if (request.newFrontJpeg != null && request.newFrontThumbJpeg != null) {
                frontFile = imageStore.newEncryptedFileName()
                frontThumbFile = imageStore.newEncryptedFileName()
                imageStore.writeEncrypted(frontFile, request.newFrontJpeg, dek)
                imageStore.writeEncrypted(frontThumbFile, request.newFrontThumbJpeg, dek)
                if (existing != null) {
                    imageStore.deleteFile(existing.frontImageFile)
                    imageStore.deleteFile(existing.frontThumbFile)
                }
            } else {
                frontFile = existing?.frontImageFile
                    ?: return@withContext Result.failure(IllegalArgumentException("Front image required"))
                frontThumbFile = existing.frontThumbFile
            }

            val backFile: String?
            val backThumbFile: String?
            when {
                request.removeBackImage -> {
                    imageStore.deleteFile(existing?.backImageFile)
                    imageStore.deleteFile(existing?.backThumbFile)
                    backFile = null
                    backThumbFile = null
                }
                request.newBackJpeg != null && request.newBackThumbJpeg != null -> {
                    backFile = imageStore.newEncryptedFileName()
                    backThumbFile = imageStore.newEncryptedFileName()
                    imageStore.writeEncrypted(backFile, request.newBackJpeg, dek)
                    imageStore.writeEncrypted(backThumbFile, request.newBackThumbJpeg, dek)
                    imageStore.deleteFile(existing?.backImageFile)
                    imageStore.deleteFile(existing?.backThumbFile)
                }
                else -> {
                    backFile = existing?.backImageFile
                    backThumbFile = existing?.backThumbFile
                }
            }

            val record = CardRecord(
                id = id,
                type = request.type,
                customTypeName = if (request.type == CardType.OTHER) request.customTypeName.trim() else "",
                title = request.title.trim(),
                holderName = request.holderName.trim(),
                cardNumber = request.cardNumber.trim(),
                expiryDateIso = request.expiryDateIso?.takeIf { it.isNotBlank() },
                isPinned = request.isPinned,
                frontImageFile = frontFile,
                frontThumbFile = frontThumbFile,
                backImageFile = backFile,
                backThumbFile = backThumbFile,
                createdAtEpochMs = createdAt,
                updatedAtEpochMs = now,
            )
            val entity = encryptRecord(record, dek)
            dao.upsert(entity)
            Result.success(record)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            CryptoEngine.wipe(dek)
        }
    }

    suspend fun setPinned(cardId: String, pinned: Boolean): Boolean = withContext(Dispatchers.IO) {
        val dek = session.getDekOrNull() ?: return@withContext false
        try {
            val existing = dao.getById(cardId) ?: return@withContext false
            val record = decryptEntity(existing, dek) ?: return@withContext false
            val updated = record.copy(isPinned = pinned, updatedAtEpochMs = System.currentTimeMillis())
            dao.upsert(encryptRecord(updated, dek))
            true
        } finally {
            CryptoEngine.wipe(dek)
        }
    }

    suspend fun deleteCard(cardId: String): Boolean = withContext(Dispatchers.IO) {
        val existing = dao.getById(cardId) ?: return@withContext false
        dao.deleteById(cardId)
        imageStore.deleteFile(existing.frontImageFile)
        imageStore.deleteFile(existing.frontThumbFile)
        imageStore.deleteFile(existing.backImageFile)
        imageStore.deleteFile(existing.backThumbFile)
        true
    }

    suspend fun readDecryptedImage(fileName: String?): ByteArray? = withContext(Dispatchers.IO) {
        if (fileName.isNullOrBlank()) return@withContext null
        val dek = session.getDekOrNull() ?: return@withContext null
        try {
            imageStore.readDecrypted(fileName, dek)
        } finally {
            CryptoEngine.wipe(dek)
        }
    }

    suspend fun eraseAllCards() = withContext(Dispatchers.IO) {
        dao.deleteAll()
        imageStore.deleteAllFiles()
    }

    suspend fun getAllEntities(): List<CardEntity> = withContext(Dispatchers.IO) {
        dao.getAll()
    }

    suspend fun importRestoredCard(
        metadataJson: ByteArray,
        frontJpeg: ByteArray,
        frontThumbJpeg: ByteArray,
        backJpeg: ByteArray?,
        backThumbJpeg: ByteArray?,
        dek: ByteArray,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject(String(metadataJson, Charsets.UTF_8))
            val now = System.currentTimeMillis()
            val frontFile = imageStore.newEncryptedFileName()
            val frontThumbFile = imageStore.newEncryptedFileName()
            imageStore.writeEncrypted(frontFile, frontJpeg, dek)
            imageStore.writeEncrypted(frontThumbFile, frontThumbJpeg, dek)

            val backFile: String?
            val backThumbFile: String?
            if (backJpeg != null && backThumbJpeg != null) {
                backFile = imageStore.newEncryptedFileName()
                backThumbFile = imageStore.newEncryptedFileName()
                imageStore.writeEncrypted(backFile, backJpeg, dek)
                imageStore.writeEncrypted(backThumbFile, backThumbJpeg, dek)
            } else {
                backFile = null
                backThumbFile = null
            }

            val encryptedPayload = CryptoEngine.encrypt(metadataJson, dek)
            val entity = CardEntity(
                id = UUID.randomUUID().toString(),
                encryptedPayload = encryptedPayload,
                frontImageFile = frontFile,
                frontThumbFile = frontThumbFile,
                backImageFile = backFile,
                backThumbFile = backThumbFile,
                createdAtEpochMs = json.optLong("createdAt", now),
                updatedAtEpochMs = json.optLong("updatedAt", now),
            )
            dao.upsert(entity)
            true
        }.getOrDefault(false)
    }

    fun encodeMetadataJson(record: CardRecord): ByteArray =
        JSONObject().apply {
            put("type", record.type.code)
            put("customType", record.customTypeName)
            put("title", record.title)
            put("holderName", record.holderName)
            put("cardNumber", record.cardNumber)
            put("expiryDate", record.expiryDateIso ?: "")
            put("isPinned", record.isPinned)
            put("createdAt", record.createdAtEpochMs)
            put("updatedAt", record.updatedAtEpochMs)
        }.toString().toByteArray(Charsets.UTF_8)

    fun decryptEntity(entity: CardEntity, dek: ByteArray): CardRecord? =
        runCatching {
            val raw = CryptoEngine.decrypt(entity.encryptedPayload, dek)
            val json = try {
                JSONObject(String(raw, Charsets.UTF_8))
            } finally {
                CryptoEngine.wipe(raw)
            }
            CardRecord(
                id = entity.id,
                type = CardType.fromCode(json.optString("type")),
                customTypeName = json.optString("customType", ""),
                title = json.optString("title", ""),
                holderName = json.optString("holderName", ""),
                cardNumber = json.optString("cardNumber", ""),
                expiryDateIso = json.optString("expiryDate", "").takeIf { it.isNotBlank() },
                isPinned = json.optBoolean("isPinned", false),
                frontImageFile = entity.frontImageFile,
                frontThumbFile = entity.frontThumbFile,
                backImageFile = entity.backImageFile,
                backThumbFile = entity.backThumbFile,
                createdAtEpochMs = entity.createdAtEpochMs,
                updatedAtEpochMs = entity.updatedAtEpochMs,
            )
        }.getOrNull()

    private fun encryptRecord(record: CardRecord, dek: ByteArray): CardEntity {
        val raw = encodeMetadataJson(record)
        val encrypted = try {
            CryptoEngine.encrypt(raw, dek)
        } finally {
            CryptoEngine.wipe(raw)
        }
        return CardEntity(
            id = record.id,
            encryptedPayload = encrypted,
            frontImageFile = record.frontImageFile,
            frontThumbFile = record.frontThumbFile,
            backImageFile = record.backImageFile,
            backThumbFile = record.backThumbFile,
            createdAtEpochMs = record.createdAtEpochMs,
            updatedAtEpochMs = record.updatedAtEpochMs,
        )
    }
}
