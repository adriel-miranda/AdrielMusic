// Abre o programa inteiro, com um celular de mentira, e mede o som que sai.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { createRequire } from 'node:module'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { after, before, test } from 'node:test'
import { PORTS } from '../main/phone.js'
import { PhoneDouble, song, wav } from './phone-double.mjs'

const require = createRequire(import.meta.url)
let electron = null
try { electron = require('playwright')._electron } catch { /* sem o Playwright, só os outros testes rodam */ }
const skip = !electron && 'precisa do Playwright'
const root = join(import.meta.dirname, '..'), data = mkdtempSync(join(tmpdir(), 'adrielmusic-app-'))
let ffprobe = true
try { execFileSync('ffprobe', ['-version'], { stdio: 'ignore' }) } catch { ffprobe = false }
const wait = ms => new Promise(done => setTimeout(done, ms))
const HOST = '127.0.0.4'
let phone, app, page
const problems = []

async function open() {
  app = await electron.launch({ executablePath: require('electron'), args: ['--no-sandbox', root], env: { ...process.env, ADRIELMUSIC_DATA: data, ADRIELMUSIC_NEIGHBOURS: HOST } })
  // Um medidor na saída de som.
  await app.context().addInitScript(() => {
    const connect = AudioNode.prototype.connect
    AudioNode.prototype.connect = function (to, ...rest) {
      if (to instanceof AudioDestinationNode) { window.meter = new AnalyserNode(this.context, { fftSize: 16_384, smoothingTimeConstant: 0 }); connect.call(this, window.meter) }
      return connect.call(this, to, ...rest)
    }
  })
  page = await app.firstWindow()
  page.on('pageerror', e => problems.push(e.stack))
  page.on('console', m => { if (m.type() === 'error' && !/status of (404|502)/.test(m.text())) problems.push(m.text()) })
  await page.reload()
  await page.waitForSelector('.shell, .connect')
}
/** Volume de uma frequência na saída, de 0 a 1. */
const level = hz => page.evaluate(hz => { const a = window.meter, f = new Float32Array(a.frequencyBinCount); a.getFloatFrequencyData(f); const k = Math.round(hz / a.context.sampleRate * a.fftSize); return 10 ** (Math.max(...f.slice(k - 3, k + 4)) / 20) / 0.21 }, hz)
/** O volume mais baixo e o mais alto durante [ms]. */
const loudness = ms => page.evaluate(async ms => { const a = window.meter, d = new Float32Array(4_096), all = []; for (const end = performance.now() + ms; performance.now() < end;) { a.getFloatTimeDomainData(d); all.push(Math.sqrt(d.reduce((t, v) => t + v * v, 0) / d.length)); await new Promise(r => setTimeout(r, 30)) } return [Math.min(...all), Math.max(...all)] }, ms)
/** O silêncio mais comprido na saída durante [ms], em milésimos de segundo. */
const silence = ms => page.evaluate(async ms => { const a = window.meter, d = new Float32Array(a.fftSize); let worst = 0; for (const end = performance.now() + ms; performance.now() < end;) { a.getFloatTimeDomainData(d); let run = 0; for (const v of d) { run = Math.abs(v) < 0.002 ? run + 1 : 0; worst = Math.max(worst, run) } await new Promise(r => setTimeout(r, 60)) } return worst / a.context.sampleRate * 1000 }, ms)
const title = () => page.textContent('.bar-song .title')
const seconds = async () => { const [m, s] = (await page.textContent('.bar .progress time')).split(':').map(Number); return m * 60 + s }
const until = async (ready, why, ms = 8_000) => { const end = Date.now() + ms; while (!await ready()) { if (Date.now() > end) assert.fail(why); await wait(40) } }
const play = name => page.click(`.song-main[aria-label^="Tocar ${name},"]`)
const setting = async (section, option) => { await page.click('.top [aria-label="Configurações"]'); await page.click(`[role=group][aria-label="${section}"] .chip:text-is("${option}")`) }
const songs = () => page.click('.nav:has-text("Biblioteca")')

