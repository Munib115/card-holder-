package com.example

import android.app.Application
import com.example.data.AppDatabase
import com.example.data.AppPreferences
import com.example.data.BackupManager
import com.example.data.CardImageStore
import com.example.data.CardRepository
import com.example.security.KeystoreManager
import com.example.security.VaultKeyManager
import com.example.security.VaultSession

class CardRakhoApp : Application() {
    lateinit var preferences: AppPreferences
        private set
    lateinit var keystoreManager: KeystoreManager
        private set
    lateinit var keyManager: VaultKeyManager
        private set
    lateinit var session: VaultSession
        private set
    lateinit var database: AppDatabase
        private set
    lateinit var imageStore: CardImageStore
        private set
    lateinit var repository: CardRepository
        private set
    lateinit var backupManager: BackupManager
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        keystoreManager = KeystoreManager()
        keyManager = VaultKeyManager(preferences, keystoreManager)
        session = VaultSession(preferences)
        database = AppDatabase.create(this)
        imageStore = CardImageStore(filesDir)
        repository = CardRepository(database.cardDao(), imageStore, session)
        backupManager = BackupManager(repository, imageStore, session)
    }
}
