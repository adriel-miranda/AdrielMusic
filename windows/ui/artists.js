// O que só os celulares a partir da 2.22.0 respondem: mixes, parecidas, versos, países, biografias e fotos.
import { effect, signal } from '@preact/signals'
import { api, hasNews, hasWorkout, library, online, say } from './state.js'
import { turns } from './world.js'

/** Guarda a última resposta e só pergunta de novo depois de [rest] ms, ou quando a biblioteca muda. */
function kept(path, pick, rest) {
  const value = signal(null)
  let at = 0, of = null, asking = null
  const load = () => asking ??= (async () => {
    if (!hasNews.value || !online.value || (of === library.value && Date.now() - at < rest)) return
    const now = library.value, { status, json } = await api('GET', path, null, 20_000)
    if (status === 200) { value.value = pick(json); at = Date.now(); of = now }
  })().finally(() => { asking = null })
  return { value, load, forget() { value.value = null; at = 0; of = null }, old() { at = 0 } }
}
const mixList = kept('/mixes', j => j.mixes, 10 * 60_000), map = kept('/world', j => j, 15_000)
export const mixes = mixList.value, loadMixes = mixList.load
export const world = map.value, loadWorld = map.load

export async function similarTo(song) {
  const { status, json } = await api('GET', `/song/${song.id}/similar`, null, 20_000)
  return status === 200 ? json.songs : null
}
/** O que toca quando a fila acaba. Nulo se o celular não respondeu. */
export async function moreAfter(song, queue) {
  if (!hasWorkout.value) return null
  const { status, json } = await api('POST', `/song/${song.id}/more`, { songs: queue }, 20_000)
  return status === 200 ? json.songs : null
}

// ---- Modo treino --------------------------------------------------------------------------------
/** As escolhas ficam enquanto o programa está aberto; a lista só muda quando a pessoa pede. */
export const workout = signal({ pace: 'RISING', minutes: 30, list: null, failed: false })
let workoutTurn = 0
export async function loadWorkout(choice = {}) {
  const turn = ++workoutTurn
  workout.value = { ...workout.value, ...choice, failed: false }
  const { pace, minutes } = workout.value
  const { status, json } = await api('GET', `/workout?pace=${pace}&minutes=${minutes}`, null, 20_000)
  if (turn === workoutTurn) workout.value = status === 200 ? { ...workout.value, list: json } : { ...workout.value, failed: true }
}
export async function findVerses(text) {
  const { status, json } = await api('GET', `/verses?q=${encodeURIComponent(text)}`, null, 15_000)
  return status === 200 ? json.found : []
}
export async function chooseCountry(artist, country, name) {
  const { status } = await api('POST', '/country', { artist, country })
  if (status !== 200) return say(status === 0 ? 'O celular não está ao alcance. Tente de novo quando ele voltar.' : 'Não foi possível mudar o país.')
  map.old(); await loadWorld()
  say(`${artist}: ${name}.`)
}

const pageTurns = turns(2), photoTurns = turns(3)
const pages = new Map(), photos = new Map()
/** Um sinal por artista. Sem resposta, só pergunta de novo com [again]: ao desenhar a tela, viraria um laço sem fim. */
function asked(all, name, again, ask) {
  if (!all.has(name)) all.set(name, signal({ state: 'new' }))
  const now = all.get(name)
  if (now.value.state === 'new' || (again && now.value.state === 'offline')) { now.value = { state: 'loading' }; ask().catch(() => ({ state: 'offline' })).then(v => { now.value = v }) }
  return now
}
export const artistPage = (name, again = false) => asked(pages, name, again, () => pageTurns(async () => {
  // Um artista que o celular ainda não conhece passa por vários acervos.
  const { status, json } = await api('GET', `/artist?name=${encodeURIComponent(name)}`, null, 90_000)
  return status !== 200 ? { state: 'offline' } : json.found ? { state: 'found', ...json } : { state: 'none' }
}))
export const artistPhoto = (name, again = false) => asked(photos, name, again, () => photoTurns(async () => {
  const response = await fetch(`phone/photo?name=${encodeURIComponent(name)}`)
  return response.ok ? { state: 'found', url: URL.createObjectURL(await response.blob()) } : { state: response.status === 404 ? 'none' : 'offline' }
}))

/** Outro celular tem outros artistas. */
export function forgetArtists() {
  for (const p of photos.values()) if (p.value.url) URL.revokeObjectURL(p.value.url)
  pages.clear(); photos.clear(); mixList.forget(); map.forget(); workoutTurn++; workout.value = { ...workout.peek(), list: null, failed: false }
}
effect(() => { if (!library.value.loaded) forgetArtists() })
