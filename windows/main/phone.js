import http from 'node:http'
import net from 'node:net'
import os from 'node:os'
import { EventEmitter } from 'node:events'

/** As mesmas portas de ComputerService, no celular. */
export const PORTS = [47800, 47801]
const PING_MS = 60_000
const RETRY_MS = 6_000

/** Todos os vizinhos de rede deste computador (a faixa /24 de cada placa). */
export function neighbours(interfaces = os.networkInterfaces()) {
  const found = new Set()
  for (const list of Object.values(interfaces)) {
    for (const { family, internal, address } of list ?? []) {
      if (family !== 'IPv4' || internal || address.startsWith('169.254.')) continue
      const base = address.slice(0, address.lastIndexOf('.') + 1)
      for (let i = 1; i < 255; i++) if (base + i !== address) found.add(base + i)
    }
  }
  return [...found]
}

/** "192.168.0.12" ou "192.168.0.12:47801"; nulo se não for um endereço de rede de casa. */
export function parseAddress(text) {
  const m = /^\s*(?:http:\/\/)?(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?::(\d{1,5}))?\/?\s*$/.exec(text)
  if (!m) return null
  const [a, b, c, d] = m.slice(1, 5).map(Number)
  if ([a, b, c, d].some(n => n > 255)) return null
  if (!(a === 10 || a === 127 || (a === 192 && b === 168) || (a === 172 && b >= 16 && b < 32) || (a === 169 && b === 254))) return null
  const port = m[5] ? Number(m[5]) : null
  return port === null || (port > 0 && port < 65536) ? { address: `${a}.${b}.${c}.${d}`, port } : null
}

function reachable(address, port, timeout) {
  return new Promise(resolve => {
    const socket = net.connect({ host: address, port })
    const done = ok => { socket.destroy(); resolve(ok) }
    socket.setTimeout(timeout, () => done(false)).once('connect', () => done(true)).once('error', () => done(false))
  })
}

/** Aplica [work] a cada item, com no máximo [limit] ao mesmo tempo. */
async function pool(items, limit, work) {
  let next = 0
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, async () => { while (next < items.length) await work(items[next++]) }))
}

/**
 * A ligação com o celular. Estados: "new" (nenhum celular), "connecting", "online", "offline" e
 * "removed" (o celular tirou este computador da lista).
 */
export class Phone extends EventEmitter {
  #store; #candidates; #agent = new http.Agent({ keepAlive: true, maxSockets: 16 })
  #timer = null; #checking = null; #misses = 0; #active = true; #etag = null; #retry
  state = 'new'; library = null

  constructor(store, { candidates = neighbours, library = null, etag = null, retry = RETRY_MS } = {}) {
    super()
    this.#store = store
    this.#candidates = candidates
    this.#retry = retry
    this.library = library
    this.#etag = library ? etag : null
    if (this.info) this.state = 'connecting'
  }

  /** { id, name, key, address, port, clock } do celular conectado. */
  get info() { return this.#store.get('phone') }
  get etag() { return this.#etag }
  status() { return { state: this.state, name: this.info?.name ?? null } }

  #set(state) {
    if (state === this.state) return
    this.state = state
    this.emit('status', this.status())
  }

  // ---- Pedidos ----------------------------------------------------------------------------------

  /** Abre um pedido e devolve a resposta ainda por ler. */
  open(method, path, { headers = {}, body = null, timeout = 8_000, signal = null, at = this.info, retry = true } = {}) {
    return new Promise((resolve, reject) => {
      if (!at?.address) return reject(new Error('Sem celular'))
      const payload = body === null ? null : Buffer.from(JSON.stringify(body))
      const request = http.request({
        host: at.address, port: at.port, method, path, agent: this.#agent, signal: signal ?? undefined,
        headers: { ...(at.key ? { Authorization: `Bearer ${at.key}` } : {}), ...(payload ? { 'Content-Length': payload.length, 'Content-Type': 'application/json' } : {}), ...headers },
      })
      // Só até a resposta começar: uma música em pausa pode ficar parada pelo tempo que for.
      const limit = setTimeout(() => request.destroy(new Error('O celular não respondeu')), timeout)
      request.once('response', response => { clearTimeout(limit); response.on('error', () => {}); resolve(response) })
      request.once('error', error => {
        clearTimeout(limit)
        // O celular fecha conexões paradas; quem pegar uma dessas tenta de novo em outra.
        if (retry && request.reusedSocket && error.code === 'ECONNRESET') resolve(this.open(method, path, { headers, body, timeout, signal, at, retry: false }))
        else reject(error)
      })
      request.end(payload ?? undefined)
    })
  }

  async #ask(method, path, options = {}) {
    const response = await this.open(method, path, options)
    const limit = setTimeout(() => response.destroy(), 20_000)
    try {
      const parts = []
      for await (const part of response) parts.push(part)
      if (!response.complete) throw new Error('Resposta interrompida')
      const text = Buffer.concat(parts).toString('utf8')
      let json = null
      try { json = text ? JSON.parse(text) : null } catch { /* não é do AdrielMusic */ }
      return { status: response.statusCode, json, etag: response.headers.etag ?? null }
    } finally { clearTimeout(limit) }
  }

  /** Para a tela: nunca falha, devolve status 0 quando o celular não responde. */
  async api(method, path, body = null, timeout) {
    if (!this.info?.key) return { status: 0, json: null }
    try {
      const answer = await this.#ask(method, path, { body: method === 'POST' ? body ?? {} : null, timeout })
      if (answer.status === 401) this.#set('removed')
      return { status: answer.status, json: answer.json }
    } catch {
      this.check()
      return { status: 0, json: null }
    }
  }

