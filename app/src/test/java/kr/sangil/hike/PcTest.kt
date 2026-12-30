package kr.sangil.hike

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.*
import kotlin.random.Random

/** PC 화면(pc/)이 앱과 같은 숫자를 내는지 대조할 자료를 만든다. 비교는 tools/pc_check.js가 한다. */
class PcTest {
    @Test fun writeSample() {
        val rnd = Random(7); val dir = File("build/pc").apply { mkdirs() }; val want = JSONObject()
        class Case(val name: String, val sport: String, val day: Int, val lat: Double, val lon: Double, val speed: Double, val n: Int, val baro: Int, val geoid: Double?, val peak: Double)
        val cases = listOf(Case("북한산 백운대", "hike", 0, 37.6587, 126.9779, 1.0, 2600, 1, 23.4, 640.0), Case("중랑천 달리기", "run", 6, 37.655, 127.06, 2.9, 2200, 0, null, 15.0),
            Case("한강 자전거", "bike", 40, 37.52, 126.99, 6.5, 3600, 1, 23.0, 30.0), Case("도봉산 (밀봉된 기압계)", "hike", 75, 37.699, 127.015, 0.9, 2400, 2, null, 500.0), Case("동네 걷기", "walk", 380, 37.65, 127.03, 1.3, 900, 0, 23.0, 5.0))
        ZipOutputStream(File(dir, "backup.zip").outputStream().buffered()).use { z ->
            fun put(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
            val pics = System.getenv("PC_PHOTOS")?.let { File(it).listFiles()!!.sorted() } ?: emptyList()
            pics.forEach { put("photos/${it.name}", it.readBytes()) }
            for (c in cases) {
                val t0 = 1_798_000_000_000 - c.day * 86_400_000L; var t = t0; var lat = c.lat; var lon = c.lon; var head = rnd.nextDouble() * 6
                val pts = List(c.n) { i ->
                    val f = i / c.n.toDouble(); val rest = i in c.n / 2..c.n / 2 + 100; val dt = if (i == c.n / 3) 600_000L else 2000L + rnd.nextLong(3000); t += dt
                    head += rnd.nextDouble(-0.25, 0.25) + if (i == c.n / 2) PI else 0.0
                    if (!rest) { lat += cos(head) * c.speed * min(dt, 5000) / 1000 / 111195; lon += sin(head) * c.speed * min(dt, 5000) / 1000 / 88000 }
                    val h = 50 + c.peak * sin(PI * f) + sin(f * 60) * 4
                    Pt(t, lat + rnd.nextDouble(-2e-5, 2e-5), lon + rnd.nextDouble(-2e-5, 2e-5), if (i % 97 == 5) null else h + 23 + rnd.nextDouble(-6.0, 6.0), rnd.nextDouble(3.0, 30.0),
                        when (c.baro) { 0 -> null; 1 -> 1013.25 * (1 - (h - 12) / 44330).pow(1 / 0.190263); else -> 1001.0 }, if (i < c.n / 3) 0 else 1)
                }
                val e = Engine.of(pts, c.sport); val g = c.geoid ?: 25.0; val uid = java.util.UUID.nameUUIDFromBytes(c.name.toByteArray()).toString()
                val stats = e.stats(c.geoid).also { s -> if (c.geoid == null) e.stats(g).let { k -> listOf("ele", "max", "min").forEach { n -> s.put(n, k.get(n)) } } }
                want.put(uid, JSONObject().put("name", c.name).put("stats", stats).put("series", e.series(g, 3000)))
                val ph = JSONArray(); if (c.day == 0 || c.day == 40) pics.forEachIndexed { i, f -> val o = e.out[(i + 1) * e.out.size / (pics.size + 1)]
                    ph.put(JSONObject().put("file", f.name).put("t", o.t).put("lat", o.lat).put("lon", o.lon).put("ele", o.ele!! - g).put("caption", if (i == 0) "정상 <도착>" else "")) }
                put("tracks/$uid.json", JSONObject().put("v", 1).put("uid", uid).put("sport", c.sport).put("name", c.name).put("note", if (c.day == 0) "맑음. 바람 조금\n<b>둘이서</b>" else "").put("started", t0).put("ended", t)
                    .put("activeMs", e.activeMs).put("geoid", c.geoid ?: JSONObject.NULL).put("summary", e.stats(g).put("mini", e.series(g, 90)).toString()).put("photos", ph)
                    .put("pts", JSONArray().also { a -> pts.forEach { a.put(JSONArray().put(it.t).put(it.lat).put(it.lon).put(it.alt ?: JSONObject.NULL).put(it.acc).put(it.hpa ?: JSONObject.NULL).put(it.seg)) } }).toString().toByteArray())
            }
            put("tracks/yoga.json", JSONObject().put("v", 1).put("uid", "yoga").put("sport", "group:yoga").put("name", "저녁 요가").put("note", "").put("started", 1_797_800_000_000).put("ended", 1_797_803_600_000).put("activeMs", 3_600_000)
                .put("geoid", JSONObject.NULL).put("summary", Engine().stats(0.0).put("mini", JSONArray()).toString()).put("photos", JSONArray()).put("pts", JSONArray()).toString().toByteArray())
        }
        File(dir, "expected.json").writeText(want.toString())
    }
}
