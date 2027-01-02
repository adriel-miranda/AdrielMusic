import { computed, effect, signal, untracked } from '@preact/signals'
import { moreAfter } from './artists.js'
import { Engine } from './engine.js'
import { artistOf, albumOf } from './library.js'
import { ListenTracker } from './listening.js'
import { Queue } from './queue.js'
import { gainsFor, levelGain } from './sound.js'
import { api, clock, coverUrl, desktop, library, online, player as screens, say, setSong, setting, settings, takeSavedQueue, update, wearCover } from './state.js'

export const queue = signal(new Queue())
export const current = computed(() => { const item = queue.value.current; return item ? library.value.byId.get(item.id) ?? null : null })
export const upcoming = computed(() => { const q = queue.value, i = q.next(false); return i === null || i === q.index ? null : library.value.byId.get(q.items[i].id) ?? null })
/** O usuário quer ouvir; pode estar esperando o celular. */
export const playing = signal(false)
export const waiting = signal(false)
export const position = signal(0)
export const duration = signal(0)
/** Gravação igual nos dois lados: a voz não sai na hora. */
export const mono = signal(false)
/** { until } em milissegundos, ou { song: true } para o fim da música. */
export const sleep = signal(null)
/** Preparo do karaokê no celular, por música: { progress } ou nulo. */
export const preparing = signal(new Map())

const engine = new Engine(onEvent, value => { mono.value = value })
const now = () => performance.now()
const tracker = new ListenTracker(now, () => Date.now() + clock.value, (id, startedAt, listenedMs) => desktop.ask('send', `/listen/${id}`, { startedAt, listenedMs }))
let failures = 0
/** Parou porque o celular sumiu: volta sozinho quando ele voltar. */
let lost = null

const voice = () => screens.karaoke.value ? settings.value.karaokeVoice : 'NORMAL'
const usesPrepared = song => song.karaoke && voice() !== 'NORMAL'
const urlOf = song => `phone/song/${song.id}${usesPrepared(song) ? `?voice=${voice()}` : ''}`
const gainOf = song => setting('evenVolume') ? levelGain(song.loud) : 1
const loaded = () => engine.active.uid !== null

// ---- Tocar --------------------------------------------------------------------------------------

function start(index, { at = 0, play = true, fade = 0 } = {}) {
  const item = queue.value.items[index]
  const song = item && library.value.byId.get(item.id)
  if (!song) return stop()
  queue.value = queue.value.at(index)
  mono.value = false
  lost = null
  engine.setVoice(voice(), usesPrepared(song))
  engine.start({ uid: item.uid, song, url: urlOf(song), position: at }, { play, fade, gain: gainOf(song) })
  position.value = at
  duration.value = song.playMs
  playing.value = play
  waiting.value = play
  // Conta a partir do momento em que o som sai (evento "playing").
  tracker.playing(false)
  tracker.songChanged(song.id, song.playMs)
  if (play) api('POST', `/played/${song.id}`)
  measure(song)
  showOnSystem(song)
  save()
}

export function playSongs(songs, index = 0, { shuffle = queue.value.shuffle } = {}) {
  if (!songs.length) return
  failures = 0
  queue.value = Queue.of(songs.map(s => s.id), index, { shuffle, repeat: queue.value.repeat })
  start(queue.value.index)
}
export const playAll = (songs, shuffle) => playSongs(songs, shuffle ? -1 : 0, { shuffle })

export function toggle() {
  if (!queue.value.current) { const { songs } = library.value; if (songs.length) playAll(songs, true); return }
  playing.value ? pause() : resume()
}
export function pause() {
  playing.value = false
  waiting.value = false
  lost = null
  engine.pause()
  tracker.playing(false)
  save()
}
export function resume() {
  failures = 0
  // A fila guardada da última vez só vai buscar a música quando o usuário aperta o play.
  if (!loaded() || engine.active.audio.error) return start(queue.value.index, { at: position.value })
  playing.value = true
  engine.play()
}
function stop() {
  playing.value = waiting.value = false
  tracker.playing(false)
  engine.pause()
}

