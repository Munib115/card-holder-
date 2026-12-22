# Card Rakho

Private, offline card wallet for Android. Save photos of important Pakistani ID and document cards locally, encrypted on your device. No internet permission, no backend, no analytics, no ads.

## Security Architecture

- **No network access:** `INTERNET` permission is explicitly removed from the merged manifest (`tools:node="remove"`), and no Firebase, HTTP, analytics, or crash SDKs are included.
- **Encryption:** A single random 256-bit data encryption key (DEK) encrypts all card images, thumbnails, and sensitive metadata fields (title, holder name, card number, custom type, notes, expiry date) with **AES-256-GCM** using a unique random 96-bit IV per value.
- **Key wrapping:** The DEK is never stored in plain form. It is stored wrapped in two ways:
  1. **Fingerprint (Biometric):** Wrapped with an Android Keystore AES-256-GCM key configured with `setUserAuthenticationRequired(true)` and `setInvalidatedByBiometricEnrollment(true)`, used only through `BiometricPrompt.CryptoObject`.
  2. **App PIN:** Wrapped with a key derived from the 6-digit PIN via **PBKDF2WithHmacSHA256** (random 16-byte salt, 120,000 iterations), and that wrapped blob is wrapped again by a device-bound Android Keystore AES-256-GCM key.
- **Biometric strength note (`BIOMETRIC_STRONG`):** Card Rakho uses `BiometricManager.Authenticators.BIOMETRIC_STRONG` exclusively (never `BIOMETRIC_WEAK`) and does not implement any face-unlock feature or wording. However, on some Android devices the manufacturer classifies their face-recognition hardware as Class 3 (`BIOMETRIC_STRONG`), so the Android system prompt may still offer face unlock alongside fingerprint on those phones.
- **Fingerprint enrollment changes:** If fingerprints are added or removed and the Keystore key is invalidated, the app clears the invalidated biometric key, asks for the 6-digit app PIN, and re-enables fingerprint wrapping from the PIN-unlocked DEK.
- **Brute-force delay:** Wrong PIN attempts trigger an increasing delay saved persistently across app restarts (30s, 2m, 5m, 15m, 30m).
- **Screen and backup protection:** `FLAG_SECURE` is set on every screen, `android:allowBackup="false"`, and `data_extraction_rules.xml` / `backup_rules.xml` exclude all app domains. Card files live only in internal app storage (`filesDir/cards/`), never in gallery, cache, or external storage. Temporary camera files are deleted immediately after encryption.
- **Exported backups:** User-initiated backups write a single password-encrypted archive via the Android Storage Access Framework (`PBKDF2WithHmacSHA256` with random salt + `AES-256-GCM`), verified on restore.

## Card Types

CNIC, Driving Licence, University/Student Card, Passport, Employee Card, Vehicle Registration, Health Insurance, Other (custom name). Bank/payment cards are intentionally excluded.

## Languages

English and Urdu (`values-ur`) with full right-to-left (RTL) layout support.
