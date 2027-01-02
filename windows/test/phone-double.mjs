// Um celular de mentira: responde como ComputerApi.kt, com músicas geradas na hora.
import http from 'node:http'

/** WAV estéreo de [seconds] segundos; [voice] põe um tom igual nos dois lados, no lugar da voz. */
export function wav(seconds, { tone = 220, voice = 0, rate = 22_050, mono = false } = {}) {
  const frames = Math.round(seconds * rate), out = Buffer.alloc(44 + frames * 4)
  out.write('RIFF', 0); out.writeUInt32LE(36 + frames * 4, 4); out.write('WAVEfmt ', 8)
  out.writeUInt32LE(16, 16); out.writeUInt16LE(1, 20); out.writeUInt16LE(2, 22); out.writeUInt32LE(rate, 24)
  out.writeUInt32LE(rate * 4, 28); out.writeUInt16LE(4, 32); out.writeUInt16LE(16, 34); out.write('data', 36); out.writeUInt32LE(frames * 4, 40)
  for (let i = 0; i < frames; i++) {
    const t = i / rate * 2 * Math.PI, v = voice ? Math.sin(t * voice) * 0.3 : 0
    const left = Math.sin(t * tone) * 0.25, right = mono ? left : Math.sin(t * tone * 1.5) * 0.25
    out.writeInt16LE((left + v) * 32_767, 44 + i * 4); out.writeInt16LE((right + v) * 32_767, 46 + i * 4)
  }
  return out
}

export const song = (id, title, artist, more = {}) => ({ id, key: `k${id}`, title, artist, album: '', genre: '', language: '', albumArtist: '', track: 0, duration: 40_000, trimStart: 0, trimEnd: 0, cover: null, added: 1_000 * id, played: 0, favorite: 0, loud: null, karaoke: false, missing: false, ...more })

export class PhoneDouble {
  code = '123456'; key = 'chave-de-teste'; pairing = true; requests = []; posts = []; listens = { listens: [], songs: [] }; lyrics = {}; covers = {}; files = {}; karaoke = {}; revision = 1; delay = 0; speed = 0; host = '127.0.0.1'; sockets = new Set()

  constructor(library = {}) {
    this.library = { songs: [], playlists: [], settings: { theme: 'DARK', accent: 'PURPLE', evenVolume: false, monthGoal: 0 }, ...library }
  }