before(async () => {
  if (skip) return
  phone = new PhoneDouble({ songs: [
    song(1, 'A curta', 'Lia', { trimStart: 1_000, trimEnd: 5_000 }), song(2, 'B segunda', 'Lia', { trimEnd: 6_000 }),
    song(3, 'C cantada', 'Rui', { cover: 'artwork-a.jpg' }), song(4, 'D preparada', 'Rui', { karaoke: true, cover: 'artwork-b.png' }), song(5, 'E apagada', 'Rui'), song(6, 'F longa', 'Rui', { duration: 150_000 }),
  ] })
  Object.assign(phone.files, { 1: wav(40, { tone: 300 }), 2: wav(40, { tone: 500 }), 3: wav(40, { voice: 1_000 }), 4: wav(40, { voice: 1_000 }), '4-OFF': wav(40), 6: wav(150, { tone: 400 }) })
  phone.covers['artwork-b.png'] = readFileSync(join(root, 'app', 'icone.png'))
  const synced = '[00:01.00]Primeiro verso\n[00:20.00]Verso do meio\n[00:30.00]Último verso'
  phone.lyrics[3] = { synced, text: 'Primeiro verso' }; phone.lyrics[4] = { synced, text: 'Primeiro verso' }
  await phone.start(PORTS[0], HOST)
  await open()
})
after(async () => { await app?.close(); await phone?.stop(); rmSync(data, { recursive: true, force: true }) })

test('conecta, mostra a biblioteca e toca', { skip }, async () => {
  await page.fill('.code', '000000')
  await page.waitForSelector('.problem')
  await page.fill('.code', '123456')
  await page.waitForSelector('.shell')
  await songs()
  assert.equal(await page.locator('.song').count(), 6)
  await play('A curta')
  await until(async () => await level(300) > 0.04, 'sem som')
  assert.equal(await title(), 'A curta')
  assert.ok(phone.posts.some(p => p.path === '/played/1'))
})

test('a próxima entra sozinha, sem silêncio, e a audição vai para o celular', { skip }, async () => {
  await wait(400) // deixa sair do medidor o silêncio de antes do primeiro som
  const quiet = await silence(5_000)
  assert.equal(await title(), 'B segunda')
  assert.ok(quiet < 60, `silêncio de ${quiet} ms na troca`)
  assert.ok(await level(500) > 0.04 && await level(300) < 0.01)
  await until(() => phone.posts.some(p => p.path === '/listen/1' && p.body.listenedMs > 3_000), 'audição não enviada')
})

test('transição suave: as duas tocam juntas', { skip }, async () => {
  await setting('Transição suave entre músicas', '2 s')
  await songs(); await play('A curta')
  let both = false
  await until(async () => { both ||= await level(300) > 0.02 && await level(500) > 0.02; return both }, 'não misturou')
  await until(async () => await title() === 'B segunda' && await level(300) < 0.005, 'a primeira não saiu')
  await setting('Transição suave entre músicas', 'Desligada')
})

test('pula para um ponto da música, e o que o arquivo não tem é avisado', { skip }, async () => {
  await songs(); await play('C cantada')
  await until(async () => await level(1_000) > 0.04, 'sem som')
  const bar = await page.locator('.bar .progress .slider').boundingBox()
  await page.mouse.click(bar.x + bar.width * 0.75, bar.y + bar.height / 2)
  await until(async () => await seconds() >= 29, 'não pulou')
  assert.ok(await seconds() <= 32)
  await until(async () => await level(1_000) > 0.04, 'sem som depois de pular')
  await play('E apagada')
  await until(async () => await title() === 'F longa', 'não passou para a próxima')
  assert.match(await page.textContent('.toasts'), /E apagada/)
})

