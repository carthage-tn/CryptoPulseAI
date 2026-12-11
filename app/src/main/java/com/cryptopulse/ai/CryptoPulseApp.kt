package com.cryptopulse.ai

import android.app.Application
import com.cryptopulse.ai.data.Repository

/** Application class. Package name is kept so the new APK installs over the old one. */
class CryptoPulseApp : Application() {
    lateinit var repo: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repository(this)
    }
}