/** [auto]: a música chegou ao fim sozinha. */
function advance(auto, fade = 0) {
  if (auto && sleep.value?.song) { sleep.value = null; const next = queue.value.next(false); stop(); if (next !== null) start(next, { play: false }); return }
  const next = queue.value.next(auto)
  if (next === null) { stop(); return start(queue.value.index, { play: false }) }
  start(next, { fade })
}
export function next() { failures = 0; queue.value.next(false) === null ? say('Esta é a última da fila.') : start(queue.value.next(false), { play: playing.value || !loaded() }) }
export function previous() {
  const to = queue.value.previous()
  // Como no celular: no meio da música, volta ao começo dela.
  if (position.value > 3_000 || to === null) return seek(0)
  start(to, { play: playing.value })
}
export function playAt(index) { failures = 0; start(index) }
export function seek(ms) {
  const to = Math.min(Math.max(0, ms), Math.max(0, duration.value - 200))
  position.value = to
  if (loaded()) engine.active.position = to
  showPosition()
  save()
}

export const toggleShuffle = () => { queue.value = queue.value.toggleShuffle(); save() }
export function cycleRepeat() {
  const mode = { off: 'all', all: 'one', one: 'off' }[queue.value.repeat]
  queue.value = queue.value.setRepeat(mode)
  save()
}
export function playNext(songs) {
  if (!queue.value.items.length) return playSongs(songs)
  queue.value = queue.value.playNext(songs.map(s => s.id)); save()
  say(songs.length === 1 ? `“${songs[0].title}” toca em seguida.` : `${songs.length} músicas tocam em seguida.`)
}
export function enqueue(songs) {
  if (!queue.value.items.length) return playSongs(songs)
  queue.value = queue.value.add(songs.map(s => s.id)); save()
  say(songs.length === 1 ? `“${songs[0].title}” entrou na fila.` : `${songs.length} músicas entraram na fila.`)
}
export function removeFromQueue(uid) {
  const wasCurrent = queue.value.current?.uid === uid
  queue.value = queue.value.remove(uid)
  if (wasCurrent) queue.value.items.length ? start(queue.value.index, { play: playing.value }) : clear()
  save()
}
export const moveInQueue = (from, to) => { queue.value = queue.value.move(from, to); save() }
function clear() {
  stop()
  for (const deck of engine.decks) deck.unload()
  queue.value = new Queue({ repeat: queue.value.repeat })
  tracker.songChanged(null)
  position.value = duration.value = 0
  screens.open.value = screens.karaoke.value = false
  showOnSystem(null)
}

// ---- O que acontece durante a música --------------------------------------------------------------

function onEvent(deck, event) {
  if (deck !== engine.active) {
    // A próxima não carregou: será pedida de novo na vez dela.
    if (event === 'error') deck.unload()
    return
  }
  if (event === 'playing') { failures = 0; waiting.value = false; if (playing.value) tracker.playing(true); showPosition() }
  if (event === 'waiting' && playing.value) { waiting.value = true; tracker.playing(false) }
  if (event === 'ended') advance(true)
  if (event === 'error') problem(deck)
}

async function problem(deck) {
  const song = deck.song, uid = deck.uid
  const at = position.value
  tracker.playing(false)
  const { status } = await api('GET', `/karaoke/${song.id}`)
  if (engine.active !== deck || deck.uid !== uid) return
  deck.unload()
  if (status === 0) {
    waiting.value = false
    if (playing.value) { lost = { uid, at, retry: Date.now() + 2_000 }; say('O celular saiu do alcance. A música continua assim que ele voltar.') }
    return
  }
  if (!playing.value) return
  say(status === 404 ? `“${song.title}” não está mais no celular.` : song.away ? `“${song.title}” está só no Google Drive e o celular não conseguiu baixá-la agora. Confira a internet dele.` : song.missing ? `O arquivo de “${song.title}” não foi encontrado no celular.` : `Não foi possível tocar “${song.title}” no computador. O arquivo pode ter sido apagado ou estar em um formato que só o celular toca.`)
  if (++failures >= 3 || queue.value.items.length < 2 || queue.value.next(false) === null) return stop()
  start(queue.value.next(false))
}

function tick() {
  if (!loaded()) return
  const deck = engine.active
  duration.value = deck.duration
  if (!deck.audio.seeking) position.value = Math.min(deck.position, deck.duration || Infinity)
  if (!playing.value) return
  const left = (deck.duration - deck.position) / settings.value.speed
  if (!(deck.duration > 0) || deck.audio.paused) return
  const upNext = queue.value.next(true)
  const item = upNext === null ? null : queue.value.items[upNext]
  const song = item && library.value.byId.get(item.id)
  if (song && left < 25_000 && !sleep.value?.song) engine.prepare({ uid: item.uid, song, url: urlOf(song) })
  const fade = song && !sleep.value?.song && queue.value.repeat !== 'one' ? Math.min(settings.value.crossfade * 1000, deck.duration / 3, song.playMs / 3) : 0
  if (fade > 300 && left <= fade) return advance(true, fade / 1000)
  // O corte feito no celular termina antes do arquivo.
  if (deck.song.trimEnd > 0 && left < 60) advance(true)
}
setInterval(tick, 50)

