'use strict'
const $ = s => document.querySelector(s)
const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';')
const int = v => v == null ? '–' : Math.round(v).toLocaleString('ko-KR')
const km = m => (m / 1000).toFixed(m < 99950 ? 2 : 1)
const hm = ms => { const m = Math.round(ms / 60000); return m < 60 ? m + '분' : Math.floor(m / 60) + '시간' + (m % 60 ? ' ' + m % 60 + '분' : '') }
const ms = t => { const s = Math.round(t / 1000), p = n => String(n).padStart(2, '0'), h = Math.floor(s / 3600); return (h ? h + ':' + p(Math.floor(s / 60) % 60) : Math.floor(s / 60)) + ':' + p(s % 60) }
const speed = (d, t) => t > 30000 ? (d / t * 3600).toFixed(1) : '–'
const pace = (d, t) => { const v = Math.round(t / d); return d < 50 || t < 5000 || v > 3599 ? '–' : Math.floor(v / 60) + "'" + String(v % 60).padStart(2, '0') + '"' }
const clock = t => new Date(t).toLocaleTimeString('ko-KR', { hour: 'numeric', minute: '2-digit' })

const SPORTS = {
  hike: ['등산', '<path d="M2 20 9 6l4.500 8 2.500-4 6 10z"/>'],
  run: ['달리기', '<circle cx="15" cy="4.500" r="2"/><path d="m6 10 4-3 4 2-2 5 3 3v5M12 14l-3 4H4M14 9l2 3h4"/>'],
  walk: ['걷기', '<circle cx="12" cy="4" r="2"/><path d="m8 13 1-4 3-1 2 3 3 1M12 8l-1 6 3 3 1 5M11 14l-1 4-3 4"/>'],
  bike: ['자전거', '<circle cx="5.500" cy="16.500" r="4"/><circle cx="18.500" cy="16.500" r="4"/><path d="m5.500 16.500 4-8h6l3 8M9.500 8.500l3 8 3-8M8 6h3M14 5h2.500"/>'],
  group: ['그룹운동', '<circle cx="12" cy="6" r="2.500"/><circle cx="4.500" cy="9" r="2"/><circle cx="19.500" cy="9" r="2"/><path d="M7 20v-5c0-3 2-4.500 5-4.500s5 1.500 5 4.500v5M2 19v-3c0-1.500 1-2.500 2.500-2.500M22 19v-3c0-1.500-1-2.500-2.500-2.500"/>'],
}
const GROUPS = { yoga: '요가·필라테스', dance: '줌바·에어로빅', spin: '스피닝', cross: '크로스핏·서킷', etc: '그 밖의 운동' }
const kind = s => { const k = s.split(':')[0]; return SPORTS[k] ? k : 'walk' }
const sportName = s => GROUPS[s.split(':')[1]] || SPORTS[kind(s)][0]
const icon = s => '<svg viewBox="0 0 24 24" aria-hidden="true">' + SPORTS[kind(s)][1] + '</svg>'