test('karaokê: a voz sai na hora, e a preparada vem do celular no mesmo ponto', { skip }, async () => {
  await play('C cantada')
  await until(async () => await level(1_000) > 0.04, 'sem som')
  const before = await level(1_000), side = await level(330)
  await page.click('.bar [aria-label="Letra"]')
  await page.waitForSelector('.verse.on:has-text("Primeiro verso")')
  await page.click('.lyrics-actions .chip:has-text("Karaokê")')
  await until(async () => await level(1_000) < before / 10, 'a voz não saiu')
  assert.ok(await level(330) > side * 0.6, 'o instrumental também caiu')
  await page.click('.karaoke [aria-expanded]'); await page.click('.voice-panel [role=radio]:has-text("Com a voz")')
  await until(async () => await level(1_000) > before * 0.8, 'a voz não voltou')
  await page.click('.karaoke [aria-expanded]'); await page.click('.voice-panel [role=radio]:has-text("Sem a voz")')
  await page.keyboard.press('Escape'); await page.keyboard.press('Escape')
  await play('D preparada')
  await until(async () => await level(1_000) > 0.04 && await seconds() >= 2, 'sem som')
  await page.click('.bar [aria-label="Letra"]'); await page.click('.lyrics-actions .chip:has-text("Karaokê")')
  await until(async () => await level(1_000) < before / 20 && await level(330) > side * 0.8, 'não trocou para a versão sem voz')
  assert.ok(phone.requests.some(r => r.url === '/song/4?voice=OFF'))
  await page.keyboard.press('Escape')
  assert.equal(await page.locator('.karaoke').count(), 0)
  await until(async () => await level(1_000) > 0.04, 'a voz não voltou ao sair')
  assert.ok(await seconds() >= 2 && await seconds() < 12)
  await page.keyboard.press('Escape')
})

test('equalizador e volume', { skip }, async () => {
  await play('F longa')
  await until(async () => await level(400) > 0.04 && await level(600) > 0.04, 'sem som')
  const [, loud] = await loudness(300)
  await page.keyboard.press('Control+ArrowDown'); await page.keyboard.press('Control+ArrowDown')
  await wait(500)
  assert.ok((await loudness(300))[1] < loud * 0.85, 'o volume não mudou')
  await page.click('.bar [aria-label="Tirar o som"]'); await wait(500)
  assert.ok((await loudness(300))[1] < 0.001, 'não silenciou')
  await page.click('.bar [aria-label="Ligar o som"]')
})

test('equalizador automático: segue o gênero, desliga e aceita ajuste próprio', { skip }, async () => {
  await songs(); await play('F longa')
  await page.click('.bar [aria-label="Abrir o player"]'); await page.click('.now-top [aria-label="Equalizador"]')
  const chip = () => page.textContent('.window .chip.on'), bands = async () => (await page.locator('.bands output').allTextContents()).join(' ')
  assert.equal(await chip(), 'Automático')
  assert.equal(await bands(), '0 dB 0 dB 0 dB 0 dB 0 dB')
  await until(async () => await level(400) > 0.04, 'sem som')
  const before = await level(400)
  phone.library.songs.find(s => s.id === 6).genre = 'Nu metal'; phone.changed(); await page.evaluate(() => window.desktop.ask('check'))
  await until(async () => await bands() === '+5 dB +2 dB -2 dB +3 dB +5 dB', 'não seguiu o gênero')
  assert.match(await page.textContent('.window .setting .soft'), /Nu metal: usando o estilo Rock/)
  await until(async () => await level(400) < before * 0.85, 'o som não mudou')
  await page.click('.window .chip:text-is("Mais graves")')
  assert.deepEqual([await chip(), await bands()], ['Mais graves', '+7 dB +4 dB 0 dB 0 dB 0 dB'])
  await page.keyboard.press('Escape'); await page.keyboard.press('Escape')
  await page.click('.top [aria-label="Configurações"]')
  const toggle = page.locator('.setting:has-text("Equalizador conforme a música") input')
  assert.equal(await toggle.isChecked(), false)
  await toggle.click(); assert.equal(await toggle.isChecked(), true)
  phone.library.songs.find(s => s.id === 6).genre = ''; phone.changed(); await page.evaluate(() => window.desktop.ask('check'))
})

