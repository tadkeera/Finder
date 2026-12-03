package com.finder.smartfiles.indexing

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.finder.smartfiles.FinderApp
import com.finder.smartfiles.MainActivity
import com.finder.smartfiles.R
import java.util.concurrent.TimeUnit

/**
 * Background indexing worker. Runs [IndexingService] under WorkManager with:
 *  - a low-priority foreground notification (survives long scans),
 *  - battery/network constraints for the periodic run,
 *  - cancel support via WorkManager.
 */
class IndexingWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val fullScan = inputData.getBoolean(KEY_FULL_SCAN, true)
        val deepScan = inputData.getBoolean(KEY_DEEP_SCAN, false)
        // Hard guarantee: never index on low battery while unplugged.
        val bm = applicationContext.getSystemService(android.os.BatteryManager::class.java)
        val charging = bm?.isCharging == true
        val capacity = bm?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
        if (capacity <= 15 && !charging) return Result.retry()
        return try {
            setForeground(createForegroundInfo())
            val app = applicationContext as FinderApp
            val service = IndexingService(
                context = applicationContext,
                db = app.container.database,
                ocrEnabled = { app.container.ocrEnabled() }
            )
            service.run(fullScan = fullScan, deepScan = deepScan)
            Result.success()
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) Result.failure()
            else Result.retry()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = createForegroundInfo()

    private fun createForegroundInfo(): ForegroundInfo {
        val channelId = "finder_indexing"
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "File indexing", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val intent = Intent(applicationContext, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            applicationContext, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.drawable.ic_indexing)
            .setContentTitle(applicationContext.getString(R.string.indexing_notification_title))
            .setContentText(applicationContext.getString(R.string.indexing_notification_text))
            .setOngoing(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_FULL_SCAN = "full_scan"
        const val KEY_DEEP_SCAN = "deep_scan"
        private const val NOTIFICATION_ID = 1001
        private const val UNIQUE_PERIODIC = "finder_periodic_index"
        private const val UNIQUE_ONCE = "finder_index_now"

        /**
         * Trigger an on-demand indexing run.
         * [fullScan] prunes missing files; [deepScan] enables OCR of images
         * and scanned PDFs (slower, one-time).
         */
        fun enqueueNow(context: Context, fullScan: Boolean = true, deepScan: Boolean = false) {
            val req = OneTimeWorkRequestBuilder<IndexingWorker>()
                .setInputData(workDataOf(KEY_FULL_SCAN to fullScan, KEY_DEEP_SCAN to deepScan))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_ONCE, androidx.work.ExistingWorkPolicy.REPLACE, req)
        }

        /** Battery-friendly periodic incremental indexing: daily, only while charging. */
        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<IndexingWorker>(24, TimeUnit.HOURS)
                .setConstraints(
                    androidx.work.Constraints.Builder()
                        .setRequiresCharging(true)      // zero battery impact
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .setInputData(workDataOf(KEY_FULL_SCAN to false, KEY_DEEP_SCAN to false))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelAllWorkByTag(UNIQUE_ONCE)
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PERIODIC)
        }
    }
}
