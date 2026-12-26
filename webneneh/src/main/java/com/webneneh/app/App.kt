package com.webneneh.app

import android.app.Application
import android.content.res.Configuration

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        AlertJob.schedule(this)
    }

    /** The phone changed between light and dark, or changed language. */
    override fun onConfigurationChanged(new: Configuration) {
        super.onConfigurationChanged(new)
        NewsWidget.update(this)
    }
}