test('compartilhar: salva a capa em movimento em vídeo, copia a imagem e aceita foto e vídeo da pessoa', { skip }, async () => {
  const target = join(data, 'cartao')
  await app.evaluate(({ dialog, clipboard }, target) => {
    globalThis.names = []; clipboard.clear()
    dialog.showSaveDialog = async (_, o) => { globalThis.names.push(o.defaultPath); return { filePath: `${target}.${o.filters[0].extensions[0]}` } }
  }, target)
  await songs()
  await page.click('.song:has-text("D preparada")', { button: 'right' }); await page.click('.menu [role=menuitem]:has-text("Compartilhar")')
  await page.waitForSelector('.swatch[aria-label="Capa em movimento"][aria-checked=true]')
  const save = async () => { await page.click('.share .button:has-text("Salvar")'); await page.waitForSelector('.share .button:has-text("Mostrar na pasta")', { timeout: 90_000 }) }
  await save()
  const probe = () => { const [v, ...more] = JSON.parse(execFileSync('ffprobe', ['-v', 'error', '-count_frames', '-show_streams', '-of', 'json', `${target}.mp4`])).streams; assert.equal(more.length, 0); return [v.codec_name, v.width, v.height, Number(v.nb_read_frames), Math.round(v.duration * 10) / 10] }
  if (ffprobe) assert.deepEqual(probe(), ['h264', 1080, 1920, 240, 8])
  assert.equal(readFileSync(`${target}.mp4`).toString('latin1', 4, 8), 'ftyp')
  await page.click('.swatch[aria-label="Cartão de papel"]')
  await page.click('.share .button:has-text("Copiar")')
  await until(() => app.evaluate(async ({ clipboard, nativeImage }) => {
    if (!await clipboard.has('image/png')) return false
    const blob = await (await clipboard.read())[0].getType('image/png'), { width, height } = nativeImage.createFromBuffer(Buffer.from(await blob.arrayBuffer())).getSize()
    return width === 1080 && height === 1920
  }), 'não copiou')
  await save()
  assert.equal(readFileSync(`${target}.png`).readUInt32BE(16), 1080)
  await page.setInputFiles('.share input[type=file]', join(root, 'app', 'icone.png'))
  await page.waitForSelector('.swatch[aria-label="Sua foto ou vídeo"][aria-checked=true] img')
  await page.setInputFiles('.share input[type=file]', `${target}.mp4`)
  await page.waitForSelector('.share .film', { state: 'attached' })
  await save()
  if (ffprobe) assert.deepEqual(probe(), ['h264', 1080, 1920, 240, 8])
  await page.setInputFiles('.share input[type=file]', { name: 'quebrado.mp4', mimeType: 'video/mp4', buffer: Buffer.from('nada') })
  await page.waitForSelector('.share .problem')
  assert.match((await app.evaluate(() => globalThis.names)).join(), /D preparada - Rui\.mp4.*D preparada - Rui\.png/)
  await page.keyboard.press('Escape')
  assert.equal(await page.locator('.share').count(), 0)
})

test('favorita e playlist vão para o celular', { skip }, async () => {
  await page.hover('.song:has-text("F longa")')
  await page.click('.song:has-text("F longa") .heart')
  await until(() => phone.library.songs[5].favorite > 0, 'favorita não chegou')
  await page.click('.song:has-text("B segunda")', { button: 'right' })
  await page.click('.menu button:has-text("playlist")')
  await page.fill('.new-playlist input', 'Viagem'); await page.keyboard.press('Enter')
  await until(() => phone.library.playlists[0]?.songs[0] === 2, 'playlist não chegou')
  await page.waitForSelector('.side-list :text("Viagem")')
})

test('gênero: escolher pelo menu e achar pela biblioteca e pela pesquisa', { skip }, async () => {
  await page.click('.nav:has-text("Biblioteca")')
  await page.click('.song [aria-label^="Opções de"]')
  await page.click('.menu button:has-text("gênero")')
  await page.click('.genre-chips .chip:text-is("Rap")')
  await page.click('.window .button:has-text("Salvar")')
  await until(() => phone.library.songs.some(s => s.genre === 'Rap'), 'gênero não chegou')
  // A outra música da mesma artista, ainda sem gênero, acompanha.
  await page.waitForSelector('text=“A curta” agora é Rap. Também em 1 música do mesmo artista')
  assert.deepEqual(phone.library.songs.filter(s => s.genre === 'Rap').map(s => s.id), [1, 2])
  const title = 'B segunda'
  await page.click('.chip:has-text("Gêneros")')
  await page.click('.card-main:has-text("Rap")')
  await page.waitForSelector(`.song:has-text("${title}")`)
  await page.fill('.search input', 'hip hop')
  await page.waitForSelector(`.song:has-text("${title}")`)
  assert.equal(await page.locator('.song').count(), 2)
  await page.fill('.search input', '')
  await page.click('.nav:has-text("Biblioteca")')
  await page.click('.chip:text-is("Músicas")')
})

