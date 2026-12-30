'use strict'
const $ = s => document.querySelector(s), N = window.Native
const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';')
const km = m => (m / 1000).toFixed(m < 99950 ? 2 : 1)
const int = v => v == null ? '–' : Math.round(v).toLocaleString('ko-KR')
const hms = ms => { const s = Math.max(0, Math.floor(ms / 1000)), p = n => String(n).padStart(2, '0'); return Math.floor(s / 3600) + ':' + p(Math.floor(s / 60) % 60) + ':' + p(s % 60) }
const hm = ms => { const m = Math.round(ms / 60000); return m < 60 ? m + '분' : Math.floor(m / 60) + '시간 ' + (m % 60 ? m % 60 + '분' : '') }
const speed = (d, ms) => ms > 30000 ? (d / ms * 3600).toFixed(1) : '–'
const clock = t => new Date(t).toLocaleTimeString('ko-KR', { hour: 'numeric', minute: '2-digit' })
const day = t => new Date(t).toLocaleDateString('ko-KR', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'short' })
const store = { get: (k, d) => { const v = localStorage.getItem(k); return v == null ? d : v }, set: (k, v) => localStorage.setItem(k, v) }
const BACK = '<svg viewBox="0 0 24 24"><path d="M15 4 7 12l8 8"/></svg>'

/* ── 종목 ── */
const pace = (d, ms) => { if (d < 50 || ms < 5000) return '–'; const v = Math.round(ms / d); return v > 3599 ? '–' : Math.floor(v / 60) + "'" + String(v % 60).padStart(2, '0') + '"' }
const M = '<small>m</small>'
const SPORTS = {
  hike: { name: '등산', icon: '<path d="M2 20 9 6l4.500 8 2.500-4 6 10z"/>' },
  run: { name: '달리기', icon: '<circle cx="15" cy="4.500" r="2"/><path d="m6 10 4-3 4 2-2 5 3 3v5M12 14l-3 4H4M14 9l2 3h4"/>' },
  walk: { name: '걷기', icon: '<circle cx="12" cy="4" r="2"/><path d="m8 13 1-4 3-1 2 3 3 1M12 8l-1 6 3 3 1 5M11 14l-1 4-3 4"/>' },
  bike: { name: '자전거', icon: '<circle cx="5.500" cy="16.500" r="4"/><circle cx="18.500" cy="16.500" r="4"/><path d="m5.500 16.500 4-8h6l3 8M9.500 8.500l3 8 3-8M8 6h3M14 5h2.500"/>' },
  group: { name: '그룹운동', icon: '<circle cx="12" cy="6" r="2.500"/><circle cx="4.500" cy="9" r="2"/><circle cx="19.500" cy="9" r="2"/><path d="M7 20v-5c0-3 2-4.500 5-4.500s5 1.500 5 4.500v5M2 19v-3c0-1.500 1-2.500 2.500-2.500M22 19v-3c0-1.500-1-2.500-2.500-2.500"/>' },
}
/* 그룹운동 종류와 운동 강도(MET) */
const GROUPS = { yoga: ['요가·필라테스', 3], dance: ['줌바·에어로빅', 7], spin: ['스피닝', 8.5], cross: ['크로스핏·서킷', 8], etc: ['그 밖의 운동', 5] }
const kind = s => s.split(':')[0], isGroup = s => kind(s) === 'group'
const sportName = s => isGroup(s) ? GROUPS[s.split(':')[1]][0] : SPORTS[s].name
const icon = s => '<svg viewBox="0 0 24 24" aria-hidden="true">' + SPORTS[kind(s)].icon + '</svg>'
function kcal(sport, s, elapsed) {
  const w = +store.get('weight', 0), min = s.movingMs / 60000; if (!w) return null
  if (isGroup(sport)) return GROUPS[sport.split(':')[1]][1] * w * elapsed / 36e5
  if (sport === 'bike') { const v = min > .5 ? s.dist / min * .06 : 0; return (v < 16 ? 4 : v < 19 ? 6.8 : v < 22.5 ? 8 : v < 25.7 ? 10 : 12) * w * min / 60 }
  const ml = sport === 'run' ? .2 * s.dist + .9 * s.up : .1 * s.dist + 1.8 * s.up   // ACSM 달리기·걷기 공식
  return (ml + 3.5 * min) * w / 200
}

/* ── 지도 ── */
const LAYERS = {
  relief: { name: '지형도', max: 19, by: '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> · 고도 <a href="https://github.com/tilezen/joerd/blob/master/docs/attribution.md">Mapzen, SRTM</a>' },
  osm: { name: '일반 지도', max: 19, by: '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>' },
  topo: { name: 'OpenTopoMap', max: 17, by: '© OpenStreetMap, SRTM · © <a href="https://opentopomap.org">OpenTopoMap</a> (CC-BY-SA)' },
}
let layer = store.get('map', 'relief')
const maps = []
function makeMap(el) {
  const m = L.map(el, { zoomControl: false, preferCanvas: true }).setView([37.6587, 126.9779], 13)
  m.attributionControl.setPrefix(false)
  maps.push(m); base(m)
  return m
}
function base(m) {
  if (m.base) m.base.remove()
  if (m.relief) { m.relief.remove(); m.relief = null }
  m.base = L.tileLayer('/tiles/' + (layer === 'topo' ? 'topo' : 'osm') + '/{z}/{x}/{y}.png', { maxZoom: 19, maxNativeZoom: LAYERS[layer].max, attribution: LAYERS[layer].by }).addTo(m)
  if (layer === 'relief') m.relief = L.tileLayer('/tiles/relief/{z}/{x}/{y}.png', { maxZoom: 19, maxNativeZoom: 17, minZoom: 8, zIndex: 2 }).addTo(m)
}
function setLayer() {
  const k = Object.keys(LAYERS); layer = k[(k.indexOf(layer) + 1) % k.length]; store.set('map', layer)
  maps.forEach(base); layerName()
}
const layerName = () => document.querySelectorAll('.layername').forEach(e => { e.textContent = LAYERS[layer].name })

/* 고도 색: 한 색상의 밝기만 변한다. 낮은 곳은 연하게, 높은 곳은 진하게. */
const RAMP = [[246, 178, 124], [238, 122, 58], [206, 70, 19], [138, 36, 8]]
function color(f) {
  const x = Math.min(.999, Math.max(0, f)) * 3, i = Math.floor(x), k = x - i
  return 'rgb(' + RAMP[i].map((v, j) => Math.round(v + (RAMP[i + 1][j] - v) * k)).join() + ')'
}
const range = s => { const e = s.map(p => p[2]).filter(v => v != null); return e.length ? [e.reduce((a, b) => Math.min(a, b)), e.reduce((a, b) => Math.max(a, b))] : [0, 0] }
function drawTrack(m, s) {
  const [lo, hi] = range(s), bin = p => p[2] == null ? 0 : Math.round((p[2] - lo) / Math.max(20, hi - lo) * 14)
  const segs = []; s.forEach((p, i) => { if (!i || p[5] !== s[i - 1][5]) segs.push([]); segs[segs.length - 1].push(p) })
  const xy = p => [p[0], p[1]]
  L.polyline(segs.map(g => g.map(xy)), { color: '#fff', weight: 9, opacity: .9, interactive: false }).addTo(m)
  segs.forEach(g => {
    let run = [g[0]]
    for (let i = 1; i < g.length; i++) {
      run.push(g[i])
      if (i === g.length - 1 || bin(g[i]) !== bin(run[0])) { L.polyline(run.map(xy), { color: color(bin(run[0]) / 14), weight: 5, interactive: false }).addTo(m); run = [g[i]] }
    }
  })
}
const pin = p => L.marker([p.lat, p.lon], { icon: L.divIcon({ className: '', iconSize: [40, 40], html: '<img class="pin" alt="사진" src="/thumbs/' + esc(p.file) + '">' }) })

