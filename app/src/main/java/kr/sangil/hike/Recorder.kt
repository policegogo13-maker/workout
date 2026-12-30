package kr.sangil.hike

import android.content.Context
import android.location.Location
import android.os.Build
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 진행 중인 기록 한 건의 상태. 서비스와 화면이 함께 쓴다. 모든 변경은 즉시 DB에 남는다. */
object Recorder {
    private lateinit var db: Db
    var trackId = 0L; private set
    var state = "idle"; private set
    var sport = "hike"; private set
    val indoor get() = sport.startsWith("group")
    /** 1km를 채울 때마다 불린다: (몇 km, 그 구간 시간) */
    var onSplit: ((Int, Long) -> Unit)? = null
    var engine = Engine(); private set
    var lastFix: Location? = null; private set
    var lastFixAt = 0L; private set
    /** 와이파이·기지국으로 잡은 대략 위치. 지도 표시에만 쓰고 기록에는 절대 넣지 않는다. */
    private var rough: Location? = null
    private var roughAt = 0L
    var geoid: Double? = null; private set
    private var activeMs = 0L
    private var seg = 0
    private var segStart = 0L
    private var loaded = false
    private var sunTold = false
    @Volatile var guide: Guide? = null; private set
    /** 서비스가 알림으로 바꿔 보낸다. */
    var onAlert: ((String, String) -> Unit)? = null

    fun follow(c: Context, id: Long) {
        c.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putLong("guide", id).apply()
        val e = if (id > 0) Db.get(c).let { d -> d.track(id)?.let(d::engine) } else null
        guide = e?.takeIf { it.out.size > 1 }?.let { Guide(id, it.out) }
    }

    fun sunset(): Long? = (lastFix ?: rough)?.let { Geo.sunset(System.currentTimeMillis(), it.latitude, it.longitude) }

    private fun watchOver(l: Location) {
        val say = onAlert ?: return
        guide?.let { if (it.check(l.latitude, l.longitude, l.accuracy.toDouble())) say("길에서 벗어났어요", "따라가던 길에서 약 ${it.away!!.toInt()}m 떨어져 있어요. 지도를 확인하세요.") }
        val left = (sunset() ?: return) - System.currentTimeMillis()
        if (sport == "hike" && !sunTold && left in 0..3_600_000) {
            sunTold = true
            say("해 지기 ${left / 60_000}분 전이에요", "산속은 더 빨리 어두워져요. 하산을 서두르고 랜턴을 준비하세요.")
        }
    }

    /** 앱이 강제 종료됐다 살아나도 DB에서 이어받는다. */
    @Synchronized fun load(c: Context) {
        if (loaded) return
        loaded = true
        db = Db.get(c)
        c.getSharedPreferences("app", Context.MODE_PRIVATE).getLong("guide", 0).let { if (it > 0) follow(c, it) }
        val t = db.active() ?: return
        trackId = t.id; sport = t.sport; activeMs = t.activeMs; seg = t.seg; segStart = t.segStart; geoid = t.geoidKnown
        engine = db.engine(t)
        state = t.state
        if (state == "rec" && !indoor) {
            val last = maxOf(engine.out.lastOrNull()?.t ?: segStart, segStart)
            if (System.currentTimeMillis() - last > 120_000) {
                // 오래 끊겼으면 끊긴 시간은 빼고, 사용자가 이어가기를 누를 때까지 멈춰 둔다.
                activeMs += last - segStart
                state = "lost"; save()
            }
        }
    }

    private fun save() = db.setTrack(trackId, "state" to (if (state == "lost") "pause" else state), "active_ms" to activeMs, "seg" to seg, "seg_start" to segStart)

    fun elapsed() = activeMs + if (state == "rec") System.currentTimeMillis() - segStart else 0

    @Synchronized fun start(c: Context, kind: String, label: String) {
        load(c)
        if (state != "idle") return resume()
        val now = System.currentTimeMillis()
        val name = LocalDateTime.now().format(DateTimeFormatter.ofPattern("M월 d일 ")) + label
        sport = kind
        trackId = db.newTrack(kind, name, now, "rec")
        engine = Engine(kind); activeMs = 0; seg = 0; sunTold = false; segStart = now; state = "rec"; save()
        geoid?.let { db.setTrack(trackId, "geoid" to it) }
    }

    @Synchronized fun pause() {
        if (state != "rec") return
        activeMs = elapsed(); state = "pause"; save()
    }