test('idioma: escolher pelo menu e achar pela biblioteca e pela pesquisa', { skip }, async () => {
  await page.click('.nav:has-text("Biblioteca")')
  await page.click('.song [aria-label^="Opções de"]')
  await page.click('.menu button:has-text("idioma")')
  await page.fill('.window input', 'japon')
  await page.click('.genre-chips .chip:text-is("Japonês")')
  await page.click('.window .button:has-text("Salvar")')
  await until(() => phone.library.songs.filter(s => s.language === 'ja').length === 2, 'idioma não chegou')
  await page.waitForSelector('text=“A curta”: Japonês. Também em 1 música')
  await page.click('.chip:has-text("Idiomas")')
  await page.click('.card-main:has-text("Japonês")')
  await page.waitForSelector('.song:has-text("B segunda")')
  await page.fill('.search input', 'japones')
  await page.waitForSelector('.song:has-text("B segunda")')
  assert.equal(await page.locator('.song').count(), 2)
  await page.fill('.search input', '')
  await page.click('.nav:has-text("Biblioteca")')
  await page.click('.chip:text-is("Músicas")')
})

test('uma oscilação curta da rede não para a música', { skip }, async () => {
  phone.speed = 200_000 // pouco mais rápido do que a música: não dá para guardar tudo adiantado
  await play('F longa')
  await until(async () => await seconds() >= 3, 'não tocou')
  await phone.stop(); await phone.start(PORTS[1])
  await wait(400)
  const quiet = await silence(5_500)
  assert.ok(quiet < 60, `parou por ${quiet} ms`)
  assert.ok(await seconds() >= 8)
})

test('o celular some e volta: a música continua de onde parou', { skip }, async () => {
  await phone.stop()
  // Um trecho que ainda não tinha vindo; o que já veio continua tocando mesmo sem o celular.
  const bar = await page.locator('.bar .progress .slider').boundingBox()
  await page.mouse.click(bar.x + bar.width * 0.8, bar.y + bar.height / 2)
  await page.waitForSelector('.toasts p:has-text("saiu do alcance")', { timeout: 20_000 })
  await page.waitForSelector('.phone.offline')
  const at = await seconds()
  assert.ok(at >= 118 && at <= 122, `parou em ${at}`)
  phone.speed = 0
  await phone.start(PORTS[0], HOST)
  await until(async () => await level(400) > 0.04, 'não voltou a tocar', 15_000)
  assert.ok(await seconds() >= at - 1 && await seconds() <= at + 4, `voltou em ${await seconds()}, parou em ${at}`)
})

test('ao abrir de novo, a fila e o ponto continuam lá', { skip }, async () => {
  await page.keyboard.press('Space')
  await until(async () => (await loudness(100))[1] < 0.001, 'não pausou')
  const at = await seconds()
  await app.close()
  await open()
  assert.equal(await title(), 'F longa')
  assert.equal(await seconds(), at)
  assert.equal((await loudness(300))[1], 0)
  await page.click('.resume')
  await until(async () => await level(400) > 0.04, 'não continuou')
  assert.ok(await seconds() >= at)
})

test('com as animações do Windows desligadas, o fundo e o personagem não piscam', { skip }, async () => {
  // Uma animação sem fim e curta demais mostra um ponto qualquer dela a cada quadro.
  const loops = () => page.evaluate(() => document.getAnimations().map(a => ({ of: a.effect.target.className.baseVal ?? a.effect.target.className, ...a.effect.getTiming() })).filter(t => t.iterations === Infinity).map(t => t.duration))
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.click('.bar-cover'); await page.waitForSelector('.glow i'); await wait(100)
  const glow = await loops()
  assert.ok(glow.length >= 3 && glow.every(d => d >= 400), `fundo: ${glow}`)
  await page.click('[aria-label="Fechar o player"]')
  await page.click('.nav:has-text("Metas")'); await page.waitForSelector('.avatar.animated'); await wait(100)
  const avatar = await loops()
  assert.ok(avatar.length >= 2 && avatar.every(d => d >= 400), `personagem: ${avatar}`)
  await page.emulateMedia({ reducedMotion: 'no-preference' })
})

test('com um celular mais antigo, o que ele não sabe responder não aparece', { skip }, async () => {
  await page.click('.nav:has-text("Biblioteca")')
  assert.equal(await page.locator('.chip:text-is("Países")').count(), 0)
  await page.click('.song >> nth=0', { button: 'right' })
  assert.equal(await page.locator('.menu button:has-text("Parecidas")').count(), 0)
  await page.keyboard.press('Escape')
  await page.click('.nav:has-text("Início")')
  assert.equal(await page.locator('.goals-card:has-text("Modo treino")').count(), 0)
  assert.ok(!phone.requests.some(r => /^\/(workout|world|mixes|verses|artist|photo)/.test(r.url)))
})

