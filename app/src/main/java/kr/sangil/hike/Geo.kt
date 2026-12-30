package kr.sangil.hike

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.*

object Geo {
    /** GRS80 횡메르카토르(EPSG:5179, UTM-K). 국가지점번호의 바탕 좌표계. */
    fun utmk(lat: Double, lon: Double): Pair<Double, Double> {
        val a = 6378137.0; val f = 1 / 298.257222101; val k0 = 0.9996
        val e2 = f * (2 - f); val ep = e2 / (1 - e2)
        fun arc(p: Double) = a * ((1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2.pow(3) / 256) * p -
            (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2.pow(3) / 1024) * sin(2 * p) +
            (15 * e2 * e2 / 256 + 45 * e2.pow(3) / 1024) * sin(4 * p) - 35 * e2.pow(3) / 3072 * sin(6 * p))
        val p = Math.toRadians(lat)
        val n = a / sqrt(1 - e2 * sin(p).pow(2)); val t = tan(p).pow(2); val c = ep * cos(p).pow(2)
        val q = Math.toRadians(lon - 127.5) * cos(p)
        val x = k0 * n * (q + (1 - t + c) * q.pow(3) / 6 + (5 - 18 * t + t * t + 72 * c - 58 * ep) * q.pow(5) / 120)
        val y = k0 * (arc(p) - arc(Math.toRadians(38.0)) + n * tan(p) * (q * q / 2 + (5 - t + 9 * c + 4 * c * c) * q.pow(4) / 24 +
            (61 - 58 * t + t * t + 600 * c - 330 * ep) * q.pow(6) / 720))
        return x + 1_000_000 to y + 2_000_000
    }

    /** 국가지점번호(10m 격자). 119 신고 때 쓰는 "다사 5390 5204" 형식. 우리나라 밖이면 null. */
    fun pointNumber(lat: Double, lon: Double): String? {
        if (lat !in 32.0..39.0 || lon !in 124.0..132.5) return null
        val (x, y) = utmk(lat, lon)
        val i = floor((x - 700_000) / 100_000).toInt(); val j = floor((y - 1_300_000) / 100_000).toInt()
        val h = "가나다라마바사아"
        if (i !in 0..6 || j !in 0..7) return null
        return "%c%c %04d %04d".format(h[i], h[j], (x.toLong() % 100_000) / 10, (y.toLong() % 100_000) / 10)
    }

    /** 그날의 일몰 시각(UTC 밀리초). day는 그 지역 경도 기준 날짜. */
    fun sunset(now: Long, lat: Double, lon: Double): Long? {
        val local = Instant.ofEpochMilli(now + (lon / 15 * 3600_000).toLong()).atZone(ZoneOffset.UTC).toLocalDate()
        val midnight = local.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        var min = 18 * 60 - lon * 4
        repeat(3) {
            val g = 2 * PI / 365.2422 * (local.dayOfYear - 1 + (min / 60 - 12) / 24)
            val eq = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
            val dec = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) - 0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
            val p = Math.toRadians(lat)
            val h = cos(Math.toRadians(90.833)) / (cos(p) * cos(dec)) - tan(p) * tan(dec)
            if (abs(h) > 1) return null
            min = 720 - 4 * lon - eq + 4 * Math.toDegrees(acos(h))
        }
        return midnight + (min * 60_000).toLong()
    }
}
