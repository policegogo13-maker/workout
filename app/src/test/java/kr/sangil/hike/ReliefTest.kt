package kr.sangil.hike

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.*

class ReliefTest {
    /** 원뿔 모양 산. 타일 경계가 이어지는지 이웃 타일과 비교한다. */
    private fun cone(x: Int, y: Int) = FloatArray(65536) { val i = x * 256 + it % 256 - 256; val j = y * 256 + it / 256 - 256; max(0f, 900f - 3 * hypot(i.toFloat(), j.toFloat())) }

    @Test fun seamsAndLabels() {
        val z = 14; val bx = 13970; val by = 6339
        fun r(x: Int, y: Int) = Relief.render(z, bx + x, by + y) { a, b -> cone(a - bx, b - by) }!!
        val l = r(0, 0); val rr = r(1, 0)
        var diff = 0
        for (j in 0 until 512) diff += abs((l.argb[j * 512 + 511] ushr 24) - (rr.argb[j * 512] ushr 24))
        assertTrue("seam $diff", diff / 512 < 25)
        assertTrue(l.labels.all { it.text.toInt() % 100 == 0 && it.degrees in -90f..90f })
        assertNull(Relief.render(z, 0, 0) { _, _ -> null })
        assertNotNull(Relief.render(17, bx * 8 + 3, by * 8 + 5) { a, b -> if (a == bx && b == by) cone(1, 1) else null })
        assertEquals(811.5f, Relief.height(((32768 + 811) shr 8 shl 16) or ((32768 + 811) and 255 shl 8) or 128), 0.01f)
    }

    /** 원본 자료의 잘못된 줄은 메우고, 진짜 골짜기와 봉우리는 그대로 둔다. */
    @Test fun brokenLinesAreFilled() {
        val good = FloatArray(65536) { 300f + it % 256 * 2 - it / 256 + if (it % 256 == 40) -30f else 0f }
        val v = good.copyOf(); for (j in 0 until 256) { v[j * 256 + 232] = -5788f; v[j * 256 + 233] -= 90f }; for (i in 0 until 256) v[i] = -4000f
        Relief.clean(v)
        for (i in v.indices) { val e = abs(v[i] - good[i]); assertTrue("$i $e", if (i % 256 in 231..234 || i < 256) e < 35 else e == 0f) }
        val sea = FloatArray(65536) { -2000f }; assertTrue(Relief.clean(sea).all { it == -2000f })
    }

    /** 미리보기용: RELIEF_DEM 폴더의 실제 고도(raw float)를 그려 raw ARGB로 남긴다. 폴더가 없으면 건너뛴다. */
    @Test fun preview() {
        val dir = System.getenv("RELIEF_DEM")?.let(::File) ?: return
        val mem = HashMap<String, FloatArray?>()
        var ms = 0L; var n = 0
        for (line in File(dir, "want.txt").readLines()) {
            val (z, x, y) = line.split("/").map { it.toInt() }
            val t = System.nanoTime()
            val o = Relief.render(z, x, y) { a, b ->
                mem.getOrPut("${min(z, 14)}_${a}_$b") {
                    val f = File(dir, "${min(z, 14)}_${a}_$b.raw")
                    if (f.exists()) FloatArray(65536).also { ByteBuffer.wrap(f.readBytes()).asFloatBuffer().get(it) } else null
                }
            } ?: continue
            ms += (System.nanoTime() - t) / 1_000_000; n++
            File(dir, "out_${z}_${x}_$y.raw").writeBytes(ByteBuffer.allocate(o.argb.size * 4).also { it.asIntBuffer().put(o.argb) }.array())
            File(dir, "out_${z}_${x}_$y.txt").writeText(o.labels.joinToString("\n") { "${it.x} ${it.y} ${it.degrees} ${it.text}" })
        }
        println("RELIEF $n tiles avg ${ms / max(1, n)}ms")
    }
}
