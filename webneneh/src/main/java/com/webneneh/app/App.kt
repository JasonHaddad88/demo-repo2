package com.webneneh.app

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        AlertJob.schedule(this)
    }
}