test('mixes, parecidas e busca por trecho da letra', { skip }, async () => {
  phone.mixes = [{ id: 'genero:Rap', name: 'Mix rap', detail: 'O rap da sua biblioteca', songs: [2, 1, 99] }]
  phone.similar = [6, 2]
  phone.verses = [{ id: 3, verse: 'Verso do meio / que ninguém esquece' }]
  phone.world = { countries: [{ code: 'GB', artists: [{ name: 'Rui', detail: 'Grupo formado em Londres', songs: [3, 4, 5, 6], group: true, members: [{ name: 'Ana', country: 'BR', origin: 'Brasil, nasceu em Recife', roles: 'baixo', former: false }, { name: 'Bob', country: '', origin: 'País não encontrado', roles: '', former: true }] }] }], unknown: [{ name: 'Lia', detail: '', songs: [1, 2], group: false, members: [] }], waiting: 0, searching: true }
  phone.artists = { Rui: { summary: 'Banda inglesa', text: 'Uma história comprida. '.repeat(60) } }
  phone.photos = { Rui: readFileSync(join(root, 'app', 'icone.png')) }
  phone.library.news = 1; phone.changed(); await page.evaluate(() => window.desktop.ask('check'))
  await page.click('.nav:has-text("Início")')
  await page.click('.card-main:has-text("Mix rap")')
  await page.waitForSelector('.detail h1:text-is("Mix rap")')
  assert.deepEqual(await page.locator('.song .song-text .title').allTextContents(), ['B segunda', 'A curta'])
  await page.click('.buttons button:has-text("Salvar como playlist")')
  await until(() => phone.library.playlists.some(p => p.name === 'Mix rap' && p.songs.join() === '2,1'), 'mix não virou playlist')
  await songs()
  await page.click('.song:has-text("A curta")', { button: 'right' }); await page.click('.menu button:has-text("Parecidas com esta")')
  await page.waitForSelector('.detail h1:has-text("Parecidas com “A curta”")')
  assert.deepEqual(await page.locator('.song .song-text .title').allTextContents(), ['F longa', 'B segunda'])
  await page.fill('.search input', 'ninguém esquece')
  await page.click('.found-verses .line:has-text("C cantada")')
  await until(async () => await title() === 'C cantada', 'o verso não tocou a música')
  await page.fill('.search input', '')
})

test('sem internet no celular, a biografia avisa e volta ao tentar de novo', { skip }, async () => {
  phone.noInternet = true
  await songs(); await page.click('.chip:text-is("Artistas")'); await page.click('.card-main:has-text("Lia")')
  await page.waitForSelector('.about-card:has-text("Confira a internet")')
  await wait(500)
  assert.ok(phone.requests.filter(r => r.url === '/artist?name=Lia').length <= 2, 'pediu sem parar')
  phone.noInternet = false; phone.artists.Lia = { summary: 'Cantora', text: 'Vida.' }
  await page.click('.about-card button:text-is("Tentar de novo")')
  await page.waitForSelector('.about-card h3:text-is("Cantora")')
})