/** Na última da fila, põe músicas parecidas depois dela. */
let asked = { uid: null, until: 0 }
async function keepPlaying() {
  const isEnding = () => settings.value.keepPlaying && playing.value && queue.value.repeat === 'off' && queue.value.next(false) === null && !sleep.value?.song
  const song = current.value, uid = queue.value.current?.uid
  // Três segundos depois de começar: quem está só pulando músicas não enche a fila.
  if (!song || !online.value || !isEnding() || position.value < 3_000 || (asked.uid === uid && Date.now() < asked.until)) return
  asked = { uid, until: Date.now() + 15_000 }
  const more = (await moreAfter(song, queue.value.items.map(i => i.id)))?.filter(id => library.value.byId.has(id))
  if (!more?.length || !isEnding() || queue.value.current?.uid !== uid) return
  queue.value = queue.value.add(more)
  save()
}

let saves = 0, stuck = 0
setInterval(() => {
  tracker.tick()
  keepPlaying()
  if (lost && online.value && Date.now() > lost.retry) {
    if (queue.value.current?.uid === lost.uid) start(queue.value.index, { at: lost.at })
    else lost = null
  }
  // A conexão caiu sem avisar: em vez de esperar para sempre, trata como falha.
  stuck = waiting.value && loaded() ? stuck + 1 : 0
  // Uma que está só no Google Drive é baixada pelo celular antes de começar.
  if (stuck > (current.value?.away ? 90 : 12)) { stuck = 0; problem(engine.active) }
  if (playing.value && ++saves % 5 === 0) save()
  const s = sleep.value
  if (s?.until && Date.now() >= s.until) { sleep.value = null; if (playing.value) goodNight() }
}, 1_000)

/** O timer baixa o som aos poucos antes de parar. */
function goodNight() {
  engine.setVolume(0)
  const deck = engine.active
  engine.master.gain.cancelScheduledValues(0)
  engine.master.gain.setTargetAtTime(0, engine.context.currentTime, 1.2)
  setTimeout(() => { if (engine.active === deck) pause(); applyVolume() }, 5_000)
}

/** Mede no celular o volume das músicas que ele ainda não mediu. */
async function measure(song) {
  if (!setting('evenVolume') || song.loud !== null) return
  const { status, json } = await api('GET', `/loudness/${song.id}`, null, 30_000)
  if (status !== 200) return
  setSong(song.id, { loud: json.loud })
  if (current.value?.id === song.id && setting('evenVolume')) engine.setLevel(levelGain(json.loud))
}

// ---- Ajustes que valem na hora --------------------------------------------------------------------

const applyVolume = () => engine.setVolume(settings.value.muted ? 0 : settings.value.volume)
effect(applyVolume)
effect(() => engine.setSpeed(settings.value.speed))
const equalizing = computed(() => gainsFor(settings.value, current.value))
effect(() => engine.setEqualizer(equalizing.value))
effect(() => { const on = setting('evenVolume'), song = untracked(() => current.value); if (song) { engine.setLevel(on ? levelGain(song.loud) : 1); untracked(() => measure(song)) } })

/** Com o karaokê aberto, a música preparada toca na versão sem voz, do mesmo ponto; nas outras, a voz é reduzida na hora. */
effect(() => {
  const song = current.value
  voice()
  untracked(() => {
    if (!song || !loaded()) return
    engine.setVoice(voice(), usesPrepared(song))
    if (engine.active.url === urlOf(song)) return
    const item = queue.value.current
    if (engine.active.uid !== item.uid) return
    engine.start({ uid: item.uid, song, url: urlOf(song), position: engine.active.position }, { play: playing.value, gain: gainOf(song) })
  })
})

export function setVolume(volume) { update({ volume, muted: false }) }
export const toggleMute = () => update({ muted: !settings.value.muted })

