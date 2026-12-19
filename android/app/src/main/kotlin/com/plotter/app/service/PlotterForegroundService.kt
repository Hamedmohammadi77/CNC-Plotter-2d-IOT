package com.plotter.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import com.plotter.app.MainActivity
import com.plotter.app.R
import com.plotter.protocol.SystemAction
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.StreamPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class PlotterForegroundService : Service() {
    private val session: PlotterSessionManager by inject()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var observing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                serviceScope.launch { session.sendSystem(SystemAction.PAUSE) }
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                serviceScope.launch { session.sendSystem(SystemAction.RESUME) }
                return START_NOT_STICKY
            }
            ACTION_ESTOP -> {
                serviceScope.launch {
                    session.emergencyStop()
                    stopForegroundAndRelease()
                }
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                stopForegroundAndRelease()
                return START_NOT_STICKY
            }
        }

        ensureChannel()
        acquireWakeLock()
        val initial = buildNotification(session.streamState.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION_ID, initial)
        }

        if (!observing) {
            observing = true
            val nm = getSystemService(NotificationManager::class.java)
            serviceScope.launch {
                session.streamState.collect { phase ->
                    when (phase) {
                        is StreamPhase.Streaming,
                        is StreamPhase.Paused,
                        is StreamPhase.WaitingReconnect -> {
                            nm.notify(NOTIFICATION_ID, buildNotification(phase))
                        }
                        StreamPhase.Idle,
                        is StreamPhase.Completed,
                        is StreamPhase.BrownoutAborted,
                        is StreamPhase.Failed -> {
                            stopForegroundAndRelease()
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopForegroundAndRelease() {
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Active Plot Streaming",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(phase: StreamPhase): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val estopIntent = serviceActionIntent(ACTION_ESTOP, 1)

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentIntent(openIntent)
            .setOngoing(true)

        when (phase) {
            is StreamPhase.Streaming -> {
                val mode = if (phase.dryRun) "Dry-Run" else "Plotting"
                builder.setContentTitle("$mode: ${phase.jobName}")
                    .setContentText("Ack ${phase.ackedCount}/${phase.totalCount} packets")
                    .setProgress(phase.totalCount.coerceAtLeast(1), phase.ackedCount, false)
                    .addAction(
                        Notification.Action.Builder(null, "Pause", serviceActionIntent(ACTION_PAUSE, 2)).build()
                    )
            }
            is StreamPhase.Paused -> {
                builder.setContentTitle("Paused: ${phase.jobName}")
                    .setContentText("Hold at ${phase.ackedCount}/${phase.totalCount}")
                    .addAction(
                        Notification.Action.Builder(null, "Resume", serviceActionIntent(ACTION_RESUME, 3)).build()
                    )
            }
            is StreamPhase.WaitingReconnect -> {
                builder.setContentTitle("Plot Interrupted: ${phase.jobName}")
                    .setContentText("Waiting to reconnect (${phase.ackedCount}/${phase.totalCount})")
            }
            else -> {
                builder.setContentTitle("CNC Plotter")
                    .setContentText("Streaming service active")
            }
        }

        builder.addAction(Notification.Action.Builder(null, "E-STOP", estopIntent).build())
        return builder.build()
    }

    private fun serviceActionIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, PlotterForegroundService::class.java).apply { this.action = action },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "plotter:stream_lock").apply {
            setReferenceCounted(false)
            acquire(2L * 60L * 60L * 1000L)
        }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        if (lock.isHeld) {
            lock.release()
        }
        wakeLock = null
    }

    companion object {
        private const val CHANNEL_ID = "plotter_streaming_channel"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_PAUSE = "com.plotter.app.action.PAUSE"
        private const val ACTION_RESUME = "com.plotter.app.action.RESUME"
        private const val ACTION_ESTOP = "com.plotter.app.action.ESTOP"
        private const val ACTION_STOP = "com.plotter.app.action.STOP"
        private const val TAG = "PlotterFgs"

        fun start(context: Context) {
            val intent = Intent(context, PlotterForegroundService::class.java)
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start foreground service: ${e.message}", e)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, PlotterForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to stop foreground service: ${e.message}", e)
            }
        }
    }
}