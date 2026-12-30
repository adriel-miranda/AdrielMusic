import assert from 'node:assert/strict'
import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { after, before, test } from 'node:test'
import { createFiles } from '../main/files.js'
import { neighbours, parseAddress, Phone, PORTS } from '../main/phone.js'
import { Store } from '../main/store.js'
import { PhoneDouble, song, wav } from './phone-double.mjs'

const dir = mkdtempSync(join(tmpdir(), 'adrielmusic-'))
let double, phone, store
const until = async (ready, ms = 5_000) => { const end = Date.now() + ms; while (!ready()) { if (Date.now() > end) assert.fail('demorou demais'); await new Promise(r => setTimeout(r, 15)) } }

before(async () => {
  double = new PhoneDouble({ songs: [song(1, 'Um', 'Lia', { cover: 'artwork-a.jpg' }), song(2, 'Dois', 'Rui')] })
  double.files[1] = wav(3); double.covers['artwork-a.jpg'] = Buffer.from('capa')
  await double.start(PORTS[1], '127.0.0.3')
  store = new Store(join(dir, 'dados.json'))
  phone = new Phone(store, { candidates: () => ['127.0.0.2', '127.0.0.3'], retry: 200 })
})
after(async () => { phone.close(); await double.stop(); rmSync(dir, { recursive: true }) })

test('endereços: só redes de casa', () => {
  assert.deepEqual(parseAddress(' 192.168.0.12:47801 '), { address: '192.168.0.12', port: 47801 })
  assert.deepEqual(parseAddress('http://10.0.0.5/'), { address: '10.0.0.5', port: null })
  for (const bad of ['8.8.8.8', '192.168.0.300', 'exemplo.com', '192.168.0.1:99999', '172.32.0.1', '']) assert.equal(parseAddress(bad), null, bad)
  const near = neighbours({ wifi: [{ family: 'IPv4', internal: false, address: '192.168.1.7' }], lo: [{ family: 'IPv4', internal: true, address: '127.0.0.1' }] })
  assert.equal(near.length, 253)
  assert.ok(near.includes('192.168.1.1') && !near.includes('192.168.1.7'))
})

test('acha o celular, recusa código errado e conecta com o certo', async () => {
  const seen = []
  const [found] = await phone.discover(p => seen.push(p.name))
  assert.deepEqual([found.address, found.port, seen], ['127.0.0.3', PORTS[1], ['Celular de teste']])
  assert.equal(await phone.pair(found, '999999', 'PC'), 'codigo')
  assert.equal(phone.state, 'new')
  assert.equal(await phone.pair(found, '123456', 'PC'), null)
  assert.equal(phone.state, 'online')
  assert.equal(phone.library.songs.length, 2)
  double.pairing = false
  assert.equal(await phone.pair(found, '123456', 'PC'), 'fechado')
})

test('só baixa a biblioteca de novo quando ela muda', async () => {
  let updates = 0
  const count = () => updates++
  phone.on('library', count)
  await phone.check(); assert.equal(updates, 0)
  double.library.songs.push(song(3, 'Três', 'Lia')); double.changed()
  await phone.check(); assert.equal(updates, 1)
  assert.equal(phone.library.songs.length, 3)
  phone.off('library', count)
})

test('músicas em pedaços e capas guardadas', async () => {
  const files = createFiles({ phone, appDir: join(import.meta.dirname, '../app'), coverDir: join(dir, 'capas') })
  const get = (path, headers = {}) => files(new Request(`adrielmusic://app${path}`, { headers }))
  const all = await get('/phone/song/1')
  assert.equal((await all.arrayBuffer()).byteLength, double.files[1].length)
  const part = await get('/phone/song/1', { Range: 'bytes=100-199' })
  assert.equal(part.status, 206)
  assert.equal(part.headers.get('content-range'), `bytes 100-199/${double.files[1].length}`)
  assert.deepEqual(Buffer.from(await part.arrayBuffer()), double.files[1].subarray(100, 200))
  assert.equal((await get('/phone/song/77')).status, 404)
  assert.equal(await (await get('/phone/cover/artwork-a.jpg')).text(), 'capa')
  delete double.covers['artwork-a.jpg']
  assert.equal(await (await get('/phone/cover/artwork-a.jpg')).text(), 'capa')
  for (const bad of ['/phone/cover/..%2F..%2Fdados.json', '/phone/library', '/..%2Fpackage.json', '/%2e%2e/main/main.js']) assert.equal((await get(bad)).status, 404, bad)
  const page = await get('/')
  assert.match(page.headers.get('content-security-policy'), /default-src 'none'/)
  assert.match(await page.text(), /AdrielMusic/)
})

test('o que foi ouvido espera o celular voltar, sem repetir', async () => {
  await double.stop()
  await phone.check()
  assert.equal(phone.state, 'offline')
  await phone.send('/listen/1', { startedAt: 10, listenedMs: 30_000 })
  await phone.send('/listen/1', { startedAt: 10, listenedMs: 60_000 })
  await phone.send('/listen/2', { startedAt: 90, listenedMs: 31_000 })
  assert.deepEqual(await phone.api('GET', '/listens'), { status: 0, json: null })
  double.posts.length = 0
  await double.start(PORTS[0]) // voltou em outra porta: precisa procurar de novo
  await until(() => phone.state === 'online')
  await until(() => double.posts.length >= 2)
  assert.deepEqual(double.posts, [{ path: '/listen/1', body: { startedAt: 10, listenedMs: 60_000 } }, { path: '/listen/2', body: { startedAt: 90, listenedMs: 31_000 } }])
  assert.equal(store.get('pending').length, 0)
})

test('percebe quando o celular remove este computador', async () => {
  double.key = 'outra'
  await phone.check()
  assert.equal(phone.state, 'removed')
  phone.forget()
  assert.equal(phone.state, 'new')
  assert.equal(phone.library, null)
  store.flush()
  assert.equal(new Store(join(dir, 'dados.json')).get('phone'), null)
})