  /** O que precisa chegar ao celular mesmo que ele esteja fora agora: o que foi ouvido aqui. */
  async send(path, body) {
    // A mesma audição é mandada várias vezes, com o tempo crescendo: só a última interessa.
    const waiting = this.#store.get('pending', []).filter(p => !(p.path === path && p.body.startedAt === body.startedAt))
    this.#store.set('pending', [...waiting, { path, body }].slice(-1_000))
    if (this.state === 'online') await this.#sendPending()
  }

  #sending = false
  async #sendPending() {
    if (this.#sending) return
    this.#sending = true
    try {
      for (let next; (next = this.#store.get('pending', [])[0]);) {
        const { status } = await this.#ask('POST', next.path, { body: next.body })
        if (status === 401) return this.#set('removed')
        if (status >= 500) return
        // Aceita ou recusada de vez (a música saiu da biblioteca, por exemplo): sai da espera.
        this.#store.set('pending', this.#store.get('pending', []).filter(p => !(p.path === next.path && p.body.startedAt === next.body.startedAt && p.body.listenedMs === next.body.listenedMs)))
      }
    } catch { this.check() } finally { this.#sending = false }
  }

  // ---- Encontrar e conectar ---------------------------------------------------------------------

  async #hello(address, port, timeout = 2_500) {
    try {
      const { status, json } = await this.#ask('GET', '/hello', { at: { address, port }, timeout })
      if (status !== 200 || json?.app !== 'AdrielMusic') return null
      return { address, port, id: json.id, name: json.name, version: json.version, pairing: json.pairing, clock: json.time - Date.now() }
    } catch { return null }
  }

  /** Procura celulares com o AdrielMusic ligado na rede. Avisa cada um em [onFound]. */
  async discover(onFound = () => {}, timeout = 1_500) {
    const found = new Map()
    const known = this.info?.address ? [this.info.address] : []
    const addresses = [...new Set([...known, ...await this.#candidates()])]
    for (const port of PORTS) {
      await pool(addresses, 128, async address => {
        if (!await reachable(address, port, timeout)) return
        const phone = await this.#hello(address, port)
        if (phone && !found.has(phone.id)) { found.set(phone.id, phone); onFound(phone) }
      })
      if (found.size) break
    }
    return [...found.values()]
  }

  /** Endereço digitado pelo usuário. */
  async lookAt(text) {
    const at = parseAddress(text)
    if (!at) return null
    for (const port of at.port ? [at.port] : PORTS) {
      const phone = await this.#hello(at.address, port, 5_000)
      if (phone) return phone
    }
    return null
  }

  /** Devolve null se deu certo, ou o motivo: "codigo", "fechado", "bloqueado" ou "rede". */
  async pair({ address, port }, code, name) {
    try {
      const phone = await this.#hello(address, port, 5_000)
      if (!phone) return 'rede'
      const { status, json } = await this.#ask('POST', '/pair', { at: { address, port }, body: { code, name } })
      if (status !== 200 || !json?.key) return json?.error ?? 'rede'
      if (this.info?.id !== json.id) this.#forgetData()
      this.#store.set('phone', { id: json.id, name: json.name, key: json.key, address, port, clock: phone.clock })
      this.#store.flush()
      await this.check()
      return null
    } catch { return 'rede' }
  }

  #forgetData() {
    this.library = null
    this.#etag = null
    this.#store.set('pending', null)
    this.emit('library', null)
  }

  forget() {
    clearTimeout(this.#timer)
    this.#store.set('phone', null)
    this.#forgetData()
    this.#set('new')
  }

  // ---- Manter a ligação -------------------------------------------------------------------------

  /** Parado e com a janela escondida, não incomoda: o celular precisa poder dormir. */
  setActive(active) {
    const woke = active && !this.#active
    this.#active = active
    if (woke) this.check()
  }

  /** Confere se o celular está aí e se a biblioteca mudou. Pedidos simultâneos viram um só. */
  check() {
    this.#checking ??= this.#check().finally(() => {
      this.#checking = null
      clearTimeout(this.#timer)
      if (!this.info || this.state === 'removed') return
      this.#timer = setTimeout(() => { if (this.#active || this.state !== 'online') this.check() }, this.state === 'online' ? PING_MS : this.#retry)
      this.#timer.unref?.()
    })
    return this.#checking
  }

  async #check() {
    const phone = this.info
    if (!phone) return this.#set('new')
    let seen = phone.address ? await this.#hello(phone.address, phone.port) : null
    // O roteador pode ter dado outro endereço ao celular: de tempos em tempos, procura na rede toda.
    if (seen?.id !== phone.id) seen = this.#misses++ % 4 === 0 && this.#active ? (await this.discover()).find(p => p.id === phone.id) ?? null : null
    if (this.info?.id !== phone.id) return
    if (!seen) return this.#set('offline')
    this.#misses = 0
    this.#store.set('phone', { ...this.info, name: seen.name, address: seen.address, port: seen.port, clock: seen.clock })
    try {
      const answer = await this.#ask('GET', '/library', { headers: this.#etag ? { 'If-None-Match': this.#etag } : {}, timeout: 20_000 })
      if (answer.status === 401) return this.#set('removed')
      if (answer.status === 200 && answer.json?.songs) {
        this.library = answer.json
        this.#etag = answer.etag
        this.emit('library', this.library)
      } else if (answer.status !== 304) return this.#set('offline')
      this.#set('online')
      this.#sendPending()
    } catch { this.#set('offline') }
  }

  close() { clearTimeout(this.#timer); this.#agent.destroy() }
}