/* ── 파일 열기 ── */
let zip = null, all = [], cur = null, opening = 0
const urls = new Map()
const photo = f => { if (!urls.has(f)) urls.set(f, zip.blob('photos/' + f, 'image/jpeg').then(b => b && URL.createObjectURL(b)).catch(() => null)); return urls.get(f) }
const fill = root => root.querySelectorAll('img[data-f]').forEach(async i => { const u = await photo(i.dataset.f); if (u) i.src = u; else i.alt = '사진을 열 수 없어요' })
async function open(file) {
  const turn = ++opening, err = $('#err'); err.textContent = '여는 중이에요…'
  const fail = t => { if (turn !== opening) return; show(false); err.textContent = t }
  try {
    const z = await openZip(file), names = z.names.filter(n => /^tracks\/.+\.json$/.test(n)), got = []; let bad = 0
    if (!names.length) return fail(z.names.includes('AndroidManifest.xml') ? '이 파일은 앱 설치 파일이에요. 앱에서 내보낸 백업 파일을 골라 주세요.' : '이 zip 파일에는 운동 기록이 없어요. 앱에서 내보낸 백업 파일인지 확인해 주세요.')
    for (const n of names) {
      try {
        const j = JSON.parse(await (await z.blob(n)).text()), s = JSON.parse(j.summary || '{}')
        got.push({ entry: n, sport: String(j.sport), name: String(j.name || '이름 없는 운동'), note: String(j.note || ''), started: +j.started, ended: +j.ended, ms: +j.activeMs || 0,
          stats: { dist: 0, movingMs: 0, up: 0, down: 0, splits: [], ...s }, mini: (s.mini || []).map(p => [p[0], p[1], p[5]]), photos: (j.photos || []).filter(p => z.has('photos/' + p.file)) })
      } catch (e) { console.warn(n, e); bad++ }
    }
    if (turn !== opening) return
    if (!got.length) return fail('기록을 읽지 못했어요. 백업을 다시 저장해서 열어 보세요.')
    urls.forEach(p => p.then(u => u && URL.revokeObjectURL(u))); urls.clear()
    zip = z; all = got.sort((a, b) => b.started - a.started); cur = null; err.textContent = ''
    const years = [...new Set(all.map(h => new Date(h.started).getFullYear()))]
    $('#year').innerHTML = '<option value="">모든 해</option>' + years.map(y => '<option>' + y + '</option>').join('')
    $('#sport').innerHTML = '<option value="">모든 종목</option>' + Object.keys(SPORTS).filter(k => all.some(h => kind(h.sport) === k)).map(k => '<option value="' + k + '">' + SPORTS[k][0] + '</option>').join('')
    $('#q').value = ''; show(true); overview()
    if (bad) alert('기록 ' + bad + '개는 읽지 못해 빼고 열었어요.')
  } catch (e) { console.warn(e); fail(/\.zip$/i.test(file.name) ? '파일이 손상됐거나 다 옮겨지지 않았어요. 휴대폰에서 다시 옮겨 보세요.' : '운동수첩 백업(zip) 파일을 골라 주세요.') }
}
function show(on) { $('#start').hidden = on; $('#app').hidden = !on }