  async start(port = 0, host = this.host) {
    this.host = host
    this.server = http.createServer((q, a) => this.#answer(q, a).catch(e => { a.statusCode = 500; a.end(String(e)) }))
    this.server.on('connection', s => { this.sockets.add(s); s.on('close', () => this.sockets.delete(s)) })
    await new Promise((done, failed) => this.server.once('error', failed).listen(port, host, done))
    this.port = this.server.address().port
    return this
  }
  /** Some da rede de uma vez, como um celular que sai de casa. */
  async stop() { const closed = new Promise(done => this.server.close(done)); for (const s of this.sockets) s.destroy(); await closed }
  changed() { this.revision++ }

  async #answer(q, a) {
    const { pathname, searchParams } = new URL(q.url, 'http://x'), [, what, id, action] = pathname.split('/')
    this.requests.push({ method: q.method, url: q.url, range: q.headers.range ?? null })
    let body = ''
    for await (const part of q) body += part
    body = body ? JSON.parse(body) : null
    if (this.delay) await new Promise(done => setTimeout(done, this.delay))
    const json = (value, status = 200, headers = {}) => { const text = Buffer.from(JSON.stringify(value)); a.writeHead(status, { 'Content-Type': 'application/json', 'Content-Length': text.length, ...headers }); a.end(text) }
    if (what === 'hello') return json({ app: 'AdrielMusic', api: 1, id: 'celular-1', name: 'Celular de teste', version: '2.9.0', time: Date.now(), pairing: this.pairing })
    if (what === 'pair') return !this.pairing ? json({ error: 'fechado' }, 409) : body.code === this.code ? json({ key: this.key, id: 'celular-1', name: 'Celular de teste' }) : json({ error: 'codigo' }, 403)
    if (q.headers.authorization !== `Bearer ${this.key}`) return json({ error: 'chave' }, 401)
    if (q.method === 'POST') this.posts.push({ path: pathname, body })
    const known = this.library.songs.find(s => s.id === Number(id))
    switch (what) {
      case 'library': {
        const etag = `"${this.revision}"`
        if (q.headers['if-none-match'] === etag) { a.writeHead(304, { ETag: etag }); return a.end() }
        return json(this.library, 200, { ETag: etag })
      }
      case 'mixes': return json({ mixes: this.mixes ?? [] })
      case 'workout': return json({ ready: true, songs: [], slowest: 0, fastest: 0, checked: this.library.songs.length, measuring: true, ...this.workout?.(searchParams.get('pace'), Number(searchParams.get('minutes'))) })
      case 'offline': this.library.offline = this.library.offline.filter(i => i !== body.item).concat(body.on ? [body.item] : []); this.changed(); return json({})
      case 'verses': return json({ found: (this.verses ?? []).filter(v => v.verse.toLowerCase().includes(searchParams.get('q').toLowerCase())) })
      case 'world': return json(this.world)
      case 'country': {
        const { artists } = this.world.countries.find(c => c.artists.some(a => a.name === body.artist)) ?? { artists: this.world.unknown }, one = artists.splice(artists.findIndex(a => a.name === body.artist), 1)[0]
        const there = this.world.countries.find(c => c.code === body.country) ?? this.world.countries[this.world.countries.push({ code: body.country, artists: [] }) - 1]
        there.artists.push({ ...one, detail: 'País escolhido por você' }); this.world.countries = this.world.countries.filter(c => c.artists.length); return json({})
      }
      case 'artist': { const info = this.artists?.[searchParams.get('name')]; return this.noInternet ? json({ error: 'internet' }, 503) : json(info ? { found: true, whose: null, page: 'https://pt.wikipedia.org/wiki/X', source: 'Wikipédia', language: 'pt', translated: false, onlyFacts: false, ...info } : { found: false }) }
      case 'photo': { const image = this.photos?.[searchParams.get('name')]; return this.noInternet ? json({}, 503) : image ? (a.writeHead(200, { 'Content-Type': 'image/jpeg', 'Content-Length': image.length }), a.end(image)) : json({}, 404) }
      case 'listens': return json(this.listens)
      case 'cover': return this.covers[id] ? (a.writeHead(200, { 'Content-Type': 'image/jpeg', 'Content-Length': this.covers[id].length }), a.end(this.covers[id])) : json({}, 404)
      case 'song': {
        if (action === 'similar') return json({ songs: this.similar ?? [] })
        if (action === 'more') return json({ songs: (this.more ?? []).filter(s => !body.songs.includes(s)) })
        if (this.slow?.[id]) await new Promise(done => setTimeout(done, this.slow[id]))
        const file = this.files[searchParams.has('voice') ? `${id}-${searchParams.get('voice')}` : id]
        if (!file) return json({}, 404)
        const m = /^bytes=(\d+)-(\d*)$/.exec(q.headers.range ?? ''), from = m ? Number(m[1]) : 0, to = m?.[2] ? Number(m[2]) : file.length - 1
        a.writeHead(m ? 206 : 200, { 'Content-Type': 'audio/wav', 'Accept-Ranges': 'bytes', 'Content-Length': to - from + 1, ...(m ? { 'Content-Range': `bytes ${from}-${to}/${file.length}` } : {}) })
        const part = file.subarray(from, to + 1)
        if (!this.speed) return a.end(part)
        // Rede lenta: [speed] bytes por segundo.
        for (let at = 0; at < part.length && !a.destroyed; at += this.speed / 10) { a.write(part.subarray(at, at + this.speed / 10)); await new Promise(done => setTimeout(done, 100)) }
        return a.end()
      }
      case 'lyrics': {
        if (!known) return json({}, 404)
        if (action === 'offset') { this.lyrics[id].offset = body.offset; return json({}) }
        if (action === 'translate') return json(this.translation ?? { state: 'unknown' })
        return json(this.lyrics[id] ? { found: true, text: '', synced: '', offset: 0, translation: null, ...this.lyrics[id] } : { found: false })
      }
      case 'karaoke': {
        if (!known) return json({}, 404)
        if (action === 'cancel') { delete this.karaoke[id]; return json({}) }
        if (q.method === 'POST') { this.karaoke[id] = { ready: false, working: true, progress: 0.25 }; return json({}) }
        return json(this.karaoke[id] ?? { ready: known.karaoke, working: false, progress: null })
      }
      case 'loudness': return json({ loud: -9 })
      case 'favorite': known.favorite = body.on ? Date.now() : 0; this.changed(); return json({})
      case 'genre': {
        const chosen = this.library.songs.filter(s => body.songs.includes(s.id)), others = this.library.songs.filter(s => !s.genre && !chosen.includes(s) && chosen.some(c => c.artist === s.artist))
        for (const s of [...chosen, ...others]) s.genre = body.genre
        this.changed(); return json({ others: others.map(s => s.id) })
      }
      case 'language': {
        const chosen = this.library.songs.filter(s => body.songs.includes(s.id)), others = this.library.songs.filter(s => !s.language && !chosen.includes(s) && chosen.some(c => c.artist === s.artist))
        for (const s of [...chosen, ...others]) s.language = body.language
        this.changed(); return json({ others: others.map(s => s.id) })
      }
      case 'playlists': { const p = { id: 100 + this.library.playlists.length, name: body.name, cover: null, songs: body.songs }; this.library.playlists.push(p); this.changed(); return json({ id: p.id }) }
      case 'playlist': { const p = this.library.playlists.find(x => x.id === Number(id)); p.songs = action === 'add' ? [...p.songs, ...body.songs] : p.songs.filter(s => !body.songs.includes(s)); this.changed(); return json({}) }
      case 'played': case 'listen': return json({})
    }
    return json({}, 404)
  }
}
