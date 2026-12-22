package com.example.data

import androidx.annotation.StringRes
import com.example.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Allowed card types only. Payment cards (ATM, debit, credit) are intentionally excluded.
 */
enum class CardType(val code: String, @StringRes val labelRes: Int) {
    CNIC("cnic", R.string.card_type_cnic),
    DRIVING_LICENCE("driving_licence", R.string.card_type_driving_licence),
    STUDENT("student", R.string.card_type_student),
    PASSPORT("passport", R.string.card_type_passport),
    EMPLOYEE("employee", R.string.card_type_employee),
    VEHICLE_REGISTRATION("vehicle_registration", R.string.card_type_vehicle_reg),
    HEALTH_INSURANCE("health_insurance", R.string.card_type_health_insurance),
    OTHER("other", R.string.card_type_other);

    companion object {
        fun fromCode(code: String?): CardType =
            entries.firstOrNull { it.code == code } ?: OTHER
    }
}

enum class ExpiryStatus {
    NONE,
    VALID,
    EXPIRES_SOON,
    EXPIRED,
}

object ExpiryCalculator {
    const val EXPIRES_SOON_DAYS = 30L

    fun status(expiryDateIso: String?, today: LocalDate = LocalDate.now()): ExpiryStatus {
        val date = parseIsoDate(expiryDateIso) ?: return ExpiryStatus.NONE
        val daysRemaining = ChronoUnit.DAYS.between(today, date)
        return when {
            daysRemaining < 0L -> ExpiryStatus.EXPIRED
            daysRemaining <= EXPIRES_SOON_DAYS -> ExpiryStatus.EXPIRES_SOON
            else -> ExpiryStatus.VALID
        }
    }

    fun parseIsoDate(iso: String?): LocalDate? {
        if (iso.isNullOrBlank()) return null
        return runCatching { LocalDate.parse(iso.trim()) }.getOrNull()
    }
}

/**
 * Decrypted in-memory representation of a saved card.
 * Never persisted directly in Room, SavedStateHandle, or logs.
 */
data class CardRecord(
    val id: String,
    val type: CardType,
    val customTypeName: String = "",
    val title: String,
    val holderName: String = "",
    val cardNumber: String = "",
    val expiryDateIso: String? = null,
    val isPinned: Boolean = false,
    val frontImageFile: String,
    val frontThumbFile: String,
    val backImageFile: String? = null,
    val backThumbFile: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    val hasBackImage: Boolean
        get() = !backImageFile.isNullOrBlank()
}