// A biblioteca mudou no celular: a fila esquece o que saiu.
effect(() => {
  const { byId, loaded: known } = library.value
  untracked(() => {
    if (!known) { if (queue.value.items.length) clear(); return }
    const before = queue.value.current?.uid
    const kept = queue.value.keep(id => byId.has(id))
    if (kept === queue.value) return
    queue.value = kept
    if (kept.current?.uid !== before) kept.items.length ? start(kept.index, { play: playing.value }) : clear()
  })
})

effect(() => { wearCover(current.value?.cover ?? null) })

// ---- Karaokê preparado no celular -------------------------------------------------------------------

export async function prepareKaraoke(song) {
  if (preparing.value.has(song.id)) {
    await api('POST', `/karaoke/${song.id}/cancel`)
    setPreparing(song.id, null)
    return say('Preparo cancelado.')
  }
  const { status } = await api('POST', `/karaoke/${song.id}`)
  if (status !== 200) return say(status === 0 ? 'O celular não está ao alcance.' : 'Não foi possível preparar o karaokê.')
  setPreparing(song.id, { progress: null })
  say('O celular está preparando o karaokê. Deixe-o ligado e por perto.')
  follow(song)
}
function setPreparing(id, value) { const map = new Map(preparing.value); value ? map.set(id, value) : map.delete(id); preparing.value = map }
async function follow(song) {
  while (preparing.value.has(song.id)) {
    await new Promise(done => setTimeout(done, 3_000))
    const { status, json } = await api('GET', `/karaoke/${song.id}`)
    if (!preparing.value.has(song.id)) return
    if (status !== 200) continue
    if (json.working) { setPreparing(song.id, { progress: json.progress }); continue }
    setPreparing(song.id, null)
    if (json.ready) { setSong(song.id, { karaoke: true }); say(`Karaokê de “${song.title}” pronto.`) } else say(`Não foi possível preparar o karaokê de “${song.title}”.`)
  }
}

// ---- Teclas de mídia, janela e fila guardada ---------------------------------------------------------

let coverBlob = null
async function showOnSystem(song) {
  const session = navigator.mediaSession
  if (!song) { session.metadata = null; return }
  const about = { title: song.title, artist: artistOf(song), album: song.album.trim() ? albumOf(song) : '' }
  session.metadata = new MediaMetadata(about)
  if (!song.cover) return
  try {
    const blob = await (await fetch(coverUrl(song.cover))).blob()
    if (current.value?.id !== song.id) return
    if (coverBlob) URL.revokeObjectURL(coverBlob)
    coverBlob = URL.createObjectURL(blob)
    session.metadata = new MediaMetadata({ ...about, artwork: [{ src: coverBlob, sizes: '512x512', type: blob.type }] })
  } catch { /* fica sem a capa */ }
}
function showPosition() {
  const total = duration.value / 1000
  if (total > 0) try { navigator.mediaSession.setPositionState({ duration: total, playbackRate: settings.value.speed, position: Math.min(total, position.value / 1000) }) } catch { /* duração ainda desconhecida */ }
}
const actions = { play: resume, pause, stop: pause, nexttrack: next, previoustrack: previous, seekto: d => seek(d.seekTime * 1000), seekforward: () => seek(position.value + 10_000), seekbackward: () => seek(position.value - 10_000) }
for (const [name, action] of Object.entries(actions)) navigator.mediaSession.setActionHandler(name, action)
desktop.on('command', name => ({ toggle, next, previous })[name]?.())
effect(() => {
  const song = current.value
  navigator.mediaSession.playbackState = !song ? 'none' : playing.value ? 'playing' : 'paused'
  desktop.ask('playing', { playing: playing.value, title: song?.title ?? null, artist: song ? artistOf(song) : null })
})

let restored = false
function save() { if (restored) desktop.ask('save', 'queue', settings.value.rememberQueue && queue.value.items.length ? queue.value.save(position.value) : null) }
effect(() => { settings.value.rememberQueue; untracked(save) })
addEventListener('pagehide', () => { tracker.playing(false); save() })

export function restore() {
  const saved = takeSavedQueue()
  restored = true
  if (!saved || !settings.value.rememberQueue) return
  queue.value = Queue.restore(saved).keep(id => library.value.byId.has(id))
  const song = current.value
  if (!song) return
  position.value = song.id === saved.ids[saved.index] ? saved.position : 0
  duration.value = song.playMs
  tracker.songChanged(song.id, song.playMs)
  showOnSystem(song)
}