/* ── 기록 화면 ── */
let live = { state: 'idle' }, path = [], pathId = 0, got = 0, follow = true, liveMap, meDot, meAcc, lines, livePins, tab = 'rec', drawn = ''
function initLive() {
  liveMap = makeMap('map')
  // 위치를 잡기 전에는 지난번 있던 곳을, 처음이면 전국을 보여준다.
  const at = store.get('at', '').split(',').map(Number); if (at.length === 2 && at.every(isFinite)) liveMap.setView(at, 14); else liveMap.setView([36.3, 127.8], 7)
  lines = L.layerGroup().addTo(liveMap); livePins = L.layerGroup().addTo(liveMap)
  meAcc = L.circle([0, 0], { radius: 1, color: '#1668C9', weight: 1, fillOpacity: .12, interactive: false })
  meDot = L.marker([0, 0], { interactive: false, icon: L.divIcon({ className: '', html: '<div class="me" id="me"></div>', iconSize: [20, 20] }) })
  liveMap.on('dragstart', () => { follow = false })
  $('#layer').classList.add('layername'); $('#layer').onclick = setLayer; layerName()
  $('#locate').onclick = () => {
    if (!N.canLocate()) return N.askLocation()
    if (!N.locationOn()) return App.on('gpsOff')
    follow = true
    const f = live.fix; if (f) liveMap.setView([f.lat, f.lon], Math.max(f.rough ? 14 : 15, liveMap.getZoom()))
    if (!f || f.rough) toast('GPS 신호를 찾고 있어요. 하늘이 트인 곳이면 더 빨리 잡혀요.')
  }
}
function poll() {
  live = JSON.parse(N.live(got))
  const id = live.state === 'idle' ? 0 : live.id
  if (id !== pathId) {
    path = []; pathId = id; lines.clearLayers(); livePins.clearLayers(); lines.last = null
    if (got) { got = 0; if (id) live = JSON.parse(N.live(0)) }
    got = 0
    if (id) refreshPins()
  }
  for (const p of live.path || []) {
    const prev = path[path.length - 1]
    if (!prev || prev[5] !== p[5]) lines.last = L.polyline([], { color: '#D8430F', weight: 5, interactive: false }).addTo(lines)
    lines.last.addLatLng([p[0], p[1]]); path.push(p)
  }
  got = live.n || 0
  const co = live.course, gk = co ? co.id + (co.rev ? 'r' : '') : ''
  if (gk !== guideKey) drawGuide(co, gk)
  const f = live.fix
  if (f) {
    meDot.setLatLng([f.lat, f.lon]).addTo(liveMap); meAcc.setLatLng([f.lat, f.lon]).setRadius(f.acc).addTo(liveMap)
    if (follow && tab === 'rec') { const step = f.rough ? 1 : 2; if ((poll.once || 0) < step) { poll.once = step; liveMap.setView([f.lat, f.lon], f.rough ? 14 : 16, { animate: false }); store.set('at', f.lat.toFixed(3) + ',' + f.lon.toFixed(3)) } else liveMap.panTo([f.lat, f.lon]) }
  }
  const fresh = f && !f.rough && f.ageMs < 20000, off = !N.canLocate() ? '위치 권한 켜기' : !N.locationOn() ? '휴대폰 위치 켜기' : ''
  if (f) $('#me').classList.toggle('old', !fresh)
  const chip = off ? '<button data-do="locate"><i></i>' + off + '</button>' : live.state === 'pause' || live.state === 'lost' ? '<i></i>기록 멈춤'
    : fresh ? '<i class="ok"></i>GPS 오차 ' + Math.round(f.acc) + 'm' : f && f.rough && f.ageMs < 6e5 ? '<i></i>대략 위치 · GPS 찾는 중' : '<i></i>GPS 신호 찾는 중'
  if (chip !== poll.chip) $('#gps').innerHTML = poll.chip = chip
  N.watch(!$('#rec').classList.contains('indoor') && tab === 'rec'); notes(); panel(fresh)
}
let guideKey = '', guideLine = null
function drawGuide(co, key) {
  const id = co && co.id
  guideKey = key; if (guideLine) { guideLine.remove(); guideLine = null }
  if (!id) return
  const segs = []; JSON.parse(N.guidePath(id)).forEach((p, i, a) => { if (!i || p[5] !== a[i - 1][5]) segs.push([]); segs[segs.length - 1].push([p[0], p[1]]) })
  guideLine = L.layerGroup([L.polyline(segs, { color: '#fff', weight: 9, opacity: .85, interactive: false }), L.polyline(segs, { color: '#3B4FB8', weight: 5, dashArray: '2 9', interactive: false })]).addTo(liveMap)
  guideLine.getLayers().reverse().forEach(l => l.bringToBack())
  const all = [].concat(...segs), ends = co.rev ? [all[all.length - 1], all[0]] : [all[0], all[all.length - 1]]
  ;[['도착', '#3B4FB8', '#fff'], ['출발', '#fff', '#3B4FB8']].forEach(([t, bg, ink], i) => L.marker(ends[1 - i], { interactive: false, icon: L.divIcon({ className: '', iconSize: [0, 0], html: '<div class="end" style="background:' + bg + ';color:' + ink + '">' + t + '</div>' }) }).addTo(guideLine))
  if (live.state === 'idle') { follow = false; poll.once = 2; setTimeout(() => { liveMap.invalidateSize({ animate: false }); liveMap.fitBounds(L.latLngBounds(all), { paddingTopLeft: [30, 50], paddingBottomRight: [125, 30], animate: false }) }, 60) }
}
function notes() {
  const a = [], left = live.sunset - Date.now()
  const co = live.course; if (co && co.off != null) a.push('<b class="alarm">코스는 ' + co.toward + ' ' + co.off + 'm</b>')
  if (live.sunset && left > 0 && left < 6 * 36e5 && (live.state === 'idle' ? store.get('sport', 'hike') : live.sport) === 'hike') a.push('일몰까지 ' + hm(left))
  
  if (live.state === 'rec' && !isGroup(live.sport) && !live.n) a.push('GPS가 잡히면 기록돼요')
  const h = a.map(x => '<div>' + x + '</div>').join(''); if (h !== notes.h) $('#notes').innerHTML = notes.h = h
}
function where() {
  const f = live.fix
  if (!f || (f.rough && f.ageMs > 6e5)) return toast('아직 위치를 못 잡았어요. 하늘이 트인 곳에서 잠시 기다려 주세요.')
  const no = f.rough ? '' : N.point(f.lat, f.lon), old = Math.round(f.ageMs / 60000), ll = f.lat.toFixed(5) + ', ' + f.lon.toFixed(5)
  const text = (f.rough ? '[대략 위치]\n' : '[내 위치]\n') + (no ? '국가지점번호 ' + no + '\n' : '') + '위도·경도 ' + ll + '\n' + (f.ele != null ? '해발 약 ' + Math.round(f.ele) + 'm\n' : '') + '오차 ' + Math.round(f.acc) + 'm, ' + clock(Date.now() - f.ageMs) + ' 측정\nhttps://maps.google.com/?q=' + f.lat.toFixed(6) + ',' + f.lon.toFixed(6)
  $('#sheet').innerHTML = '<div role="dialog" aria-modal="true"><p style="margin:0">' + (no ? '국가지점번호' : '위도, 경도') + '</p><div class="code">' + (no || ll) + '</div><p>' + (no ? ll + '<br>' : '') + '해발 ' + int(f.ele) + 'm · 오차 ' + Math.round(f.acc) + 'm' + (old > 0 ? ' · <b class="danger">' + old + '분 전 위치</b>' : '') + '</p><p>' + (f.rough ? '<b class="danger">아직 GPS가 안 잡힌 대략 위치예요.</b> 실제와 다를 수 있으니 주변에 보이는 것도 함께 알려 주세요.' : '119에 신고할 때 이 번호를 불러 주면 위치를 찾을 수 있어요.') + '</p><div class="btns" style="grid-template-columns:1fr 1fr"><button class="btn pine" id="send">위치 보내기</button><button class="btn go" id="sos">119 전화</button></div><button id="no" style="width:100%;margin-top:8px">닫기</button></div>'
  $('#sheet').hidden = false; $('#no').onclick = closeSheet; $('#send').onclick = () => N.shareText(text); $('#sos').onclick = () => N.dial119()
}
function panel(fresh) {
  const st = live.state, co = live.course, sp = st === 'idle' ? store.get('sport', 'hike') : live.sport, g = isGroup(sp)
  $('#rec').classList.toggle('indoor', g)
  if (st === 'idle') {
    html('idle' + sp + (fresh ? int(live.fix.ele) : '') + (g ? '' : guideKey + (co && co.toStart != null ? Math.round(co.toStart / 50) : '')), () => (g ? hall(sp) : '') + '<div class="sports" role="radiogroup" aria-label="종목">' + Object.keys(SPORTS).map(k => '<button role="radio" data-sport="' + k + '" aria-checked="' + (k === kind(sp)) + '">' + icon(k) + SPORTS[k].name + '</button>').join('') + '</div>' +
      (g ? '<div class="kinds" role="radiogroup" aria-label="운동 종류">' + Object.keys(GROUPS).map(k => '<button role="radio" data-sport="group:' + k + '" aria-checked="' + (sp === 'group:' + k) + '">' + GROUPS[k][0] + '</button>').join('') + '</div>'
        : '<p class="muted" style="margin-top:12px">' + (fresh && live.fix.ele != null ? '현재 해발 <b style="color:var(--ink)">' + int(live.fix.ele) + 'm</b> · ' : '') + '시작하면 화면을 꺼도 계속 기록돼요.</p>' + (co ? courseCard(co) : '')) +
      '<div class="btns"' + (g || co ? '' : ' style="grid-template-columns:1.25fr 1fr"') + '><button class="btn go" data-do="start">' + (g ? '운동 시작' : co ? '코스 따라 시작' : SPORTS[sp].name + ' 시작') + '</button>' + (g || co ? '' : '<button class="btn" data-do="course">지난 코스 따라가기</button>') + '</div>')
    return
  }
  const s = live.stats, f = live.fix, now = fresh ? recent() : null, split = s.splits[s.splits.length - 1], k = kcal(sp, s, live.elapsedMs)
  const D = ['거리', km(s.dist) + '<small>km</small>'], T = ['기록 시간', hms(live.elapsedMs)], E = ['현재 고도', int(s.ele) + M], U = ['오르막', int(s.up) + M], W = ['내리막', int(s.down) + M]
  const v = {
    hike: [D, T, E, U, W, ['최고 고도', int(s.max) + M], ['평균 km/h', speed(s.dist, s.movingMs)]],
    run: [D, T, ['현재 페이스', now ? pace(now.d, now.t) : '–'], ['평균 페이스', pace(s.dist, s.movingMs)], ['지난 1km', split ? pace(1000, split[0]) : '–'], U, E],
    walk: [D, T, ['평균 km/h', speed(s.dist, s.movingMs)], ['이동 시간', hms(s.movingMs)], U, W, E],
    bike: [D, T, ['현재 km/h', fresh ? (f.speed * 3.6).toFixed(1) : '–'], ['평균 km/h', speed(s.dist, s.movingMs)], ['최고 km/h', s.top.toFixed(1)], U, E],
    group: [T, ['열량(추정)', k ? int(k) + '<small>kcal</small>' : '–']],
  }[kind(sp)]
  html(st + sp + (co ? 'c' : ''), () => (st === 'lost' ? '<p class="warn">휴대폰이 기록을 중단시켰어요. 끊긴 곳까지는 저장돼 있으니 이어서 기록하세요.</p>' : '') +
    (g ? hall(sp) : '') +
    (co && !g ? '<div class="course" id="cs"></div>' : '') + '<div class="big">' + v.slice(0, 3).map((x, i) => '<div><b id="v' + i + '"></b><span>' + x[0] + '</span></div>').join('') + '</div>' +
    (v.length > 3 ? '<div class="nums">' + v.slice(3).map((x, i) => '<div><b id="v' + (i + 3) + '"></b><span>' + x[0] + '</span></div>').join('') + '</div>' : '') +
    '<div class="btns three">' + (st === 'rec' ? '<button class="btn" data-do="pause">일시정지</button>' : '<button class="btn go" data-do="resume">이어서 기록</button>') +
    '<button class="btn pine" data-do="camera">사진 찍기</button><button class="btn" data-do="stop">종료</button></div>')
  v.forEach((x, i) => { $('#v' + i).innerHTML = x[1] })
  if ($('#cs')) $('#cs').innerHTML = courseLine(co)
}
/* ── 코스 따라가기 ── */
const dist = m => m < 1000 ? Math.round(m / 10) * 10 + 'm' : (m / 1000).toFixed(1) + 'km'
function courseCard(c) {
  return '<div class="course pick"><div><b>' + esc(c.name) + (c.rev ? ' (반대로)' : '') + '</b><span>' + dist(c.total) + ' · 오르막 ' + int(c.up) + 'm' + (c.ms ? ' · 약 ' + hm(c.ms) : '') + (c.toStart == null ? '' : c.toStart < 60 ? ' · 출발점에 있어요' : ' · 출발점까지 ' + dist(c.toStart)) + '</span></div><button data-do="turn">방향 바꾸기</button><button data-do="unfollow">취소</button></div>'
}
function courseLine(c) {
  const end = '<button data-do="endcourse" aria-label="코스 따라가기 끝내기">✕</button>'
  if (c.done) return '<div><b>코스 끝에 도착했어요</b></div>' + end
  if (!c.joined) return '<div><b>코스로 가는 중</b><span>' + (c.toStart == null ? '' : '출발점까지 ' + dist(c.toStart)) + '</span></div>' + end
  const dark = c.ms && live.sunset && kind(live.sport) === 'hike' && Date.now() + c.ms > live.sunset
  return '<div><b>남은 길 ' + dist(c.rest) + ' · 오르막 ' + int(c.up) + 'm</b>' + (c.ms ? '<span' + (dark ? ' class="danger"' : '') + '>약 ' + hm(Math.max(6e4, c.ms)) + ' 뒤 도착' + (dark ? ', 해가 진 뒤예요' : ' (쉬는 시간 빼고)') + '</span>' : '') + '</div>' + end
}
function pickCourse() {
  const f = live.fix && live.fix.ageMs < 864e5 ? live.fix : null
  const a = JSON.parse(N.list()).filter(h => (h.stats.mini || []).length > 1).map(h => ({ h, d: f ? Math.min(...h.stats.mini.map(p => L.latLng(p[0], p[1]).distanceTo([f.lat, f.lon]))) : null }))
  if (!a.length) return toast('따라갈 지난 기록이 아직 없어요. 경로가 있는 운동을 먼저 기록해 주세요.')
  if (f) a.sort((x, y) => Math.max(500, x.d) - Math.max(500, y.d) || y.h.started - x.h.started)
  $('#sheet').innerHTML = '<div role="dialog" aria-modal="true" aria-label="지난 코스 고르기"><h1 style="font-size:21px">어느 코스를 따라갈까요?</h1><p>' + (f ? '지금 있는 곳에서 가까운 순서예요.' : '최근 기록부터예요.') + '</p><div class="courses">' + a.map(({ h, d }) => '<button data-c="' + h.id + '">' + icon(h.sport) + '<strong>' + esc(h.name) + '</strong><span>' + km(h.stats.dist) + 'km · 오르막 ' + int(h.stats.up) + 'm · ' + hm(h.stats.movingMs || h.elapsedMs) + '<br>' + new Date(h.started).toLocaleDateString('ko-KR') + (d == null ? '' : d < 100 ? ' · 바로 근처' : ' · 여기서 ' + dist(d)) + '</span></button>').join('') + '</div><button class="btn small" id="no" style="width:100%;margin-top:12px">닫기</button></div>'
  $('#sheet').hidden = false; $('#no').onclick = closeSheet
  $('#sheet').querySelectorAll('[data-c]').forEach(b => { b.onclick = () => { closeSheet(); choose(+b.dataset.c, a.find(x => x.h.id === +b.dataset.c).h.sport) } })
}
function choose(id, sport) { if (live.state === 'idle') store.set('sport', sport); N.follow(id, false); go('rec') }
const hall = sp => '<div class="hall">' + icon(sp) + '<h1>' + sportName(sp) + '</h1></div>'
/* 최근 30초 움직임 */
function recent() {
  const n = path.length - 1; if (n < 1) return null
  let i = n; while (i > 0 && path[i - 1][5] === path[n][5] && path[n][4] - path[i][4] < 30000) i--
  return { d: path[n][3] - path[i][3], t: path[n][4] - path[i][4] }
}
function html(key, f) { if (key !== drawn) { drawn = key; $('#panel').innerHTML = f(); if (liveMap) setTimeout(() => liveMap.invalidateSize(), 0) } }
function refreshPins() {
  livePins.clearLayers()
  if (pathId) JSON.parse(N.photosOf(pathId)).filter(p => p.lat != null).forEach((p, i, a) => pin(p).on('click', () => viewer(a, i, refreshPins)).addTo(livePins))
}
const DO = {
  where, locate() { $('#locate').click() }, backup() { N.backup() }, unfollow() { N.follow(0, false); poll() }, course: pickCourse, turn() { N.follow(live.course.id, !live.course.rev); poll() },
  endcourse() { ask('코스 따라가기를 끝낼까요?', '운동 기록은 계속돼요.', '끝내기', () => DO.unfollow()) },
  start() { const sp = store.get('sport', 'hike'); N.start(sp, sportName(sp)); if (guideKey) { follow = true; poll.once = 1 } }, resume() { N.resume() }, pause() { N.pause(); setTimeout(poll, 300) }, camera() { N.camera() },
  stop() {
    if (path.length < 2 && !isGroup(live.sport)) return ask('기록을 끝낼까요?', '아직 이동 경로가 없어서 저장하지 않고 지웁니다.', '지우고 끝내기', () => { N.remove(+N.stop()); poll() })
    ask('운동을 마칠까요?', (isGroup(live.sport) ? hm(live.elapsedMs) : km(live.stats.dist) + 'km') + '를 저장합니다. 끝낸 기록은 다시 이어갈 수 없어요.', '종료하고 저장', () => { const id = +N.stop(); poll(); detail(id) })
  },
}
document.addEventListener('click', e => {
  const b = e.target.closest('[data-do],[data-sport]'); if (!b) return
  if (b.dataset.do) return DO[b.dataset.do]()
  const k = b.dataset.sport
  if (isGroup(k) && k !== 'group') store.set('groupKind', k)
  store.set('sport', k === 'group' ? store.get('groupKind', 'group:yoga') : k); poll()
})

