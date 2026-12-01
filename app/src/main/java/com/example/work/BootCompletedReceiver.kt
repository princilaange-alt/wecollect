package com.example.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.util.AndroidNotificationHelper

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            AndroidNotificationHelper.ensureChannels(context)
            BackgroundSyncScheduler.ensureScheduled(context)
            BackgroundSyncScheduler.enqueueImmediateCheck(context)
        }
    }
}
