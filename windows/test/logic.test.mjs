import assert from 'node:assert/strict'
import { existsSync, readFileSync } from 'node:fs'
import { test } from 'node:test'
import { CenterCut, MonoCheck } from '../ui/centercut.js'
import { drift, wrap } from '../ui/card.js'
import { appTheme, cardColor, contrast, coverTheme, mainColors, readableOn } from '../ui/colors.js'
import { LANGUAGES, languageName, videoUrl, buildLibrary, formatLong, formatTime, GENRES, genreWords, mainArtist, ROCK_STYLES, search, songsWithArtist, typedGenre } from '../ui/library.js'
import { AVATARS, bestOf, comparison, dateOf, dayLabel, dayNumber, endOf, goals, listeningHistory, ListenTracker, readListens, SPANS, titleOf, weekRange } from '../ui/listening.js'
import { lineAt, parseLrc } from '../ui/lyrics.js'
import { Queue } from '../ui/queue.js'
import { PHRASES, ROCK_PHRASES, soundStyle, WORDS } from '../ui/genres.js'
import { gainsFor, levelGain, preamp, PRESETS, withAuto } from '../ui/sound.js'
import { countriesNamed, countryAt, MapView, placedArtist, readWorld, turns, visiblePins } from '../ui/world.js'
import { song } from './phone-double.mjs'

test('mapa: acha os países, guarda o ponto no zoom e não sai do mundo', () => {
  const bytes = readFileSync(new URL('../app/mundo.bin', import.meta.url)), world = readWorld(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.length))
  for (const code of ['BR', 'US', 'JP', 'VA', 'LS', 'KR', 'GB']) { const { x, y } = world.byCode.get(code); assert.equal(countryAt(world, x, y, 10)?.code, code) }
  assert.equal(countryAt(world, -3_000, 0, 100), null)
  const view = Object.assign(new MapView(), { width: 1_000, height: 500 }), br = world.byCode.get('BR')
  const before = view.toScreen(br.x, br.y)
  view.change(5, ...before)
  const after = view.toScreen(br.x, br.y)
  assert.ok(Math.hypot(after[0] - before[0], after[1] - before[1]) < 0.01)
  view.change(1, 0, 0, 1e6, 1e6); assert.ok(Math.abs(view.x) <= 32_000 && Math.abs(view.y) <= 16_230)
  view.change(1e9); assert.equal(view.zoom, 60); view.change(1e-9); assert.deepEqual([view.zoom, Math.abs(view.x), Math.abs(view.y)], [1, 0, 0])
  // Bélgica e Holanda se encostam de longe e se separam de perto.
  const counts = new Map([['NL', 3], ['BE', 1], ['BR', 2]])
  assert.deepEqual(visiblePins(world, counts, view, 11).map(p => p.code), ['NL', 'BR'])
  view.change(12); assert.equal(visiblePins(world, counts, view, 11).length, 3)
  for (const [code] of countriesNamed('')) assert.ok(existsSync(new URL(`../app/bandeiras/${code.toLowerCase()}.svg`, import.meta.url)), code)
  assert.deepEqual(countriesNamed('japao'), [['JP', 'Japão']])
  assert.equal(placedArtist({ countries: [{ code: 'BR', artists: [{ name: 'Lia Sá' }] }], unknown: [] }, 'lia sa').country, 'BR')
})

test('as procuras saem de duas em duas, a última pedida primeiro', async () => {
  const turn = turns(2), order = []
  let running = 0, most = 0
  await Promise.all([1, 2, 3, 4, 5].map(n => turn(async () => { most = Math.max(most, ++running); await new Promise(r => setTimeout(r, 5)); order.push(n); running--; if (n === 2) throw new Error('falhou') }).catch(() => {})))
  assert.equal(most, 2); assert.deepEqual(order.slice(2), [5, 4, 3])
})

