package kr.sangil.hike

import org.json.JSONObject
import kotlin.math.*

/**
 * 따라갈 지난 코스. 벗어났는지, 코스의 어디쯤인지, 얼마나 남았는지 계산한다.
 * 같은 길로 갔다 오는 코스는 위치만으로 가는 길과 오는 길을 가릴 수 없어서, 지나온 순서를 따라가며 판단한다.
 */
class Guide(val id: Long, out: List<Engine.Out>, val rev: Boolean = false, val sport: String = "hike", val name: String = "", pastMs: Long = 0) {
    enum class Event { NONE, OFF, BACK, DONE }

    private val n = out.size
    private val pts = if (rev) out.asReversed() else out
    val total = out.lastOrNull()?.dist ?: 0.0
    private val la0 = pts.firstOrNull()?.lat ?: 0.0
    private val lo0 = pts.firstOrNull()?.lon ?: 0.0
    private val kx = 111_320 * cos(Math.toRadians(la0)); private val ky = 110_574 + 1_120 * sin(Math.toRadians(la0)).pow(2)
    private val xs = DoubleArray(n) { (pts[it].lon - lo0) * kx }
    private val ys = DoubleArray(n) { (pts[it].lat - la0) * ky }
    private val sg = IntArray(n) { pts[it].seg }
    private val at = DoubleArray(n) { if (rev) total - pts[it].dist else pts[it].dist }
    private val climb = DoubleArray(n)      // 여기까지 오른 높이
    private val cost = DoubleArray(n)       // 여기까지 걸리는 시간(ms)
    val hasTime: Boolean

    init {
        var ref = pts.firstOrNull { it.ele != null }?.ele ?: 0.0; var up = 0.0
        for (i in 0 until n) { pts[i].ele?.let { if (it - ref >= 3) { up += it - ref; ref = it } else if (ref - it >= 3) ref = it }; climb[i] = up }
        // 비탈에 따라 걷는 시간이 다르다(토블러 보행 함수). 지난번 실제 걸린 시간에 맞춰 늘이거나 줄인다. 반대로 가도 오르내림이 바뀐 만큼 달라진다.
        fun walk(back: Boolean) = DoubleArray(n).also { c ->
            var a = 0; var b = 0
            for (i in 1 until n) {
                while (at[i] - at[a] > 40) a++
                while (b < n - 1 && at[b] - at[i] < 40) b++
                val run = at[b] - at[a]; val e0 = pts[a].ele; val e1 = pts[b].ele
                val slope = if (run > 10 && e0 != null && e1 != null) ((e1 - e0) / run * if (back) -1 else 1).coerceIn(-1.0, 1.0) else 0.0
                c[i] = c[i - 1] + (at[i] - at[i - 1]) * exp(3.5 * abs(slope + 0.05))
            }
        }
        val mine = walk(false); val then = if (rev) walk(true) else mine
        hasTime = pastMs > 60_000 && n > 1 && then[n - 1] > 0
        if (hasTime) for (i in 0 until n) cost[i] = mine[i] * pastMs / then[n - 1]
    }

    private var pos = -1.0; private var joinedAt = 0.0; private var walked = 0.0
    private var far = 0; private var lost = 0; private var movingAtJoin = 0L; private var moving = 0L
    private var hitAt = 0.0; private var hitX = 0.0; private var hitY = 0.0
    val joined get() = pos >= 0
    var away: Double? = null; private set
    /** 길이 있는 쪽 */
    var toward = ""; private set
    var off = false; private set
    var done = false; private set

    /** 코스의 from~to 구간에서 가장 가까운 곳까지의 거리. near를 주면 그 지점에서 이어지는 쪽을 고른다. */
    private fun search(x: Double, y: Double, from: Double, to: Double, near: Double?): Double {
        var best = Double.MAX_VALUE; var off = Double.MAX_VALUE
        var i = at.binarySearch(from).let { if (it < 0) -it - 1 else it }
        while (i > 0 && at[i - 1] >= from) i--
        while (i < n) {
            if (i > 0 && at[i - 1] > to || i == 0 && at[0] > to) break
            val link = i > 0 && sg[i] == sg[i - 1]
            val dx = if (link) xs[i] - xs[i - 1] else 0.0; val dy = if (link) ys[i] - ys[i - 1] else 0.0; val l = dx * dx + dy * dy
            val t = if (l == 0.0) 1.0 else (((x - xs[i - 1]) * dx + (y - ys[i - 1]) * dy) / l).coerceIn(0.0, 1.0)
            val px = xs[i] - (1 - t) * dx; val py = ys[i] - (1 - t) * dy; val d = hypot(x - px, y - py)
            val a = if (link) at[i - 1] + t * (at[i] - at[i - 1]) else at[i]
            val score = d + if (near == null) 0.0 else if (a >= near) (a - near) * 0.1 else (near - a) * 0.5
            if (score < best) { best = score; off = d; hitAt = a; hitX = px; hitY = py }
            i++
        }
        return off
    }

