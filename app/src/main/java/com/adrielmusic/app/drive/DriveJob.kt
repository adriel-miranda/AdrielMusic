package com.adrielmusic.app.drive

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.adrielmusic.app.AdrielMusicApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Continua o trabalho do Drive com o app fechado, só no Wi-Fi e com o celular carregando. O Android dá alguns minutos de cada
 * vez; de onde parou, continua na seguinte. Depois de reiniciar o celular, volta quando o app abre.
 */
class DriveJob : JobService() {
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as AdrielMusicApp
        job = app.scope.launch {
            try {
                // As que foram baixadas no celular com o app fechado também entram.
                app.repository.sync(addNew = app.settings.settings.value.autoScan)
                app.drive.chores()
                // O Android só deixa apagar das pastas do celular com o app aberto; aqui saem as de dentro dele.
                app.drive.autoFree()
            } finally { jobFinished(params, false) }
        }
        return true
    }

    /** Verdadeiro: o que faltou é marcado de novo. */
    override fun onStopJob(params: JobParameters): Boolean { job?.cancel(); return true }

    companion object {
        const val ID = 22

        fun update(context: Context, on: Boolean) {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            if (!on) return jobs.cancel(ID)
            if (jobs.getPendingJob(ID) != null) return
            jobs.schedule(
                JobInfo.Builder(ID, ComponentName(context, DriveJob::class.java)).setPeriodic(3 * 60 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresCharging(true).setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_LINEAR).build(),
            )
        }
    }
}
