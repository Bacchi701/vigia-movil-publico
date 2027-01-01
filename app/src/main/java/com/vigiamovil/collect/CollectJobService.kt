package com.vigiamovil.collect

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.vigiamovil.VigiaApplication
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

private const val JOB_ID = 1
private val PERIOD_MILLIS = TimeUnit.HOURS.toMillis(6)

/** La recolección periódica. La despierta el sistema: Vigía no deja nada funcionando. */
class CollectJobService : JobService() {
    private val scope = MainScope()
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val repository = (application as VigiaApplication).container.repository
        work = scope.launch {
            repository.collectNow()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        // Es periódica: ya volverá en el siguiente periodo.
        return false
    }

    companion object {
        /** No la vuelve a programar si ya está pendiente: eso reiniciaría la cuenta de las 6 horas. */
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB_ID) != null) return
            scheduler.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(context, CollectJobService::class.java))
                    .setPeriodic(PERIOD_MILLIS)
                    .setPersisted(true)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
        }
    }
}