/* ── 지도 ── */
const OSM = '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
const LAYERS = { relief: '지형도', osm: '일반 지도', topo: 'OpenTopoMap' }
let map = null, tiles = [], ink = null, layer = 'relief', workers = null, job = 0
try { layer = LAYERS[localStorage.map] ? localStorage.map : layer } catch (e) {}
const Relief = L.GridLayer.extend({
  createTile(c, done) {
    const el = L.DomUtil.create('canvas', 'leaflet-tile'), id = ++job, z = Math.max(0, c.z - 14), w = workers[(Math.floor(c.x / 2 ** z) + Math.floor(c.y / 2 ** z)) % workers.length]
    el.width = el.height = 512; el.job = [id, w]
    w.wait.set(id, (px, labels) => {
      if (!px) return done(null, el)
      const g = el.getContext('2d'); g.putImageData(new ImageData(px, 512, 512), 0, 0)
      g.font = '700 21px system-ui,sans-serif'; g.textAlign = 'center'; g.textBaseline = 'middle'; g.lineJoin = 'round'
      for (const [x, y, deg, t] of labels) { g.save(); g.translate(x, y); g.rotate(deg * Math.PI / 180); g.strokeStyle = 'rgba(255,255,255,.9)'; g.lineWidth = 5; g.strokeText(t, 0, 0); g.fillStyle = '#5A2A0C'; g.fillText(t, 0, 0); g.restore() }
      done(null, el)
    })
    w.postMessage([id, c.z, c.x, c.y]); return el
  },
})
function reliefLayer() {
  if (!workers) workers = [0, 1].map(() => { const w = new Worker('relief.js'); w.wait = new Map(); w.onmessage = ({ data: [id, px, l] }) => { const f = w.wait.get(id); w.wait.delete(id); if (f) f(px, l) }; return w })
  const g = new Relief({ maxZoom: 19, maxNativeZoom: 17, minZoom: 8, zIndex: 2, attribution: '고도 <a href="https://github.com/tilezen/joerd/blob/master/docs/attribution.md">Mapzen, SRTM</a>' })
  return g.on('tileunload', e => { const [id, w] = e.tile.job; if (w.wait.delete(id)) w.postMessage([id]) })
}
function base() {
  tiles.forEach(t => t.remove())
  tiles = [layer === 'topo' ? L.tileLayer('https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png', { maxZoom: 19, maxNativeZoom: 17, attribution: OSM + ', SRTM · © <a href="https://opentopomap.org">OpenTopoMap</a> (CC-BY-SA)' }) : L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: OSM })]
  if (layer === 'relief') tiles.push(reliefLayer())
  tiles.forEach(t => t.addTo(map))
  $('#layers').innerHTML = Object.keys(LAYERS).map(k => '<button role="radio" data-l="' + k + '" aria-checked="' + (k === layer) + '">' + LAYERS[k] + '</button>').join('')
}
$('#layers').onclick = e => { const k = e.target.dataset.l; if (!k || k === layer) return; layer = k; try { localStorage.map = k } catch (e) {} base(); $('#layers [aria-checked=true]').focus() }
function ready() {
  if (!map) { map = L.map('map', { preferCanvas: true }).setView([36.5, 127.8], 7); map.attributionControl.setPrefix(false); ink = L.layerGroup().addTo(map); base(); new ResizeObserver(() => map.invalidateSize({ animate: false })).observe($('#map')) }
  map.invalidateSize({ animate: false }); ink.clearLayers()
}
const RAMP = [[246, 178, 124], [238, 122, 58], [206, 70, 19], [138, 36, 8]]
const color = f => { const x = Math.min(.999, Math.max(0, f)) * 3, i = Math.floor(x); return 'rgb(' + RAMP[i].map((v, j) => Math.round(v + (RAMP[i + 1][j] - v) * (x - i))).join() + ')' }
const range = s => { let a = Infinity, b = -Infinity; s.forEach(p => { if (p[2] != null) { a = Math.min(a, p[2]); b = Math.max(b, p[2]) } }); return a <= b ? [a, b] : [0, 0] }
const cut = (s, k) => { const o = []; s.forEach((p, i) => { if (!i || p[k] !== s[i - 1][k]) o.push([]); o[o.length - 1].push(p) }); return o }
const xy = p => [p[0], p[1]]
function drawTrack(s) {
  const [lo, hi] = range(s), bin = p => p[2] == null ? 0 : Math.round((p[2] - lo) / Math.max(20, hi - lo) * 14), segs = cut(s, 5)
  L.polyline(segs.map(g => g.map(xy)), { color: '#fff', weight: 9, opacity: .9, interactive: false }).addTo(ink)
  segs.forEach(g => { let run = [g[0]]; for (let i = 1; i < g.length; i++) { run.push(g[i]); if (i === g.length - 1 || bin(g[i]) !== bin(run[0])) { L.polyline(run.map(xy), { color: color(bin(run[0]) / 14), weight: 5, interactive: false }).addTo(ink); run = [g[i]] } } })
}

