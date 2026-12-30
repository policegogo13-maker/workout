package kr.sangil.hike

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.util.Xml
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors

private const val HOST = "appassets.androidplatform.net"

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var db: Db
    private lateinit var photos: Photos
    private lateinit var tiles: Tiles
    private val io = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val lm by lazy { getSystemService(LocationManager::class.java) }
    private val updater by lazy { Updater(this) }
    @Volatile private var fresh: Updater.New? = null
    private var resumed = false
    private var wantWatch = false
    private var watching = 0        // 0 안 봄, 1 대략 위치만, 2 GPS까지
    private val approx = LocationSink { Recorder.near(it) }
    private val nmea = OnNmeaMessageListener { s, _ -> Engine.geoidFromGga(s)?.let(Recorder::learn) }
    private val here = LocationSink { if (Recorder.state != "rec") Recorder.fix(it, null) }
    private class LocationSink(val use: (Location) -> Unit) : LocationListener {
        override fun onLocationChanged(l: Location) = use(l)
        override fun onProviderDisabled(p: String) {}
        override fun onProviderEnabled(p: String) {}
        @Deprecated("API 28 이하에서 호출됨") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        db = Db.get(this); photos = Photos(this); tiles = Tiles(this)
        Recorder.load(this)
        Updater.onResult = { ask, msg -> runOnUiThread { if (ask != null) tryStart(ask) else msg?.let(::toast) } }
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) WebView.setWebContentsDebuggingEnabled(true)
        web = WebView(this)
        web.setBackgroundColor(getColor(R.color.bg))
        setContentView(web)
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView.findViewById(android.R.id.content)) { v, i ->
            val s = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        val loader = WebViewAssetLoader.Builder().setDomain(HOST)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .addPathHandler("/photos/") { p -> file(File(photos.dir, p), photos.dir) }
            .addPathHandler("/thumbs/") { p -> if (p.contains('/')) null else photos.thumb(p)?.let { file(it, photos.thumbs) } }
            .addPathHandler("/tiles/") { p ->
                runCatching { tiles.get(p) }.onFailure { Log.w("sangil", "tile", it) }.getOrNull()?.let { WebResourceResponse("image/png", null, ByteArrayInputStream(it)) }
                    ?: WebResourceResponse("text/plain", null, 404, "Offline", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }.build()
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = loader.shouldInterceptRequest(r.url)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                if (r.url.host == HOST) return false
                tryStart(Intent(Intent.ACTION_VIEW, r.url)); return true
            }
        }
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.settings.textZoom = 100
        web.addJavascriptInterface(Bridge(), "Native")
        web.loadUrl("https://$HOST/assets/www/index.html")
    }

    private fun file(f: File, root: File): WebResourceResponse? {
        if (f.canonicalFile.parentFile != root.canonicalFile || !f.exists()) return null
        return WebResourceResponse("image/jpeg", null, f.inputStream())
    }

    override fun onResume() {
        super.onResume(); resumed = true
        // 시스템이 서비스를 끝냈는데 기록 중으로 남아 있으면 이어 붙인다.
        if (Recorder.state == "rec" && !Recorder.indoor && fine()) runCatching { RecordService.send(this, "sync") }
        watch(); emit("resume")
    }
    override fun onPause() { super.onPause(); resumed = false; watch() }
    override fun onDestroy() { Updater.onResult = null; io.shutdown(); web.destroy(); super.onDestroy() }

    @Deprecated("WebView 안의 화면부터 닫는다")
    override fun onBackPressed() {
        web.evaluateJavascript("window.App&&App.back()") { if (it != "true") moveTaskToBack(true) }
    }

    private fun emit(ev: String, data: Any = JSONObject()) = runOnUiThread {
        if (!isDestroyed) web.evaluateJavascript("window.App&&App.on(${JSONObject.quote(ev)},$data)", null)
    }
    private fun toast(s: String) = emit("toast", JSONObject.quote(s))
    private fun fine() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private fun tryStart(i: Intent) = try { startActivity(i) } catch (e: ActivityNotFoundException) { toast("열 수 있는 앱이 없어요") }

    /** 기록 전에도 지도에 내 위치를 보여준다. 화면이 켜져 있을 때만 GPS를 쓴다. */
    private fun watch() {
        val want = if (!resumed || !wantWatch) 0 else if (fine()) 2 else if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) 1 else 0
        if (want == watching) return
        lm.removeUpdates(here); lm.removeUpdates(approx); lm.removeNmeaListener(nmea); watching = want
        if (want == 0) return
        // GPS는 실내에서 안 잡히고 밖에서도 늦을 수 있다. 마지막 위치와 와이파이·기지국 위치를 먼저 보여준다.
        for (p in lm.allProviders) try {
            lm.getLastKnownLocation(p)?.let(Recorder::near)
            if (p == LocationManager.NETWORK_PROVIDER || p == "fused") lm.requestLocationUpdates(p, 5000L, 0f, approx, Looper.getMainLooper())
        } catch (e: Exception) { Log.w("sangil", "provider $p", e) }
        if (want == 2 && lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, here, Looper.getMainLooper())
            lm.addNmeaListener(nmea, android.os.Handler(Looper.getMainLooper()))
        }
    }

    /** 그룹운동은 실내라 GPS도 서비스도 필요 없다. 시각만 저장하고 알림에 시계를 띄운다. */
    private fun clockNote() {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        if (Recorder.state != "rec" || !Recorder.indoor) return nm.cancel(4)
        nm.createNotificationChannel(android.app.NotificationChannel("rec", "운동 기록", android.app.NotificationManager.IMPORTANCE_LOW))
        nm.notify(4, android.app.Notification.Builder(this, "rec").setSmallIcon(R.drawable.ic_note).setContentTitle("그룹운동 중")
            .setUsesChronometer(true).setWhen(System.currentTimeMillis() - Recorder.elapsed()).setOngoing(true)
            .setContentIntent(android.app.PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)).build())
    }

    private fun begin(action: String) {
        val sport = prefs.getString("sport", "hike")!!; val label = prefs.getString("label", "운동")!!
        if (if (Recorder.state == "idle") sport.startsWith("group") else Recorder.indoor) {
            when (action) { "start" -> Recorder.start(this, sport, label); "pause" -> Recorder.pause(); "resume" -> Recorder.resume() }
            clockNote(); emit("changed"); return
        }
        val p = ArrayList<String>()
        if (!fine()) { p += Manifest.permission.ACCESS_FINE_LOCATION; p += Manifest.permission.ACCESS_COARSE_LOCATION }
        // 알림은 거절해도 기록은 되므로 한 번만 묻는다.
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNote", false) &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) p += Manifest.permission.POST_NOTIFICATIONS
        if (p.isNotEmpty()) {
            prefs.edit().putString("begin", action).putBoolean("askedNote", true).apply()
            requestPermissions(p.toTypedArray(), 1); return
        }
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) { emit("gpsOff"); return }
        try { RecordService.send(this, action, sport, label); emit("changed") } catch (e: Exception) { Log.e("sangil", "start", e); toast("기록을 시작하지 못했어요. 다시 눌러 주세요.") }
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<String>, r: IntArray) {
        val next = prefs.getString("begin", "") ?: ""
        prefs.edit().remove("begin").apply()
        watch()
        if (!fine()) emit("denied") else if (next.isNotEmpty()) begin(next)
    }

    @Deprecated("Activity 기본 API")
    override fun onActivityResult(req: Int, res: Int, d: Intent?) {
        val track = prefs.getLong("track", 0)
        if (req == CAMERA) {
            val f = File(photos.dir, prefs.getString("shot", "") ?: "")
            if (res != RESULT_OK || !f.isFile || f.length() == 0L) { if (f.isFile) f.delete(); return }
            val h = if (Recorder.indoor) null else Recorder.here()
            io.execute {
                db.addPhoto(track, f.name, System.currentTimeMillis(), h?.first, h?.second, h?.third)
                runCatching { photos.toGallery(f) }
                emit("photos"); toast(if (h == null && !Recorder.indoor) "사진 저장됨 (GPS를 못 잡아 위치는 없음)" else "사진을 저장했어요")
            }
            return
        }
        if (res != RESULT_OK || d == null) return
        val uri = d.data
        emit("busy", true)
        io.execute {
            try {
                when (req) {
                    PICK -> {
                        val l = d.clipData?.let { c -> List(c.itemCount) { c.getItemAt(it).uri } } ?: listOfNotNull(uri)
                        val ok = l.count { u -> runCatching { photos.import(track, u) }.getOrDefault(false) }
                        emit("photos"); toast(if (ok == l.size) "사진 ${ok}장을 추가했어요" else "사진 ${ok}장 추가, ${l.size - ok}장은 읽지 못했어요")
                    }
                    GPX -> importGpx(uri!!)
                    SAVE -> contentResolver.openOutputStream(uri!!, "wt")!!.use { val n = Backup(this, photos).write(it); prefs.edit().putLong("backedUp", System.currentTimeMillis()).apply(); emit("changed"); toast("기록 ${n}건을 백업했어요") }
                    LOAD -> contentResolver.openInputStream(uri!!)!!.use { val n = Backup(this, photos).read(it); emit("changed"); toast(if (n > 0) "기록 ${n}건을 불러왔어요" else "새로 불러올 기록이 없어요") }
                }
            } catch (e: Exception) { Log.e("sangil", "file", e); toast("파일을 처리하지 못했어요. 파일 종류를 확인해 주세요.") }
            emit("busy", false)
        }
    }

    private fun importGpx(u: Uri) {
        val g = contentResolver.openInputStream(u)!!.use { i -> Gpx.read(Xml.newPullParser().apply { setInput(i, null) }) }
        if (g.pts.size < 2) return toast("시간 정보가 있는 운동 경로가 없는 파일이에요")
        val e = Engine.of(g.pts, g.sport)
        db.tx {
            val id = db.newTrack(g.sport, g.name?.takeIf { it.isNotBlank() } ?: "가져온 기록", g.pts[0].t, "done")
            db.setTrack(id, "geoid" to 0.0, "ended" to g.pts.last().t)
            g.pts.forEach { db.addPt(id, it) }
            db.finish(id, e, e.activeMs)
        }
        emit("changed"); toast("기록을 가져왔어요")
    }

    /** 앱을 열 때 하루 네 번까지만 조용히 확인하고, 직접 누르면 바로 확인한다. */
    private fun checkUpdate(byHand: Boolean) {
        val now = System.currentTimeMillis()
        if (!byHand && (!prefs.getBoolean("autoUpdate", true) || now - prefs.getLong("updateChecked", 0) < 6 * 3600_000L)) return
        if (byHand) toast("새 버전을 확인하고 있어요")
        Thread {
            try {
                val n = updater.fetch(); fresh = n
                prefs.edit().putLong("updateChecked", now).apply()
                if (n != null) emit("update", JSONObject().put("name", n.name).put("notes", n.notes).put("byHand", byHand))
                else if (byHand) toast("지금 쓰는 버전이 최신이에요")
            } catch (e: Exception) {
                Log.w("sangil", "update", e)
                if (byHand) toast("확인하지 못했어요. 인터넷 연결을 확인해 주세요.")
            }
        }.start()
    }

    private fun open(req: Int, i: Intent) = runOnUiThread { try { @Suppress("DEPRECATION") startActivityForResult(i, req) } catch (e: ActivityNotFoundException) { toast("열 수 있는 앱이 없어요") } }
    private fun doc(type: String) = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type)

    private fun share(f: File, type: String) = runOnUiThread {
        val u = FileProvider.getUriForFile(this, BuildConfig.APPLICATION_ID + ".files", f)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, u)
            .apply { clipData = ClipData.newRawUri("", u) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }

    @Suppress("unused")
    inner class Bridge {
        @JavascriptInterface fun live(from: Int) = Recorder.live(from).toString()
        @JavascriptInterface fun start(sport: String, label: String) { prefs.edit().putString("sport", sport).putString("label", label).commit(); runOnUiThread { begin("start") } }
        @JavascriptInterface fun resume() = runOnUiThread { begin("resume") }
        @JavascriptInterface fun pause() = runOnUiThread { begin("pause") }
        @JavascriptInterface fun stop(): String { val id = Recorder.stop(); Recorder.follow(this@MainActivity, 0); runOnUiThread { stopService(Intent(this@MainActivity, RecordService::class.java)); clockNote(); watch() }; return "$id" }
        @JavascriptInterface fun watch(on: Boolean) = runOnUiThread { wantWatch = on; this@MainActivity.watch() }
        @JavascriptInterface fun askLocation() = runOnUiThread { if (!fine()) requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1) }
        @JavascriptInterface fun canLocate() = fine()
        @JavascriptInterface fun locationOn() = if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
        @JavascriptInterface fun keepScreen(on: Boolean) = runOnUiThread { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

        @JavascriptInterface fun list(): String = JSONArray().also { a ->
            for (t in db.tracks()) {
                val ph = db.photos(t.id)
                a.put(JSONObject().put("id", t.id).put("sport", t.sport).put("name", t.name).put("started", t.started).put("elapsedMs", t.activeMs)
                    .put("stats", JSONObject(t.summary ?: "{}")).put("photos", ph.size).put("cover", ph.firstOrNull()?.file ?: JSONObject.NULL))
            }
        }.toString()

        @JavascriptInterface fun detail(id: Long): String {
            val t = db.track(id) ?: return "null"
            val e = db.engine(t); val g = Db.geoid(t, e)
            return JSONObject().put("id", id).put("sport", t.sport).put("name", t.name).put("note", t.note).put("started", t.started).put("ended", t.ended ?: t.started)
                .put("elapsedMs", t.activeMs).put("stats", (if (e.out.isEmpty() && t.summary != null) JSONObject(t.summary) else e.stats(t.geoidKnown)).also { s ->
                    if (t.geoidKnown == null && g != null && e.out.isNotEmpty()) e.stats(g).let { k -> listOf("ele", "max", "min").forEach { n -> s.put(n, k.get(n)) } }
                }).put("series", e.series(g, 1500)).put("photos", Db.json(db.photos(id))).toString()
        }
        @JavascriptInterface fun photosOf(id: Long) = Db.json(db.photos(id)).toString()
        @JavascriptInterface fun edit(id: Long, name: String, note: String) = db.setTrack(id, "name" to name, "note" to note)
        @JavascriptInterface fun remove(id: Long) { if (Recorder.guide?.id == id) Recorder.follow(this@MainActivity, 0); db.photos(id).forEach { photos.delete(it.file) }; db.deleteTrack(id) }
        @JavascriptInterface fun caption(id: Long, s: String) = db.caption(id, s)
        @JavascriptInterface fun removePhoto(id: Long) { db.photo(id)?.let { photos.delete(it.file); db.deletePhoto(id) } }
        @JavascriptInterface fun sharePhoto(id: Long) { db.photo(id)?.let { share(File(photos.dir, it.file), "image/jpeg") } }

        @JavascriptInterface fun camera() {
            if (Recorder.trackId == 0L) return
            val f = photos.newFile()
            prefs.edit().putString("shot", f.name).putLong("track", Recorder.trackId).commit()
            val u = FileProvider.getUriForFile(this@MainActivity, BuildConfig.APPLICATION_ID + ".files", f)
            open(CAMERA, Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, u)
                .apply { clipData = ClipData.newRawUri("", u) }.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
        @JavascriptInterface fun pickPhotos(id: Long) {
            prefs.edit().putLong("track", id).commit()
            open(PICK, doc("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true))
        }
        @JavascriptInterface fun importGpx() = open(GPX, doc("*/*"))
        @JavascriptInterface fun backup() = open(SAVE, Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, "운동수첩_백업_${LocalDate.now()}.zip"))
        @JavascriptInterface fun restore() = open(LOAD, doc("*/*"))

        @JavascriptInterface fun shareGpx(id: Long) = io.execute {
            val t = db.track(id) ?: return@execute
            val e = db.engine(t)
            val ways = db.photos(id).filter { it.lat != null }.map { Gpx.Way(it.lat!!, it.lon!!, it.t, it.caption.ifBlank { "사진" }) }
            val dir = File(cacheDir, "share").apply { deleteRecursively(); mkdirs() }
            val f = File(dir, t.name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(60).ifBlank { "운동" } + ".gpx")
            f.writeText(Gpx.write(t.name, t.sport, e, Db.geoid(t, e), ways))
            share(f, "application/gpx+xml")
        }

        @JavascriptInterface fun setSport(id: Long, s: String) {
            if (s !in setOf("hike", "run", "walk", "bike")) return
            db.setTrack(id, "sport" to s); val t = db.track(id)!!; val e = db.engine(t); if (e.out.isNotEmpty()) db.finish(id, e, t.activeMs)
        }
        /** 기록을 깜빡한 운동을 손으로 넣는다. 경로가 없으므로 요약만 저장한다. */
        @JavascriptInterface fun addManual(sport: String, label: String, started: Double, ms: Double, dist: Double) {
            val day = java.time.Instant.ofEpochMilli(started.toLong()).atZone(java.time.ZoneId.systemDefault())
            val id = db.newTrack(sport, "${day.monthValue}월 ${day.dayOfMonth}일 $label", started.toLong(), "done")
            val s = Engine().stats(0.0).put("dist", dist).put("movingMs", ms.toLong()).put("mini", JSONArray())
            db.setTrack(id, "ended" to (started + ms).toLong(), "active_ms" to ms.toLong(), "summary" to s.toString())
        }
        @JavascriptInterface fun checkUpdate(byHand: Boolean) = this@MainActivity.checkUpdate(byHand)
        @JavascriptInterface fun setAutoUpdate(on: Boolean) { prefs.edit().putBoolean("autoUpdate", on).apply() }
        @JavascriptInterface fun installUpdate() {
            val n = fresh ?: return
            // 설치하면 앱이 다시 켜지므로 기록 중에는 하지 않는다.
            if (Recorder.state != "idle") return toast("운동을 마친 뒤에 업데이트해 주세요")
            if (!packageManager.canRequestPackageInstalls()) {
                toast("이 앱의 설치를 허용한 뒤 다시 눌러 주세요")
                runOnUiThread { tryStart(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
                return
            }
            io.execute { try { updater.install(n.file) } catch (e: Exception) { Log.e("sangil", "install", e); toast("업데이트를 설치하지 못했어요") } }
        }
        @JavascriptInterface fun setVoice(on: Boolean) { prefs.edit().putBoolean("voice", on).apply() }
        @JavascriptInterface fun follow(id: Long, rev: Boolean) = Recorder.follow(this@MainActivity, id, rev)
        @JavascriptInterface fun guidePath(id: Long) = db.engine(db.track(id)!!).series(null, 2000).toString()
        @JavascriptInterface fun point(lat: Double, lon: Double) = Geo.pointNumber(lat, lon) ?: ""
        @JavascriptInterface fun shareText(s: String) = runOnUiThread { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s), null)) }
        /** 전화 앱에 번호만 띄운다. 통화는 사용자가 직접 누른다. */
        @JavascriptInterface fun dial119() = runOnUiThread { tryStart(Intent(Intent.ACTION_DIAL, Uri.parse("tel:119"))) }
        @JavascriptInterface fun shareCard(b64: String) = io.execute {
            val f = File(File(cacheDir, "share").apply { deleteRecursively(); mkdirs() }, "운동_인증.jpg")
            f.writeBytes(android.util.Base64.decode(b64, android.util.Base64.DEFAULT)); share(f, "image/jpeg")
        }

        @JavascriptInterface fun info(): String = JSONObject().put("version", BuildConfig.VERSION_NAME).put("autoUpdate", prefs.getBoolean("autoUpdate", true)).put("lastBackup", prefs.getLong("backedUp", 0)).put("voice", prefs.getBoolean("voice", true))
            .put("battery", getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
            .put("baro", getSystemService(android.hardware.SensorManager::class.java).getDefaultSensor(android.hardware.Sensor.TYPE_PRESSURE) != null)
            .put("tiles", tiles.size()).toString()
        @JavascriptInterface fun clearTiles() = tiles.clear()
        @SuppressLint("BatteryLife")
        @JavascriptInterface fun askBattery() = runOnUiThread { tryStart(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
        @JavascriptInterface fun appSettings() = runOnUiThread { tryStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        @JavascriptInterface fun gpsSettings() = runOnUiThread { tryStart(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
    }

    companion object { const val CAMERA = 10; const val PICK = 11; const val GPX = 12; const val SAVE = 13; const val LOAD = 14 }
}
