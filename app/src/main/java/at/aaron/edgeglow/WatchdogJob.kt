package at.aaron.edgeglow

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/** Prüft regelmäßig, ob der Rand noch läuft, und startet ihn sonst neu. */
class WatchdogJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        BatteryLog.sample(this)
        if (!OverlayService.running && OverlayService.wanted(this)) CrashLog.note(this, "Wächter: Dienst war beendet → Neustart")
        OverlayService.sync(this)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = true

    companion object {
        private const val PERIODIC_ID = 7001
        private const val ONESHOT_ID = 7002

        fun schedulePeriodic(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            if (js.getPendingJob(PERIODIC_ID) != null) return
            try {
                js.schedule(
                    JobInfo.Builder(PERIODIC_ID, ComponentName(ctx, WatchdogJob::class.java))
                        .setPeriodic(15 * 60 * 1000L)
                        .setPersisted(true)
                        .build()
                )
            } catch (e: Throwable) {
                CrashLog.write(ctx, "Wächter planen", e)
            }
        }

        fun scheduleSoon(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            try {
                js.schedule(
                    JobInfo.Builder(ONESHOT_ID, ComponentName(ctx, WatchdogJob::class.java))
                        .setMinimumLatency(1500)
                        .setOverrideDeadline(10_000)
                        .build()
                )
            } catch (e: Throwable) {
                CrashLog.write(ctx, "Wächter (sofort) planen", e)
            }
        }
    }
}
