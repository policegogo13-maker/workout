package kr.sangil.hike

import org.junit.Assert.*
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.File
import java.io.StringReader
import java.util.Random
import kotlin.math.*

class EngineTest {
    private val t0 = 1_790_000_000_000L
    private fun hpa(m: Double) = 1013.25 * (1 - m / 44330.0).pow(1 / 0.190263)

    /** 실제 앱처럼 2초마다 측정값을 흘려보낸다. 상관 있는 GPS 잡음 포함. */
    private fun feed(e: Engine, truth: List<Triple<Double, Double, Double>>, baro: Boolean, noise: Double, start: Long = t0, seg: Int = 0, seed: Long = 1): Engine {
        val r = Random(seed)
        var nx = 0.0; var ny = 0.0; var nz = 0.0
        val a = exp(-2.0 / 30); val b = sqrt(1 - a * a)
        truth.forEachIndexed { i, (lat, lon, h) ->
            nx = a * nx + b * r.nextGaussian() * noise; ny = a * ny + b * r.nextGaussian() * noise
            nz = a * nz + b * r.nextGaussian() * noise * 1.5
            val p = Pt(start + i * 2000L, lat + ny / 111195, lon + nx / 88000, h + 23 + nz, 6.0,
                if (baro) hpa(h - 40 + r.nextGaussian() * .3) else null, seg)
            if (e.wants(p)) e.add(p)
        }
        return e
    }

    /** 북쪽으로 1 m/s, 고도 200→800→200 */
    private fun upDown(n: Int = 5000) = List(n) {
        val f = it / (n - 1.0)
        Triple(37.6 + it * 2 / 111195.0, 127.0, 200 + 600 * (1 - abs(2 * f - 1)))
    }

    @Test fun climbWithBarometer() {
        val e = feed(Engine(), upDown(), true, 3.0)
        assertEquals(600.0, e.up, 20.0); assertEquals(600.0, e.down, 20.0)
        assertEquals(800.0, e.max!! - 23, 12.0)
        assertEquals(10000.0, e.dist, 600.0)
        assertEquals(10, e.splits.size, 1)
    }
    private fun assertEquals(a: Int, b: Int, tol: Int) = assertTrue("$b", abs(a - b) <= tol)

    @Test fun climbWithGpsOnly() {
        val e = feed(Engine(), upDown(), false, 3.0)
        assertEquals(600.0, e.up, 90.0); assertEquals(800.0, e.max!! - 23, 15.0)
    }

    @Test fun standingStillAddsAlmostNothing() {
        val e = feed(Engine(), List(1800) { Triple(37.6, 127.0, 500.0) }, true, 2.0)
        println("STILL 1h dist=${e.dist} up=${e.up} moving=${e.movingMs / 60000}min")
        assertTrue("up ${e.up}", e.up < 10); assertTrue("dist ${e.dist}", e.dist < 700)
    }

    @Test fun pauseGapIsNotCounted() {
        val e = Engine()
        feed(e, List(300) { Triple(37.6 + it * 2 / 111195.0, 127.0, 100.0) }, true, 0.0)
        feed(e, List(300) { Triple(37.7 + it * 2 / 111195.0, 127.0, 700.0) }, true, 0.0, t0 + 3_600_000, 1)
        assertEquals(1196.0, e.dist, 20.0); assertEquals(0.0, e.up, 3.0)
        assertEquals(1196_000.0, e.activeMs.toDouble(), 12_000.0)
    }

    @Test fun spikeRejected() {
        val e = Engine()
        fun p(s: Int, lat: Double, acc: Double = 5.0) = Pt(t0 + s * 1000L, lat, 127.0, 100.0, acc, null, 0)
        e.add(p(0, 37.6))
        assertFalse(e.wants(p(2, 37.61))); assertFalse(e.wants(p(4, 37.6001, 80.0)))
        assertTrue(e.wants(p(6, 37.6001)))
    }

    @Test fun nmea() {
        assertEquals(23.4, Engine.geoidFromGga("\$GNGGA,012345.00,3739.5,N,12658.6,E,1,12,0.8,836.5,M,23.4,M,,*5A")!!, 1e-9)
        assertNull(Engine.geoidFromGga("\$GNGGA,012345.00,,,,,0,00,,,M,,M,,*5A"))
        assertNull(Engine.geoidFromGga("\$GPRMC,1,2"))
    }

    @Test fun gpxRoundTrip() {
        val e = feed(Engine(), upDown(1000), true, 1.0)
        feed(e, upDown(100), true, 1.0, t0 + 9_000_000, 1)
        val xml = Gpx.write("북한산 <백운대> & 친구", "run", e, 23.0, listOf(Gpx.Way(37.6, 127.0, t0, "사진")))
        val g = Gpx.read(KXmlParser().apply { setFeature("http://xmlpull.org/v1/doc/features.html#process-namespaces", true); setInput(StringReader(xml)) })
        assertEquals("북한산 <백운대> & 친구", g.name); assertEquals("run", g.sport); assertEquals(e.out.size, g.pts.size)
        assertEquals(1, g.pts.last().seg); assertEquals(e.dist, Engine.of(g.pts).dist, 40.0)
    }

