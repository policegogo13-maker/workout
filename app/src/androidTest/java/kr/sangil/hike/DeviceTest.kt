package kr.sangil.hike

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Xml
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class DeviceTest {
    private val c = InstrumentationRegistry.getInstrumentation().targetContext

    /** 대략 위치는 GPS가 없을 때만 보이고, GPS가 잡히면 물러나며, 기록에는 들어가지 않는다. */
    @Test fun roughLocationIsOnlyShown() {
        Recorder.load(c); org.junit.Assume.assumeTrue(Recorder.state == "idle" && Recorder.lastFix == null)
        fun at(p: String, lat: Double, acc: Float, agoMs: Long) = android.location.Location(p).apply {
            latitude = lat; longitude = 127.0; accuracy = acc; time = System.currentTimeMillis() - agoMs
            elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() - agoMs * 1_000_000 }
        fun fix() = Recorder.live(0).optJSONObject("fix")
        assertNull(fix())
        Recorder.near(at("network", 37.1, 900f, 3_600_000)); assertEquals(37.1, fix()!!.getDouble("lat"), 0.0); assertTrue(fix()!!.getLong("ageMs") > 3_500_000)
        Recorder.near(at("network", 37.2, 400f, 0)); assertEquals(37.2, fix()!!.getDouble("lat"), 0.0)
        Recorder.near(at("network", 37.3, 2000f, 0)); assertEquals(37.2, fix()!!.getDouble("lat"), 0.0)     // 덜 정확한 값은 무시
        assertTrue(fix()!!.getBoolean("rough")); assertNull(Recorder.here())                              // 사진에 엉뚱한 위치를 넣지 않는다
        Recorder.start(c, "hike", "시험"); val id = Recorder.trackId
        try {
            Recorder.near(at("network", 37.25, 30f, 0)); assertEquals(0, Recorder.engine.out.size)
            Recorder.fix(at("gps", 37.4, 5f, 0), null); assertEquals(1, Recorder.engine.out.size)
            assertEquals(37.4, fix()!!.getDouble("lat"), 0.0); assertFalse(fix()!!.has("rough"))
            Recorder.near(at("network", 37.5, 20f, -9_000_000_000)); assertEquals(37.4, fix()!!.getDouble("lat"), 0.0); assertEquals(1, Recorder.engine.out.size)
        } finally { Recorder.stop(); Db.get(c).deleteTrack(id) }
        follow { p, la, acc, ago -> at(p, la, acc, ago) }
    }

    /** 저장된 기록을 코스로 골라 반대로 따라가고, 앱이 되살아나도 진행이 이어지는지. */
    private fun follow(at: (String, Double, Float, Long) -> android.location.Location) {
        val db = Db.get(c); val t0 = 1_700_000_000_000L; val old = db.newTrack("walk", "시험 코스", t0, "rec")
        for (i in 0..300) db.addPt(old, Pt(t0 + i * 5000L, 37.0 + i * 6 / 111195.0, 127.0, 125.0 + i / 3.0, 5.0, null, 0))
        db.finish(old, db.engine(db.track(old)!!), 1_500_000)
        var id = 0L
        fun course(): org.json.JSONObject = Recorder.live(0).getJSONObject("course")
        try {
            Recorder.follow(c, old, true); assertEquals("시험 코스", course().getString("name")); assertTrue(course().getBoolean("rev"))
            assertEquals(1800.0, course().getDouble("total"), 30.0); assertTrue(course().getLong("ms") in 900_000..1_600_000)
            Recorder.start(c, "walk", "시험"); id = Recorder.trackId; assertFalse(course().getBoolean("joined"))
            for (i in 300 downTo 150) Recorder.fix(at("gps", 37.0 + i * 6 / 111195.0, 5f, 0), null)
            assertTrue(course().getBoolean("joined")); assertEquals(900.0, course().getDouble("rest"), 30.0)
            for (i in 0..150 step 5) db.addPt(id, Pt(t0 + 9_000_000 + i * 5000L, 37.0 + (300 - i) * 6 / 111195.0, 127.0, 125.0, 5.0, null, 0))
            val g = Guide(old, db.engine(db.track(old)!!).out, true); db.engine(db.track(id)!!).out.forEach { g.check(it.lat, it.lon, 5.0) }
            assertEquals(900.0, g.json().getDouble("rest"), 60.0)
            for (i in 150 downTo 0) Recorder.fix(at("gps", 37.0 + i * 6 / 111195.0, 5f, 0), null)
            assertTrue(course().getBoolean("done"))
            Recorder.follow(c, 0); assertTrue(Recorder.live(0).isNull("course"))
        } finally { Recorder.stop(); Recorder.follow(c, 0); db.deleteTrack(old); if (id > 0) db.deleteTrack(id) }
    }

    /** 지도 조각을 받아 저장하고, 신호가 없을 때 저장본으로 보여주는지. 지형 타일은 실제로 그려 본다. */
    @Test fun tilesAreSavedAndDrawn() {
        var online = true; val asked = ArrayList<String>()
        fun png(argb: Int) = ByteArrayOutputStream().also { o ->
            Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
                for (y in 0 until 256) for (x in 0 until 256) { val h = 32768 + (if (argb == 0) 100 + x * 2 + y else 0); setPixel(x, y, (255 shl 24) or (h shl 8)) }
            }.compress(Bitmap.CompressFormat.PNG, 100, o) }.toByteArray()
        val dem = png(0); val t = Tiles(c) { asked += it; if (online) dem else throw java.io.IOException("offline") }
        for (p in listOf("osm/19/1/2.png", "topo/17/1/2.png", "relief/14/8/9.png", "relief/16/33/37.png")) {
            online = true; asked.clear()
            val a = t.get(p); assertNotNull(p, a); assertTrue(p, asked.isNotEmpty() || p.startsWith("relief/16"))
            online = false; assertArrayEquals(p, a, Tiles(c) { throw java.io.IOException("offline") }.get(p))
        }
        val bmp = t.get("relief/14/8/9.png")!!.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        assertEquals(512, bmp.width)
        assertTrue((0 until 512).any { android.graphics.Color.alpha(bmp.getPixel(it, 256)) > 100 })   // 등고선
        assertNull(t.get("osm/19/7/7.png")); assertNull(t.get("../secret.png"))
        for (k in listOf("osm/19/1", "topo/17/1", "relief2/14/8", "relief2/16/33", "dem/14")) File(c.filesDir, "tiles/$k").deleteRecursively()
    }

    @Test fun photoBackupAndGpx() {
        val db = Db.get(c); val ph = Photos(c)
        val t0 = 1_780_000_000_000L
        val id = db.newTrack("hike", "시험 <산행> & 사진", t0, "done")
        db.setTrack(id, "geoid" to 23.0)
        repeat(100) { db.addPt(id, Pt(t0 + it * 10_000L, 37.6 + it * 1e-4, 127.0, 123.0 + it, 5.0, null, 0)) }
        db.finish(id, db.engine(db.track(id)!!), 990_000)

        // 세로 사진(EXIF 회전 90도), 출발 500초 뒤 촬영
        val src = File(c.cacheDir, "src.jpg")
        src.outputStream().use { Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) }
        ExifInterface(src).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, "6")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss").withZone(ZoneOffset.ofHours(9)).format(Instant.ofEpochMilli(t0 + 500_000)))
            setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+09:00"); saveAttributes()
        }
        assertTrue(ph.import(id, Uri.fromFile(src)))
        val p = db.photos(id).single()
        assertEquals(37.605, p.lat!!, 1e-4); assertEquals(t0 + 500_000, p.t)
        assertEquals(db.engine(db.track(id)!!).out[50].ele!! - 23.0, p.ele!!, 0.5)
        val b = BitmapFactory.decodeFile(File(ph.dir, p.file).path)
        assertEquals(1200, b.width); assertEquals(1600, b.height)
        assertEquals(480, BitmapFactory.decodeFile(ph.thumb(p.file)!!.path).height)
        FileProvider.getUriForFile(c, BuildConfig.APPLICATION_ID + ".files", ph.newFile())
        db.caption(p.id, "정상")

        // 백업 → 삭제 → 복원하면 그대로 돌아와야 한다
        val zip = ByteArrayOutputStream().also { Backup(c, ph).write(it) }.toByteArray()
        val old = db.track(id)!!; val dist = JSONObject(old.summary!!).getDouble("dist")
        ph.delete(p.file); db.deleteTrack(id)
        assertEquals(1, Backup(c, ph).read(ByteArrayInputStream(zip)))
        assertEquals(0, Backup(c, ph).read(ByteArrayInputStream(zip)))
        val back = db.tracks().single { it.uid == old.uid }
        assertEquals(old.name, back.name); assertEquals("정상", db.photos(back.id).single().caption)
        assertTrue(File(ph.dir, p.file).length() > 0)
        val e = db.engine(back); assertEquals(dist, e.dist, 0.1)

        val g = Gpx.read(Xml.newPullParser().apply { setInput(ByteArrayInputStream(Gpx.write(back.name, "hike", e, 23.0, emptyList()).toByteArray()), null) })
        assertEquals(back.name, g.name); assertEquals(100, g.pts.size); assertEquals(100.0, g.pts[0].alt!!, 0.1)
        ph.delete(p.file); db.deleteTrack(back.id)
    }
}
