/* 앱의 Engine.kt를 그대로 옮긴 것. 한쪽을 고치면 다른 쪽도 고치고 시험(tools/pc_check.js)을 돌린다. */
const r1 = v => Math.round(v * 10) / 10, r6 = v => Math.round(v * 1e6) / 1e6
function meters(aLat, aLon, bLat, bLon) {
  const p = Math.PI / 180
  const h = Math.sin((bLat - aLat) * p / 2) ** 2 + Math.cos(aLat * p) * Math.cos(bLat * p) * Math.sin((bLon - aLon) * p / 2) ** 2
  return 2 * 6371008.8 * Math.asin(Math.min(1, Math.sqrt(h)))
}
class Climb {
  constructor(tau, step) { this.tau = tau; this.step = step; this.v = this.up = this.down = this.ref = this.t = 0; this.lo = Infinity; this.hi = -Infinity; this.ready = false }
  get span() { return this.hi > this.lo ? this.hi - this.lo : 0 }
  add(x, at) {
    if (!this.ready) { this.v = x; this.ref = x; this.ready = true }
    else this.v += (1 - Math.exp(-Math.max(0, at - this.t) / 1000 / this.tau)) * (x - this.v)
    this.t = at; this.lo = Math.min(this.lo, this.v); this.hi = Math.max(this.hi, this.v)
    const d = this.v - this.ref
    if (d >= this.step) { this.up += d; this.ref = this.v } else if (-d >= this.step) { this.down -= d; this.ref = this.v }
  }
}
/** pts: 백업 파일의 [시각, 위도, 경도, 고도, 오차, 기압, 구간] 배열 */
function analyze(pts, sport, geoid, limit) {
  const maxSpeed = sport === 'bike' ? 30 : 15, rest = { bike: 1.2, run: .8, walk: .5 }[sport] || .3
  const gps = new Climb(25, 8), air = new Climb(5, 3), out = [], splits = []
  let dist = 0, movingMs = 0, activeMs = 0, up = 0, down = 0, ele = null, max = null, min = null, maxIndex = -1, top = 0, topFrom = 0
  let hasBaro = false, bad = false, offset = 0, offsetN = 0, offsetT = 0, last = null, anchor = null, sMs = 0, sUp = 0, sDown = 0
  for (const [t, lat, lon, alt, acc, hpa, seg] of pts) {
    const fresh = !last || last.seg !== seg, p = { t, lat, lon, seg }
    if (!fresh) activeMs += Math.max(0, t - last.t)
    if (fresh) { gps.ready = false; air.ready = false }
    // 고도
    if (alt != null) gps.add(alt, t)
    const baro = hpa == null ? null : 44330 * (1 - Math.pow(hpa / 1013.25, .190263))
    if (baro != null) {
      hasBaro = true; air.add(baro, t)
      if (alt != null) {
        const gap = offsetN ? (t - offsetT) / 1000 : 0
        offsetN++; offsetT = t
        offset += Math.max(1 / offsetN, 1 - Math.exp(-gap / 900)) * (alt - baro - offset)
      }
    }
    if (hasBaro && gps.span > 60 && air.span < gps.span * .5) bad = true
    const useAir = hasBaro && !bad
    up = useAir ? air.up : gps.up; down = useAir ? air.down : gps.down
    ele = useAir && baro != null && offsetN > 0 ? air.v + offset : gps.ready ? gps.v : ele
    // 거리
    if (fresh) anchor = p
    else {
      const d = meters(anchor.lat, anchor.lon, lat, lon), dt = t - anchor.t
      if (d >= Math.max(5, Math.min(acc, 25) * .6) && dt > 0) {
        anchor = p
        if (d / (dt / 1000) <= maxSpeed) {
          dist += d; movingMs += Math.min(dt, Math.trunc(d / rest * 1000))
          while (dist >= (splits.length + 1) * 1000) { splits.push([activeMs - sMs, r1(up - sUp), r1(down - sDown)]); sMs = activeMs; sUp = up; sDown = down }
        }
      }
    }
    last = p; out.push([lat, lon, ele, dist, t, seg])
    if (fresh) topFrom = out.length - 1
    while (topFrom + 1 < out.length && t - out[topFrom + 1][4] >= 10000) topFrom++
    const span = t - out[topFrom][4]
    if (span >= 10000) top = Math.max(top, (dist - out[topFrom][3]) / span * 1000)
    if (ele != null) { if (max == null || ele > max) { max = ele; maxIndex = out.length - 1 } if (min == null || ele < min) min = ele }
  }
  // 보정값이 없으면 앱처럼 한국 평균(25m)으로 추정한다.
  const f = out[0], g = geoid != null ? geoid : f && f[0] >= 33 && f[0] <= 39 && f[1] >= 124.5 && f[1] <= 131 ? 25 : 0
  const e = v => v == null ? null : r1(v - g), step = Math.max(1, Math.ceil(out.length / limit))
  const series = out.filter((o, i) => i === 0 || i === out.length - 1 || i === maxIndex || o[5] !== out[i - 1][5] || o[5] !== out[i + 1][5] || i % step === 0)
    .map(o => [r6(o[0]), r6(o[1]), e(o[2]), r1(o[3]), o[4], o[5]])
  return { stats: { dist: r1(dist), movingMs, top: r1(top * 3.6), up: r1(up), down: r1(down), ele: e(ele), max: e(max), min: e(min), baro: hasBaro && !bad, msl: geoid != null, splits }, series }
}
if (typeof module === 'object') module.exports = { analyze }