/* ── 목록과 전체 보기 ── */
const picked = () => { const y = $('#year').value, k = $('#sport').value, q = $('#q').value.trim().toLowerCase(); return all.filter(h => (!y || new Date(h.started).getFullYear() === +y) && (!k || kind(h.sport) === k) && (!q || (h.name + ' ' + h.note).toLowerCase().includes(q))) }
function line(h) {
  const s = h.stats, k = kind(h.sport)
  return (k === 'group' ? [hm(h.ms)] : [km(s.dist) + 'km', hm(h.ms), k === 'hike' && s.max != null ? '최고 ' + int(s.max) + 'm' : k === 'run' ? pace(s.dist, s.movingMs) + '/km' : speed(s.dist, s.movingMs) + 'km/h']).concat(h.photos.length ? '사진 ' + h.photos.length + '장' : []).join(' · ')
}
function side() {
  const a = picked(), sum = f => a.reduce((x, h) => x + (f(h) || 0), 0), cell = (v, t) => '<div><b>' + v + '</b><span>' + t + '</span></div>'
  $('#total').innerHTML = cell(a.length + '번', '운동') + cell((sum(h => h.stats.dist) / 1000).toFixed(1) + 'km', '거리') + cell((sum(h => h.ms) / 36e5).toFixed(1) + '시간', '시간') + cell(int(sum(h => h.stats.up)) + 'm', '오른 높이')
  $('#list').innerHTML = a.map(h => '<button data-i="' + all.indexOf(h) + '" aria-current="' + (h === cur) + '">' + icon(h.sport) + '<strong>' + esc(h.name) + '</strong><time>' + new Date(h.started).toLocaleDateString('ko-KR', $('#year').value ? { month: 'numeric', day: 'numeric' } : { year: '2-digit', month: 'numeric', day: 'numeric' }) + '</time><span>' + line(h) + '</span></button>').join('') || '<p>조건에 맞는 기록이 없어요.</p>'
}
function overview() {
  cur = null; side(); $('#info').hidden = true; $('#app').classList.remove('solo'); ready()
  const a = picked().filter(h => h.mini.length > 1), box = L.latLngBounds([])
  a.slice().reverse().forEach(h => {
    const g = cut(h.mini, 2).map(s => s.map(xy)); g.forEach(s => box.extend(s))
    L.polyline(g, { color: '#fff', weight: 6, opacity: .8, interactive: false }).addTo(ink)
    const l = L.polyline(g, { color: '#D8430F', weight: 3.5 }).addTo(ink)
    L.polyline(g, { weight: 18, opacity: 0 }).addTo(ink).bindTooltip(esc(h.name) + ' · ' + new Date(h.started).toLocaleDateString('ko-KR'), { sticky: true }).on('click', () => detail(h)).on('mouseover', () => l.setStyle({ color: '#1668C9', weight: 5 })).on('mouseout', () => l.setStyle({ color: '#D8430F', weight: 3.5 }))
  })
  $('#nomap').hidden = a.length > 0; $('#nomap').textContent = '지도에 표시할 경로가 없어요.'
  if (a.length) map.fitBounds(box, { padding: [40, 40], maxZoom: 14, animate: false })
  months()
}
function months() {
  const a = picked(), y = +$('#year').value || (a[0] ? new Date(a[0].started) : new Date()).getFullYear(), v = Array(12).fill(0), n = Array(12).fill(0)
  a.forEach(h => { const d = new Date(h.started); if (d.getFullYear() === y) { v[d.getMonth()] += h.ms / 36e5; n[d.getMonth()]++ } })
  const W = Math.max(360, $('#under').clientWidth - 40), top = Math.max(...v, 1), w = W / 12, bw = Math.min(44, w * .6)
  $('#under').innerHTML = '<h2>' + y + '년 월별 운동 시간</h2><svg viewBox="0 0 ' + W + ' 132" height="132" role="img" aria-label="' + v.map((x, i) => i + 1 + '월 ' + x.toFixed(1) + '시간').join(', ') + '"><path d="M0 110H' + W + '" stroke="var(--line)" stroke-width="1"/>' +
    v.map((x, i) => { const h = x / top * 86, X = i * w + w / 2, r = Math.min(4, h); return '<g><title>' + (i + 1) + '월 · ' + n[i] + '번 · ' + x.toFixed(1) + '시간</title><rect x="' + i * w + '" width="' + w + '" height="132" fill="transparent" stroke="none"/>' + (x ? '<path stroke="none" fill="var(--pine)" d="M' + (X - bw / 2) + ' 110v' + (r - h) + 'q0 ' + -r + ' ' + r + ' ' + -r + 'h' + (bw - 2 * r) + 'q' + r + ' 0 ' + r + ' ' + r + 'V110z"/><text x="' + X + '" y="' + (104 - h) + '" text-anchor="middle">' + x.toFixed(1) + '</text>' : '') + '<text x="' + X + '" y="127" text-anchor="middle">' + (i + 1) + '월</text></g>' }).join('') + '</svg>'
}

