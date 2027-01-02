import { batch, computed, effect, signal } from '@preact/signals'
import { appTheme, brandColors, coverTheme, cssColors, mainColors } from './colors.js'
import { buildLibrary, languageName, songCount } from './library.js'
import { goals, listeningHistory, readListens } from './listening.js'
import { withAuto } from './sound.js'

export const desktop = window.desktop

// ---- Ajustes ------------------------------------------------------------------------------------
const DEFAULTS = {
  theme: null, accent: null, effects: true, sort: 'TITLE', volume: 0.8, muted: false, speed: 1, crossfade: 0, evenVolume: null,
  equalizer: true, eqAuto: true, eqGains: [0, 0, 0, 0, 0], liveLyrics: true, translate: false, rememberQueue: true, karaokeVoice: 'OFF', keepPlaying: true,
}
export const settings = signal(DEFAULTS)
export function update(change) {
  settings.value = { ...settings.value, ...change }
  desktop.ask('save', 'settings', settings.value)
}

// ---- Celular ------------------------------------------------------------------------------------
export const phone = signal({ state: 'connecting', name: null })
export const online = computed(() => phone.value.state === 'online')
export const clock = signal(0)
const data = signal(null)
export const library = computed(() => buildLibrary(data.value, settings.value.sort))
/** Tema, destaque e volume equilibrado começam como estão no celular, até o usuário mudar aqui. */
export const fromPhone = computed(() => data.value?.settings ?? {})
export const setting = name => settings.value[name] ?? fromPhone.value[name] ?? { theme: 'DARK', accent: 'PURPLE', evenVolume: false }[name]

export const api = (method, path, body, timeout) => desktop.ask('api', method, path, body, timeout)

/** Se o celular já informa os gêneros: a partir da versão 2.9.0 dele. */
export const hasGenres = computed(() => library.value.genres.length > 0)

/** E os idiomas: a partir da 2.10.0. */
export const hasLanguages = computed(() => library.value.languages.length > 0)

/** E os mixes, países e biografias: a partir da 2.22.0. */
export const hasNews = computed(() => data.value?.news >= 1)

/** E o modo treino e o tocar sem parar: a partir da 2.25.0. */
export const hasWorkout = computed(() => data.value?.news >= 2)
/** O que está marcado para ficar offline no celular: "favoritas", "p:3" (playlist) e "s:12" (música). Nulo sem o Google Drive ligado nele. */
export const offline = computed(() => Array.isArray(data.value?.offline) ? new Set(data.value.offline) : null)

/** Muda aqui na hora e manda ao celular; se ele recusar, volta ao que era. */
async function change(edit, path, body, failed) {
  const before = data.value
  data.value = edit(before)
  const { status, json } = await api('POST', path, body)
  if (status === 200) return json ?? {}
  data.value = before
  say(status === 0 ? 'O celular não está ao alcance. Tente de novo quando ele voltar.' : failed)
  return false
}
const editSong = (id, fields) => d => ({ ...d, songs: d.songs.map(s => s.id === id ? { ...s, ...fields } : s) })
const editPlaylist = (id, edit) => d => ({ ...d, playlists: d.playlists.map(p => p.id === id ? { ...p, songs: edit(p.songs) } : p) })

