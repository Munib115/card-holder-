package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Room table holding only opaque IDs, encrypted metadata payload, and encrypted image filenames.
 * All card fields (type, custom type, title, holder name, number, expiry, pinned flag)
 * live inside encryptedPayload encrypted with AES-256-GCM.
 */
@Entity(tableName = "cards")
data class CardEntity(
    @PrimaryKey val id: String,
    val encryptedPayload: ByteArray,
    val frontImageFile: String,
    val frontThumbFile: String,
    val backImageFile: String?,
    val backThumbFile: String?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CardEntity) return false
        return id == other.id &&
            encryptedPayload.contentEquals(other.encryptedPayload) &&
            frontImageFile == other.frontImageFile &&
            frontThumbFile == other.frontThumbFile &&
            backImageFile == other.backImageFile &&
            backThumbFile == other.backThumbFile &&
            createdAtEpochMs == other.createdAtEpochMs &&
            updatedAtEpochMs == other.updatedAtEpochMs
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + encryptedPayload.contentHashCode()
        result = 31 * result + frontImageFile.hashCode()
        result = 31 * result + frontThumbFile.hashCode()
        result = 31 * result + (backImageFile?.hashCode() ?: 0)
        result = 31 * result + (backThumbFile?.hashCode() ?: 0)
        result = 31 * result + createdAtEpochMs.hashCode()
        result = 31 * result + updatedAtEpochMs.hashCode()
        return result
    }
}
