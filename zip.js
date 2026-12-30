/* 백업 zip 읽기. 파일을 통째로 올리지 않고 필요한 부분만 꺼내므로 사진이 많아도 가볍다. */
async function openZip(file) {
  const view = async (a, b) => new DataView(await file.slice(a, b).arrayBuffer())
  const n = Math.min(file.size, 65557), tail = await view(file.size - n, file.size)
  let e = n - 22; while (e >= 0 && tail.getUint32(e, true) !== 0x06054b50) e--
  if (e < 0) throw Error('zip')
  let count = tail.getUint16(e + 10, true), size = tail.getUint32(e + 12, true), at = tail.getUint32(e + 16, true)
  const big = (v, o) => Number(v.getBigUint64(o, true))
  if (count === 0xffff || size === 0xffffffff || at === 0xffffffff) {   // 4GB나 65,535개를 넘는 큰 백업
    if (e < 20 || tail.getUint32(e - 20, true) !== 0x07064b50) throw Error('zip')
    const o = big(tail, e - 12), v = await view(o, o + 56); count = big(v, 32); size = big(v, 40); at = big(v, 48)
  }
  const d = await view(at, at + size), text = new TextDecoder(), map = new Map()
  for (let i = 0, p = 0; i < count; i++) {
    if (d.getUint32(p, true) !== 0x02014b50) throw Error('zip')
    const nl = d.getUint16(p + 28, true), xl = d.getUint16(p + 30, true), cl = d.getUint16(p + 32, true)
    const o = { how: d.getUint16(p + 10, true), size: d.getUint32(p + 20, true), at: d.getUint32(p + 42, true) }, full = d.getUint32(p + 24, true)
    for (let q = p + 46 + nl, end = q + xl; q + 4 <= end; q += 4 + d.getUint16(q + 2, true)) if (d.getUint16(q, true) === 1) {
      let r = q + 4; if (full === 0xffffffff) r += 8
      if (o.size === 0xffffffff) { o.size = big(d, r); r += 8 }
      if (o.at === 0xffffffff) o.at = big(d, r)
    }
    map.set(text.decode(new Uint8Array(d.buffer, p + 46, nl)), o); p += 46 + nl + xl + cl
  }
  return {
    names: [...map.keys()], has: k => map.has(k),
    async blob(name, type) {
      const o = map.get(name); if (!o) return null
      const h = await view(o.at, o.at + 30), a = o.at + 30 + h.getUint16(26, true) + h.getUint16(28, true), raw = file.slice(a, a + o.size)
      const s = o.how === 0 ? raw : raw.stream().pipeThrough(new DecompressionStream('deflate-raw'))
      return new Blob([await new Response(s).arrayBuffer()], { type })
    },
  }
}