test('biblioteca: ordena, agrupa e pesquisa sem acentos', () => {
  const lib = buildLibrary({ songs: [
    song(1, 'Órbita', 'Lia', { album: 'Céu', track: 2, trimStart: 5_000, trimEnd: 35_000 }), song(2, 'abraço', 'lia', { album: 'Céu', albumArtist: 'Lia', track: 1, played: 5 }),
    song(3, 'Zebra', '', { favorite: 9 }), song(4, 'Mar 10', 'Rui'), song(5, 'Mar 2', 'Rui', { favorite: 12 }),
  ], playlists: [{ id: 1, name: 'Praia', cover: null, songs: [5, 99, 1] }] })
  assert.deepEqual(lib.songs.map(s => s.title), ['abraço', 'Mar 2', 'Mar 10', 'Órbita', 'Zebra'])
  assert.deepEqual(lib.artists.map(a => [a.name, a.songs.length]), [['Lia', 2], ['Rui', 2], ['Artista desconhecido', 1]])
  assert.equal(lib.byId.get(1).playMs, 30_000)
  assert.deepEqual(lib.favorites.map(s => s.id), [5, 3])
  assert.deepEqual(lib.playlists[0].songs.map(s => s.id), [5, 1])
  assert.deepEqual(search(lib, 'ceu ORB').songs.map(s => s.id), [1])
  assert.equal(search(lib, '  '), null)
  assert.equal(formatTime(3_725_000), '1:02:05')
  assert.equal(formatLong(7_260_000), '2 h 1 min')
})

test('fila: aleatório, tocar a seguir, remover, mover e guardar', () => {
  let q = Queue.of([1, 2, 3, 4], 2, { shuffle: true }, () => 0)
  assert.equal(q.current.id, 3)
  assert.equal(new Set(q.items.map(i => i.id)).size, 4)
  q = q.playNext([9])
  assert.equal(q.items[1].id, 9)
  const off = q.toggleShuffle()
  assert.deepEqual(off.items.map(i => i.id), [1, 2, 3, 9, 4])
  assert.equal(off.current.id, 3)
  assert.equal(off.move(2, 0).index, 0)
  assert.deepEqual(off.remove(off.current.uid).items.map(i => i.id), [1, 2, 9, 4])
  assert.equal(off.remove(off.current.uid).current.id, 9)
  assert.equal(off.keep(id => id !== 3 && id !== 1).current.id, 9)
  const back = Queue.restore(JSON.parse(JSON.stringify(q.save(1_234.4))))
  assert.deepEqual(back.items.map(i => i.id), q.items.map(i => i.id))
  assert.deepEqual(back.toggleShuffle().items.map(i => i.id), [1, 2, 3, 9, 4])
  const end = off.at(4)
  assert.equal(end.next(true), null)
  assert.equal(end.setRepeat('all').next(true), 0)
  assert.equal(end.setRepeat('one').next(true), 4)
  assert.equal(end.setRepeat('one').next(false), 0)
})

test('audições: as mesmas regras do celular', () => {
  let now = 0
  const saved = new Map(), tracker = new ListenTracker(() => now, () => 1_000_000 + now, (id, at, ms) => saved.set(at, [id, ms]))
  const play = seconds => { for (let i = 0; i < seconds; i++) { now += 1_000; tracker.tick() } }
  tracker.songChanged(1, 200_000)
  now += 60_000
  tracker.playing(true); play(20); tracker.playing(false)
  now += 600_000
  assert.equal(saved.size, 0)
  tracker.playing(true); play(20)
  tracker.songChanged(2, 200_000); play(10)
  tracker.songChanged(3, 200_000)
  assert.deepEqual([...saved], [[1_060_000, [1, 40_000]]])
  saved.clear()
  tracker.songChanged(5, 40_000); play(40); tracker.songChanged(5, 40_000); play(40); tracker.playing(false)
  assert.deepEqual([...saved.values()], [[5, 40_000], [5, 40_000]])
})

