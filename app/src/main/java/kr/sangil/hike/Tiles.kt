package kr.sangil.hike

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/** 한 번 본 지도 조각을 폰에 남겨, 산에서 신호가 끊겨도 보이게 한다. */
class Tiles(c: Context) {
    private val dir = File(c.filesDir, "tiles")
    private val saved = AtomicInteger()
    private val path = Regex("(osm|topo)/(\\d{1,2})/(\\d{1,7})/(\\d{1,7})\\.png")

    fun get(p: String): ByteArray? {
        val m = path.matchEntire(p) ?: return null
        val (kind, z, x, y) = m.destructured
        val f = File(dir, p)
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 30L * 86400_000) return f.readBytes()
        val url = if (kind == "osm") "https://tile.openstreetmap.org/$z/$x/$y.png"
        else "https://${"abc"[(x.toInt() + y.toInt()) % 3]}.tile.opentopomap.org/$z/$x/$y.png"
        return try {
            val h = URL(url).openConnection() as HttpURLConnection
            h.connectTimeout = 7000; h.readTimeout = 10000
            h.setRequestProperty("User-Agent", "Undongsucheop/${BuildConfig.VERSION_NAME} (Android workout log; ${BuildConfig.APPLICATION_ID})")
            try {
                if (h.responseCode != 200) throw java.io.IOException("HTTP ${h.responseCode}")
                val b = h.inputStream.use { it.readBytes() }
                f.parentFile!!.mkdirs()
                val tmp = File.createTempFile("t", null, f.parentFile)
                tmp.writeBytes(b); tmp.renameTo(f)
                if (saved.incrementAndGet() % 200 == 0) prune()
                b
            } finally { h.disconnect() }
        } catch (e: Exception) {
            if (f.exists()) f.readBytes() else null
        }
    }

    fun size() = dir.walk().filter { it.isFile }.sumOf { it.length() }
    fun clear() { dir.deleteRecursively() }

    private fun prune() {
        val all = dir.walk().filter { it.isFile }.sortedBy { it.lastModified() }.toList()
        var over = all.sumOf { it.length() } - 400L * 1024 * 1024
        for (f in all) { if (over <= 0) break; over -= f.length(); f.delete() }
    }
}
