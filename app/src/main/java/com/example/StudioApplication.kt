package com.example

import android.app.Application
import com.example.data.local.SecureCredentialStore
import com.example.data.local.StudioDatabase

class StudioApplication : Application() {
    val database: StudioDatabase by lazy { StudioDatabase.getInstance(this) }
    val credentialStore: SecureCredentialStore by lazy { SecureCredentialStore(this) }
}