test('ranking e metas: os mesmos números do celular', () => {
  const at = (...d) => new Date(d[0], d[1] - 1, d[2], d[3]).getTime()
  const songs = [['a', 'Lia'], ['b', 'Lia'], ['c', 'Rui'], ['d', 'rui']].map(([title, artist], id) => ({ id, title, artist, cover: null }))
  const listens = readListens({ songs, listens: [[at(2026, 12, 31, 23), 0, 120_000], [at(2027, 1, 1, 0), 1, 120_000], [at(2026, 11, 2, 9), 2, 120_000], [at(2026, 11, 2, 10), 0, 120_000], [at(2026, 11, 3, 9), 2, 120_000]] })
  const h = listeningHistory(listens), day = (...d) => dayNumber(new Date(d[0], d[1] - 1, d[2])), y = h.get('year', day(2026, 1, 1))
  assert.deepEqual([y.plays, y.minutes, y.days, y.streak, dateOf(bestOf(y, 'month')[0]).getMonth()], [4, 8, 3, 2, 10])
  assert.deepEqual([h.get('month', day(2026, 12, 1)), h.get('month', day(2026, 11, 1))].map(m => [m.songs[0].title, m.songs[0].plays]), [['a', 1], ['c', 2]])
  // A semana de 28 de dezembro a 3 de janeiro junta os dois anos.
  assert.deepEqual([h.get('week', day(2026, 12, 28)).plays, h.get('year', day(2027, 1, 1)).plays, h.get('week', day(2026, 12, 21)).plays], [2, 1, 0])
  assert.deepEqual(y.byDayPart, [0, 360_000, 0, 120_000])
  assert.deepEqual(h.before('month', day(2027, 1, 1)), [day(2026, 12, 1), day(2026, 11, 1)])
  assert.deepEqual([h.before('week', day(2026, 11, 16)), listeningHistory([]).before('week', 0)], [[day(2026, 11, 9), day(2026, 11, 2)], []])
  const g = goals(listens, new Date(2027, 0, 2, 12))
  assert.deepEqual([g.streak, g.best, g.today, g.monthMinutes, g.weekMinutes, g.weekArtist.name], [2, 2, false, 2, 4, 'Lia'])
})

test('conquistas: as mesmas 50 do celular, com as mesmas contas', () => {
  const kotlin = readFileSync(new URL('../../app/src/main/java/com/adrielmusic/app/data/Goals.kt', import.meta.url), 'utf8')
  const phone = [...kotlin.matchAll(/Step\("(.+?)", "(.+?)", ([\d_]+)\)/g)].map(m => [m[1], m[2], Number(m[3].replaceAll('_', ''))])
  assert.equal(phone.length, 50)
  assert.deepEqual(goals([], new Date()).achievements.map(a => [a.name, a.detail, a.target]), phone)
  assert.ok(goals([], new Date()).achievements.every(a => a.value === 0))
  // O mesmo histórico do teste do celular (BackupTest).
  const at = (m, d, h, index) => [new Date(2026, m - 1, d, h, 3).getTime(), index, 600_000], songs = ['Lia', 'Beto'].map((artist, id) => ({ id, title: 't', artist, cover: null }))
  const g = goals(readListens({ songs, listens: [at(3, 9, 12, 0), at(3, 8, 12, 1), at(3, 7, 12, 1), at(2, 1, 2, 0), ...Array.from({ length: 8 }, (_, i) => at(1, 1 + i, 12, 0))] }), new Date(2026, 2, 10, 12))
  assert.deepEqual([g.streak, g.best, g.monthMinutes, g.weekMinutes], [3, 8, 30, 30])
  const names = ['Coruja', 'Primeiro play', 'Dez horas', 'Hora do som', 'Sem parar', 'Semana cheia', 'Mês de ouro', 'Boa companhia', 'Fã-clube', 'Dia completo', 'Fim de semana animado', 'Doze meses de som']
  assert.deepEqual(names.map(n => g.achievements.find(a => a.name === n).value), [1, 12, 2, 10, 1, 40, 80, 2, 10, 1, 3, 3])
})

test('estatísticas: semanas, meses e os textos deles', () => {
  const day = (...d) => dayNumber(new Date(d[0], d[1] - 1, d[2])), today = day(2026, 12, 29)
  for (let d = day(2026, 1, 1); d < day(2028, 3, 1); d++) {
    const date = dateOf(d), monday = dateOf(SPANS.week.start(d))
    assert.deepEqual([dayNumber(date), monday.getDay(), dateOf(SPANS.month.start(d)).getDate(), SPANS.month.start(d) <= d && d <= endOf('month', SPANS.month.start(d))], [d, 1, 1, true])
  }
  assert.equal(SPANS.month.move(day(2027, 1, 1), -1), day(2026, 12, 1))
  assert.deepEqual([day(2026, 12, 14), day(2026, 11, 30), day(2026, 12, 28), day(2025, 5, 5)].map(d => weekRange(d, today)), ['14 – 20 de dez.', '30 de nov. – 6 de dez.', '28 de dez. de 2026 – 3 de jan. de 2027', '5 – 11 de mai. de 2025'])
  assert.deepEqual([titleOf('week', day(2026, 12, 28), today), titleOf('month', day(2026, 12, 1), today), titleOf('month', day(2026, 11, 1), today), titleOf('year', day(2025, 1, 1), today)], ['Esta semana', 'Este mês', 'Novembro de 2026', '2025'])
  assert.equal(dayLabel(day(2026, 12, 19)), 'sábado, 19 de dez.')
  const at = (m, d, min) => [new Date(2026, m - 1, d, 12).getTime(), 0, min * 60_000]
  const h = listeningHistory(readListens({ songs: [{ id: 1, title: 'a', artist: 'Lia', cover: null }], listens: [at(12, 28, 5), at(12, 22, 30), at(12, 15, 29), at(12, 8, 29)] }))
  assert.deepEqual([28, 21, 14, 7].map(d => comparison(h, 'week', day(2026, 12, d), today)), ['Na semana anterior: 30 minutos', '1 minuto a mais que na semana anterior', 'O mesmo que na semana anterior', null])
})

