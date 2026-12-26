package com.webneneh.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlin.concurrent.thread

/** Background check for alerts and the widget, about every 15 minutes: the shortest interval Android allows for this. */
class AlertJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "alert-job") {
            if (params.jobId == NOW) Repo.hurry()
            Repo.refresh(newsOnly = true)
            Notifier.check(this)
            NewsWidget.update(this)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val ID = 1
        private const val NOW = 3

        fun schedule(c: Context) {
            val js = c.getSystemService(JobScheduler::class.java)
            if (!Prefs(c).alerts && !NewsWidget.isPlaced(c)) { js.cancel(ID); return }
            if (js.getPendingJob(ID) != null) return
            js.schedule(JobInfo.Builder(ID, ComponentName(c, AlertJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60_000L)
                .setPersisted(true).build())
        }

        /** One check as soon as possible, for the widget's refresh button. */
        fun now(c: Context) {
            c.getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(NOW, ComponentName(c, AlertJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                // Android waits for a connection it has tested. Try anyway rather than leave the reader waiting.
                .setOverrideDeadline(3_000)
                .build())
        }
    }
}
