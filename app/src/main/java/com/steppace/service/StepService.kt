package com.steppace.service

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.steppace.StepPaceApp
import com.steppace.core.Format
import com.steppace.core.SensorStatus
import com.steppace.tracking.StepTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.NumberFormat
import kotlin.math.roundToInt

/**
 * Foreground service that keeps the step sensors registered while the app is closed and shows
 * a live notification. The hardware step counter keeps counting even if this service is
 * killed, and [StepTracker] recovers those steps from the counter delta when it restarts.
 */
class StepService : Service(), SensorEventListener {

    private lateinit var app: StepPaceApp
    private lateinit var tracker: StepTracker
    private lateinit var sensorManager: SensorManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var worker: Job? = null
    private var lastTitle = ""
    private var lastText = ""

    override fun onCreate() {
        super.onCreate()
        app = application as StepPaceApp
        tracker = app.tracker
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        Notifications.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService() obliges us to call startForeground() quickly, every time.
        if (!promoteToForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (worker == null) {
            worker = scope.launch {
                tracker.awaitLoaded()
                if (registerSensors()) runTicker() else stopSelf()
            }
        }
        return START_STICKY
    }

    private fun promoteToForeground(): Boolean {
        if (!hasActivityPermission(this)) {
            tracker.setSensorStatus(SensorStatus.NO_PERMISSION)
            // Still satisfy the startForeground contract, then bow out.
            runCatching {
                startForeground(Notifications.ID_TRACKING, buildNotification())
            }
            return false
        }
        return try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
            } else {
                0
            }
            ServiceCompat.startForeground(this, Notifications.ID_TRACKING, buildNotification(), type)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not start foreground service", e)
            false
        }
    }

    private fun registerSensors(): Boolean {
        val counter = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        val detector = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        if (counter == null && detector == null) {
            tracker.setSensorStatus(SensorStatus.NO_SENSOR)
            return false
        }
        tracker.configureSources(hasCounter = counter != null, hasDetector = detector != null)

        var ok = false
        if (counter != null) {
            ok = sensorManager.registerListener(this, counter, SensorManager.SENSOR_DELAY_NORMAL, 0) || ok
        }
        if (detector != null) {
            ok = sensorManager.registerListener(this, detector, SensorManager.SENSOR_DELAY_FASTEST, 0) || ok
        }
        if (!ok) tracker.setSensorStatus(SensorStatus.NO_SENSOR)
        return ok
    }

    private suspend fun runTicker() {
        var n = 0
        while (scope.isActive) {
            tracker.tick(SystemClock.elapsedRealtime())
            // Refresh every second during a walk (the timer is on show), otherwise every 5 s.
            if (tracker.session.value != null || n % 5 == 0) refreshNotification()
            if (n % 20 == 0) StepWidget.refresh(this)
            n++
            delay(1000L)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = SystemClock.elapsedRealtime()
        when (event.sensor.type) {
            Sensor.TYPE_STEP_COUNTER -> tracker.onCounter(event.values[0], now)
            Sensor.TYPE_STEP_DETECTOR -> tracker.onDetector(now)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun refreshNotification() {
        val n = buildNotification()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nm.notify(Notifications.ID_TRACKING, n)
    }

    private fun buildNotification(): Notification {
        val live = tracker.live.value
        val units = app.settingsRepo.settings.value.units
        val session = tracker.session.value
        val nf = NumberFormat.getIntegerInstance()

        val title: String
        val text: String
        if (session != null) {
            val moving = session.movingMs(SystemClock.elapsedRealtime()) / 1000L
            val state = if (session.isPaused) "Walk paused" else "Walking"
            title = "$state · ${Format.duration(moving)} · " +
                "${Format.distance(session.distanceM, units)} ${Format.distanceUnit(units)}"
            text = "Pace ${Format.pace(live.paceSecPerKm, units)} ${Format.paceUnit(units)} · " +
                "${nf.format(live.steps)} steps today"
        } else {
            title = "${nf.format(live.steps)} steps"
            val pace = if (live.paceSecPerKm != null) {
                " · ${Format.pace(live.paceSecPerKm, units)} ${Format.paceUnit(units)}"
            } else {
                ""
            }
            text = "${Format.distance(live.distanceM, units)} ${Format.distanceUnit(units)} · " +
                "${live.calories.roundToInt()} kcal$pace"
        }
        lastTitle = title
        lastText = text
        return Notifications.tracking(this, title, text, live.goal, live.steps)
    }

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
        tracker.flush()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "StepService"

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, StepService::class.java))
            } catch (e: Exception) {
                // Background-start restrictions or a revoked permission; the app retries on next open.
                Log.w(TAG, "Unable to start StepService", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, StepService::class.java))
        }
    }
}
