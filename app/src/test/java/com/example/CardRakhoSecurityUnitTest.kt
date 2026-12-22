package com.example

import com.example.data.BackupCardPayload
import com.example.data.BackupCrypto
import com.example.data.CardImageStore
import com.example.data.CardType
import com.example.data.ExpiryCalculator
import com.example.data.ExpiryStatus
import com.example.security.CryptoEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import javax.crypto.AEADBadTagException

class CardRakhoSecurityUnitTest {

    @Test
    fun aesGcmRoundTripAndUniqueIv() {
        val key = CryptoEngine.generateDataKey()
        val plaintext = "CNIC 35202-1234567-1".toByteArray(Charsets.UTF_8)

        val enc1 = CryptoEngine.encrypt(plaintext, key)
        val enc2 = CryptoEngine.encrypt(plaintext, key)

        assertFalse("Each encryption must use a fresh random IV", enc1.contentEquals(enc2))
        assertArrayEquals(plaintext, CryptoEngine.decrypt(enc1, key))
        assertArrayEquals(plaintext, CryptoEngine.decrypt(enc2, key))
    }

    @Test(expected = AEADBadTagException::class)
    fun aesGcmRejectsTamperedCiphertext() {
        val key = CryptoEngine.generateDataKey()
        val enc = CryptoEngine.encrypt("Secret card".toByteArray(), key)
        enc[enc.lastIndex] = (enc[enc.lastIndex].toInt() xor 0xFF).toByte()
        CryptoEngine.decrypt(enc, key)
    }

    @Test
    fun backupArchiveRoundTripAndWrongPasswordRejection() {
        val cards = listOf(
            BackupCardPayload(
                metadataJson = """{"title":"My CNIC","type":"cnic"}""".toByteArray(Charsets.UTF_8),
                frontJpeg = byteArrayOf(1, 2, 3, 4, 5, 6),
                frontThumbJpeg = byteArrayOf(7, 8, 9),
                backJpeg = byteArrayOf(10, 11, 12, 13),
                backThumbJpeg = byteArrayOf(14, 15),
            ),
            BackupCardPayload(
                metadataJson = """{"title":"Passport","type":"passport"}""".toByteArray(Charsets.UTF_8),
                frontJpeg = byteArrayOf(21, 22, 23),
                frontThumbJpeg = byteArrayOf(24, 25),
                backJpeg = null,
                backThumbJpeg = null,
            ),
        )

        val archive = BackupCrypto.encryptArchive(cards, "StrongPass99".toCharArray())
        val restored = BackupCrypto.decryptArchive(archive, "StrongPass99".toCharArray())

        assertEquals(2, restored.size)
        assertArrayEquals(cards[0].metadataJson, restored[0].metadataJson)
        assertArrayEquals(cards[0].frontJpeg, restored[0].frontJpeg)
        assertArrayEquals(cards[0].backJpeg, restored[0].backJpeg)
        assertNull(restored[1].backJpeg)

        var wrongFailed = false
        try {
            BackupCrypto.decryptArchive(archive, "WrongPass99".toCharArray())
        } catch (_: AEADBadTagException) {
            wrongFailed = true
        }
        assertTrue("Wrong backup password must fail decryption", wrongFailed)
    }

    @Test
    fun expiryCalculatorLabels30DayWindow() {
        val today = LocalDate.of(2026, 6, 1)
        assertEquals(ExpiryStatus.NONE, ExpiryCalculator.status(null, today))
        assertEquals(ExpiryStatus.NONE, ExpiryCalculator.status("", today))
        assertEquals(ExpiryStatus.EXPIRED, ExpiryCalculator.status("2026-05-31", today))
        assertEquals(ExpiryStatus.EXPIRES_SOON, ExpiryCalculator.status("2026-06-01", today))
        assertEquals(ExpiryStatus.EXPIRES_SOON, ExpiryCalculator.status("2026-07-01", today))
        assertEquals(ExpiryStatus.VALID, ExpiryCalculator.status("2026-07-02", today))
    }

    @Test
    fun cardTypesExcludeBankAndPaymentCards() {
        val codes = CardType.entries.map { it.code.lowercase() }
        val names = CardType.entries.map { it.name.lowercase() }
        val forbidden = listOf("atm", "debit", "credit", "bank", "visa", "mastercard")
        for (word in forbidden) {
            assertFalse("Forbidden card type word found: $word", codes.any { it.contains(word) })
            assertFalse("Forbidden card type word found: $word", names.any { it.contains(word) })
        }
        assertEquals(8, CardType.entries.size)
    }

    @Test
    fun imageStoreEncryptsFilesAndBlocksPathTraversal() {
        val tempDir = Files.createTempDirectory("card_store_test").toFile()
        try {
            val store = CardImageStore(tempDir)
            val dek = CryptoEngine.generateDataKey()
            val plainJpeg = "JPEG_PLAIN_MARKER_BYTES_12345".toByteArray(Charsets.UTF_8)
            val name = store.newEncryptedFileName()

            store.writeEncrypted(name, plainJpeg, dek)
            val rawOnDisk = File(File(tempDir, "cards"), name).readBytes()
            assertFalse(
                "Plain bytes must never appear unencrypted on disk",
                String(rawOnDisk, Charsets.ISO_8859_1).contains("JPEG_PLAIN_MARKER_BYTES"),
            )

            val decrypted = store.readDecrypted(name, dek)
            assertNotNull(decrypted)
            assertArrayEquals(plainJpeg, decrypted)

            var traversalBlocked = false
            try {
                store.readDecrypted("../secret.txt", dek)
            } catch (_: IllegalArgumentException) {
                traversalBlocked = true
            }
            assertTrue("Path traversal must be rejected", traversalBlocked)

            store.deleteFile(name)
            assertNull(store.readDecrypted(name, dek))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