export const setFavorite = (song, on) => change(editSong(song.id, { favorite: on ? Date.now() : 0 }), `/favorite/${song.id}`, { on }, 'Não foi possível mudar a favorita.')
export async function keepOffline(item, name, on) {
  const mark = d => ({ ...d, offline: on ? [...d.offline, item] : d.offline.filter(i => i !== item) })
  if (await change(mark, '/offline', { item, on }, 'Não foi possível mudar isso no celular.')) say(on ? `${name} fica no celular, com a qualidade original. O que já saiu dele volta do Google Drive.` : `${name} não fica mais guardada de propósito no celular.`)
}
/** O item do menu, só quando o celular usa o Google Drive. */
export const offlineItem = (item, name) => offline.value && (on => ({ icon: on ? 'offline_pin' : 'download_for_offline', label: on ? 'Não manter mais offline no celular' : 'Manter offline no celular', run: () => keepOffline(item, name, !on) }))(offline.value.has(item))
export async function setGenre(songs, genre) {
  const ids = new Set(songs.map(s => s.id)), one = songs.length === 1 && `“${songs[0].title}”`
  const mark = ids => d => ({ ...d, songs: d.songs.map(s => ids.has(s.id) ? { ...s, genre } : s) })
  const done = await change(mark(ids), '/genre', { songs: [...ids], genre }, 'Não foi possível mudar o gênero.')
  if (!done) return
  // As do mesmo artista que estavam sem gênero acompanham.
  const others = done.others ?? []
  if (others.length) data.value = mark(new Set(others))(data.value)
  say((genre ? `${one ? `${one} agora é` : `${songs.length} músicas agora são`} ${genre}.` : one ? `${one} ficou sem gênero.` : `${songs.length} músicas ficaram sem gênero.`)
    + (others.length ? ` Também em ${songCount(others.length)} do mesmo artista, sem gênero até agora.` : ''))
}
export async function setLanguage(songs, language) {
  const ids = new Set(songs.map(s => s.id)), mark = ids => d => ({ ...d, songs: d.songs.map(s => ids.has(s.id) ? { ...s, language } : s) })
  const done = await change(mark(ids), '/language', { songs: [...ids], language }, 'Não foi possível mudar o idioma.')
  if (!done) return
  // As do mesmo artista que estavam sem idioma acompanham.
  const others = done.others?.length ?? 0
  if (others) data.value = mark(new Set(done.others))(data.value)
  say(`${songs.length === 1 ? `“${songs[0].title}”` : songCount(songs.length)}: ${language ? languageName(language) : 'sem idioma'}.` + (others ? ` Também em ${songCount(others)} que estavam sem idioma.` : ''))
}
export const setSong = (id, fields) => { data.value = data.value && editSong(id, fields)(data.value) }

export async function addToPlaylist(playlist, songs) {
  const added = songs.filter(s => !playlist.songs.some(p => p.id === s.id)).map(s => s.id)
  if (!added.length) return say(songs.length === 1 ? `“${songs[0].title}” já está em “${playlist.name}”.` : `Essas músicas já estão em “${playlist.name}”.`)
  if (await change(editPlaylist(playlist.id, list => [...list, ...added]), `/playlist/${playlist.id}/add`, { songs: added }, 'Não foi possível adicionar.')) say(`${added.length === 1 ? 'Música adicionada' : `${added.length} músicas adicionadas`} a “${playlist.name}”.`)
}
export async function removeFromPlaylist(playlist, song) {
  if (await change(editPlaylist(playlist.id, list => list.filter(id => id !== song.id)), `/playlist/${playlist.id}/remove`, { songs: [song.id] }, 'Não foi possível tirar.')) say(`“${song.title}” saiu de “${playlist.name}”.`)
}
export async function createPlaylist(name, songs = []) {
  const { status, json } = await api('POST', '/playlists', { name, songs: songs.map(s => s.id) })
  if (status !== 200) { say(status === 0 ? 'O celular não está ao alcance. Tente de novo quando ele voltar.' : 'Não foi possível criar a playlist.'); return null }
  data.value = { ...data.value, playlists: [...data.value.playlists, { id: json.id, name: name.trim(), cover: null, songs: songs.map(s => s.id) }] }
  return json.id
}

// ---- Histórico ----------------------------------------------------------------------------------
const listens = signal(null)
/** O gênero de cada música, para as estatísticas. */
const genreOf = computed(() => new Map(library.value.songs.filter(s => s.genre).map(s => [s.id, s.genre])))
export const history = computed(() => listens.value && listeningHistory(listens.value, genreOf.value))
export const achievements = computed(() => listens.value && goals(listens.value, new Date(), genreOf.value))
let listensAt = 0
export async function loadListens() {
  if (Date.now() - listensAt < 20_000) return
  listensAt = Date.now()
  const { status, json } = await api('GET', '/listens')
  if (status === 200) listens.value = readListens(json)
  else listensAt = 0
}

// ---- Navegação ----------------------------------------------------------------------------------
const past = signal([]), future = signal([])
export const route = signal({ page: 'home' })
export const canBack = computed(() => past.value.length > 0)
export const canForward = computed(() => future.value.length > 0)
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b)

