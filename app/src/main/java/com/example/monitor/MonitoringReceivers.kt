package com.example.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.PlazasApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class WindowAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                MonitoringScheduler.syncSchedule(context)
            } finally {
                pending.finish()
            }
        }
    }
}

class BootRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? PlazasApp
                if (app != null) {
                    app.container.repository.checkOfficialWebsite(trigger = "ALARM", bypassSchedule = false)
                }
                MonitoringScheduler.syncSchedule(context)
            } finally {
                pending.finish()
            }
        }
    }
}
