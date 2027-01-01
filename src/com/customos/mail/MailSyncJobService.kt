/*
 * SPDX-FileCopyrightText: 2026 CustomOS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.customos.mail

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MailSyncJobService : JobService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var syncJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        syncJob?.cancel()
        syncJob = serviceScope.launch {
            try {
                val appContext = applicationContext
                ensureNotificationChannel(appContext)
                val accounts = MailAccountStore.loadAccounts(appContext)
                for (account in accounts) {
                    runCatching {
                        val headers = ImapSmtpClient.fetchHeaders(appContext, account, LogicalFolder.INBOX)
                        if (headers.isEmpty()) return@runCatching
                        MailAccountStore.saveCachedHeaders(appContext, account.id, LogicalFolder.INBOX.name, headers)

                        val maxUid = headers.maxOfOrNull { it.uid } ?: 0L
                        val lastSeenUid = MailAccountStore.getLastNotifiedUid(appContext, account.id)
                        if (lastSeenUid == 0L) {
                            // First background sync: establish baseline without notifying old mail
                            MailAccountStore.setLastNotifiedUid(appContext, account.id, maxUid)
                            return@runCatching
                        }
                        if (maxUid > lastSeenUid) {
                            val newUnread = headers.filter { it.uid > lastSeenUid && !it.seen }
                            if (newUnread.isNotEmpty()) {
                                postNewMailNotification(appContext, account, newUnread)
                            }
                            MailAccountStore.setLastNotifiedUid(appContext, account.id, maxUid)
                        }
                    }.onFailure { err ->
                        Log.w(TAG, "Background sync failed for ${account.email}: ${err.message}")
                    }
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        syncJob?.cancel()
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private fun postNewMailNotification(
        context: Context,
        account: MailAccount,
        newMessages: List<MailHeader>,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val launchIntent = Intent(context, CustomMailActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_ACCOUNT_ID, account.id)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            account.id.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setSubText(account.email)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_EMAIL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (newMessages.size == 1) {
            val msg = newMessages.first()
            val sender = msg.from.substringBefore('<').trim().trim('"').ifBlank { msg.from }
            builder
                .setContentTitle(sender)
                .setContentText(msg.subject.ifBlank { context.getString(R.string.no_subject) })
        } else {
            val title = context.getString(R.string.notif_new_messages_title, newMessages.size)
            val inboxStyle = NotificationCompat.InboxStyle().setBigContentTitle(title)
            newMessages.take(5).forEach { msg ->
                val sender = msg.from.substringBefore('<').trim().trim('"').ifBlank { msg.from }
                val subj = msg.subject.ifBlank { context.getString(R.string.no_subject) }
                inboxStyle.addLine("$sender — $subj")
            }
            val latest = newMessages.first()
            builder
                .setContentTitle(title)
                .setContentText(latest.subject.ifBlank { context.getString(R.string.no_subject) })
                .setNumber(newMessages.size)
                .setStyle(inboxStyle)
        }

        nm.notify(NOTIF_ID_BASE + (account.id.hashCode() and 0x7FFF), builder.build())
    }

    companion object {
        private const val TAG = "MailSyncJobService"
        private const val JOB_ID = 4101
        private const val NOTIF_ID_BASE = 4200
        private const val SYNC_INTERVAL_MS = 15L * 60L * 1000L
        const val CHANNEL_ID = "custom_mail_new_messages"
        const val EXTRA_ACCOUNT_ID = "extra_account_id"

        fun ensureNotificationChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_channel_new_mail),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.notif_channel_new_mail_desc)
                }
                nm.createNotificationChannel(channel)
            }
        }

        fun schedule(context: Context) {
            val accounts = MailAccountStore.loadAccounts(context)
            if (accounts.isEmpty()) {
                cancel(context)
                return
            }
            ensureNotificationChannel(context)
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val component = ComponentName(context, MailSyncJobService::class.java)
            val jobInfo = JobInfo.Builder(JOB_ID, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(SYNC_INTERVAL_MS)
                .setPersisted(true)
                .build()
            scheduler.schedule(jobInfo)
        }

        fun cancel(context: Context) {
            context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
        }
    }
}
