import { readFile } from 'node:fs/promises'
import { existsSync } from 'node:fs'
import { extname, join, normalize, sep } from 'node:path'
import { Readable } from 'node:stream'
import { writeSafely } from './store.js'

const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.png': 'image/png', '.webp': 'image/webp', '.jpg': 'image/jpeg', '.ttf': 'font/ttf' }
const POLICY = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' blob:; media-src 'self' blob:; font-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'none'"
const empty = status => new Response(null, { status })

/** Responde a tudo que a tela pede: os arquivos do programa e, em /phone/, as músicas e capas do celular. */
export function createFiles({ phone, appDir, coverDir }) {
  async function own(path) {
    const file = normalize(join(appDir, path === '/' ? 'index.html' : path))
    if (!file.startsWith(appDir + sep)) return empty(404)
    try {
      return new Response(await readFile(file), { headers: { 'Content-Type': TYPES[extname(file)] ?? 'application/octet-stream', 'Content-Security-Policy': POLICY, 'X-Content-Type-Options': 'nosniff', 'Cache-Control': 'no-store' } })
    } catch { return empty(404) }
  }

  /** As capas ficam guardadas: aparecem na hora e também com o celular longe. */
  async function cover(name) {
    if (!/^(artwork|covers)-[A-Za-z0-9_-]+\.[a-z0-9]+$/.test(name)) return empty(404)
    const file = join(coverDir, name)
    const headers = { 'Content-Type': TYPES[extname(name)] ?? 'image/jpeg', 'Cache-Control': 'max-age=31536000, immutable' }
    if (existsSync(file)) return new Response(await readFile(file), { headers })
    try {
      const response = await phone.open('GET', `/cover/${name}`)
      if (response.statusCode !== 200) { response.resume(); return empty(404) }
      const parts = []
      for await (const part of response) parts.push(part)
      if (!response.complete) return empty(502)
      const bytes = Buffer.concat(parts)
      writeSafely(file, bytes)
      return new Response(bytes, { headers })
    } catch { return empty(502) }
  }

  /** Uma oscilação do Wi-Fi não para a música: confere onde o celular está e pede de novo. */
  async function openSong(path, headers, signal) {
    for (let tries = 0; ; tries++) {
      try { return await phone.open('GET', path, { headers, signal }) } catch (e) {
        if (signal.aborted || tries === 2 || phone.state === 'offline') throw e
        await phone.check()
        if (signal.aborted || phone.state !== 'online') throw e
      }
    }
  }

  /** A música vem direto do celular, do ponto pedido em diante, sem ficar guardada aqui. */
  async function song(path, request) {
    const range = request.headers.get('range')
    try {
      const response = await openSong(path, range ? { Range: range } : {}, request.signal)
      const headers = { 'Cache-Control': 'no-store' }
      for (const name of ['content-type', 'content-length', 'content-range', 'accept-ranges']) if (response.headers[name]) headers[name] = response.headers[name]
      if (response.statusCode >= 400) { response.resume(); return empty(response.statusCode) }
      return new Response(Readable.toWeb(response), { status: response.statusCode, headers })
    } catch { return empty(502) }
  }

  return async request => {
    if (request.method !== 'GET' && request.method !== 'HEAD') return empty(405)
    const { pathname, search } = new URL(request.url)
    const cut = /^\/phone\/(song|cover)\/([^/]+)$/.exec(pathname)
    if (!cut) return pathname.startsWith('/phone/') ? empty(404) : own(decodeURIComponent(pathname))
    if (cut[1] === 'cover') return cover(cut[2])
    return /^\d+$/.test(cut[2]) ? song(`/song/${cut[2]}${search}`, request) : empty(404)
  }
}