    fun toStart(lat: Double, lon: Double) = if (n == 0) 0.0 else meters(lat, lon, pts[0].lat, pts[0].lon)

    private fun value(v: DoubleArray, d: Double): Double {
        if (n == 0) return 0.0
        val i = at.binarySearch(d).let { if (it < 0) -it - 1 else it }.coerceIn(0, n - 1)
        if (i == 0 || at[i] == at[i - 1]) return v[i]
        return v[i - 1] + (v[i] - v[i - 1]) * ((d - at[i - 1]) / (at[i] - at[i - 1])).coerceIn(0.0, 1.0)
    }

    /** 새 위치를 넣는다. 들머리로 가는 동안은 벗어났다고 알리지 않는다. */
    fun check(lat: Double, lon: Double, acc: Double, movingMs: Long = 0): Event {
        if (acc > Engine.MAX_ACC || n < 2) return Event.NONE
        val x = (lon - lo0) * kx; val y = (lat - la0) * ky; moving = movingMs
        if (joined && search(x, y, pos - 60, pos + 400, pos) < 35) {
            lost = 0; walked += abs(hitAt - pos); return on(x, y)
        }
        val d = search(x, y, 0.0, total, null)
        if (d < 35) {
            // 처음 들어섰거나 지름길로 건너뛴 경우. 길이 겹치면 시작할 때는 앞쪽, 도중에는 있던 곳과 가까운 쪽으로 본다.
            if (joined && ++lost < 3) { away = d; return Event.NONE }
            val want = if (joined) pos else 0.0; var pick = hitAt; var gap = abs(hitAt - want)
            var from = 0.0
            while (from < total) { if (search(x, y, from, from + 50, null) < d + 15 && abs(hitAt - want) < gap) { pick = hitAt; gap = abs(hitAt - want) }; from += 50 }
            search(x, y, pick, pick, null)
            if (!joined) { joinedAt = pick; movingAtJoin = movingMs } else walked += abs(pick - pos)
            hitAt = pick; lost = 0; return on(x, y)
        }
        away = d
        val deg = (Math.toDegrees(atan2(hitX - x, hitY - y)) + 360) % 360
        toward = listOf("북", "북동", "동", "남동", "남", "남서", "서", "북서")[((deg + 22.5) / 45).toInt() % 8] + "쪽"
        if (!joined || off || done || d < 60 + acc) { if (d < 60 + acc) far = 0; return Event.NONE }
        if (++far < 4) return Event.NONE
        off = true; return Event.OFF
    }

    private fun on(x: Double, y: Double): Event {
        pos = hitAt; away = hypot(x - hitX, y - hitY); far = 0
        val back = off; off = false
        if (!done && total - pos < 40 && walked > 100 && walked > (total - joinedAt) * 0.5) { done = true; return Event.DONE }
        return if (back) Event.BACK else Event.NONE
    }

    fun json(): JSONObject {
        val p = max(0.0, pos); val o = JSONObject().put("id", id).put("rev", rev).put("sport", sport).put("name", name).put("total", total).put("joined", joined).put("done", done)
            .put("rest", total - p).put("up", if (n == 0) 0.0 else climb[n - 1] - value(climb, p)).put("off", if (off) away!!.roundToInt() else JSONObject.NULL).put("toward", toward)
        if (hasTime) {
            // 오늘 걷는 빠르기가 지난번과 다르면 30분에 걸쳐 조금씩 반영한다.
            val past = value(cost, p) - value(cost, joinedAt); val k = if (joined && past > 300_000) ((moving - movingAtJoin) / past).coerceIn(0.5, 2.5) else 1.0
            val w = (past / 1_800_000).coerceIn(0.0, 1.0)
            o.put("ms", ((cost[n - 1] - value(cost, p)) * (1 + (k - 1) * w)).toLong())
        }
        return o
    }
}