test('gêneros: os mesmos do celular, na biblioteca, na pesquisa e nas estatísticas', () => {
  const kotlin = readFileSync(new URL('../../app/src/main/java/com/adrielmusic/app/data/Genres.kt', import.meta.url), 'utf8')
  assert.deepEqual(GENRES, [...kotlin.match(/val GENRES = listOf\(([^)]+)\)/)[1].matchAll(/"([^"]+)"/g)].map(m => m[1]))
  assert.deepEqual(ROCK_STYLES, [...kotlin.match(/val ROCK_STYLES = listOf\(([^)]+)\)/)[1].matchAll(/"([^"]+)"/g)].map(m => m[1]))
  assert.deepEqual(['Nu metal', 'Punk', 'Indie rock', 'Pop'].map(genreWords), ['Nu metal rock', 'Punk rock', 'Indie rock', 'Pop'])
  const also = [...kotlin.slice(kotlin.indexOf('internal fun genreWords')).matchAll(/"([^"]+)" -> "([^"]+)"/g)].map(m => [m[1], m[2]])
  assert.deepEqual([also.length, also.map(([g]) => [g, genreWords(g)]), genreWords('Rock')], [8, also, 'Rock'])
  assert.deepEqual(['  rock ', 'ELETRONICA', 'rock nacional', 'forro  de  rua', ''].map(t => typedGenre(t, ['Rock Nacional'])), ['Rock', 'Eletrônica', 'Rock Nacional', 'Forro de rua', ''])

  const song = (id, genre) => ({ id, title: `m${id}`, artist: 'Lia', album: '', albumArtist: '', track: 0, duration: 1000, trimStart: 0, trimEnd: 0, cover: null, added: id, played: 0, favorite: 0, genre })
  const library = buildLibrary({ songs: [song(1, 'Rap'), song(2, 'Rap'), song(3, 'Axé'), song(4, ''), song(5, ''), song(6, '')], playlists: [] })
  assert.deepEqual(library.genres.map(g => [g.name, g.songs.length]), [['Rap', 2], ['Axé', 1], ['', 3]])
  assert.deepEqual([search(library, 'Hip Hop').songs.length, search(library, 'hip hop').genres.map(g => g.name), search(library, 'axe').songs.map(s => s.id)], [2, ['Rap'], [3]])
  // O celular com a versão antiga não informa o gênero.
  assert.deepEqual(buildLibrary({ songs: [song(1, undefined)], playlists: [] }).genres, [])

  const today = new Date(2026, 2, 10, 12), at = (hour, id, min = 3) => [new Date(2026, 2, 10, hour).getTime(), id - 1, min * 60_000]
  const listens = readListens({ songs: library.songs.map(({ id, title, artist }) => ({ id, title, artist, cover: null })).concat({ id: null, title: 'saiu', artist: '', cover: null }), listens: [at(1, 1), at(2, 2), at(3, 3, 9), at(4, 7), at(5, 4)] })
  const genres = new Map(library.songs.filter(s => s.genre).map(s => [s.id, s.genre]))
  const h = listeningHistory(listens, genres), day = dayNumber(today)
  for (const span of ['week', 'month', 'year']) assert.deepEqual(h.get(span, SPANS[span].start(day)).genres.map(g => [g.name, g.plays]), [['Rap', 2], ['Axé', 1]])
  const g = goals(listens, today, genres)
  assert.deepEqual([g.weekGenre.name, ...['De tudo um pouco', 'Meu estilo'].map(n => g.achievements.find(a => a.name === n).value)], ['Rap', 2, 2])
})

