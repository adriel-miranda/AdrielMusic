import { computed, effect, signal, untracked } from '@preact/signals'
import { lineAt, parseLrc } from './lyrics.js'
import { current, position } from './player.js'
import { api, online, player as screens, say, settings, update } from './state.js'

/** { id, state: "loading" | "ready" | "none" | "internet" | "phone", text, synced, offset } da música atual. */
export const lyrics = signal({ id: null, state: 'loading' })
export const lines = computed(() => lyrics.value.state === 'ready' ? parseLrc(lyrics.value.synced) : [])
// Em uma música cortada, a posição começa no corte; os versos contam desde o início do arquivo.
export const shift = computed(() => (lyrics.value.offset ?? 0) - (current.value?.trimStart ?? 0))
export const line = computed(() => lineAt(lines.value, position.value - shift.value))

/** { state: "ready" | "working" | "download" | "portuguese" | "unknown" | "failed", verses, language } */
export const translation = signal(null)
export const verses = computed(() => settings.value.translate && translation.value?.state === 'ready' ? translation.value.verses : {})

const wanted = computed(() => (settings.value.liveLyrics || screens.open.value) && current.value ? `${current.value.id}|${current.value.title}|${current.value.artist}` : null)

export async function load() {
  const key = wanted.peek(), song = current.peek()
  if (!key) return
  if (lyrics.peek().key !== key) { lyrics.value = { key, id: song.id, state: 'loading' }; translation.value = null }
  const { status, json } = await api('GET', `/lyrics/${song.id}`, null, 30_000)
  if (wanted.peek() !== key) return
  lyrics.value = { key, id: song.id, state: status === 0 ? 'phone' : status !== 200 ? 'internet' : json.found ? 'ready' : 'none', text: json?.text, synced: json?.synced ?? '', offset: json?.offset ?? 0 }
  if (json?.translation) translation.value = { state: 'ready', verses: json.translation }
}
effect(() => { wanted.value; untracked(load) })
effect(() => { if (online.value && untracked(() => lyrics.value.state === 'phone')) untracked(load) })

export async function translate(download = false) {
  const { id, state } = lyrics.peek()
  if (state !== 'ready' || translation.peek()?.state === 'ready') return
  translation.value = { state: 'working', download }
  const { status, json } = await api('POST', `/lyrics/${id}/translate`, { download }, 180_000)
  if (lyrics.peek().id === id) translation.value = status === 200 ? json : { state: 'failed' }
}
effect(() => { if (settings.value.translate && screens.open.value && lyrics.value.state === 'ready') untracked(() => translate()) })
export const toggleTranslation = () => update({ translate: !settings.value.translate })

export async function setOffset(ms) {
  const before = lyrics.value, offset = Math.max(-600_000, Math.min(600_000, Math.round(ms)))
  lyrics.value = { ...before, offset }
  const { status } = await api('POST', `/lyrics/${before.id}/offset`, { offset })
  if (status !== 200) { if (lyrics.peek().id === before.id) lyrics.value = before; say('Não foi possível guardar o ajuste no celular.') }
}
