package kr.sangil.hike

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** 저장되는 원본 측정점. alt는 GPS 원고도(타원체고), hpa는 기압계 값(없으면 null). */
class Pt(
    val t: Long, val lat: Double, val lon: Double, val alt: Double?,
    val acc: Double, val hpa: Double?, val seg: Int,
)

fun meters(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
    val p = PI / 180
    val h = sin((bLat - aLat) * p / 2).pow(2) +
        cos(aLat * p) * cos(bLat * p) * sin((bLon - aLon) * p / 2).pow(2)
    return 2 * 6371008.8 * asin(min(1.0, sqrt(h)))
}

/**
 * 측정점을 순서대로 받아 거리·시간·고도 통계를 낸다.
 * 기록 중에도, 저장된 기록을 다시 열 때도 같은 코드라 숫자가 항상 일치한다.
 */
class Engine(sport: String = "hike") {
    /** 이보다 빠르면 GPS 튐으로 본다(m/s). 자전거 내리막은 빨라서 따로 둔다. */
    private val maxSpeed = if (sport == "bike") 30.0 else 15.0
    /** 이보다 느리면 쉬는 것으로 본다(m/s). */
    private val restSpeed = when (sport) { "bike" -> 1.2; "run" -> 0.8; "walk" -> 0.5; else -> 0.3 }
    class Out(val lat: Double, val lon: Double, val t: Long, val seg: Int, val dist: Double, val ele: Double?)
    class Split(val ms: Long, val up: Double, val down: Double)

    val out = ArrayList<Out>()
    val splits = ArrayList<Split>()
    var dist = 0.0; private set
    var movingMs = 0L; private set
    var activeMs = 0L; private set
    var up = 0.0; private set
    var down = 0.0; private set
    var ele: Double? = null; private set
    var max: Double? = null; private set
    var min: Double? = null; private set
    var maxIndex = -1; private set
    var hasBaro = false; private set
    var top = 0.0; private set
    private var topFrom = 0

    private var last: Pt? = null
    private var anchor: Pt? = null
    private var rejected = 0

    private val gps = Climb(25.0, 8.0)
    private val air = Climb(5.0, 3.0)
    private var badBaro = false
    private var offset = 0.0
    private var offsetN = 0
    private var offsetT = 0L

    private var splitMs = 0L
    private var splitUp = 0.0
    private var splitDown = 0.0

    /** 이 점을 저장할 가치가 있는지. 튀는 값과 제자리 중복을 걸러 배터리와 용량을 아낀다. */
    fun wants(p: Pt): Boolean {
        if (p.acc > MAX_ACC) return false
        val l = last ?: return true
        if (p.seg != l.seg) return true
        val dt = p.t - l.t
        if (dt < 900) return false
        val d = meters(l.lat, l.lon, p.lat, p.lon)
        if (d / (dt / 1000.0) > maxSpeed && d > 30) {
            // 한두 번 튀면 버리고, 계속 멀리 있으면 정말 이동한 것으로 본다.
            if (++rejected < 5) return false
        }
        rejected = 0
        return d >= 5 || dt >= 10_000
    }

    fun add(p: Pt) {
        val l = last
        val newSeg = l == null || l.seg != p.seg
        val dt = if (newSeg) 0L else max(0L, p.t - l!!.t)
        activeMs += dt
        if (newSeg) { gps.ready = false; air.ready = false }
        altitude(p)
        if (newSeg) anchor = p else move(p)
        last = p
        out.add(Out(p.lat, p.lon, p.t, p.seg, dist, ele))
        // 최고 속도는 한 점의 튐이 아니라 10초 넘게 유지한 속도로 잡는다.
        if (newSeg) topFrom = out.size - 1
        while (topFrom + 1 < out.size && p.t - out[topFrom + 1].t >= 10_000) topFrom++
        val span = p.t - out[topFrom].t
        if (span >= 10_000) top = max(top, (dist - out[topFrom].dist) / span * 1000)
        val e = ele
        if (e != null) {
            if (max == null || e > max!!) { max = e; maxIndex = out.size - 1 }
            if (min == null || e < min!!) min = e
        }
    }

    private fun move(p: Pt) {
        val a = anchor!!
        val d = meters(a.lat, a.lon, p.lat, p.lon)
        val dt = p.t - a.t
        // GPS는 서 있어도 몇 m씩 흔들린다. 오차보다 확실히 벗어났을 때만 거리로 친다.
        val need = max(5.0, min(p.acc, 25.0) * 0.6)
        if (d < need || dt <= 0) return
        anchor = p
        if (d / (dt / 1000.0) > maxSpeed) return
        dist += d
        // 쉬다가 출발한 구간은 걷는 데 필요했을 시간만 이동으로 계산한다.
        movingMs += min(dt, (d / restSpeed * 1000).toLong())
        while (dist >= (splits.size + 1) * 1000.0) {
            splits.add(Split(activeMs - splitMs, up - splitUp, down - splitDown))
            splitMs = activeMs; splitUp = up; splitDown = down
        }
    }