test('personagem: evolui com as conquistas', () => {
  const at = (h, m) => [new Date(2026, 2, 10, h, m).getTime(), 0, 60_000], songs = [{ id: 1, title: 'a', artist: 'Lia', cover: null }]
  const of = n => goals(readListens({ songs, listens: Array.from({ length: n }, (_, i) => at(8, i)) }), new Date(2026, 2, 10, 12))
  // 1 vez: Primeiro play. 10 vezes: também Aquecendo, Só mais uma vez e Queridinha.
  assert.deepEqual([0, 1, 10].map(n => [of(n).unlocked, AVATARS[of(n).level].name]), [[0, 'Semente Sonora'], [1, 'Broto de Ritmo'], [4, 'Faísca Musical']])
  assert.deepEqual([AVATARS.length, AVATARS[0].at, AVATARS.at(-1).at, of(0).achievements.length], [11, 0, 50, 50])
  assert.ok(AVATARS.every((a, i) => !i || a.at > AVATARS[i - 1].at))
})

test('artista: todas as músicas dele, sozinho e com outros', () => {
  const songs = ['Linkin Park', 'linkin park', 'Linkin Park feat. Jay-Z', 'Jay-Z, Linkin Park', 'Linkin Park & Kiiara', 'Linkin Parkway', 'Tributo Linkin Park', 'Nando Reis e Os Infernais', ''].map((artist, id) => ({ id, artist }))
  const ids = name => songsWithArtist(songs, name).map(s => s.id)
  assert.deepEqual([ids('Linkin Park'), ids('Jay-Z'), ids('Reis'), ids('')], [[0, 1, 2, 3, 4], [2, 3], [], [8]])
  const artists = [{ key: 'linkin park' }, { key: 'nando reis e os infernais' }]
  assert.deepEqual(['Linkin Park (feat. Jay-Z)', 'Linkin Park, Kiiara', 'Nando Reis e Os Infernais', 'Rui feat. Lia'].map(a => mainArtist(a, artists)), ['linkin park', 'linkin park', 'nando reis e os infernais', 'rui feat. lia'])
})

test('letra: tempos repetidos, ajuste do arquivo e verso atual', () => {
  const lines = parseLrc('[offset:500]\n[ar:Lia]\n[00:10.5][00:20.500] Um <00:11.00>verso\n[00:15.00]\n[1:00] Fim')
  assert.deepEqual(lines, [{ time: 10_000, text: 'Um verso' }, { time: 14_500, text: '' }, { time: 20_000, text: 'Um verso' }, { time: 59_500, text: 'Fim' }])
  assert.deepEqual([0, 10_000, 14_499, 60_000].map(p => lineAt(lines, p)), [-1, 0, 0, 3])
})

test('cores: o texto continua legível em qualquer capa', () => {
  const paint = (...colors) => Uint8ClampedArray.from({ length: 48 * 48 * 4 }, (_, i) => i % 4 === 3 ? 255 : colors[Math.floor(i / 4 / 48 / 48 * colors.length)][i % 4])
  const parse = h => [1, 3, 5].map(i => parseInt(h.slice(i, i + 2), 16))
  for (const theme of ['DARK', 'BLACK', 'LIGHT']) for (const accent of ['PURPLE', 'MAGENTA', 'INDIGO']) {
    const base = appTheme(theme, accent, true)
    const covers = [paint([250, 240, 20], [255, 255, 255]), paint([10, 10, 12]), paint([200, 30, 30], [20, 40, 160]), paint([240, 240, 240])]
    for (const t of [base, ...covers.map(c => coverTheme(base, mainColors(c)))]) {
      // Com as cores da capa, sobre o destaque só há ícones, que pedem menos contraste que um texto.
      for (const [a, b, least] of [['text', 'background', 4.5], ['primary', 'background', 3], ['onPrimary', 'primary', t === base ? 4.5 : 3], ['soft', 'background', 4.5], ['onContainer', 'container', 4.5]]) {
        assert.ok(contrast(parse(t[a]), parse(t[b])) >= least, `${theme} ${accent}: ${a} ${t[a]} em ${b} ${t[b]}`)
      }
    }
    for (const c of covers) { const colors = mainColors(c).slice(0, 2); assert.ok(colors.every(x => contrast(readableOn(colors), x) >= 3)) }
  }
})