/** Cada página guarda onde estava a rolagem, para o Voltar cair no mesmo ponto. */
const keepScroll = () => ({ ...route.value, scroll: document.querySelector('.page')?.scrollTop ?? 0 })
export function go(page, params = {}) {
  const next = { page, ...params }
  player.open.value = false
  const { scroll, ...now } = route.value
  if (same(next, now)) return
  batch(() => { past.value = [...past.value, keepScroll()].slice(-50); future.value = []; route.value = next })
}
export function back() {
  const to = past.value.at(-1)
  if (to) batch(() => { future.value = [keepScroll(), ...future.value]; past.value = past.value.slice(0, -1); route.value = to })
}
export function forward() {
  const to = future.value[0]
  if (to) batch(() => { past.value = [...past.value, keepScroll()]; future.value = future.value.slice(1); route.value = to })
}
export function clearHistory() { batch(() => { past.value = []; future.value = []; route.value = { page: 'home' } }) }
/** A pesquisa muda a página sem encher o Voltar de cada letra digitada. */
export function setQuery(query) {
  if (route.value.page === 'search') { if (query) route.value = { page: 'search', query }; else back() } else if (query) go('search', { query })
}

// ---- Avisos, menus e janelas --------------------------------------------------------------------
export const toast = signal(null)
let toastTimer
export function say(text) {
  toast.value = { text, at: Date.now() }
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { toast.value = null }, 4_500)
}
export const menu = signal(null)
export const dialog = signal(null)
/** Tela de reprodução aberta, o painel dela ("lyrics" ou "queue") e o karaokê. */
export const player = { open: signal(false), panel: signal('lyrics'), karaoke: signal(false) }

// ---- Cores --------------------------------------------------------------------------------------
const systemDark = matchMedia('(prefers-color-scheme: dark)')
const systemIsDark = signal(systemDark.matches)
systemDark.addEventListener('change', e => { systemIsDark.value = e.matches })
export const theme = computed(() => appTheme(setting('theme'), setting('accent'), systemIsDark.value))

const cover = signal({ name: null, colors: brandColors })
const known = new Map()
export async function dressAs(name) {
  if (!name) { cover.value = { name: null, colors: brandColors }; return }
  if (!known.has(name)) known.set(name, readColors(name).catch(() => { known.delete(name); return null }))
  const colors = await known.get(name)
  wanted === name && (cover.value = colors ? { name, colors } : { name: null, colors: brandColors })
}
let wanted = null
export function wearCover(name) { wanted = name; return dressAs(name) }

async function readColors(name) {
  const image = new Image()
  image.src = coverUrl(name)
  await image.decode()
  const canvas = new OffscreenCanvas(48, 48)
  const c = canvas.getContext('2d', { willReadFrequently: true })
  c.drawImage(image, 0, 0, 48, 48)
  return mainColors(c.getImageData(0, 0, 48, 48).data)
}
export const coverUrl = name => `phone/cover/${name}`
export const playerColors = computed(() => cover.value.colors)
export const playerTheme = computed(() => cover.value.name ? coverTheme(theme.value, cover.value.colors) : theme.value)

effect(() => {
  for (const [name, value] of Object.entries(cssColors(theme.value))) document.documentElement.style.setProperty(name, value)
  document.documentElement.style.colorScheme = theme.value.dark ? 'dark' : 'light'
})
effect(() => {
  const t = player.open.value ? playerTheme.value : theme.value
  desktop.ask('colors', { background: theme.value.background, text: t.text, dark: theme.value.dark })
})

// ---- Começo -------------------------------------------------------------------------------------
export const ready = signal(false)
export const version = signal('')
let savedQueue = null
export const takeSavedQueue = () => { const q = savedQueue; savedQueue = null; return q }

export async function start() {
  desktop.on('status', s => { phone.value = s })
  desktop.on('library', l => { data.value = l; if (l) listensAt = Math.min(listensAt, Date.now() - 15_000) })
  const first = await desktop.ask('start')
  savedQueue = first.queue
  batch(() => {
    settings.value = { ...DEFAULTS, ...withAuto(first.settings) }
    data.value = first.library
    phone.value = first.status
    clock.value = first.clock
    version.value = first.version
    ready.value = true
  })
}
export function forgetPhone() { batch(() => { data.value = null; listens.value = null; listensAt = 0 }); clearHistory(); return desktop.ask('forget') }
