package kr.sangil.hike

import org.xmlpull.v1.XmlPullParser
import java.time.Instant
import java.time.OffsetDateTime

object Gpx {
    private val TYPES = mapOf("hike" to "hiking", "run" to "running", "walk" to "walking", "bike" to "cycling")
    private fun sportOf(s: String) = s.lowercase().let { when {
        "run" in it || it == "9" -> "run"; "walk" in it -> "walk"; "cycl" in it || "bik" in it || "ride" in it || it == "1" -> "bike"; else -> "hike"
    } }

    class Parsed(val name: String?, val sport: String, val pts: List<Pt>)
    class Way(val lat: Double, val lon: Double, val t: Long, val name: String)

    private fun esc(s: String) = s.filter { it >= ' ' || it == '\n' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** 고도는 해발고도로 쓴다(다른 등산 앱들이 그렇게 읽음). */
    fun write(name: String, sport: String, e: Engine, geoid: Double?, ways: List<Way>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"Undongsucheop\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for (w in ways) append("<wpt lat=\"${w.lat}\" lon=\"${w.lon}\"><time>${Instant.ofEpochMilli(w.t)}</time><name>${esc(w.name)}</name></wpt>\n")
        append("<trk><name>${esc(name)}</name><type>${TYPES[sport] ?: "hiking"}</type>")
        var seg = Int.MIN_VALUE
        for (o in e.out) {
            if (o.seg != seg) { if (seg != Int.MIN_VALUE) append("</trkseg>"); append("<trkseg>\n"); seg = o.seg }
            append("<trkpt lat=\"${o.lat}\" lon=\"${o.lon}\">")
            o.ele?.let { append("<ele>${Math.round((it - (geoid ?: 0.0)) * 10) / 10.0}</ele>") }
            append("<time>${Instant.ofEpochMilli(o.t)}</time></trkpt>\n")
        }
        if (seg != Int.MIN_VALUE) append("</trkseg>")
        append("</trk></gpx>\n")
    }

    fun read(x: XmlPullParser): Parsed {
        var name: String? = null
        var type = ""
        val pts = ArrayList<Pt>()
        var seg = -1
        var inPt = false; var inTrk = false
        var lat = 0.0; var lon = 0.0; var ele: Double? = null; var t: Long? = null
        var text = ""
        var ev = x.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    text = ""
                    when (x.name) {
                        "trk" -> inTrk = true
                        "trkseg" -> seg++
                        "trkpt" -> {
                            inPt = true; ele = null; t = null
                            lat = x.getAttributeValue(null, "lat").toDouble()
                            lon = x.getAttributeValue(null, "lon").toDouble()
                        }
                    }
                }
                XmlPullParser.TEXT -> text += x.text
                XmlPullParser.END_TAG -> when (x.name) {
                    "trk" -> inTrk = false
                    "name" -> if (inTrk && !inPt && name == null) name = text.trim()
                    "type" -> if (inTrk && !inPt) type = text.trim()
                    "ele" -> if (inPt) ele = text.trim().toDoubleOrNull()
                    "time" -> if (inPt) t = runCatching { OffsetDateTime.parse(text.trim()).toInstant().toEpochMilli() }.getOrNull()
                    "trkpt" -> {
                        inPt = false
                        val time = t
                        if (time != null && lat in -90.0..90.0 && lon in -180.0..180.0)
                            pts.add(Pt(time, lat, lon, ele, 5.0, null, maxOf(seg, 0)))
                    }
                }
            }
            ev = x.next()
        }
        return Parsed(name, sportOf(type), pts)
    }
}
