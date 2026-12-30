package kr.sangil.hike

import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import kotlin.math.*

class GuideTest {
    private val t0 = 1_700_000_000_000L
    /** 들머리에서 굽이굽이 3km 올라갔다 같은 길로 내려오는 코스. f는 0(들머리)~1(정상) */
    private fun spot(f: Double) = Triple(37.6 + f * 2600 / 111_195, 127.0 + sin(f * 14) * 180 / 88_000, 100 + 500 * f)
    private fun walk(ms: Int, noise: Double, seed: Long, fs: List<Double>): List<Pt> {
        val r = Random(seed)
        return fs.mapIndexed { i, f -> val (a, o, h) = spot(f); Pt(t0 + i * ms.toLong(), a + r.nextGaussian() * noise / 111_195, o + r.nextGaussian() * noise / 88_000, h + 25 + r.nextGaussian(), 6.0, 1013.25 * (1 - h / 44330).pow(1 / 0.190263), 0) }
    }
    private val upDown = List(1600) { it / 1600.0 } + List(200) { 1.0 } + List(1200) { 1 - it / 1199.0 }
    private fun past(fs: List<Double> = upDown) = Engine.of(walk(2000, 2.0, 1, fs))
    private fun Guide.rest() = json().getDouble("rest")

    @Test fun thereAndBackOnTheSamePath() {
        val e = past(); val g = Guide(1, e.out, pastMs = e.movingMs); val live = Engine(); val ev = ArrayList<Pair<Int, Guide.Event>>()
        val trip = List(100) { 0.0 } + upDown; var worst = 0.0
        walk(2500, 4.0, 9, trip).forEachIndexed { i, p ->
            if (live.wants(p)) live.add(p)
            val x = g.check(p.lat, p.lon, p.acc, live.movingMs); if (x != Guide.Event.NONE) ev += i to x
            // 정답: 같은 비율만큼 온 지점
            val k = max(0, i - 100); val truth = e.out.last().dist - e.out[min(e.out.size - 1, (k.toDouble() / upDown.size * e.out.size).toInt())].dist
            if (i > 110) worst = max(worst, abs(g.rest() - truth))
            if (i == 100 + 800) { val j = g.json(); assertEquals(250.0, j.getDouble("up"), 25.0) }
            if (i == 100 + 2400) { val j = g.json(); assertTrue(j.getDouble("up") < 15); val left = 600 * 2500.0; assertEquals(left, j.getDouble("ms"), left * 0.25) }
        }
        println("GUIDE worst=$worst total=${g.total} events=$ev")
        assertTrue("오차 $worst", worst < 260)
        assertEquals(listOf(Guide.Event.DONE), ev.map { it.second }); assertTrue(ev[0].first > trip.size - 40)
    }

    @Test fun reverseSwapsClimbAndTime() {
        val e = past(List(1600) { it / 1599.0 }); val a = Guide(1, e.out, false, pastMs = e.movingMs).json(); val b = Guide(1, e.out, true, pastMs = e.movingMs).json()
        assertEquals(500.0, a.getDouble("up"), 12.0); assertTrue(b.getDouble("up") < 5)
        assertEquals(e.movingMs.toDouble(), a.getDouble("ms"), 2000.0); assertTrue(b.getDouble("ms") < a.getDouble("ms") * 0.8)
        val g = Guide(1, e.out, true); var end = 0
        walk(2500, 3.0, 4, List(1200) { 1 - it / 1199.0 }).forEach { if (g.check(it.lat, it.lon, it.acc) == Guide.Event.DONE) end++ }
        assertEquals(1, end); assertTrue(g.rest() < 40); assertFalse(g.json().has("ms"))
    }

    @Test fun shortcutAndDetour() {
        val e = past(List(1600) { it / 1599.0 }); val g = Guide(1, e.out); val r = ArrayList<Guide.Event>()
        for (i in 0..300) spot(i / 1000.0).let { r += g.check(it.first, it.second, 5.0) }
        val before = g.rest()
        for (i in 0..40) spot(.3 + i * .01).let { r += g.check(it.first, it.second + (200 + 0 * i) / 88_000.0, 5.0) }   // 옆 능선으로
        for (i in 700..1000) spot(i / 1000.0).let { r += g.check(it.first, it.second, 5.0) }
        assertEquals(listOf(Guide.Event.OFF, Guide.Event.BACK, Guide.Event.DONE), r.filter { it != Guide.Event.NONE }); assertTrue(before > g.total * .6)
        assertEquals(0.0, Guide(1, emptyList()).total, 0.0); Guide(1, emptyList()).json()
    }
}