const rate = 44_100
const tone = (hz, i) => 0.3 * Math.sin(2 * Math.PI * hz * i / rate)
function reduce(n, left, right, target) {
  const cut = new CenterCut(rate), l = Float32Array.from({ length: n }, (_, i) => left(i)), r = Float32Array.from({ length: n }, (_, i) => right(i))
  for (let i = 0; i < n; i += 128) cut.process(l.subarray(i, i + 128), r.subarray(i, i + 128), target(i))
  return { l, r, delay: cut.delay }
}
function level(samples, hz, from) {
  let a = 0, b = 0
  for (let i = from; i < samples.length; i++) { a += samples[i] * Math.sin(2 * Math.PI * hz * i / rate); b += samples[i] * Math.cos(2 * Math.PI * hz * i / rate) }
  return 2 * Math.hypot(a, b) / (samples.length - from)
}

test('karaokê: tira o centro e preserva os lados e os graves', () => {
  const { l, r } = reduce(rate * 2, i => tone(1_000, i) + tone(2_500, i) + tone(60, i), i => tone(1_000, i) + tone(60, i), () => 1)
  assert.ok(level(l, 1_000, 20_000) < 0.01 && level(r, 1_000, 20_000) < 0.01)
  assert.ok(Math.abs(level(l, 2_500, 20_000) - 0.3) < 0.02)
  assert.ok(Math.abs(level(r, 60, 20_000) - 0.3) < 0.02)
})

test('karaokê: ligar e desligar não corta nem desloca o som', () => {
  const n = rate * 3, { l, r, delay } = reduce(n, i => tone(700, i), i => tone(1_900, i), i => i > 30_000 && i < 70_000 ? 1 : 0)
  let worst = 0
  for (let i = delay; i < n; i++) worst = Math.max(worst, Math.abs(l[i] - tone(700, i - delay)), Math.abs(r[i] - tone(1_900, i - delay)))
  assert.ok(worst < 0.012, `diferença ${worst}`)
})

test('karaokê: reconhece gravação mono', () => {
  const play = (left, right) => { const c = new MonoCheck(rate); for (let i = 0; i < rate * 6; i += 128) { const r = c.add(Float32Array.from({ length: 128 }, (_, k) => left(i + k)), Float32Array.from({ length: 128 }, (_, k) => right(i + k))); if (r !== null) return r } return null }
  assert.equal(play(i => tone(440, i), i => tone(440, i)), true)
  assert.equal(play(i => tone(440, i), i => tone(660, i)), false)
  assert.equal(play(() => 0, () => 0), null)
})

test('som: o equalizador nunca passa do máximo e o volume equilibrado só abaixa', () => {
  for (const [name, gains] of PRESETS) { const p = preamp(gains, 48_000); assert.ok(p <= 1 && p > 0.2, name) }
  assert.equal(preamp([0, 0, 0, 0, 0], 48_000), 1)
  assert.equal(levelGain(null), 1)
  assert.equal(levelGain(-20), 1)
  assert.ok(Math.abs(levelGain(-10) - 0.501) < 0.001)
})

