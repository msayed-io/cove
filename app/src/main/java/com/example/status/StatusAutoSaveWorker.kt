package com.example.status

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.api.NetworkModule
import com.example.hasStoragePermission
import java.util.concurrent.TimeUnit

/**
 * Periodic (15 min minimum) and immediate background worker for optional WhatsApp status auto-save.
 * Requires no network constraint and emits one grouped Cove-styled notification when new items
 * are saved.
 */
class StatusAutoSaveWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!WhatsAppStatusStore.isAutoSaveEnabled(ctx)) {
            return Result.success()
        }

        val hasPermission = hasStoragePermission(ctx)
        val loadResult = WhatsAppStatusRepository.loadStatuses(ctx, hasPermission)
        val unsaved = loadResult.items.filter { !it.isSaved }
        if (unsaved.isEmpty()) {
            return Result.success()
        }

        var savedCount = 0
        for (item in unsaved) {
            if (!WhatsAppStatusStore.isAutoSaveEnabled(ctx)) break
            val result = WhatsAppStatusRepository.saveStatus(
                context = ctx,
                item = item,
                refreshGalleryIndex = false
            )
            if (result is StatusSaveResult.Saved) {
                savedCount++
            }
        }

        if (savedCount > 0) {
            NetworkModule.downloadRepository.scanDownloadedFiles()
            showGroupedAutoSaveNotification(ctx, savedCount)
        }

        return Result.success()
    }

    companion object {
        private const val TAG = "StatusAutoSaveWorker"
        private const val PERIODIC_WORK_NAME = "cove_wa_status_auto_save_periodic"
        private const val IMMEDIATE_WORK_NAME = "cove_wa_status_auto_save_immediate"
        const val CHANNEL_WA_STATUS = "cove_whatsapp_status_channel"
        private const val NOTIFICATION_ID = 77_401
        private const val GROUP_KEY = "com.cove.app.WA_STATUS_AUTO_SAVE"

        fun setAutoSaveSchedule(context: Context, enabled: Boolean) {
            val appCtx = context.applicationContext
            val wm = WorkManager.getInstance(appCtx)
            if (enabled) {
                val periodic = PeriodicWorkRequestBuilder<StatusAutoSaveWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.NONE)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    periodic
                )
                triggerImmediateCheck(appCtx)
            } else {
                wm.cancelUniqueWork(PERIODIC_WORK_NAME)
                wm.cancelUniqueWork(IMMEDIATE_WORK_NAME)
            }
        }

        fun triggerImmediateIfEnabled(context: Context) {
            val appCtx = context.applicationContext
            if (WhatsAppStatusStore.isAutoSaveEnabled(appCtx)) {
                triggerImmediateCheck(appCtx)
            }
        }

        private fun triggerImmediateCheck(context: Context) {
            val immediate = OneTimeWorkRequestBuilder<StatusAutoSaveWorker>()
                .setConstraints(Constraints.NONE)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                immediate
            )
        }

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_WA_STATUS,
                "الحفظ التلقائي لستوريات واتساب",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "إشعار مجمّع عند حفظ ستوريات واتساب الجديدة تلقائياً"
                enableVibration(false)
            }
            manager.createNotificationChannel(channel)
        }

        fun showGroupedAutoSaveNotification(context: Context, savedCount: Int) {
            try {
                ensureChannel(context)
                val title = formatAutoSavedTitle(savedCount)
                val subtext = "تمت إضافتها إلى ملفاتي في Cove"

                val remoteViews = RemoteViews(context.packageName, R.layout.notification_custom_complete)
                remoteViews.setTextViewText(R.id.notification_title, title)
                remoteViews.setTextViewText(R.id.notification_subtext, subtext)
                remoteViews.setImageViewResource(R.id.notification_status_icon, R.drawable.ic_green_check_circle)

                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("tab", "HISTORY")
                }
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    NOTIFICATION_ID,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val largeIcon = runCatching {
                    BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
                }.getOrNull()

                val notification = NotificationCompat.Builder(context, CHANNEL_WA_STATUS)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setLargeIcon(largeIcon)
                    .setContentTitle(title)
                    .setContentText(subtext)
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(remoteViews)
                    .setCustomBigContentView(remoteViews)
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setGroup(GROUP_KEY)
                    .build()

                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            } catch (se: SecurityException) {
                Log.w(TAG, "Notification permission not granted", se)
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to post auto-save notification", t)
            }
        }

        fun formatAutoSavedTitle(savedCount: Int): String = "تم حفظ $savedCount ستوري"
    }
}
