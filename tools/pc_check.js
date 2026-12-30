/* 앱(Kotlin)과 PC 화면(JS)의 계산이 같은지 본다. 먼저 gradle :app:testDebugUnitTest 로 app/build/pc 를 만든다. */
const fs = require('fs'), path = require('path'), vm = require('vm'), root = path.join(__dirname, '..')
const { analyze } = require('../pc/engine.js')
const ctx = vm.createContext({ DataView, TextDecoder, Uint8Array, Map, Blob, Response, DecompressionStream, Math, Number, Error })
vm.runInContext(fs.readFileSync(root + '/pc/zip.js', 'utf8'), ctx)
;(async () => {
  const want = JSON.parse(fs.readFileSync(root + '/app/build/pc/expected.json')), z = await ctx.openZip(new Blob([fs.readFileSync(root + '/app/build/pc/backup.zip')]))
  let bad = 0
  const same = (a, b, at) => {
    if (Array.isArray(b) || (b && typeof b === 'object')) { if (Array.isArray(b) && a.length !== b.length) { bad++; return console.log('길이', at, a.length, b.length) } for (const k in b) same(a[k], b[k], at + '.' + k) }
    else if (typeof b === 'number' ? !(Math.abs(a - b) <= .1001) : a !== b) { if (bad++ < 10) console.log('다름', at, a, b) }
  }
  for (const id in want) { const j = JSON.parse(await (await z.blob('tracks/' + id + '.json')).text()), r = analyze(j.pts, j.sport, j.geoid, 3000); same(r, { stats: want[id].stats, series: want[id].series }, want[id].name); console.log(want[id].name, JSON.stringify({ ...r.stats, splits: r.stats.splits.length }), r.series.length) }
  console.log(bad ? '불일치 ' + bad : '모두 같음'); process.exit(bad ? 1 : 0)
})()