    /** 고도 값 하나를 부드럽게 다듬고 오르내림을 누적한다. */
    private class Climb(val tau: Double, val step: Double) {
        var v = 0.0; var up = 0.0; var down = 0.0
        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        var ready = false
        private var ref = 0.0; private var t = 0L
        val span get() = if (hi > lo) hi - lo else 0.0

        fun add(x: Double, at: Long) {
            if (!ready) { v = x; ref = x; ready = true }
            else v += (1 - exp(-max(0L, at - t) / 1000.0 / tau)) * (x - v)
            t = at
            lo = min(lo, v); hi = max(hi, v)
            // 작은 출렁임이 오르막으로 쌓이지 않게 일정 높이를 넘을 때만 누적한다.
            val d = v - ref
            if (d >= step) { up += d; ref = v } else if (-d >= step) { down -= d; ref = v }
        }
    }

    private fun altitude(p: Pt) {
        p.alt?.let { gps.add(it, p.t) }
        val baro = p.hpa?.let { 44330.0 * (1 - (it / 1013.25).pow(0.190263)) }
        if (baro != null) {
            hasBaro = true
            air.add(baro, p.t)
            // 기압계는 변화에, GPS는 절대 높이에 강하다. 둘의 차이를 천천히 맞춘다.
            if (p.alt != null) {
                val gap = if (offsetN == 0) 0.0 else (p.t - offsetT) / 1000.0
                offsetN++; offsetT = p.t
                offset += max(1.0 / offsetN, 1 - exp(-gap / 900.0)) * (p.alt - baro - offset)
            }
        }
        // 방수팩에 밀봉하거나 센서가 멈추면 기압이 안 변한다. GPS 고도 변화와 크게 어긋나면 기압계를 믿지 않는다.
        if (hasBaro && gps.span > 60 && air.span < gps.span * 0.5) badBaro = true
        val useAir = hasBaro && !badBaro
        up = if (useAir) air.up else gps.up
        down = if (useAir) air.down else gps.down
        ele = if (useAir && baro != null && offsetN > 0) air.v + offset else if (gps.ready) gps.v else ele
    }

    /** geoid = 그 지역의 타원체고와 해발고도 차이. 빼면 해발고도가 된다. */
    fun stats(geoid: Double?): JSONObject {
        val g = geoid ?: 0.0
        return JSONObject()
            .put("dist", r(dist)).put("movingMs", movingMs)
            .put("top", r(top * 3.6)).put("up", r(up)).put("down", r(down))
            .put("ele", ele?.let { r(it - g) } ?: JSONObject.NULL)
            .put("max", max?.let { r(it - g) } ?: JSONObject.NULL)
            .put("min", min?.let { r(it - g) } ?: JSONObject.NULL)
            .put("baro", hasBaro && !badBaro).put("msl", geoid != null)
            .put("splits", JSONArray().also { a ->
                splits.forEach { a.put(JSONArray().put(it.ms).put(r(it.up)).put(r(it.down))) }
            })
    }

    /** [위도, 경도, 고도, 누적거리, 시각, 구간] 배열. limit개 정도로 솎되 구간 끝과 정상은 남긴다. */
    fun series(geoid: Double?, limit: Int, from: Int = 0): JSONArray {
        val g = geoid ?: 0.0
        val a = JSONArray()
        val step = max(1, ceil((out.size - from) / limit.toDouble()).toInt())
        for (i in from until out.size) {
            val o = out[i]
            val edge = i == from || i == out.size - 1 || i == maxIndex || o.seg != out[i - 1].seg || o.seg != out[i + 1].seg
            if (!edge && (i - from) % step != 0) continue
            a.put(JSONArray().put(r6(o.lat)).put(r6(o.lon)).put(o.ele?.let { r(it - g) } ?: JSONObject.NULL)
                .put(r(o.dist)).put(o.t).put(o.seg))
        }
        return a
    }

    companion object {
        const val MAX_ACC = 35.0
        private fun r(v: Double) = round(v * 10) / 10
        private fun r6(v: Double) = round(v * 1e6) / 1e6

        fun of(pts: List<Pt>, sport: String = "hike") = Engine(sport).apply { pts.forEach(::add) }

        /** NMEA GGA 문장에서 지오이드고(타원체고 − 해발고도)를 꺼낸다. */
        fun geoidFromGga(s: String): Double? {
            val f = s.substringBefore('*').split(',')
            if (f.size < 13 || !f[0].endsWith("GGA") || f[6].isEmpty() || f[6] == "0") return null
            return f[11].toDoubleOrNull()?.takeIf { it != 0.0 && abs(it) < 110 }
        }
    }
}
