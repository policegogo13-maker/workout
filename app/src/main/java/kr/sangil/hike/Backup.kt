package kr.sangil.hike

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 모든 기록과 사진을 zip 하나로 내보내고 되돌린다. */
class Backup(private val c: Context, private val photos: Photos) {
    private val db = Db.get(c)

    fun write(o: OutputStream): Int {
        val ts = db.tracks()
        ZipOutputStream(o.buffered()).use { z ->
            for (t in ts) {
                val ph = db.photos(t.id)
                for (p in ph) {
                    val f = File(photos.dir, p.file)
                    if (!f.exists()) continue
                    z.putNextEntry(ZipEntry("photos/${p.file}")); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
                }
                val j = JSONObject().put("v", 1).put("uid", t.uid).put("sport", t.sport).put("name", t.name).put("note", t.note).put("started", t.started)
                    .put("ended", t.ended ?: t.started).put("activeMs", t.activeMs).put("geoid", t.geoidKnown ?: JSONObject.NULL)
                    .put("summary", t.summary ?: "{}").put("photos", Db.json(ph))
                    .put("pts", JSONArray().also { a -> db.pts(t.id).forEach { a.put(JSONArray().put(it.t).put(it.lat).put(it.lon)
                        .put(it.alt ?: JSONObject.NULL).put(it.acc).put(it.hpa ?: JSONObject.NULL).put(it.seg)) } })
                z.putNextEntry(ZipEntry("tracks/${t.uid}.json")); z.write(j.toString().toByteArray()); z.closeEntry()
            }
        }
        return ts.size
    }

    /** 이미 있는 기록은 건너뛴다. 되돌린 기록 수를 돌려준다. */
    fun read(i: InputStream): Int {
        var n = 0
        val safe = Regex("photos/([0-9a-f-]{36}\\.jpg)")
        val came = HashSet<String>(); val used = HashSet<String>()
        try {
            ZipInputStream(i.buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val m = safe.matchEntire(e.name)
                    if (m != null) {
                        val f = File(photos.dir, m.groupValues[1])
                        if (!f.exists()) { came.add(f.name); f.outputStream().use { z.copyTo(it) } }
                    } else if (e.name.startsWith("tracks/")) {
                        val j = JSONObject(String(z.readBytes()))
                        if (db.hasUid(j.getString("uid"))) continue
                        db.tx {
                            val id = db.newTrack(j.getString("sport"), j.getString("name"), j.getLong("started"), "done", j.getString("uid"))
                            fun JSONArray.d(k: Int) = if (isNull(k)) null else getDouble(k)
                            fun JSONObject.d(k: String) = if (isNull(k)) null else getDouble(k)
                            db.setTrack(id, "note" to j.getString("note"), "ended" to j.getLong("ended"), "active_ms" to j.getLong("activeMs"),
                                "geoid" to j.d("geoid"), "summary" to j.getString("summary"))
                            val a = j.getJSONArray("pts")
                            for (k in 0 until a.length()) a.getJSONArray(k).let {
                                db.addPt(id, Pt(it.getLong(0), it.getDouble(1), it.getDouble(2), it.d(3), it.getDouble(4), it.d(5), it.getInt(6)))
                            }
                            val p = j.getJSONArray("photos")
                            for (k in 0 until p.length()) p.getJSONObject(k).let {
                                val f = it.getString("file")
                                if (safe.matches("photos/$f")) { used.add(f); db.addPhoto(id, f, it.getLong("t"), it.d("lat"), it.d("lon"), it.d("ele"), it.optString("caption")) }
                            }
                        }
                        n++
                    }
                }
            }
        } finally { (came - used).forEach(photos::delete) }
        return n
    }
}
