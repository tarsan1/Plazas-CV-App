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
        MonitoringScheduler.cancelAll(context)
    }
}

class BootRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        MonitoringScheduler.cancelAll(context)
    }
}
