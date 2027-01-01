package com.vigiamovil

import android.app.Application
import com.vigiamovil.collect.CollectJobService

class VigiaApplication : Application() {
    val container by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        CollectJobService.schedule(this)
    }
}