/* ── 상세 ── */
async function detail(h) {
  cur = h; side()
  let d
  try { const j = JSON.parse(await (await zip.blob(h.entry)).text()); d = (j.pts || []).length ? analyze(j.pts, h.sport, j.geoid, 3000) : { stats: h.stats, series: [] } } catch (e) { console.warn(e); d = { stats: h.stats, series: [] } }
  if (cur !== h) return
  const s = d.stats, k = kind(h.sport), solo = d.series.length < 2, per = k === 'bike' ? 5 : 1, rows = []
  s.splits.forEach((x, i) => { if (i % per === 0) rows.push([0, 0, 0, 0]); const q = rows[rows.length - 1]; q[0] += x[0]; q[1] += x[1]; q[2] += x[2]; q[3]++ })
  if (rows.length && rows[rows.length - 1][3] < per) rows.pop()
  const slow = Math.max(...rows.map(r => r[0]), 1), sp = ['이동 속도', speed(s.dist, s.movingMs) + ' km/h'], pc = ['평균 페이스', pace(s.dist, s.movingMs) + ' /km']
  const cells = k === 'group' ? [['운동 시간', hm(h.ms)]] : solo ? [['거리', km(s.dist) + ' km'], ['운동 시간', hm(h.ms)], k === 'run' ? pc : sp]
    : [['거리', km(s.dist) + ' km'], ['기록 시간', hm(h.ms)], ['이동 시간', hm(s.movingMs)], ['쉰 시간', hm(Math.max(0, h.ms - s.movingMs))], ...(k === 'run' ? [pc, ['가장 빠른 1km', s.splits.length ? pace(1000, Math.min(...s.splits.map(x => x[0]))) : '–']] : k === 'bike' ? [sp, ['최고 속도', s.top.toFixed(1) + ' km/h']] : [sp, pc]), ['오르막', int(s.up) + ' m'], ['내리막', int(s.down) + ' m'], ['최고 고도', int(s.max) + ' m'], ['최저 고도', int(s.min) + ' m']]
  const date = new Date(h.started).toLocaleDateString('ko-KR', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'short' })
  $('#info').innerHTML = '<div class="top"><button class="link" id="back">전체 보기</button></div><h1>' + esc(h.name) + '</h1><p class="muted">' + sportName(h.sport) + ' · ' + date + '<br>' + clock(h.started) + '–' + clock(h.ended) + '</p><dl>' + cells.map(c => '<div><dt>' + c[0] + '</dt><dd>' + c[1] + '</dd></div>').join('') + '</dl>' +
    (h.note ? '<h2>메모</h2><p class="note">' + esc(h.note) + '</p>' : '') +
    (h.photos.length ? '<h2>사진 ' + h.photos.length + '장</h2><div class="pics">' + h.photos.map((p, i) => '<button data-p="' + i + '" aria-label="' + esc(p.caption || '사진 ' + (i + 1)) + '"><img alt="" data-f="' + esc(p.file) + '"></button>').join('') + '</div>' : '') +
    (rows.length ? '<h2>' + per + 'km마다</h2><table><tr><th>구간</th><th>시간</th><th class="tc"></th><th>오르막</th><th>내리막</th></tr>' + rows.map((r, i) => '<tr><td>' + (i + 1) * per + 'km</td><td>' + ms(r[0]) + '</td><td class="tc"><i style="width:' + r[0] / slow * 100 + '%"></i></td><td>' + int(r[1]) + 'm</td><td>' + int(r[2]) + 'm</td></tr>').join('') + '</table>' : '')
  $('#info').hidden = false; $('#info').scrollTop = 0; $('#app').classList.toggle('solo', solo)
  $('#back').onclick = overview; $('#info').querySelectorAll('[data-p]').forEach(b => { b.onclick = () => viewer(+b.dataset.p) }); fill($('#info'))
  if (solo) return
  $('#nomap').hidden = true; ready(); profile(d.series); map.invalidateSize({ animate: false })
  map.fitBounds(L.latLngBounds(d.series.map(xy)), { padding: [44, 44], animate: false }); drawTrack(d.series)
  const end = (p, a, b, t) => L.circleMarker(xy(p), { radius: 7, color: a, weight: 3, fillColor: b, fillOpacity: 1 }).bindTooltip(t).addTo(ink)
  end(d.series[d.series.length - 1], '#fff', '#17231D', '도착'); end(d.series[0], '#17231D', '#fff', '출발')
  h.photos.forEach((p, i) => { if (p.lat == null) return; const el = document.createElement('img'); el.className = 'pin'; el.alt = p.caption || '사진 ' + (i + 1); photo(p.file).then(u => { if (u) el.src = u }); L.marker([p.lat, p.lon], { icon: L.divIcon({ className: '', iconSize: [44, 44], html: el }) }).on('click', () => viewer(i)).addTo(ink) })
}
let redraw = null
function profile(series) {
  const s = series.filter(p => p[2] != null), box = $('#under')
  if (s.length < 2) { box.innerHTML = '<h2>고도 정보가 없어요</h2>'; redraw = null; return }
  redraw = () => profile(series)
  const W = Math.max(360, box.clientWidth - 40), H = 170, l = 46, b = 22, top = 10, [lo, hi] = range(s), D = s[s.length - 1][3] || 1
  const nice = (span, n) => { const r = span / n, p = 10 ** Math.floor(Math.log10(r)); return [1, 2, 5, 10].map(k => k * p).find(k => k >= r) }
  const sy = nice(Math.max(40, hi - lo), 3), y0 = Math.floor(lo / sy) * sy, y1 = Math.max(y0 + sy * 2, Math.ceil(hi / sy) * sy), X = d => l + d / D * (W - l - 10), Y = e => H - b - (e - y0) / (y1 - y0) * (H - b - top)
  let g = ''
  for (let v = y0; v <= y1; v += sy) g += '<path d="M' + l + ' ' + Y(v) + 'H' + (W - 10) + '" stroke="var(--line)" stroke-width="1"/><text x="' + (l - 8) + '" y="' + (Y(v) + 4) + '" text-anchor="end">' + int(v) + '</text>'
  const sx = nice(D / 1000, 10)
  for (let i = 0; i * sx * 1000 <= D; i++) g += '<text x="' + X(i * sx * 1000) + '" y="' + (H - 4) + '" text-anchor="middle">' + +(i * sx).toFixed(2) + (i ? '' : 'km') + '</text>'
  const pts = s.map(p => X(p[3]).toFixed(1) + ' ' + Y(p[2]).toFixed(1)).join('L'), m = s.reduce((a, p) => p[2] > a[2] ? p : a), idle = '최고 ' + int(m[2]) + 'm · 출발 후 ' + km(m[3]) + 'km 지점'
  box.innerHTML = '<h2 id="read">' + idle + '</h2><svg id="prof" viewBox="0 0 ' + W + ' ' + H + '" height="' + H + '" role="img" aria-label="거리별 고도 그래프. ' + idle + '"><defs><linearGradient id="pg" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="' + Y(lo) + '" y2="' + Y(Math.max(hi, lo + 20)) + '">' + RAMP.map((c, i) => '<stop offset="' + i / 3 + '" stop-color="rgb(' + c + ')"/>').join('') + '</linearGradient></defs>' + g +
    '<path stroke="none" fill="url(#pg)" d="M' + X(s[0][3]) + ' ' + (H - b) + 'L' + pts + 'L' + X(D) + ' ' + (H - b) + 'z"/><path stroke="var(--ink)" stroke-width="2" d="M' + pts + '"/><g id="cur" visibility="hidden"><path id="cl" stroke="var(--ink)" stroke-width="1"/><circle id="cc" r="5" fill="var(--ink)" stroke="var(--card)" stroke-width="2"/></g></svg>'
  const el = $('#prof'); let dot = null
  el.onpointermove = el.onpointerdown = e => {
    const r = el.getBoundingClientRect(), d = ((e.clientX - r.left) / r.width * W - l) / (W - l - 10) * D
    let a = 0, z = s.length - 1; while (a < z) { const q = (a + z) >> 1; if (s[q][3] < d) a = q + 1; else z = q }
    const p = s[a]; $('#cur').setAttribute('visibility', 'visible'); $('#cl').setAttribute('d', 'M' + X(p[3]) + ' ' + top + 'V' + (H - b)); $('#cc').setAttribute('cx', X(p[3])); $('#cc').setAttribute('cy', Y(p[2]))
    $('#read').textContent = km(p[3]) + 'km · 고도 ' + int(p[2]) + 'm · ' + clock(p[4])
    if (!dot) dot = L.circleMarker(xy(p), { radius: 8, color: '#fff', weight: 3, fillColor: '#1668C9', fillOpacity: 1, interactive: false }).addTo(ink)
    dot.setLatLng(xy(p))
  }
  el.onpointerleave = () => { $('#cur').setAttribute('visibility', 'hidden'); $('#read').textContent = idle; if (dot) { dot.remove(); dot = null } }
}