test('equalizador automático: as mesmas regras do celular', () => {
  const kotlin = readFileSync(new URL('../../app/src/main/java/com/adrielmusic/app/data/Genres.kt', import.meta.url), 'utf8')
  const table = (from, to) => { const at = kotlin.indexOf(from); return [...kotlin.slice(at, kotlin.indexOf(to, at)).matchAll(/"([^"]+)" to (?:"([^"]+)"|ANIME_RAP)/g)].map(m => [m[1], m[2] ?? 'Rap de anime']) }
  assert.deepEqual([ROCK_PHRASES, PHRASES, Object.entries(WORDS)], [table('val rockPhrases', '.flatMap'), table('val phrases', '\n)'), table('val words', '.flatMap')])
  const style = (genre, title = 'Farol') => soundStyle({ title, genre })
  const all = (list, name) => { for (const g of list) assert.equal(style(g), name, g) }
  all([...ROCK_STYLES, 'Rock', 'Metal', 'Punk', 'Hard Rock', 'Kawaii metal', 'Punk rock', 'Stoner metal', 'Math rock', 'Djent', 'Emocore'], 'Rock')
  all(['Pop', 'K-pop', 'Synthpop', 'J-pop', 'Dance pop', 'Indie pop', 'Electropop'], 'Pop')
  all(['Eletrônica', 'Phonk', 'Techno', 'Deep house', 'Trance', 'Dubstep', 'Drum and bass', 'EDM', 'Synthwave', 'Lo-fi'], 'Eletrônica')
  all(['Folk', 'Bossa nova', 'Indie folk'], 'Acústico')
  all(['', 'Rap', 'Rap de anime', 'Sertanejo', 'Clássica', 'Gênero inventado'], null)
  assert.deepEqual(['Farol (Acústico)', 'Farol - Acoustic Version', 'Acústico', 'Farol (Ao vivo)'].map(t => style('Rock', t)), ['Acústico', 'Acústico', 'Rock', 'Rock'])
  const rock = { title: 'Farol', genre: 'Nu metal' }, preset = name => PRESETS.find(p => p[0] === name)[1], auto = { equalizer: true, eqAuto: true, eqGains: [1, 1, 1, 1, 1] }
  assert.deepEqual([gainsFor(auto, rock), gainsFor(auto, { ...rock, genre: 'Samba' }), gainsFor(auto, null), gainsFor({ ...auto, equalizer: false }, rock), gainsFor({ ...auto, eqAuto: false }, rock)], [preset('Rock'), null, null, null, [1, 1, 1, 1, 1]])
  // Ajustes salvos pela versão anterior: quem tinha um som próprio fica com ele.
  const own = { equalizer: true, eqGains: [7, 4, 0, 0, 0] }, flat = { equalizer: false, eqGains: [0, 0, 0, 0, 0] }, off = { equalizer: false, eqAuto: true }
  assert.deepEqual([withAuto(own), withAuto(flat), withAuto(off)], [{ ...own, eqAuto: false }, { ...flat, equalizer: true, eqAuto: true }, off])
})

test('compartilhar: o fundo sempre cobre o cartão, emenda, e o texto cabe', () => {
  for (let i = 0; i <= 400; i++) { const d = drift(i / 400); assert.ok(d.scale - 1 >= Math.abs(d.x) && d.scale - 1 >= Math.abs(d.y), `volta ${i}`) }
  const [a, b] = [drift(0), drift(1)]
  for (const k of ['scale', 'x', 'y']) assert.ok(Math.abs(a[k] - b[k]) < 1e-9)
  const fits = t => [...t].length <= 10
  assert.deepEqual(wrap('Quando eu crescer', 2, fits), ['Quando eu', 'crescer'])
  assert.deepEqual(wrap('Quando eu crescer vou ser feliz', 2, fits), ['Quando eu', 'crescer v…'])
  assert.deepEqual(wrap('Supercalifragilístico', 3, fits), ['Supercalif', 'ragilístic', 'o'])
  assert.deepEqual([wrap('カワキヲアメクカワキヲアメク', 2, fits), wrap('', 2, fits)], [['カワキヲアメクカワキ', 'ヲアメク'], []])
  for (const c of [[255, 255, 0], [255, 255, 255], [0, 0, 0], [30, 200, 255]]) assert.ok(contrast([255, 255, 255], [1, 3, 5].map(i => parseInt(cardColor(c).slice(i, i + 2), 16))) >= 4.4)
})

test('a instalação leva só o que o programa usa', () => {
  const { build, version } = JSON.parse(readFileSync(new URL('../package.json', import.meta.url), 'utf8'))
  assert.match(version, /^\d+\.\d+\.\d+$/)
  assert.deepEqual(build.files.slice(0, 3), ['main/**', 'app/**', 'package.json'])
})

test('idiomas: nomes em português, sem repetir, e o clipe da música', () => {
  assert.deepEqual(['', 'pt', 'en', 'es', 'ja', 'zxx'].map(languageName), ['Sem idioma', 'Português', 'Inglês', 'Espanhol', 'Japonês', 'Instrumental'])
  const names = LANGUAGES.map(languageName)
  assert.equal(new Set(names).size, names.length)
  assert.deepEqual(names.filter((n, i) => n.toLowerCase() === LANGUAGES[i]), [])
  assert.equal(videoUrl({ title: 'Só & você', artist: 'Lia' }), 'https://www.youtube.com/results?search_query=Lia%20S%C3%B3%20%26%20voc%C3%AA%20clipe')
})
