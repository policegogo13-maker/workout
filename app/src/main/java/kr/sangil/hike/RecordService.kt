package kr.sangil.hike

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.core.app.ServiceCompat

/** 화면이 꺼져도 살아 있는 기록 서비스. */
class RecordService : Service(), LocationListener, SensorEventListener {
    private val lm by lazy { getSystemService(LocationManager::class.java) }
    private val sm by lazy { getSystemService(SensorManager::class.java) }
    private val nm by lazy { getSystemService(NotificationManager::class.java) }
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var wake: PowerManager.WakeLock? = null
    private var listening = false
    private var hpa: Double? = null
    private var hpaAt = 0L
    private val nmea = OnNmeaMessageListener { s, _ -> Engine.geoidFromGga(s)?.let(Recorder::learn) }
    private val tick = object : Runnable {
        override fun run() { nm.notify(1, note()); main.postDelayed(this, 15_000) }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        Recorder.onAlert = { t, s ->
            nm.notify(3, Notification.Builder(this, "alert").setSmallIcon(R.drawable.ic_note).setContentTitle(t).setContentText(s)
                .setStyle(Notification.BigTextStyle().bigText(s)).setContentIntent(open()).setAutoCancel(true).build())
            // 알림 권한을 거절했어도 느낄 수 있게 직접 진동한다.
            @Suppress("DEPRECATION") getSystemService(android.os.Vibrator::class.java)
                ?.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 500, 200, 500, 200, 500), -1))
        }
        Recorder.onSplit = { n, ms ->
            val on = getSharedPreferences("app", MODE_PRIVATE).getBoolean("voice", true)
            val every = if (Recorder.sport == "bike") 5 else 1
            if (on && Recorder.sport != "hike" && n % every == 0) {
                val s = (if (every == 1) ms else Recorder.engine.splits.takeLast(every).sumOf { it.ms }) / 1000
                say("$n 킬로미터. 최근 $every 킬로미터 " + (if (s >= 60) "${s / 60}분 " else "") + "${s % 60}초")
            }
        }
        nm.createNotificationChannel(NotificationChannel("rec", "운동 기록", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("alert", "안전 알림 (길 이탈, 일몰, 기록 중단)", NotificationManager.IMPORTANCE_HIGH))
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        Recorder.load(this)
        try {
            ServiceCompat.startForeground(this, 1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            // 백그라운드에서 되살아나면 위치 권한이 막힐 수 있다. 조용히 끊기지 않게 알린다.
            Log.w("sangil", "foreground refused", e)
            if (Recorder.state != "idle") nm.notify(2, Notification.Builder(this, "alert").setSmallIcon(R.drawable.ic_note)
                .setContentTitle("운동 기록이 멈췄어요").setContentText("눌러서 앱을 열면 이어서 기록합니다.")
                .setContentIntent(open()).setAutoCancel(true).build())
            stopSelf(); return START_NOT_STICKY
        }
        nm.cancel(2)
        when (i?.action) {
            "start" -> Recorder.start(this, i.getStringExtra("sport") ?: "hike", i.getStringExtra("label") ?: "운동")
            "pause" -> Recorder.pause()
            "resume" -> Recorder.resume()
        }
        when (Recorder.state) {
            "rec" -> listen()
            "idle" -> { quit(); return START_NOT_STICKY }
            else -> mute()
        }
        main.removeCallbacks(tick); main.post(tick)
        return START_STICKY
    }

    private fun say(s: String) {
        fun speak() {
            tts?.language = java.util.Locale.KOREAN
            val a = android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()
            // 듣던 음악은 끄지 않고 잠깐 줄인다.
            val am = getSystemService(android.media.AudioManager::class.java)
            val f = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(a).build()
            am.requestAudioFocus(f)
            tts?.setAudioAttributes(a); tts?.speak(s, TextToSpeech.QUEUE_FLUSH, null, "split")
            main.postDelayed({ am.abandonAudioFocusRequest(f) }, 6000)
        }
        if (tts == null) tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) main.post { speak() } } else speak()
    }

    private fun listen() {
        if (listening) return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        listening = true
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sangil:rec").apply { acquire() }
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, if (Recorder.sport == "run" || Recorder.sport == "bike") 1000L else 2000L, 0f, this, Looper.getMainLooper())
        lm.addNmeaListener(nmea, main)
        sm.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    private fun mute() {
        if (!listening) return
        listening = false
        lm.removeUpdates(this); lm.removeNmeaListener(nmea); sm.unregisterListener(this)
        wake?.release(); wake = null; hpa = null
    }

    private fun quit() {
        main.removeCallbacks(tick); mute()
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() { Recorder.onSplit = null; tts?.shutdown(); Recorder.onAlert = null; main.removeCallbacks(tick); mute() }

    override fun onLocationChanged(l: Location) {
        Recorder.fix(l, hpa?.takeIf { System.currentTimeMillis() - hpaAt < 10_000 })
    }
    override fun onProviderDisabled(p: String) {}
    override fun onProviderEnabled(p: String) {}
    @Deprecated("API 28 이하에서 호출됨") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}

    override fun onSensorChanged(e: SensorEvent) {
        val v = e.values[0].toDouble()
        if (v < 300 || v > 1100) return
        hpa = hpa?.let { it + 0.2 * (v - it) } ?: v
        hpaAt = System.currentTimeMillis()
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    private fun open() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun note(): Notification {
        val rec = Recorder.state == "rec"
        val label = when (Recorder.sport) { "run" -> "달리기"; "walk" -> "걷기"; "bike" -> "자전거"; else -> "등산" }
        val m = Recorder.elapsed() / 60000
        val act = if (rec) "pause" to "일시정지" else "resume" to "이어서 기록"
        return Notification.Builder(this, "rec").setSmallIcon(R.drawable.ic_note).setColor(0xFF1D4A38.toInt())
            .setContentTitle(if (rec) "$label 기록 중" else "일시정지됨")
            .setContentText("%.2f km · %d시간 %02d분 · 오르막 %d m".format(Recorder.engine.dist / 1000, m / 60, m % 60, Recorder.engine.up.toInt()))
            .setContentIntent(open()).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, act.second,
                PendingIntent.getService(this, 1, Intent(this, RecordService::class.java).setAction(act.first),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
            .build()
    }

    companion object {
        fun send(c: Context, action: String, sport: String = "", label: String = "") { c.startForegroundService(Intent(c, RecordService::class.java).setAction(action).putExtra("sport", sport).putExtra("label", label)) }
    }
}
