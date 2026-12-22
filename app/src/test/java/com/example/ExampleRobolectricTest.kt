package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppLanguage
import com.example.data.AppPreferences
import com.example.security.CryptoEngine
import com.example.security.DeviceKeyWrapper
import com.example.security.KeystoreManager
import com.example.security.PinUnlockResult
import com.example.security.VaultKeyManager
import com.example.util.LocaleHelper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private class InMemoryDeviceWrapper : DeviceKeyWrapper {
        private val key = CryptoEngine.generateDataKey()
        override fun wrap(data: ByteArray): ByteArray = CryptoEngine.encrypt(data, key)
        override fun unwrap(blob: ByteArray): ByteArray = CryptoEngine.decrypt(blob, key)
        override fun deleteKey() {}
    }

    @Test
    fun `app name and urdu locale resolve properly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Card Rakho", context.getString(R.string.app_name))

        val urduContext = LocaleHelper.wrapContext(context, AppLanguage.URDU)
        assertEquals("کارڈ رکھو", urduContext.getString(R.string.app_name))
        assertTrue(LocaleHelper.isRtl(urduContext))
    }

    @Test
    fun `pin backoff persists across restarts and increases`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = AppPreferences(context)
        prefs.clearAllPreservingAppearance()

        var fakeNow = 1_000_000L
        val wrapper = InMemoryDeviceWrapper()
        val keystore = KeystoreManager()
        val manager1 = VaultKeyManager(prefs, keystore, wrapper) { fakeNow }

        val originalDek = manager1.setupWithPin("123456".toCharArray())

        // 1st and 2nd wrong attempts: no delay yet
        assertTrue(manager1.unlockWithPin("000000".toCharArray()) is PinUnlockResult.WrongPin)
        val w2 = manager1.unlockWithPin("000000".toCharArray()) as PinUnlockResult.WrongPin
        assertEquals(0L, w2.remainingWaitMs)

        // 3rd wrong attempt: 5s delay
        val w3 = manager1.unlockWithPin("000000".toCharArray()) as PinUnlockResult.WrongPin
        assertEquals(5_000L, w3.remainingWaitMs)

        // Simulate app restart with a fresh VaultKeyManager instance
        val manager2 = VaultKeyManager(prefs, keystore, wrapper) { fakeNow }
        val blocked = manager2.unlockWithPin("123456".toCharArray())
        assertTrue("Lockout must persist across restarts", blocked is PinUnlockResult.LockedOut)

        // Advance time past delay -> unlock succeeds with exact same DEK
        fakeNow += 5_500L
        val unlocked = manager2.unlockWithPin("123456".toCharArray()) as PinUnlockResult.Success
        assertArrayEquals(originalDek, unlocked.dek)

        // Change PIN -> old fails, new succeeds with same DEK
        val changed = manager2.changePin("123456".toCharArray(), "654321".toCharArray(), originalDek)
        assertTrue(changed is PinUnlockResult.Success)
        assertTrue(manager2.unlockWithPin("123456".toCharArray()) is PinUnlockResult.WrongPin)
        val afterChange = manager2.unlockWithPin("654321".toCharArray()) as PinUnlockResult.Success
        assertArrayEquals(originalDek, afterChange.dek)
    }
}
