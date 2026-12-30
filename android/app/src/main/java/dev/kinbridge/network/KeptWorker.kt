package dev.kinbridge.network

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.kinbridge.KinBridgeApp
import java.util.concurrent.TimeUnit

/** Sends what was done on the screen, should the app have been gone before it came to it. */
class KeptWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if (KinBridgeApp.from(applicationContext).container.outboxProcessor.flushKept()) Result.success() else Result.retry()

    companion object {
        fun schedule(context: Context, id: String, until: Long) {
            val work = OneTimeWorkRequestBuilder<KeptWorker>().setInitialDelay((until - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(context).enqueueUniqueWork("kin_kept_$id", ExistingWorkPolicy.KEEP, work)
        }
    }
}