/* ── 목록 ── */
let filter = 'all'
function line(h) {
  const s = h.stats, k = kind(h.sport), t = hm(h.elapsedMs)
  if (k === 'group') { const c = kcal(h.sport, s, h.elapsedMs); return t + (c ? ' · 약 ' + int(c) + 'kcal' : '') }
  return km(s.dist) + 'km · ' + t + ' · ' + (k === 'hike' && s.max != null ? '최고 ' + int(s.max) + 'm' : k === 'run' ? pace(s.dist, s.movingMs) + '/km' : speed(s.dist, s.movingMs) + 'km/h')
}
function weeks(all) {
  const d = new Date(); d.setHours(0, 0, 0, 0); d.setDate(d.getDate() - (d.getDay() + 6) % 7)
  const w = Array.from({ length: 8 }, (_, i) => { const a = new Date(d); a.setDate(a.getDate() - 7 * (7 - i)); const z = new Date(a); z.setDate(z.getDate() + 7); return { a, ms: all.filter(h => h.started >= +a && h.started < +z).reduce((x, h) => x + h.elapsedMs, 0) } })
  const top = Math.max(...w.map(x => x.ms), 36e5)
  return '<h2 style="margin-top:0">주별 운동 시간</h2><div class="weeks">' + w.map((x, i) => '<div role="img" aria-label="' + (x.a.getMonth() + 1) + '월 ' + x.a.getDate() + '일 주 ' + hm(x.ms) + '"><em>' + (x.ms ? (x.ms / 36e5).toFixed(1) : '') + '</em><i style="height:' + Math.round(x.ms / top * 72) + 'px"></i><span>' + (i === 7 ? '이번 주' : (x.a.getMonth() + 1) + '/' + x.a.getDate()) + '</span></div>').join('') + '</div><p class="muted" style="text-align:right;margin-bottom:18px">단위: 시간</p>'
}
const monday = t => { const d = new Date(t); d.setHours(0, 0, 0, 0); d.setDate(d.getDate() - (d.getDay() + 6) % 7); return +d }
function goal(every) {
  const n = +store.get('goal', 3); if (!n) return ''
  const by = {}; every.forEach(h => { const k = monday(h.started); by[k] = (by[k] || 0) + 1 })
  const now = monday(Date.now()), c = by[now] || 0
  let run = c >= n ? 1 : 0, d = new Date(now); for (;;) { d.setDate(d.getDate() - 7); if ((by[+d] || 0) >= n) run++; else break }
  return '<div class="goal"><div><b>' + (c >= n ? '이번 주 목표를 채웠어요' : '이번 주 ' + (n - c) + '번 남았어요') + '</b><p class="muted">주 ' + n + '번 목표' + (run > 1 ? ' · ' + run + '주 연속 달성' : '') + '</p></div><div class="pips" aria-hidden="true">' + Array.from({ length: n }, (_, i) => '<i' + (i < c ? ' class="on"' : '') + '></i>').join('') + '</div></div>'
}
function records(all) {
  const k = filter; if (k === 'all' || k === 'group' || !all.length) return ''
  const best = (t, f, show, low) => { let b = null, v; all.forEach(h => { const x = f(h.stats, h); if (x > 0 && isFinite(x) && (b == null || (low ? x < v : x > v))) { b = h; v = x } }); return b ? '<button data-rec="' + b.id + '"><span>' + t + '</span><b>' + show(v) + '</b><em>' + new Date(b.started).toLocaleDateString('ko-KR') + '</em></button>' : '' }
  const five = s => { let m = Infinity; for (let i = 0; i + 5 <= s.splits.length; i++) m = Math.min(m, s.splits.slice(i, i + 5).reduce((a, x) => a + x[0], 0)); return m }
  const far = best('가장 먼 거리', s => s.dist, v => km(v) + 'km'), long = best('가장 오래', (s, h) => h.elapsedMs, hm), climb = best('가장 많이 오름', s => s.up, v => int(v) + 'm')
  const x = { hike: best('가장 높은 곳', s => s.max, v => int(v) + 'm') + climb + far + long, walk: far + long,
    run: best('가장 빠른 1km', s => Math.min(...s.splits.map(q => q[0])), v => pace(1000, v), 1) + best('가장 빠른 5km', five, v => hms(v).replace(/^0:/, ''), 1) + far + long,
    bike: best('최고 속도', s => s.top, v => v.toFixed(1) + 'km/h') + climb + far + long }[k]
  return x ? '<h2>최고 기록</h2><div class="recs">' + x + '</div>' : ''
}
function manual() {
  const now = new Date(), iso = new Date(now - now.getTimezoneOffset() * 6e4).toISOString().slice(0, 16)
  const opts = ['hike', 'run', 'walk', 'bike', ...Object.keys(GROUPS).map(k => 'group:' + k)]
  $('#sheet').innerHTML = '<div role="dialog" aria-modal="true"><h1 style="font-size:21px">운동 직접 추가</h1><div class="form"><label>종목<select id="ms">' + opts.map(o => '<option value="' + o + '"' + (o === store.get('sport') ? ' selected' : '') + '>' + sportName(o) + '</option>').join('') + '</select></label><label>시작한 때<input id="mt" type="datetime-local" max="' + iso + '" value="' + iso + '"></label><label>운동 시간(분)<input id="mm" inputmode="numeric"></label><label id="mdl">거리(km, 선택)<input id="md" inputmode="decimal"></label></div><div class="btns" style="grid-template-columns:1fr 1.4fr"><button class="btn" id="no">취소</button><button class="btn pine" id="yes">추가</button></div></div>'
  $('#sheet').hidden = false
  const sync = () => { $('#mdl').style.visibility = isGroup($('#ms').value) ? 'hidden' : '' }; sync(); $('#ms').onchange = sync
  $('#no').onclick = closeSheet
  $('#yes').onclick = () => {
    const sp = $('#ms').value, t = +new Date($('#mt').value), m = parseFloat($('#mm').value), d = isGroup(sp) ? 0 : parseFloat($('#md').value || 0)
    if (!(m > 0 && m <= 1440)) return toast('운동 시간을 분으로 넣어 주세요')
    if (!t || t > Date.now()) return toast('시작한 때를 확인해 주세요')
    if (!(d >= 0 && d < 1000)) return toast('거리는 숫자로 넣어 주세요')
    N.addManual(sp, sportName(sp), t, Math.round(m * 60000), d * 1000); closeSheet(); filter = 'all'; list(); toast('운동을 추가했어요')
  }
}
function list() {
  const every = JSON.parse(N.list()), all = every.filter(h => filter === 'all' || kind(h.sport) === filter), y = new Date().getFullYear(), mine = all.filter(h => new Date(h.started).getFullYear() === y)
  const sum = f => mine.reduce((a, h) => a + (f(h) || 0), 0), cell = (v, t) => '<div><b>' + v + '</b><span>' + t + '</span></div>'
  const third = filter === 'hike' ? cell(int(sum(h => h.stats.up)) + 'm', '오른 높이') : cell((sum(h => h.elapsedMs) / 36e5).toFixed(1) + '시간', '운동 시간')
  const i = JSON.parse(N.info()), stale = every.length >= 5 && Date.now() - i.lastBackup > 30 * 864e5
  $('#list').innerHTML = '<div class="top"><h1>내 운동</h1><button class="btn small" id="add">직접 추가</button></div>' + (stale ? '<div class="warn" style="margin-top:12px">' + (i.lastBackup ? '백업한 지 한 달이 넘었어요.' : '아직 백업하지 않았어요.') + ' 휴대폰을 잃어버리면 기록도 사라져요. <button class="danger" data-do="backup">지금 백업</button></div>' : '') + (every.length ? '<div class="kinds" style="margin:14px -18px 4px;padding:0 18px" role="radiogroup" aria-label="종목 고르기">' + ['all', ...Object.keys(SPORTS)].map(k => '<button role="radio" data-f="' + k + '" aria-checked="' + (k === filter) + '">' + (k === 'all' ? '전체' : SPORTS[k].name) + '</button>').join('') + '</div>' +
    '<div class="total">' + cell(mine.length + '번', y + '년') + (filter === 'group' ? '' : cell(sum(h => h.stats.dist / 1000).toFixed(1) + 'km', '이동 거리')) + third + '</div>' + (filter === 'all' ? goal(every) : '') + weeks(all) + records(all) + '<h2>기록</h2>' +
    (all.map(h => '<button class="hike" data-id="' + h.id + '"><div class="head"><div><strong>' + esc(h.name) + '</strong><span class="muted sp">' + icon(h.sport) + sportName(h.sport) + ' · ' + new Date(h.started).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short' }) + (h.photos ? ' · 사진 ' + h.photos + '장' : '') + '</span></div>' + (h.cover ? '<img alt="" src="/thumbs/' + esc(h.cover) + '">' : '') + '</div><p>' + line(h) + '</p>' + (mini(h.stats.mini || []) || '<div style="height:16px"></div>') + '</button>').join('') || '<p class="muted">이 종목은 아직 기록이 없어요.</p>')
    : '<div class="empty"><b>아직 기록이 없어요</b>기록 탭에서 종목을 고르고 시작하거나, 설정에서 다른 앱의 GPX 파일을 가져오세요.</div>')
  document.querySelectorAll('.hike').forEach(b => { b.onclick = () => detail(+b.dataset.id) })
  $('#add').onclick = manual
  document.querySelectorAll('[data-rec]').forEach(b => { b.onclick = () => detail(+b.dataset.rec) })
  document.querySelectorAll('[data-f]').forEach(b => { b.onclick = () => { filter = b.dataset.f; list() } })
}
const stops = () => RAMP.map((c, i) => '<stop offset="' + i / 3 + '" stop-color="rgb(' + c + ')"/>').join('')
function mini(s) {
  s = s.filter(p => p[2] != null); if (s.length < 2) return ''
  const [lo, hi] = range(s), D = s[s.length - 1][3] || 1, h = Math.max(60, hi - lo), id = 'g' + (mini.n = (mini.n || 0) + 1)
  const pts = s.map(p => (p[3] / D * 300).toFixed(1) + ' ' + (52 - (p[2] - lo) / h * 46).toFixed(1)).join('L')
  return '<svg viewBox="0 0 300 58" preserveAspectRatio="none" aria-hidden="true"><defs><linearGradient id="' + id + '" gradientUnits="userSpaceOnUse" x1="0" y1="52" x2="0" y2="' + (52 - (hi - lo) / h * 46) + '">' + stops() + '</linearGradient></defs><path stroke="none" fill="url(#' + id + ')" d="M0 58L' + pts + 'L300 58z"/></svg>'
}

/* ── 상세 ── */
let cur = null, dmap = null
function closeDetail() {
  if (!cur) return
  save(); if (dmap) { maps.splice(maps.indexOf(dmap), 1); dmap.remove(); dmap = null }
  cur = null; $('#detail').hidden = true; $('#detail').innerHTML = ''; list()
}
function save() { const t = $('#title'); if (cur && t) N.edit(cur.id, t.value.trim() || '이름 없는 운동', $('#note').value) }
function detail(id) {
  if (cur) closeDetail()
  const d = JSON.parse(N.detail(id)); if (!d) return
  cur = d; const s = d.stats, el = $('#detail'), k = kcal(d.sport, s, d.elapsedMs), sp = kind(d.sport), g = !d.series.length, hand = g && sp !== 'group'
  const heat = ['열량(추정)', k ? int(k) + ' kcal' : '–'], hill = [['오르막', int(s.up) + ' m'], ['내리막', int(s.down) + ' m'], ['최고 고도', int(s.max) + ' m'], ['최저 고도', int(s.min) + ' m']], sped = ['이동 속도', speed(s.dist, s.movingMs) + ' km/h'], pc = ['평균 페이스', pace(s.dist, s.movingMs)]
  const cells = hand ? [['거리', km(s.dist) + ' km'], ['운동 시간', hm(d.elapsedMs)], sp === 'run' ? pc : sped, heat] : g ? [['운동 시간', hm(d.elapsedMs)], heat] : [['거리', km(s.dist) + ' km'], ['기록 시간', hm(d.elapsedMs)], ['이동 시간', hm(s.movingMs)], ['쉰 시간', hm(Math.max(0, d.elapsedMs - s.movingMs))],
    ...(sp === 'run' ? [pc, ['가장 빠른 1km', s.splits.length ? pace(1000, Math.min(...s.splits.map(x => x[0]))) : '–']] : sp === 'bike' ? [sped, ['최고 속도', s.top.toFixed(1) + ' km/h']] : [sped, pc]), ...hill, heat]
  const per = sp === 'bike' ? 5 : 1, rows = []
  s.splits.forEach((x, i) => { if (i % per === 0) rows.push([0, 0, 0, 0]); const q = rows[rows.length - 1]; q[0] += x[0]; q[1] += x[1]; q[2] += x[2]; q[3]++ })
  if (rows.length && rows[rows.length - 1][3] < per) rows.pop()
  const slow = Math.max(...rows.map(x => x[0]), 1)
  el.innerHTML = '<div class="bar"><button id="back" aria-label="뒤로">' + BACK + '</button><span></span>' + (g ? '' : '<button id="gpx">GPX 공유</button>') + '</div><div style="position:relative"' + (g ? ' hidden' : '') + '><div id="dmap"></div><div class="mapbtns"><button class="chip layername" id="dlayer"></button></div></div><div class="pad">' +
    (g ? '' : '<div id="read"></div><div id="prof"></div>') +
    '<input id="title" maxlength="60" aria-label="운동 이름" value="' + esc(d.name) + '" style="margin-top:20px"><p class="muted" style="margin:8px 0 10px">' + (g ? sportName(d.sport) + ' · ' : '') + day(d.started) + ' · ' + clock(d.started) + '–' + clock(d.ended) + '</p>' +
    '<div class="grid">' + cells.map(c => '<div><span>' + c[0] + '</span><b>' + c[1] + '</b></div>').join('') + '</div>' +
    '<p class="muted" style="margin-top:10px">' + (g ? '' : s.baro ? '기압계와 GPS를 함께 써서 고도를 계산했어요.' : 'GPS로만 고도를 계산해 오차가 10m 이상 날 수 있어요.') + (g || s.msl ? '' : ' 해발 보정값은 지역 평균으로 추정했어요.') + (k ? '' : ' 설정에 몸무게를 넣으면 열량이 나와요.') + '</p>' +
    '<div class="btns" style="grid-template-columns:1fr 1fr">' + (g ? '' : '<button class="btn small" id="again">이 코스 따라가기</button>') + '<button class="btn small" id="card">인증 카드</button></div>' + (g ? '' : '<div class="row"><b>종목 바꾸기</b><select id="sport" aria-label="종목">' + ['hike', 'run', 'walk', 'bike'].map(x => '<option value="' + x + '"' + (x === sp ? ' selected' : '') + '>' + SPORTS[x].name + '</option>').join('') + '</select></div>') + '<h2>사진</h2><div id="pics"></div><h2>메모</h2><textarea id="note" aria-label="메모" placeholder="날씨, 함께한 사람, 몸 상태">' + esc(d.note) + '</textarea>' +
    (rows.length ? '<h2>' + per + 'km마다</h2><table><tr><th>구간</th><th>걸린 시간</th><th class="track-cell"></th><th>오르막</th><th>내리막</th></tr>' + rows.map((x, i) => '<tr><td>' + (i + 1) * per + 'km</td><td>' + hms(x[0]).replace(/^0:/, '') + '</td><td class="track-cell"><div class="track" style="width:' + x[0] / slow * 100 + '%"></div></td><td>' + int(x[1]) + 'm</td><td>' + int(x[2]) + 'm</td></tr>').join('') + '</table>' : '') +
    '<button class="danger" id="del" style="margin-top:28px">이 기록 삭제</button></div>'
  el.hidden = false; el.scrollTop = 0
  $('#back').onclick = closeDetail
  if (!g) $('#gpx').onclick = () => { save(); N.shareGpx(id) }
  $('#title').onchange = $('#note').onchange = save
  $('#dlayer').onclick = setLayer
  if (!g) $('#sport').onchange = e => { save(); N.setSport(id, e.target.value); detail(id) }
  if (!g) $('#again').onclick = () => { closeDetail(); choose(id, d.sport); toast('코스를 표시했어요. 벗어나면 진동으로 알려드려요.') }
  $('#card').onclick = () => card(0)
  $('#del').onclick = () => ask('이 기록을 삭제할까요?', '경로와 앱 안의 사진이 지워지고 되돌릴 수 없어요.', '삭제', () => { const x = cur.id; cur.gone = 1; $('#title').remove(); N.remove(x); closeDetail() })
  dmap = makeMap('dmap'); layerName()
  if (d.series.length) {
    dmap.fitBounds(L.latLngBounds(d.series.map(p => [p[0], p[1]])), { padding: [26, 26], animate: false })
    drawTrack(dmap, d.series)
    const e = d.series[d.series.length - 1]
    L.circleMarker([e[0], e[1]], { radius: 7, color: '#fff', weight: 3, fillColor: '#17231D', fillOpacity: 1 }).bindTooltip('도착').addTo(dmap)
    L.circleMarker([d.series[0][0], d.series[0][1]], { radius: 7, color: '#17231D', weight: 3, fillColor: '#fff', fillOpacity: 1 }).bindTooltip('출발').addTo(dmap)
  }
  dmap.pins = L.layerGroup().addTo(dmap); pics(); if (!g) profile(d.series)
}
function pics() {
  if (!cur) return
  const a = JSON.parse(N.photosOf(cur.id)); dmap.pins.clearLayers()
  a.forEach((p, i) => { if (p.lat != null) pin(p).on('click', () => viewer(a, i, pics)).addTo(dmap.pins) })
  $('#pics').innerHTML = (a.length ? '<div class="pics">' + a.map((p, i) => '<button data-i="' + i + '" aria-label="' + esc(p.caption || '사진 ' + (i + 1)) + '"><img alt="" loading="lazy" src="/thumbs/' + esc(p.file) + '"></button>').join('') + '</div>' : '<p class="muted">갤러리 사진을 추가하면 ' + (!cur.series.length ? '이 기록과 함께 볼 수 있어요.' : '찍은 시각에 맞춰 지도 위에 놓여요.') + '</p>') +
    '<div class="btns"><button class="btn small" id="addpic">갤러리에서 사진 추가</button></div>'
  $('#pics').querySelectorAll('[data-i]').forEach(b => { b.onclick = () => viewer(a, +b.dataset.i, pics) })
  $('#addpic').onclick = () => { save(); N.pickPhotos(cur.id) }
}
function profile(all) {
  const s = all.filter(p => p[2] != null), box = $('#prof')
  if (s.length < 2) { box.innerHTML = '<p class="muted">고도 정보가 없어요.</p>'; return }
  const W = Math.max(280, box.clientWidth), H = 170, l = 40, b = 22, top = 10, [lo, hi] = range(s), D = s[s.length - 1][3] || 1
  const nice = (span, n) => { const r = span / n, p = Math.pow(10, Math.floor(Math.log10(r))); return [1, 2, 5, 10].map(k => k * p).find(k => k >= r) }
  const sy = nice(Math.max(40, hi - lo), 3), y0 = Math.floor(lo / sy) * sy, y1 = Math.max(y0 + sy * 2, Math.ceil(hi / sy) * sy)
  const X = d => l + d / D * (W - l - 8), Y = e => H - b - (e - y0) / (y1 - y0) * (H - b - top)
  let g = ''
  for (let v = y0; v <= y1; v += sy) g += '<path d="M' + l + ' ' + Y(v) + 'H' + (W - 8) + '" stroke="var(--line)" stroke-width="1"/><text x="' + (l - 6) + '" y="' + (Y(v) + 4) + '" text-anchor="end">' + int(v) + '</text>'
  const sx = nice(D / 1000, 5)
  for (let v = 0; v * 1000 <= D; v += sx) g += '<text x="' + X(v * 1000) + '" y="' + (H - 4) + '" text-anchor="middle">' + (+v.toFixed(2)) + (v ? '' : 'km') + '</text>'
  const pts = s.map(p => X(p[3]).toFixed(1) + ' ' + Y(p[2]).toFixed(1)).join('L')
  box.innerHTML = '<svg viewBox="0 0 ' + W + ' ' + H + '" role="img" aria-label="거리별 고도 그래프"><defs><linearGradient id="pg" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="' + Y(lo) + '" y2="' + Y(Math.max(hi, lo + 20)) + '">' + stops() + '</linearGradient></defs>' + g +
    '<path stroke="none" fill="url(#pg)" d="M' + X(s[0][3]) + ' ' + (H - b) + 'L' + pts + 'L' + X(D) + ' ' + (H - b) + 'z"/><path stroke="var(--ink)" stroke-width="2" d="M' + pts + '"/><g id="cur" hidden><path id="cl" stroke="var(--ink)" stroke-width="1"/><circle id="cc" r="5" fill="var(--ink)" stroke="var(--bg)" stroke-width="2"/></g></svg>'
  const top1 = s.reduce((a, p) => p[2] > a[2] ? p : a), idle = '최고 ' + int(top1[2]) + 'm · 출발 후 ' + km(top1[3]) + 'km 지점'
  $('#read').textContent = idle
  let dot = null
  const move = e => {
    const r = box.getBoundingClientRect(), d = ((e.clientX - r.left) / r.width * W - l) / (W - l - 8) * D
    let a = 0, z = s.length - 1; while (a < z) { const m = (a + z) >> 1; if (s[m][3] < d) a = m + 1; else z = m }
    const p = s[a]
    $('#cur').removeAttribute('hidden'); $('#cl').setAttribute('d', 'M' + X(p[3]) + ' ' + top + 'V' + (H - b)); $('#cc').setAttribute('cx', X(p[3])); $('#cc').setAttribute('cy', Y(p[2]))
    $('#read').textContent = km(p[3]) + 'km · 고도 ' + int(p[2]) + 'm · ' + clock(p[4])
    if (!dot) dot = L.circleMarker([p[0], p[1]], { radius: 8, color: '#fff', weight: 3, fillColor: '#1668C9', fillOpacity: 1 }).addTo(dmap)
    dot.setLatLng([p[0], p[1]])
  }
  box.onpointerdown = move; box.onpointermove = move
}

/* ── 인증 카드 ── */
function card(n) {
  const a = JSON.parse(N.photosOf(cur.id)).sort((x, y) => (y.ele || 0) - (x.ele || 0)), p = a[n % (a.length || 1)], s = cur.stats, title = $('#title').value.trim() || cur.name, started = cur.started, ser = cur.series.filter(x => x[2] != null)
  const c = document.createElement('canvas'), W = c.width = 1080, H = c.height = 1350, g = c.getContext('2d'), font = (w, z) => { g.font = w + ' ' + z + 'px system-ui,"Noto Sans KR",sans-serif' }
  const paint = img => {
    g.fillStyle = '#1D4A38'; g.fillRect(0, 0, W, H)
    if (img) { const k = Math.max(W / img.naturalWidth, H / img.naturalHeight), w = img.naturalWidth * k, h = img.naturalHeight * k; g.drawImage(img, (W - w) / 2, (H - h) / 2, w, h) }
    const sh = g.createLinearGradient(0, H * .38, 0, H); sh.addColorStop(0, 'rgba(8,18,13,0)'); sh.addColorStop(.45, 'rgba(8,18,13,.66)'); sh.addColorStop(1, 'rgba(8,18,13,.92)'); g.fillStyle = sh; g.fillRect(0, 0, W, H)
    g.fillStyle = '#fff'; let z = 82; do { font(800, z); z -= 4 } while (g.measureText(title).width > W - 140 && z > 36)
    g.fillText(title, 70, 860, W - 140); font(500, 36); g.fillStyle = 'rgba(255,255,255,.85)'; g.fillText(sportName(cur.sport) + ' · ' + day(started), 70, 920)
    ;const kc = kcal(cur.sport, s, cur.elapsedMs), sp = kind(cur.sport), T = ['시간', hms(cur.elapsedMs).slice(0, -3)], K = kc ? [['열량', int(kc) + 'kcal']] : []
    ;(sp === 'group' ? [T, ...K] : [['거리', km(s.dist) + 'km'], T, ...(sp === 'run' ? [['평균 페이스', pace(s.dist, s.movingMs)], ['오르막', int(s.up) + 'm']] : sp === 'bike' ? [['평균 km/h', speed(s.dist, s.movingMs)], ['오르막', int(s.up) + 'm']] : [['오르막', int(s.up) + 'm'], ['최고 고도', int(s.max) + 'm']])]).forEach((v, i) => {
      const x = 70 + i * 240; font(500, 30); g.fillStyle = 'rgba(255,255,255,.8)'; g.fillText(v[0], x, 1000); font(800, 52); g.fillStyle = '#fff'; g.fillText(v[1], x, 1058, 225)
    })
    if (ser.length > 1) {
      const [lo, hi] = range(ser), D = ser[ser.length - 1][3] || 1, X = d => 70 + d / D * (W - 140), Y = e => 1290 - (e - lo) / Math.max(60, hi - lo) * 170
      const f = g.createLinearGradient(0, 1290, 0, Y(hi)); RAMP.forEach((q, i) => f.addColorStop(i / 3, 'rgb(' + q + ')'))
      g.beginPath(); g.moveTo(70, 1296); ser.forEach(q => g.lineTo(X(q[3]), Y(q[2]))); g.lineTo(W - 70, 1296); g.closePath(); g.fillStyle = f; g.fill()
      g.beginPath(); ser.forEach((q, i) => g[i ? 'lineTo' : 'moveTo'](X(q[3]), Y(q[2]))); g.strokeStyle = '#fff'; g.lineWidth = 4; g.lineJoin = 'round'; g.stroke()
    }
    const url = c.toDataURL('image/jpeg', .9)
    $('#sheet').innerHTML = '<div role="dialog" aria-modal="true"><img class="cardimg" alt="인증 카드 미리보기" src="' + url + '"><div class="btns" style="grid-template-columns:1fr ' + (a.length > 1 ? '1fr ' : '') + '1.3fr"><button class="btn" id="no">닫기</button>' + (a.length > 1 ? '<button class="btn" id="nx">다른 사진</button>' : '') + '<button class="btn pine" id="yes">공유</button></div></div>'
    $('#sheet').hidden = false; $('#no').onclick = closeSheet; $('#yes').onclick = () => { N.shareCard(url.split(',')[1]); closeSheet() }; if ($('#nx')) $('#nx').onclick = () => card(n + 1)
  }
  if (!p) return paint(null)
  const img = new Image(); img.onload = () => paint(img); img.onerror = () => paint(null); img.src = '/photos/' + p.file
}

/* ── 사진 보기 ── */
let closeViewer = null
function viewer(a, i, done) {
  const el = $('#viewer')
  const keep = () => { const c = $('#cap'); if (c && c.value !== a[i].caption) { a[i].caption = c.value; N.caption(a[i].id, c.value) } }
  const show = () => {
    const p = a[i]
    el.innerHTML = '<div class="bar"><button id="vx" aria-label="닫기">' + BACK + '</button><span></span><div><button id="vs">공유</button><button id="vd">삭제</button></div></div><div class="stage"><img alt="' + esc(p.caption) + '" src="/photos/' + esc(p.file) + '"></div><footer><div>' + clock(p.t) + (p.ele != null ? ' · 해발 ' + int(p.ele) + 'm' : '') + (p.lat == null ? ' · 위치 없음' : '') + '</div><input id="cap" maxlength="100" placeholder="사진 설명" aria-label="사진 설명" value="' + esc(p.caption) + '"><div class="step"><button id="vp"' + (i ? '' : ' style="visibility:hidden"') + '>‹ 이전</button><span>' + (i + 1) + ' / ' + a.length + '</span><button id="vn"' + (i < a.length - 1 ? '' : ' style="visibility:hidden"') + '>다음 ›</button></div></footer>'
    $('#vx').onclick = closeViewer; $('#cap').onchange = keep
    $('#vp').onclick = () => { keep(); i--; show() }; $('#vn').onclick = () => { keep(); i++; show() }
    $('#vs').onclick = () => N.sharePhoto(p.id)
    $('#vd').onclick = () => ask('이 사진을 삭제할까요?', '이 기록에서만 지워져요. 휴대폰 갤러리의 사진은 그대로 남아요.', '삭제', () => { N.removePhoto(p.id); $('#cap').remove(); closeViewer() })
  }
  closeViewer = () => { keep(); el.hidden = true; el.innerHTML = ''; closeViewer = null; done() }
  show(); el.hidden = false
}

/* ── 설정 ── */
function settings() {
  const i = JSON.parse(N.info())
  const row = (t, p, b) => '<div class="row"><div><b>' + t + '</b><p>' + p + '</p></div>' + b + '</div>'
  const btn = (k, t) => '<button class="btn small" data-s="' + k + '">' + t + '</button>'
  $('#set').innerHTML = '<h1>설정</h1><h2>기록이 끊기지 않게</h2>' +
    row('배터리 제한 풀기', i.battery ? '풀려 있어요. 화면을 꺼도 계속 기록합니다.' : '절전 기능이 운동 중에 기록을 멈출 수 있어요. 꼭 풀어 주세요.', i.battery ? '<b>완료</b>' : btn('askBattery', '풀기')) +
    row('기압계', i.baro ? '이 휴대폰에는 기압계가 있어 오르막을 더 정확히 잽니다.' : '이 휴대폰에는 기압계가 없어 GPS로 고도를 잽니다.', '') +
    row('기록 중 화면 켜 두기', '배터리를 많이 써요.', btn('screen', store.get('screen', '0') === '1' ? '켜짐' : '꺼짐')) +
    row('1km마다 음성 안내', '달리기와 걷기는 1km, 자전거는 5km마다 걸린 시간을 말해요. 듣던 음악은 잠깐 작아집니다.', btn('voice', i.voice ? '켜짐' : '꺼짐')) +
    '<h2>내 정보</h2>' + row('몸무게', '열량 계산에만 쓰고 휴대폰 밖으로 나가지 않아요.', '<input id="weight" inputmode="decimal" placeholder="kg" aria-label="몸무게 kg" value="' + esc(store.get('weight', '')) + '">') +
    row('주간 목표', '한 주에 운동할 횟수예요.', '<select id="goal" aria-label="주간 목표">' + [0, 1, 2, 3, 4, 5, 6, 7].map(n => '<option value="' + n + '"' + (n === +store.get('goal', 3) ? ' selected' : '') + '>' + (n ? '주 ' + n + '번' : '없음') + '</option>').join('') + '</select>') +
    '<h2>백업</h2>' + row('모두 내보내기', '기록과 사진을 파일 하나로 저장합니다. 앱을 지우면 기록도 사라지니 가끔 해 두세요.', btn('backup', '저장')) +
    row('백업 불러오기', '이미 있는 기록은 건너뛰어요.', btn('restore', '열기')) + row('GPX 가져오기', '다른 운동 앱에서 내보낸 기록을 엽니다.', btn('importGpx', '열기')) +
    '<h2>지도</h2>' + row('신호 없는 곳에서 지도 보기', '한 번 본 지도는 저장돼요. 출발 전에 와이파이로 갈 곳을 확대해 둘러보면 신호가 없어도 보여요. 지금 ' + (i.tiles / 1048576).toFixed(1) + 'MB.', btn('clearTiles', '비우기')) +
    '<h2>업데이트</h2>' + row('자동으로 확인', '앱을 열 때 새 버전이 있으면 받아 두고 알려드려요.', btn('auto', i.autoUpdate ? '켜짐' : '꺼짐')) + row('지금 버전 ' + esc(i.version), '운동 기록은 업데이트해도 그대로예요.', btn('check', '확인')) +
    '<p class="muted" style="margin-top:24px">운동수첩 ' + esc(i.version) + ' · 운동 기록은 이 휴대폰에만 저장됩니다.</p>'
  $('#goal').onchange = e => store.set('goal', e.target.value)
  $('#weight').onchange = e => { const v = parseFloat(e.target.value); if (v >= 20 && v <= 250) store.set('weight', v); else { localStorage.removeItem('weight'); if (e.target.value) toast('몸무게를 20~250kg 사이로 넣어 주세요') } }
  $('#set').querySelectorAll('[data-s]').forEach(b => { b.onclick = () => {
    const k = b.dataset.s
    if (k === 'screen') { store.set('screen', store.get('screen', '0') === '1' ? '0' : '1'); screen(); settings() }
    else if (k === 'auto') { N.setAutoUpdate(!i.autoUpdate); settings() }
    else if (k === 'check') N.checkUpdate(true)
    else if (k === 'voice') { N.setVoice(!i.voice); settings() }
    else if (k === 'clearTiles') ask('저장된 지도를 비울까요?', '신호가 없는 곳에서는 지도가 안 보이게 돼요. 기록은 지워지지 않아요.', '비우기', () => { N.clearTiles(); settings() })
    else N[k]()
  } })
}
const screen = () => N.keepScreen(store.get('screen', '0') === '1' && live.state === 'rec')

/* ── 공통 ── */
function ask(t, p, ok, f, other, g) {
  $('#sheet').innerHTML = '<div role="dialog" aria-modal="true"><h1 style="font-size:21px">' + t + '</h1><p>' + p + '</p><div class="btns" style="grid-template-columns:1fr 1.4fr"><button class="btn" id="no">' + (other || '취소') + '</button><button class="btn pine" id="yes">' + ok + '</button></div></div>'
  $('#sheet').hidden = false
  $('#no').onclick = () => { closeSheet(); if (g) g() }; $('#yes').onclick = () => { closeSheet(); f() }
}
const closeSheet = () => { $('#sheet').hidden = true }
function toast(s) { const t = $('#toast'); t.textContent = s; t.classList.add('on'); clearTimeout(toast.t); toast.t = setTimeout(() => t.classList.remove('on'), 3200) }
function go(t) {
  if (document.activeElement) document.activeElement.blur()
  tab = t
  for (const k of ['rec', 'list', 'set']) $('#' + k).hidden = k !== t
  document.querySelectorAll('#tabs button').forEach(b => b.classList.toggle('on', b.dataset.tab === t))
  if (t !== 'rec') N.watch(false)
  if (t === 'rec') { liveMap.invalidateSize(); poll() } else if (t === 'list') list(); else settings()
}
document.querySelectorAll('#tabs button').forEach(b => { b.onclick = () => go(b.dataset.tab) })

window.App = {
  back() {
    if (!$('#sheet').hidden) closeSheet(); else if (closeViewer) closeViewer(); else if (cur) closeDetail(); else if (tab !== 'rec') go('rec'); else return false
    return true
  },
  on(ev, d) {
    if (ev === 'toast') toast(d)
    else if (ev === 'busy') { if (d) { toast('처리하고 있어요…'); clearTimeout(toast.t) } }
    else if (ev === 'photos') { refreshPins(); if (cur) pics() }
    else if (ev === 'update') { if (live.state === 'idle' && $('#sheet').hidden && !closeViewer) ask('새 버전 ' + esc(d.name) + '이 있어요', esc(d.notes) + '<br>설치하면 앱이 닫혀요. 운동 기록은 그대로 남아요.', '업데이트', () => N.installUpdate(), '나중에') }
    else if (ev === 'gpsOff') ask('위치(GPS)가 꺼져 있어요', '휴대폰의 위치 기능을 켜야 경로를 기록할 수 있어요.', '위치 켜기', () => N.gpsSettings())
    else if (ev === 'denied') ask('정확한 위치 권한이 필요해요', '앱 설정의 권한 → 위치에서 "앱 사용 중에만 허용"과 "정확한 위치 사용"을 켜 주세요.', '앱 설정 열기', () => N.appSettings())
    else if (ev === 'changed') {
      setTimeout(() => {
        poll(); screen(); if (tab === 'list' && !cur) list()
        if (live.state === 'rec' && !isGroup(live.sport) && !store.get('batteryAsked') && !JSON.parse(N.info()).battery) {
          store.set('batteryAsked', '1')
          ask('배터리 제한을 풀어 주세요', '풀지 않으면 화면이 꺼진 사이에 휴대폰이 기록을 멈출 수 있어요.', '제한 풀기', () => N.askBattery(), '나중에')
        }
      }, 400)
    } else if (ev === 'resume') { poll(); screen(); if (live.state === 'idle') N.checkUpdate(false); if (tab === 'set') settings() }
  },
}
initLive(); go('rec')
N.checkUpdate(false)
if (!N.canLocate() && !isGroup(store.get('sport', 'hike'))) N.askLocation()
setInterval(() => { if (!document.hidden && tab === 'rec' && !cur) poll() }, 1000)