test('países: mapa com zoom, página do país, integrantes e escolha do país', { skip }, async () => {
  await songs(); await page.click('.chip:text-is("Países")')
  const map = page.locator('.map canvas'), name = () => page.textContent('.map-tip')
  await page.waitForSelector('.country-list .line:has-text("Reino Unido")')
  await wait(500)
  const { width, height } = await map.boundingBox(), scale = Math.min(width / (2.04 * 32_000), height / (2.04 * 16_230))
  const { readWorld } = await import('../ui/world.js'), bytes = readFileSync(join(root, 'app', 'mundo.bin')), { byCode } = readWorld(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.length))
  const spot = code => ({ x: byCode.get(code).x * scale + width / 2, y: byCode.get(code).y * scale + height / 2 })
  await map.hover({ position: spot('BR') })
  assert.equal(await name(), 'Brasilnenhum artista')
  await page.click('[aria-label="Aumentar o mapa"]'); await wait(350)
  await page.click('[aria-label="Ver o mundo inteiro"]'); await wait(350)
  await map.hover({ position: spot('GB') }); await page.mouse.wheel(0, -120); await page.mouse.wheel(0, -120); await wait(200)
  assert.equal(await page.locator('.page').evaluate(e => e.scrollTop), 0, 'a roda do mouse no mapa rolou a página')
  await map.hover({ position: { ...spot('GB'), x: spot('GB').x + 1 } })
  assert.equal(await name(), 'Reino Unido1 artista', 'o zoom tirou o país de baixo do mouse')
  await map.click({ position: spot('GB') })
  await page.waitForSelector('.country-artist:has-text("Rui") h3:text-is("Banda inglesa")')
  await page.waitForSelector('.country-artist img.photo')
  assert.match(await page.textContent('.members'), /Ana.*Brasil, nasceu em Recife.*Baixo/)
  assert.ok(await page.locator('.members img.flag').first().evaluate(i => i.complete && i.naturalWidth > 0), 'sem bandeira')
  await page.click('.country-artist .text-button:text-is("Ler mais")'); await page.click('.country-artist .text-button:text-is("Mostrar menos")')
  await page.click('.country-artist .line:has-text("Rui")')
  await page.waitForSelector('.story .origin:has-text("Grupo formado em Londres")'); await page.waitForSelector('.detail img.photo')
  await songs(); await page.click('.chip:text-is("Países")'); await page.click('.country-list .line:has-text("Sem país")')
  await page.click('[aria-label="Escolher o país de Lia"]')
  await page.fill('[aria-label="Nome do país"]', 'japao'); await page.keyboard.press('Enter')
  await until(() => phone.posts.some(p => p.path === '/country' && p.body.artist === 'Lia' && p.body.country === 'JP'), 'país não chegou')
  await page.waitForSelector('.empty:has-text("Todos os artistas têm país.")')
})

test('uma que está só no Google Drive espera o celular baixar', { skip }, async () => {
  phone.library.songs.find(s => s.id === 2).away = true; phone.slow = { 2: 11_000 }; phone.changed(); await page.evaluate(() => window.desktop.ask('check'))
  await songs(); await page.click('.chip:text-is("Músicas")'); await page.waitForSelector('.song:has-text("B segunda"):has-text("No Google Drive")')
  const before = phone.requests.length
  await play('B segunda')
  await until(async () => await level(500) > 0.04, 'não tocou', 16_000)
  assert.equal(await title(), 'B segunda')
  assert.equal(phone.requests.slice(before).filter(r => r.url === '/song/2').length, 1, 'pediu mais de uma vez')
})

test('modo treino: escolhe o ritmo e a duração, toca, troca e salva', { skip }, async () => {
  let round = 0
  phone.workout = (pace, minutes) => ({ songs: pace === 'STRONG' ? [6, 1] : round++ ? [3, 4] : [2, 3, 6], slowest: 84, fastest: 152, checked: 5 })
  phone.library.news = 2; phone.changed(); await page.evaluate(() => window.desktop.ask('check'))
  await page.click('.nav:has-text("Início")')
  await page.click('.goals-card:has-text("Modo treino")')
  const list = () => page.locator('.song .song-text .title').allTextContents()
  await until(async () => (await list()).join() === 'B segunda,C cantada,F longa', 'a lista não veio')
  await page.waitForSelector('.workout :text("de 84 a 152 batidas por minuto · ainda medindo: 5 de")')
  await page.click('.workout button:has-text("Trocar")')
  await until(async () => (await list()).join() === 'C cantada,D preparada', 'não trocou')
  await page.click('.chip:text-is("Forte")'); await page.click('.chip:text-is("45 min")')
  await until(() => phone.requests.some(r => r.url === '/workout?pace=STRONG&minutes=45'), 'não pediu 45 minutos')
  await until(async () => (await list()).join() === 'F longa,A curta', 'não mudou o ritmo')
  if (process.env.FOTOS) await page.screenshot({ path: `${process.env.FOTOS}/treino.png` })
  await page.click('.workout button:has-text("Começar")')
  await until(async () => await title() === 'F longa', 'não tocou')
  // Voltar à página não sorteia outra lista.
  const asked = phone.requests.filter(r => r.url.startsWith('/workout')).length
  await songs(); await page.click('[aria-label="Voltar"]'); await page.waitForSelector('.workout')
  assert.deepEqual(await list(), ['F longa', 'A curta'])
  assert.equal(phone.requests.filter(r => r.url.startsWith('/workout')).length, asked)
  await page.click('.workout button:has-text("Salvar como playlist")')
  await until(() => phone.library.playlists.some(p => p.name === 'Treino forte' && p.songs.join() === '6,1'), 'treino não virou playlist')
  phone.workout = () => ({ ready: false, checked: 3 })
  await page.click('[aria-label="Voltar"]'); await page.click('.chip:text-is("Leve")')
  await page.waitForSelector('.empty:has-text("Medindo o ritmo")')
})

