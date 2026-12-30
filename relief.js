/* 앱의 Relief.kt를 옮긴 것. 화면이 멈추지 않게 웹 워커에서 고도 타일을 받아 음영과 등고선을 그린다. */
const SIZE = 512, DEM_MAX = 14, N = 256
const cubic = (a, b, c, d, t) => b + .5 * t * (c - a + t * (2 * a - 5 * b + 4 * c - d + t * (3 * (b - c) + d - a)))
const away = (e, step) => Math.abs(e - Math.round(e / step) * step)
/** 원본 자료에는 고도가 -수천 m로 잘못 들어간 가는 줄이 곳곳에 있다. 그 칸과 번진 이웃을 찾아 주변 높이로 메운다. */
function clean(v) {
  const bad = new Uint8Array(N * N), core = []
  for (let i = 0; i < v.length; i++) if (v[i] < -500) { bad[i] = 1; core.push(i) }
  if (!core.length || core.length > N * N / 4) return v      // 깊은 바다
  const near = []
  for (const c of core) for (let j = Math.max(0, (c >> 8) - 2); j <= Math.min(N - 1, (c >> 8) + 2); j++) for (let i = Math.max(0, (c & 255) - 2); i <= Math.min(N - 1, (c & 255) + 2); i++) if (!bad[j * N + i]) { bad[j * N + i] = 2; near.push(j * N + i) }
  for (const c of near) {
    const a = []
    for (let j = Math.max(0, (c >> 8) - 3); j <= Math.min(N - 1, (c >> 8) + 3); j++) for (let i = Math.max(0, (c & 255) - 3); i <= Math.min(N - 1, (c & 255) + 3); i++) if (bad[j * N + i] !== 1) a.push(v[j * N + i])
    a.sort((p, q) => p - q); if (v[c] >= a[a.length >> 1] - 40) bad[c] = 0
  }
  const from = v.slice()
  for (let c = 0; c < v.length; c++) if (bad[c]) {
    let s = 0, w = 0
    for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1], [1, 1], [-1, 1], [1, -1], [-1, -1]]) for (let k = 1; k <= 12; k++) {
      const i = (c & 255) + dx * k, j = (c >> 8) + dy * k; if (i < 0 || j < 0 || i >= N || j >= N) break
      if (!bad[j * N + i]) { s += from[j * N + i] / k; w += 1 / k; break }
    }
    if (w) v[c] = s / w
  }
  return v
}
/** dem: 가운데와 둘레 3×3 고도 타일. 없는 이웃은 null */
function render(z, x, y, dem) {
  const k = 1 << Math.max(0, z - DEM_MAX), tx = Math.floor(x / k), ty = Math.floor(y / k), mid = dem[4]
  const cell = (i, j) => {
    if (i >= 0 && i < N && j >= 0 && j < N) return mid[j * N + i]
    const t = dem[(Math.floor(j / N) + 1) * 3 + Math.floor(i / N) + 1]
    return t ? t[(j + N) % N * N + (i + N) % N] : mid[Math.min(N - 1, Math.max(0, j)) * N + Math.min(N - 1, Math.max(0, i))]
  }
  const s = N / k / SIZE, ox = (x - tx * k) * N / k, oy = (y - ty * k) * N / k, w = SIZE + 2, h = new Float32Array(w * w), c4 = [0, 0, 0, 0]
  for (let j = 0; j < w; j++) for (let i = 0; i < w; i++) {
    const u = ox + (i - .5) * s - .5, v = oy + (j - .5) * s - .5, a = Math.floor(u), b = Math.floor(v), f = u - a
    for (let q = 0; q < 4; q++) c4[q] = cubic(cell(a - 1, b + q - 1), cell(a, b + q - 1), cell(a + 1, b + q - 1), cell(a + 2, b + q - 1), f)
    h[j * w + i] = cubic(c4[0], c4[1], c4[2], c4[3], v - b)
  }
  const lat = Math.atan(Math.sinh(Math.PI * (1 - 2 * (y + .5) / 2 ** z))), m = 40075016.7 * Math.cos(lat) / 2 ** z / SIZE
  const [minor, major] = z >= 15 ? [10, 50] : z === 14 ? [20, 100] : z >= 12 ? [50, 250] : [0, 0]
  const px = new Uint8ClampedArray(SIZE * SIZE * 4), labels = []
  let r, g, b, al
  const over = (R, G, B, a) => { const o = a + al * (1 - a), q = al * (1 - a); r = (R * a + r * q) / o; g = (G * a + g * q) / o; b = (B * a + b * q) / o; al = o }
  for (let j = 0; j < SIZE; j++) for (let i = 0; i < SIZE; i++) {
    const c = (j + 1) * w + i + 1, e = h[c], gx = (h[c + 1] - h[c - 1]) / 2, gy = (h[c + w] - h[c - w]) / 2
    if (e <= .5 && gx === 0 && gy === 0) continue
    const sx = gx / m * 1.4, sy = gy / m * 1.4, light = (.5 * sx + .5 * sy + .7071) / Math.sqrt(1 + sx * sx + sy * sy) - .7071
    if (light < 0) { r = 0x1A; g = 0x2A; b = 0x3A; al = Math.min(.38, -light * .6) } else { r = 255; g = 255; b = 0xF0; al = Math.min(.35, light * .8) }
    if (minor) {
      const grad = Math.hypot(gx, gy)
      if (grad > .02) {
        const big = away(e, major) / grad, small = away(e, minor) / grad
        if (big < 1.7) over(0x6B, 0x34, 0x10, .7 * Math.min(1, 1.7 - big))
        else if (small < 1.1 && minor / grad > 5) over(0x8A, 0x50, 0x24, .42 * Math.min(1, 1.1 - small))
        if (big < .5 && labels.length < 3 && i >= 60 && i <= SIZE - 60 && j >= 60 && j <= SIZE - 60 && major / grad > 34 && !labels.some(l => Math.hypot(l[0] - i, l[1] - j) < 190)) {
          let deg = Math.atan2(gx, -gy) * 180 / Math.PI; if (deg > 90) deg -= 180; else if (deg < -90) deg += 180
          labels.push([i, j, deg, String(Math.round(e / major) * major)])
        }
      }
    }
    const o = (j * SIZE + i) * 4; px[o] = r; px[o + 1] = g; px[o + 2] = b; px[o + 3] = al * 255
  }
  return { px, labels }
}
if (typeof module === 'object') module.exports = { render, clean }
else {
  const cache = new Map(), gone = new Set()
  const load = async (z, x, y) => {
    const n = 2 ** z; if (x < 0 || y < 0 || x >= n || y >= n) return null
    const res = await fetch('https://s3.amazonaws.com/elevation-tiles-prod/terrarium/' + z + '/' + x + '/' + y + '.png'); if (!res.ok) return null
    const im = await createImageBitmap(await res.blob(), { premultiplyAlpha: 'none', colorSpaceConversion: 'none' })
    const c = new OffscreenCanvas(N, N).getContext('2d', { willReadFrequently: true }); c.drawImage(im, 0, 0)
    const d = c.getImageData(0, 0, N, N).data, f = new Float32Array(N * N)
    for (let i = 0; i < f.length; i++) f[i] = d[i * 4] * 256 + d[i * 4 + 1] + d[i * 4 + 2] / 256 - 32768
    return clean(f)
  }
  const dem = (z, x, y) => {
    const k = z + '/' + x + '/' + y; let p = cache.get(k)
    if (p) cache.delete(k); else p = load(z, x, y).catch(() => { cache.delete(k); return null })
    cache.set(k, p); if (cache.size > 80) cache.delete(cache.keys().next().value)
    return p
  }
  onmessage = async ({ data: [id, z, x, y] }) => {
    if (z == null) { gone.add(id); return }
    const Z = Math.min(z, DEM_MAX), k = 1 << (z - Z), tx = Math.floor(x / k), ty = Math.floor(y / k)
    const d = await Promise.all([-1, 0, 1].flatMap(b => [-1, 0, 1].map(a => dem(Z, tx + a, ty + b))))
    await new Promise(f => setTimeout(f))              // 그 사이 화면 밖으로 나간 조각은 그리지 않는다
    if (gone.delete(id)) return
    const o = d[4] && render(z, x, y, d)
    postMessage([id, o && o.px, o && o.labels], o ? [o.px.buffer] : [])
  }
}
