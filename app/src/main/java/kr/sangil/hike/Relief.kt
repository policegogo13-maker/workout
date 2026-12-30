package kr.sangil.hike

import kotlin.math.*

/** 고도 격자로 지형 음영과 등고선을 그린다. 안드로이드에 기대지 않는 순수 계산. */
object Relief {
    const val SIZE = 512
    const val DEM_MAX = 14
    private val AROUND = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, -1 to 1, 1 to -1, -1 to -1)
    private const val N = 256

    class Label(val x: Float, val y: Float, val degrees: Float, val text: String)
    class Out(val argb: IntArray, val labels: List<Label>)

    /** Terrarium 형식 한 픽셀(RGB) → 고도(m) */
    fun height(rgb: Int) = ((rgb shr 16 and 255) * 256 + (rgb shr 8 and 255) + (rgb and 255) / 256f) - 32768f

    /** 원본 자료에는 고도가 -수천 m로 잘못 들어간 가는 줄이 곳곳에 있다. 그 칸과 번진 이웃을 찾아 주변 높이로 메운다. */
    fun clean(v: FloatArray): FloatArray {
        val bad = ByteArray(N * N); val core = v.indices.filter { v[it] < -500 }
        if (core.isEmpty() || core.size > N * N / 4) return v          // 깊은 바다
        core.forEach { bad[it] = 1 }
        fun around(c: Int, r: Int, f: (Int) -> Unit) {
            for (j in max(0, c / N - r)..min(N - 1, c / N + r)) for (i in max(0, c % N - r)..min(N - 1, c % N + r)) f(j * N + i)
        }
        val near = ArrayList<Int>()
        for (c in core) around(c, 2) { if (bad[it] == 0.toByte()) { bad[it] = 2; near.add(it) } }
        for (c in near) {
            val a = ArrayList<Float>(); around(c, 3) { if (bad[it] != 1.toByte()) a.add(v[it]) }
            a.sort(); if (v[c] >= a[a.size / 2] - 40) bad[c] = 0
        }
        val from = v.copyOf()
        for (c in v.indices) if (bad[c] != 0.toByte()) {
            var s = 0f; var w = 0f
            for ((dx, dy) in AROUND) for (k in 1..12) {
                val i = c % N + dx * k; val j = c / N + dy * k
                if (i !in 0 until N || j !in 0 until N) break
                if (bad[j * N + i] == 0.toByte()) { s += from[j * N + i] / k; w += 1f / k; break }
            }
            if (w > 0) v[c] = s / w
        }
        return v
    }

    /** 확대 정도에 맞는 (등고선 간격, 굵은 선 간격). 0이면 음영만. */
    private fun steps(z: Int) = when { z >= 15 -> 10 to 50; z == 14 -> 20 to 100; z in 12..13 -> 50 to 250; else -> 0 to 0 }

    /** dem(x, y)는 256×256 고도 타일. 없으면 null이고, 그 자리는 가운데 타일의 끝값으로 메운다. */
    fun render(z: Int, x: Int, y: Int, dem: (Int, Int) -> FloatArray?): Out? {
        val dz = max(0, z - DEM_MAX); val k = 1 shl dz
        val tx = x shr dz; val ty = y shr dz
        val mid = dem(tx, ty) ?: return null
        val around = HashMap<Int, FloatArray?>()
        fun cell(i: Int, j: Int): Float {
            if (i in 0 until N && j in 0 until N) return mid[j * N + i]
            val a = Math.floorDiv(i, N); val b = Math.floorDiv(j, N)
            val t = around.getOrPut((b + 1) * 3 + a + 1) { dem(tx + a, ty + b) }
            return if (t != null) t[Math.floorMod(j, N) * N + Math.floorMod(i, N)] else mid[j.coerceIn(0, N - 1) * N + i.coerceIn(0, N - 1)]
        }
        val s = N.toDouble() / k / SIZE                       // 화면 1픽셀이 고도 격자 몇 칸인지
        val ox = (x - tx * k) * N.toDouble() / k; val oy = (y - ty * k) * N.toDouble() / k
        val w = SIZE + 2; val h = FloatArray(w * w)           // 기울기 계산용 테두리 1픽셀 포함
        val c = FloatArray(4)
        for (j in 0 until w) for (i in 0 until w) {
            val u = ox + (i - 0.5) * s - 0.5; val v = oy + (j - 0.5) * s - 0.5
            val a = floor(u).toInt(); val b = floor(v).toInt()
            // 부드러운 보간. 직선 보간은 등고선이 격자 모양으로 꺾여 보인다.
            val f = (u - a).toFloat(); val g = (v - b).toFloat()
            for (q in 0..3) c[q] = cubic(cell(a - 1, b + q - 1), cell(a, b + q - 1), cell(a + 1, b + q - 1), cell(a + 2, b + q - 1), f)
            h[j * w + i] = cubic(c[0], c[1], c[2], c[3], g)
        }
        val lat = atan(sinh(PI * (1 - 2 * (y + 0.5) / (1 shl z))))
        val m = (40075016.7 * cos(lat) / (1L shl z) / SIZE).toFloat()   // 1픽셀의 실제 길이
        val (minor, major) = steps(z)
        val px = IntArray(SIZE * SIZE)
        val labels = ArrayList<Label>()
        for (j in 0 until SIZE) for (i in 0 until SIZE) {
            val c = (j + 1) * w + i + 1; val e = h[c]
            val gx = (h[c + 1] - h[c - 1]) / 2; val gy = (h[c + w] - h[c - w]) / 2
            if (e <= 0.5f && gx == 0f && gy == 0f) continue            // 바다
            // 북서쪽에서 비추는 빛
            val sx = gx / m * 1.4f; val sy = gy / m * 1.4f
            val light = (0.5f * sx + 0.5f * sy + 0.7071f) / sqrt(1 + sx * sx + sy * sy) - 0.7071f
            var col = if (light < 0) argb(min(0.38f, -light * 0.6f), 0x1A2A3A) else argb(min(0.35f, light * 0.8f), 0xFFFFF0)
            if (minor > 0) {
                val grad = hypot(gx, gy)
                if (grad > 0.02f) {
                    val big = away(e, major) / grad; val small = away(e, minor) / grad
                    if (big < 1.7f) col = over(col, 0x6B3410, 0.7f * min(1f, 1.7f - big))
                    else if (small < 1.1f && minor / grad > 5) col = over(col, 0x8A5024, 0.42f * min(1f, 1.1f - small))
                    if (big < 0.5f && labels.size < 3 && i in 60..SIZE - 60 && j in 60..SIZE - 60 && major / grad > 34 &&
                        labels.none { hypot(it.x - i, it.y - j) < 190 }) {
                        var deg = Math.toDegrees(atan2(gx.toDouble(), -gy.toDouble()))
                        if (deg > 90) deg -= 180 else if (deg < -90) deg += 180
                        labels.add(Label(i.toFloat(), j.toFloat(), deg.toFloat(), "${(e / major).roundToInt() * major}"))
                    }
                }
            }
            px[j * SIZE + i] = col
        }
        return Out(px, labels)
    }

    private fun cubic(a: Float, b: Float, c: Float, d: Float, t: Float) =
        b + 0.5f * t * (c - a + t * (2 * a - 5 * b + 4 * c - d + t * (3 * (b - c) + d - a)))
    private fun away(e: Float, step: Int) = abs(e - round(e / step) * step)
    private fun argb(a: Float, rgb: Int) = ((a * 255).toInt() shl 24) or rgb
    private fun over(under: Int, rgb: Int, a: Float): Int {
        val ua = (under ushr 24) / 255f; val oa = a + ua * (1 - a)
        fun ch(s: Int) = (((rgb shr s and 255) * a + (under shr s and 255) * ua * (1 - a)) / oa).toInt() shl s
        return ((oa * 255).toInt() shl 24) or ch(16) or ch(8) or ch(0)
    }
}