    @Synchronized fun resume() {
        if (state != "pause" && state != "lost") return
        seg++; segStart = System.currentTimeMillis(); state = "rec"; save()
    }

    @Synchronized fun stop(): Long {
        if (state == "idle") return 0
        activeMs = elapsed(); state = "pause"
        db.finish(trackId, engine, activeMs)
        state = "idle"
        return trackId.also { trackId = 0; engine = Engine() }
    }

    @Synchronized fun fix(l: Location, hpa: Double?) {
        lastFix = l; lastFixAt = System.currentTimeMillis()
        if (Build.VERSION.SDK_INT >= 34 && geoid == null && l.hasMslAltitude() && l.hasAltitude()) learn(l.altitude - l.mslAltitudeMeters)
        if (state != "rec" || indoor) return
        watchOver(l)
        val p = Pt(System.currentTimeMillis(), l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else null,
            if (l.hasAccuracy()) l.accuracy.toDouble() else 20.0, hpa, seg)
        if (engine.wants(p)) { db.addPt(trackId, p)
            val n = engine.splits.size
            engine.add(p)
            if (engine.splits.size > n) onSplit?.invoke(engine.splits.size, engine.splits.last().ms)
        }
    }

    @Synchronized fun near(l: Location) {
        val at = System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
        val old = rough
        // 여러 곳에서 섞여 오므로, 방금 받은 더 정확한 값을 덜 정확한 값으로 덮지 않는다.
        if (old != null && (at < roughAt || at - roughAt < 20_000 && l.accuracy > old.accuracy * 1.5f)) return
        rough = l; roughAt = at
    }

    /** GPS가 끊긴 지 오래고 대략 위치가 더 새로우면 그쪽을 보여준다. */
    private fun useRough(): Boolean {
        val r = rough ?: return false
        if (lastFix == null) return true
        val gap = roughAt - lastFixAt
        return gap > if (r.accuracy <= 100) 30_000 else 180_000
    }

    @Synchronized fun learn(g: Double) {
        if (geoid != null) return
        geoid = g
        if (state != "idle") db.setTrack(trackId, "geoid" to g)
    }

    fun geoidNow(): Double? = db.active()?.let { Db.geoid(it, engine) } ?: geoid

    /** 지금 위치의 해발고도. 기록 중이면 보정된 값, 아니면 GPS 값. */
    private fun fixEle(): Double? = lastFix?.takeIf { it.hasAltitude() }?.let {
        it.altitude - (geoid ?: if (it.latitude in 33.0..39.0 && it.longitude in 124.5..131.0) 25.0 else 0.0)
    }

    fun here(): Triple<Double, Double, Double?>? {
        val now = System.currentTimeMillis()
        val l = lastFix
        if (l == null || now - lastFixAt > 180_000)
            return rough?.takeIf { it.accuracy <= 100 && now - roughAt < 60_000 }?.let { Triple(it.latitude, it.longitude, null) }
        val e = if (state == "rec") engine.ele?.let { it - (geoidNow() ?: 0.0) } else null
        return Triple(l.latitude, l.longitude, e ?: fixEle())
    }

    @Synchronized fun live(from: Int): JSONObject {
        val g = if (state == "idle") geoid else geoidNow()
        val o = JSONObject().put("state", state).put("id", trackId).put("sport", sport).put("elapsedMs", elapsed())
            .put("sunset", sunset() ?: JSONObject.NULL).put("guide", guide?.id ?: 0).put("off", guide?.takeIf { it.off }?.away?.toInt() ?: JSONObject.NULL)
        if (useRough()) rough!!.let {
            o.put("fix", JSONObject().put("lat", it.latitude).put("lon", it.longitude).put("acc", it.accuracy.toDouble()).put("rough", true)
                .put("ele", JSONObject.NULL).put("speed", 0.0).put("ageMs", System.currentTimeMillis() - roughAt))
        } else lastFix?.let {
            o.put("fix", JSONObject().put("lat", it.latitude).put("lon", it.longitude).put("acc", it.accuracy.toDouble())
                .put("ele", fixEle() ?: JSONObject.NULL).put("speed", if (it.hasSpeed()) it.speed.toDouble() else 0.0)
                .put("ageMs", System.currentTimeMillis() - lastFixAt))
        }
        if (state != "idle") {
            o.put("stats", engine.stats(g)).put("n", engine.out.size)
            o.put("path", if (from < engine.out.size) engine.series(g, if (from == 0) 3000 else 100_000, from) else org.json.JSONArray())
        }
        return o
    }
}
