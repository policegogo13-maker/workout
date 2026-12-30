package kr.sangil.hike

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class Track(
    val id: Long, val uid: String, val sport: String, val name: String, val note: String, val started: Long, val ended: Long?,
    val state: String, val activeMs: Long, val seg: Int, val segStart: Long, val geoidKnown: Double?, val summary: String?,
)

class Photo(val id: Long, val track: Long, val file: String, val t: Long, val lat: Double?, val lon: Double?, val ele: Double?, val caption: String)

class Db private constructor(c: Context) : SQLiteOpenHelper(c, "undong.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) { db.enableWriteAheadLogging() }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE track(id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT UNIQUE, sport TEXT, name TEXT, note TEXT DEFAULT '', started INTEGER, ended INTEGER, state TEXT, active_ms INTEGER DEFAULT 0, seg INTEGER DEFAULT 0, seg_start INTEGER DEFAULT 0, geoid REAL, summary TEXT)")
        db.execSQL("CREATE TABLE pt(track INTEGER, t INTEGER, lat REAL, lon REAL, alt REAL, acc REAL, hpa REAL, seg INTEGER)")
        db.execSQL("CREATE INDEX pt_track ON pt(track)")
        db.execSQL("CREATE TABLE photo(id INTEGER PRIMARY KEY AUTOINCREMENT, track INTEGER, file TEXT, t INTEGER, lat REAL, lon REAL, ele REAL, caption TEXT DEFAULT '')")
        db.execSQL("CREATE INDEX photo_track ON photo(track)")
    }
    override fun onUpgrade(db: SQLiteDatabase, a: Int, b: Int) {}

    private fun Cursor.d(i: Int) = if (isNull(i)) null else getDouble(i)
    private fun <T> q(sql: String, vararg a: Any, f: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, a.map { it.toString() }.toTypedArray()).use { c ->
            ArrayList<T>(c.count).also { while (c.moveToNext()) it.add(f(c)) }
        }

    private val trackCols = "id,uid,sport,name,note,started,ended,state,active_ms,seg,seg_start,geoid,summary"
    private fun track(c: Cursor) = Track(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4) ?: "", c.getLong(5),
        if (c.isNull(6)) null else c.getLong(6), c.getString(7), c.getLong(8), c.getInt(9), c.getLong(10), c.d(11), c.getString(12))

    fun active() = q("SELECT $trackCols FROM track WHERE state<>'done' ORDER BY id DESC LIMIT 1") { track(it) }.firstOrNull()
    fun tracks() = q("SELECT $trackCols FROM track WHERE state='done' ORDER BY started DESC") { track(it) }
    fun track(id: Long) = q("SELECT $trackCols FROM track WHERE id=?", id) { track(it) }.firstOrNull()
    fun hasUid(uid: String) = q("SELECT 1 FROM track WHERE uid=?", uid) { 1 }.isNotEmpty()

    fun newTrack(sport: String, name: String, started: Long, state: String, uid: String = UUID.randomUUID().toString()): Long =
        writableDatabase.insertOrThrow("track", null, ContentValues().apply {
            put("uid", uid); put("sport", sport); put("name", name); put("started", started); put("state", state); put("seg_start", started)
        })

    fun setTrack(id: Long, vararg kv: Pair<String, Any?>) {
        val v = ContentValues()
        for ((k, x) in kv) when (x) {
            null -> v.putNull(k); is String -> v.put(k, x); is Long -> v.put(k, x); is Int -> v.put(k, x); is Double -> v.put(k, x)
            else -> error(k)
        }
        writableDatabase.update("track", v, "id=?", arrayOf("$id"))
    }

    fun addPt(track: Long, p: Pt) {
        writableDatabase.insertOrThrow("pt", null, ContentValues().apply {
            put("track", track); put("t", p.t); put("lat", p.lat); put("lon", p.lon); put("alt", p.alt)
            put("acc", p.acc); put("hpa", p.hpa); put("seg", p.seg)
        })
    }

    fun <T> tx(f: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try { return f().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    fun pts(track: Long) = q("SELECT t,lat,lon,alt,acc,hpa,seg FROM pt WHERE track=? ORDER BY rowid", track) {
        Pt(it.getLong(0), it.getDouble(1), it.getDouble(2), it.d(3), it.getDouble(4), it.d(5), it.getInt(6))
    }

    fun engine(t: Track) = Engine.of(pts(t.id), t.sport)

    fun photos(track: Long) = q("SELECT id,track,file,t,lat,lon,ele,caption FROM photo WHERE track=? ORDER BY t,id", track) { photo(it) }
    fun photo(id: Long) = q("SELECT id,track,file,t,lat,lon,ele,caption FROM photo WHERE id=?", id) { photo(it) }.firstOrNull()
    private fun photo(c: Cursor) = Photo(c.getLong(0), c.getLong(1), c.getString(2), c.getLong(3), c.d(4), c.d(5), c.d(6), c.getString(7) ?: "")

    fun addPhoto(track: Long, file: String, t: Long, lat: Double?, lon: Double?, ele: Double?, caption: String = ""): Long =
        writableDatabase.insertOrThrow("photo", null, ContentValues().apply {
            put("track", track); put("file", file); put("t", t); put("lat", lat); put("lon", lon); put("ele", ele); put("caption", caption)
        })
    fun caption(id: Long, s: String) { writableDatabase.update("photo", ContentValues().apply { put("caption", s) }, "id=?", arrayOf("$id")) }
    fun deletePhoto(id: Long) { writableDatabase.delete("photo", "id=?", arrayOf("$id")) }
    fun deleteTrack(id: Long) = tx {
        val a = arrayOf("$id")
        writableDatabase.delete("pt", "track=?", a); writableDatabase.delete("photo", "track=?", a); writableDatabase.delete("track", "id=?", a)
    }

    /** 기록을 마칠 때 목록 화면용 요약을 저장해 둔다. 목록을 열 때마다 점 수만 개를 읽지 않기 위해서다. */
    fun finish(id: Long, e: Engine, activeMs: Long) {
        val g = geoid(track(id)!!, e)
        val s = e.stats(g).put("mini", e.series(g, 90))
        setTrack(id, "state" to "done", "ended" to (track(id)!!.ended ?: System.currentTimeMillis()), "active_ms" to activeMs, "summary" to s.toString())
    }

    companion object {
        @Volatile private var i: Db? = null
        fun get(c: Context): Db = i ?: synchronized(this) { i ?: Db(c.applicationContext).also { i = it } }

        /** 폰이 지오이드 값을 안 주면 남한에서는 평균값 25m로 추정한다(오차 약 5m). */
        fun geoid(t: Track, e: Engine): Double? = t.geoidKnown ?: e.out.firstOrNull()?.let { if (it.lat in 33.0..39.0 && it.lon in 124.5..131.0) 25.0 else null }

        fun json(p: Photo): JSONObject = JSONObject().put("id", p.id).put("file", p.file).put("t", p.t)
            .put("lat", p.lat ?: JSONObject.NULL).put("lon", p.lon ?: JSONObject.NULL).put("ele", p.ele ?: JSONObject.NULL).put("caption", p.caption)
        fun json(l: List<Photo>) = JSONArray().also { a -> l.forEach { a.put(json(it)) } }
    }
}
