package kr.sangil.hike

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

object Net {
    val AGENT = "Undongsucheop/${BuildConfig.VERSION_NAME} (Android workout log; ${BuildConfig.APPLICATION_ID})"
    fun <T> open(url: String, use: (HttpURLConnection) -> T): T {
        val h = URL(url).openConnection() as HttpURLConnection
        h.connectTimeout = 7000; h.readTimeout = 15000
        h.setRequestProperty("User-Agent", AGENT)
        try {
            if (h.responseCode != 200) throw java.io.IOException("HTTP ${h.responseCode}")
            return use(h)
        } finally { h.disconnect() }
    }
    fun bytes(url: String) = open(url) { c -> c.inputStream.use { it.readBytes() } }
}

/** 한 번 본 지도 조각을 폰에 남겨, 산에서 신호가 끊겨도 보이게 한다. */
class Tiles(c: Context, private val load: (String) -> ByteArray = Net::bytes) {
    private val dir = File(c.filesDir, "tiles")
    private val saved = AtomicInteger()
    private val path = Regex("(osm|topo|relief)/(\\d{1,2})/(\\d{1,7})/(\\d{1,7})\\.png")
    private val dems = LruCache<String, FloatArray>(24)

    // 그리는 방법이 바뀌면 이름을 바꿔 예전에 그려 둔 조각을 버린다.
    init { File(dir, "relief").let { if (it.exists()) Thread { it.deleteRecursively() }.start() } }

    fun get(p: String): ByteArray? {
        val (kind, zs, xs, ys) = (path.matchEntire(p) ?: return null).destructured
        val z = zs.toInt(); val x = xs.toInt(); val y = ys.toInt()
        return when (kind) {
            "osm" -> cached(p, 30) { load("https://tile.openstreetmap.org/$z/$x/$y.png") }
            "topo" -> cached(p, 30) { load("https://${"abc"[(x + y) % 3]}.tile.opentopomap.org/$z/$x/$y.png") }
            else -> relief(p, z, x, y)
        }
    }

    private fun cached(p: String, days: Long, fetch: () -> ByteArray): ByteArray? {
        val f = File(dir, p)
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < days * 86400_000) return f.readBytes()
        return try { fetch().also { save(f, it) } } catch (e: Exception) { if (f.exists()) f.readBytes() else null }
    }

    private fun save(f: File, b: ByteArray) {
        // 저장에 실패해도(공간 부족 등) 받은 지도는 화면에 보여야 한다.
        try {
            f.parentFile!!.mkdirs()
            val tmp = File.createTempFile("tile", null, f.parentFile)
            tmp.writeBytes(b); tmp.renameTo(f)
            if (saved.incrementAndGet() % 200 == 0) prune()
        } catch (e: Exception) { android.util.Log.w("sangil", "tile save", e) }
    }

    private fun dem(z: Int, x: Int, y: Int): FloatArray? {
        val n = 1 shl z
        if (x !in 0 until n || y !in 0 until n) return null
        val k = "dem/$z/$x/$y.png"
        dems.get(k)?.let { return it }
        // 땅 모양은 바뀌지 않으므로 오래 둔다.
        val b = cached(k, 3650) { load("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/$z/$x/$y.png") } ?: return null
        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inPremultiplied = false }) ?: return null
        if (bmp.width != 256 || bmp.height != 256) return null
        val px = IntArray(256 * 256); bmp.getPixels(px, 0, 256, 0, 0, 256, 256)
        return Relief.clean(FloatArray(px.size) { Relief.height(px[it]) }).also { dems.put(k, it) }
    }

    private fun relief(p: String, z: Int, x: Int, y: Int): ByteArray? {
        val f = File(dir, p.replace("relief", RELIEF))
        if (f.exists()) return f.readBytes()
        var whole = true
        val r = Relief.render(z, x, y) { a, b -> dem(minOf(z, Relief.DEM_MAX), a, b).also { if (it == null) whole = false } } ?: return null
        val bmp = Bitmap.createBitmap(Relief.SIZE, Relief.SIZE, Bitmap.Config.ARGB_8888)
        bmp.setPixels(r.argb, 0, Relief.SIZE, 0, 0, Relief.SIZE, Relief.SIZE)
        val c = Canvas(bmp)
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 21f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        for (l in r.labels) {
            c.save(); c.rotate(l.degrees, l.x, l.y)
            t.style = Paint.Style.STROKE; t.strokeWidth = 5f; t.color = 0xE6FFFFFF.toInt(); c.drawText(l.text, l.x, l.y + 7, t)
            t.style = Paint.Style.FILL; t.color = 0xFF5A2A0C.toInt(); c.drawText(l.text, l.x, l.y + 7, t)
            c.restore()
        }
        val b = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bmp.recycle()
        if (whole) save(f, b)
        return b
    }

    fun size() = dir.walk().filter { it.isFile }.sumOf { it.length() }
    fun clear() { dir.deleteRecursively() }

    private companion object { const val RELIEF = "relief2" }

    private fun prune() {
        val all = dir.walk().filter { it.isFile }.sortedBy { it.lastModified() }.toList()
        var over = all.sumOf { it.length() } - 500L * 1024 * 1024
        for (f in all) { if (over <= 0) break; over -= f.length(); f.delete() }
    }
}
