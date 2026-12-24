package com.webneneh.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlin.concurrent.thread

/** Background check about every 15 minutes, the shortest interval Android allows for this. */
class AlertJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "alert-job") {
            Repo.refresh(newsOnly = true)
            Notifier.check(this)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val ID = 1

        fun schedule(c: Context) {
            val js = c.getSystemService(JobScheduler::class.java)
            if (!Prefs(c).alerts) { js.cancel(ID); return }
            if (js.getPendingJob(ID) != null) return
            js.schedule(JobInfo.Builder(ID, ComponentName(c, AlertJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60_000L)
                .setPersisted(true).build())
        }
    }
}
