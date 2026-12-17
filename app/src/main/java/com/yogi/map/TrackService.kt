package com.yogi.map

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.io.FileWriter

/** Records the route with GPS while the screen is off, as a foreground "location" service. */
class TrackService : Service(), LocationListener, SensorEventListener {
    companion object {
        @Volatile var running = false
        var paused = false
        var kind = 0
        val pts = ArrayList<TP>()
        var dist = 0.0
        var gain = 0.0
        var startMs = 0L
        var movingMs = 0L
        var speed = 0f
        var lastFix: Location? = null
        private var refAlt = Double.NaN
        private var altMode = 0

        /** One kind of height for a whole track (sea level or ellipsoid), so a late switch does not look like a climb. */
        private fun height(l: Location): Double {
            if (!l.hasAltitude()) return Double.NaN
            if (altMode == 0) altMode = if (Fix.isMsl(l)) 1 else 2
            return if (altMode == 2) l.altitude else if (Fix.isMsl(l)) Fix.alt(l) else Double.NaN
        }
        private var pausedAt = 0L
        private var pausedTotal = 0L

        fun elapsed(): Long = if (!running) 0 else (if (paused) pausedAt else System.currentTimeMillis()) - startMs - pausedTotal

        fun start(ctx: Context, k: Int) {
            if (running) return
            kind = k
            pts.clear(); dist = 0.0; gain = 0.0; movingMs = 0; speed = 0f; refAlt = Double.NaN
            paused = false; pausedTotal = 0
            startMs = System.currentTimeMillis()
            Db.currentFile().delete()
            Store.setInt("cur_kind", k)
            Store.setStr("cur_project", Projects.active)
            altMode = 0
            running = true
            ContextCompat.startForegroundService(ctx, Intent(ctx, TrackService::class.java))
        }

        fun pause(p: Boolean) {
            if (!running || paused == p) return
            if (p) pausedAt = System.currentTimeMillis() else pausedTotal += System.currentTimeMillis() - pausedAt
            paused = p
        }

        /** Stops recording and saves the track. */
        fun stop(ctx: Context, name: String = ""): Trk? {
            if (!running) return null
            running = false
            val t = Db.addTrack(name, kind, ArrayList(pts), gain, movingMs, Store.str("cur_project"))
            pts.clear()
            Db.currentFile().delete()
            ctx.stopService(Intent(ctx, TrackService::class.java))
            return t
        }

        /** A recording left over from a crash or a killed app is saved as a track. */
        fun recover() {
            if (running) return
            val f = Db.currentFile()
            if (!f.exists()) return
            val p = Db.readPts(f)
            if (p.size > 1) Db.addTrack("Recovered " + dateTime(p[0].t), Store.int("cur_kind", 0), p, project = Store.str("cur_project"))
            f.delete()
        }
    }

    private lateinit var lm: LocationManager
    private var wake: PowerManager.WakeLock? = null
    private var lastNotif = 0L
    private var sm: SensorManager? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this); Db.init(this)
        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
    }

    @SuppressLint("MissingPermission", "WakelockTimeout")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { stop(this); return START_NOT_STICKY }
        if (intent?.action == "pause") { pause(!paused); notifyNow(); return START_STICKY }
        try {
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            ServiceCompat.startForeground(this, 7, notification(), type)
        } catch (e: Exception) {
            running = false; stopSelf(); return START_NOT_STICKY
        }
        if (!running && !Db.currentFile().exists()) { // restarted by Android, but the track was already saved
            stopSelf(); return START_NOT_STICKY
        }
        if (!running) { // restarted by Android after being killed: continue from the saved file
            recoverInto()
        }
        try {
            lm.removeUpdates(this)
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, this, Looper.getMainLooper())
        } catch (_: Exception) {}
        if (wake == null) {
            wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YogiMap:track").apply { acquire() }
        }
        // count steps while recording too
        if (sm == null) {
            sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
            sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let { sm?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        }
        return START_STICKY
    }

    private fun recoverInto() {
        val p = Db.readPts(Db.currentFile())
        pts.clear(); pts.addAll(p)
        kind = Store.int("cur_kind", 0)
        dist = 0.0
        for (i in 1 until p.size) dist += Geo.distance(p[i - 1].lat, p[i - 1].lon, p[i].lat, p[i].lon)
        gain = Stats.gain(p); movingMs = Stats.moving(p)
        startMs = if (p.isNotEmpty()) p[0].t else System.currentTimeMillis()
        paused = false; pausedTotal = 0
        running = true
    }

    override fun onDestroy() {
        try { lm.removeUpdates(this) } catch (_: Exception) {}
        sm?.unregisterListener(this)
        Health.flush()
        try { wake?.release() } catch (_: Exception) {}
        wake = null
        super.onDestroy()
    }

    override fun onLocationChanged(l: Location) {
        if (!running) return
        lastFix = l
        speed = if (l.hasSpeed()) l.speed else 0f
        if (paused) return
        val acc = if (l.hasAccuracy()) l.accuracy else 10f
        if (acc > 40f) return
        val alt = height(l)
        val p = TP(l.latitude, l.longitude, alt, l.time.takeIf { it > 0 } ?: System.currentTimeMillis())
        val prev = pts.lastOrNull()
        if (prev != null) {
            val d = Geo.distance(prev.lat, prev.lon, p.lat, p.lon)
            if (d < maxOf(5.0, acc * 0.6)) return
            val dt = p.t - prev.t
            if (dt > 0 && dt < 120_000 && d / (dt / 1000.0) > 0.5) movingMs += dt
            if (dt > 0 && d / (dt / 1000.0) > 90) return   // a jump faster than 320 km/h is a bad fix
            dist += d
            if (Kind.health(kind)) Health.addWalk(d)
        }
        if (!alt.isNaN()) {
            if (refAlt.isNaN()) refAlt = alt
            else if (alt > refAlt + 4) { gain += alt - refAlt; refAlt = alt } else if (alt < refAlt - 4) refAlt = alt
        }
        pts.add(p)
        try { FileWriter(Db.currentFile(), true).use { it.write(Db.ptLine(p)) } } catch (_: Exception) {}
        if (System.currentTimeMillis() - lastNotif > 5000) notifyNow()
    }

    @Deprecated("old API") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_STEP_COUNTER) Health.onStepCounter(e.values[0].toLong())
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    private fun notifyNow() {
        lastNotif = System.currentTimeMillis()
        try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(7, notification()) } catch (_: Exception) {}
    }

    private fun notification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel("track") == null)
            nm.createNotificationChannel(NotificationChannel("track", "Route recording", NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stopPi = PendingIntent.getService(this, 1, Intent(this, TrackService::class.java).setAction("stop"), flags)
        val pausePi = PendingIntent.getService(this, 2, Intent(this, TrackService::class.java).setAction("pause"), flags)
        val title = (if (paused) "⏸ Paused · " else "● Recording · ") + Kind.names[kind.coerceIn(0, Kind.names.size - 1)]
        return NotificationCompat.Builder(this, "track")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(distText(dist) + " · " + durText(elapsed()))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, if (paused) "Resume" else "Pause", pausePi)
            .addAction(0, "Stop & save", stopPi)
            .build()
    }
}