    /** 화면 미리보기용 데이터. 실제 엔진 출력이라 앱과 모양이 같다. */
    @Test fun writeFixture() {
        val way = listOf(37.6620 to 127.0125, 37.6605 to 127.0080, 37.6590 to 127.0035, 37.6612 to 126.9985, 37.6608 to 126.9930,
            37.6590 to 126.9880, 37.6570 to 126.9850, 37.6587 to 126.9779, 37.6570 to 126.9845, 37.6535 to 126.9860, 37.6500 to 126.9875, 37.6470 to 126.9905, 37.6450 to 126.9960, 37.6430 to 127.0020, 37.6440 to 127.0080)
        val h = listOf(140, 190, 260, 370, 480, 560, 660, 836, 690, 640, 600, 520, 380, 240, 150)
        val tr = ArrayList<Triple<Double, Double, Double>>()
        for (i in 0 until way.size - 1) {
            val n = 420 + 100 * (i % 3)
            for (k in 0 until n) {
                val f = k / n.toDouble(); val w = sin(f * PI * 5) * 0.00035
                tr.add(Triple(way[i].first + (way[i + 1].first - way[i].first) * f + w, way[i].second + (way[i + 1].second - way[i].second) * f - w * .7,
                    h[i] + (h[i + 1] - h[i]) * (f - sin(2 * PI * f) / 9) + sin(f * 30) * 4))
            }
            if (i == 6) repeat(900) { tr.add(Triple(way[7].first, way[7].second, 836.0)) }
        }
        val e = feed(Engine(), tr, true, 2.0)
        File("build/fixture.json").writeText(org.json.JSONObject().put("stats", e.stats(23.0)).put("elapsedMs", e.activeMs).put("series", e.series(23.0, 1500)).toString())
        println("FIXTURE dist=${e.dist} up=${e.up} max=${e.max!! - 23} moving=${e.movingMs / 60000} active=${e.activeMs / 60000} pts=${e.out.size}")
    }

    @Test fun bikeSpeedAndPointNumberAndSunset() {
        // 15 m/s로 달린 자전거: 등산 기준이면 튐으로 버려질 속도
        val e = feed(Engine("bike"), List(600) { Triple(37.6 + it * 40 / 111195.0, 127.0, 50.0) }, true, 1.0)
        assertEquals(23960.0, e.dist, 300.0); assertEquals(72.0, e.top * 3.6, 4.0)
        // pyproj(EPSG:5179) 값과 비교
        for ((ll, xy) in listOf((37.5663 to 126.9779) to (953892.21 to 1952009.94), (33.3617 to 126.5292) to (909682.03 to 1485991.99),
            (38.1191 to 128.4656) to (1084640.77 to 2013654.82), (37.2411 to 131.8649) to (1387242.93 to 1924740.32))) {
            val (x, y) = Geo.utmk(ll.first, ll.second)
            assertEquals(xy.first, x, 0.1); assertEquals(xy.second, y, 0.1)
        }
        assertEquals("다사 5389 5200", Geo.pointNumber(37.5663, 126.9779)); assertNull(Geo.pointNumber(35.0, 139.0))
        fun at(s: String) = java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli()
        for ((d, la, lo, want) in listOf(listOf("2026-12-29T08:00:00+09:00", 37.6587, 126.9779, "2026-12-29T17:21:17+09:00"), listOf("2026-06-21T20:30:00+09:00", 33.3617, 126.5292, "2026-06-21T19:46:21+09:00")))
            assertEquals(at(want as String).toDouble(), Geo.sunset(at(d as String), la as Double, lo as Double)!!.toDouble(), 120_000.0)
    }

    @Test fun guideWarnsOnceWhenLeaving() {
        val e = feed(Engine(), upDown(500), true, 0.0); val g = Guide(1, e.out)
        val on = e.out[100]; val side = 100 / 88000.0
        repeat(9) { assertEquals(Guide.Event.NONE, g.check(on.lat, on.lon + 5 * side, 5.0)) }   // 들머리 가는 길
        assertEquals(Guide.Event.NONE, g.check(on.lat, on.lon, 5.0))
        val r = List(8) { g.check(on.lat, on.lon + side, 5.0) }
        assertEquals(1, r.count { it == Guide.Event.OFF }); assertEquals("서쪽", g.toward); assertTrue(g.off); assertEquals(100.0, g.away!!, 3.0)
        assertEquals(Guide.Event.BACK, g.check(on.lat, on.lon, 5.0)); assertFalse(g.off)
    }

    @Test fun sealedBarometerFallsBackToGps() {
        val e = Engine(); val r = Random(3)
        upDown().forEachIndexed { i, (la, lo, h) -> Pt(t0 + i * 2000L, la, lo, h + 23 + r.nextGaussian() * 2, 6.0, 1000.0, 0).let { if (e.wants(it)) e.add(it) } }
        assertEquals(600.0, e.up, 40.0); assertEquals(800.0, e.max!! - 23, 15.0); assertFalse(e.stats(23.0).getBoolean("baro"))
    }
}