/* ── 사진 크게 보기 ── */
let step = null, from = null
function viewer(i) {
  const h = cur, a = h.photos, v = $('#viewer'), p = a[i]; if (v.hidden) from = document.activeElement
  v.innerHTML = '<div class="top"><span>' + (i + 1) + ' / ' + a.length + '</span><button id="vx">닫기</button></div><img alt="' + esc(p.caption || '사진 ' + (i + 1)) + '" data-f="' + esc(p.file) + '"><footer><button id="vp"' + (i ? '' : ' disabled') + '>이전</button><span>' + [esc(p.caption), clock(p.t), p.ele == null ? '' : '고도 ' + int(p.ele) + 'm'].filter(Boolean).join(' · ') + '</span><button id="vn"' + (i < a.length - 1 ? '' : ' disabled') + '>다음</button></footer>'
  v.hidden = false; fill(v); step = n => { if (a[i + n]) viewer(i + n) }
  $('#vx').onclick = shut; $('#vp').onclick = () => step(-1); $('#vn').onclick = () => step(1); $('#vx').focus()
}
function shut() { $('#viewer').hidden = true; $('#viewer').innerHTML = ''; step = null; if (from) from.focus() }
addEventListener('keydown', e => {
  if (!step) return
  if (e.key === 'Escape') shut(); else if (e.key === 'ArrowLeft') step(-1); else if (e.key === 'ArrowRight') step(1)
  else if (e.key === 'Tab') { const b = [...$('#viewer').querySelectorAll('button:not(:disabled)')], i = b.indexOf(document.activeElement); e.preventDefault(); b[(i + (e.shiftKey ? b.length - 1 : 1)) % b.length].focus() }
})

/* ── 연결 ── */
$('#pick').onclick = $('#again').onclick = () => $('#file').click()
$('#file').onchange = e => { const f = e.target.files[0]; e.target.value = ''; if (f) open(f) }
$('#list').onclick = e => { const b = e.target.closest('[data-i]'); if (b) { const i = b.dataset.i; detail(all[i]).then(() => { const n = $('#list [data-i="' + i + '"]'); if (n) n.focus({ preventScroll: true }) }) } }
$('#year').onchange = $('#sport').onchange = $('#q').oninput = overview
let depth = 0
addEventListener('dragenter', e => { e.preventDefault(); depth++; $('#drop').hidden = false })
addEventListener('dragleave', () => { if (--depth <= 0) { depth = 0; $('#drop').hidden = true } })
addEventListener('dragover', e => e.preventDefault())
addEventListener('drop', e => { e.preventDefault(); depth = 0; $('#drop').hidden = true; const f = e.dataTransfer.files[0]; if (f) open(f) })
let wait = 0
addEventListener('resize', () => { clearTimeout(wait); wait = setTimeout(() => { if (!$('#app').hidden) cur ? redraw && !$('#app').classList.contains('solo') && redraw() : months() }, 150) })