test('tocar sem parar: na última da fila, entram outras; desligado, a fila acaba', { skip }, async () => {
  phone.more = [6, 2, 3]
  const queued = () => phone.posts.filter(p => p.path.endsWith('/more')).length
  await page.click('.top [aria-label="Configurações"]'); await page.click('.setting:has-text("Tocar sem parar") input')
  phone.library.playlists = [{ id: 7, name: 'Uma só', cover: null, songs: [2] }]; phone.changed(); await page.evaluate(() => window.desktop.ask('check'))
  const before = queued(), start = async () => { await page.click('.nav:has-text("Biblioteca")'); await page.click('.chip:text-is("Playlists")'); await page.click('.card-main:has-text("Uma só")'); await page.click('.buttons button:text-is("Tocar")') }
  await start(); await until(async () => await title() === 'B segunda', 'não tocou'); await wait(7_500)
  assert.equal(queued(), before, 'desligado, não pergunta')
  assert.equal(await title(), 'B segunda')
  await page.click('.top [aria-label="Configurações"]'); await page.click('.setting:has-text("Tocar sem parar") input')
  await start()
  await until(async () => await title() === 'F longa', 'a fila acabou', 12_000)
  await until(async () => await level(400) > 0.04, 'sem som')
  assert.deepEqual(phone.posts.filter(p => p.path.endsWith('/more')).map(p => [p.path, p.body.songs]), [['/song/2/more', [2]]])
})

test('manter offline: só com o Google Drive ligado no celular', { skip }, async () => {
  await songs()
  const item = async () => { await page.click('.song:has-text("A curta")', { button: 'right' }); return page.locator('.menu button:has-text("offline")') }
  assert.equal(await (await item()).count(), 0)
  await page.keyboard.press('Escape')
  phone.library.offline = []; phone.changed(); await page.evaluate(() => window.desktop.ask('check'))
  await until(async () => { const n = await (await item()).count(); if (!n) await page.keyboard.press('Escape'); return n === 1 }, 'a opção não apareceu')
  if (process.env.FOTOS) await page.screenshot({ path: `${process.env.FOTOS}/menu.png` })
  await page.click('.menu button:has-text("Manter offline no celular")')
  await until(() => phone.library.offline.join() === 's:1', 'a música não foi marcada')
  await page.click('.chip:text-is("Playlists")'); await page.click('.card-main:has-text("Uma só")')
  await page.click('.buttons [aria-label="Mais opções"]'); await page.click('.menu button:has-text("Manter offline no celular")')
  await until(() => phone.library.offline.includes('p:7'), 'a playlist não foi marcada')
  await page.waitForSelector('.detail :text("Originais no celular: 0 de 1")')
  // A original chegou; antes dela, só a compactada.
  Object.assign(phone.library.songs.find(s => s.id === 2), { away: false, small: true }); phone.changed(); await page.evaluate(() => window.desktop.ask('check'))
  await until(async () => await page.locator('.song:has-text("No Google Drive")').count() === 0, 'continuou como só no Drive')
  await page.waitForSelector('.detail :text("Originais no celular: 0 de 1")')
  phone.library.songs.find(s => s.id === 2).small = false; phone.changed(); await page.evaluate(() => window.desktop.ask('check'))
  await page.waitForSelector('.detail :text("Offline no celular")')
  await page.click('.buttons [aria-label="Mais opções"]'); await page.click('.menu button:has-text("Não manter mais offline no celular")')
  await until(() => phone.library.offline.join() === 's:1', 'a playlist continuou marcada')
})

test('nenhum erro na tela', { skip }, () => assert.deepEqual(problems, []))
