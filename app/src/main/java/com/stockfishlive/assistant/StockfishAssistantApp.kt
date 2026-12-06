package com.stockfishlive.assistant

import android.app.Application
import com.stockfishlive.assistant.service.AssistantCoordinator

class StockfishAssistantApp : Application() {

    lateinit var coordinator: AssistantCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        coordinator = AssistantCoordinator(applicationContext)
    }

    override fun onTerminate() {
        coordinator.shutdown()
        super.onTerminate()
    }
}
