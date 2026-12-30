import { BANDS, preamp, Q, volumeGain } from './sound.js'

const CUT = { NORMAL: 0, LOW: 0.7, OFF: 1 }

/** Um tocador. Há dois: enquanto um toca, o outro adianta a próxima música e faz a transição. */
class Deck {
  constructor(engine, node) {
    this.engine = engine
    this.audio = new Audio()
    this.audio.preload = 'auto'
    this.level = engine.context.createGain()
    this.fade = engine.context.createGain()
    engine.context.createMediaElementSource(this.audio).connect(this.level).connect(this.fade).connect(node)
    this.uid = null
    this.url = null
    this.song = null
    for (const event of ['playing', 'waiting', 'ended', 'error', 'pause']) this.audio.addEventListener(event, () => { if (this.uid !== null) engine.onEvent(this, event) })
  }

  load({ uid, song, url, position = 0 }) {
    clearTimeout(this.stopping)
    Object.assign(this, { uid, song, url })
    this.audio.src = url
    const start = (song.trimStart + position) / 1000
    if (start > 0) this.audio.currentTime = start
    this.audio.playbackRate = this.audio.defaultPlaybackRate = this.engine.speed
  }

  get position() { return Math.max(0, this.audio.currentTime * 1000 - (this.song?.trimStart ?? 0)) }
  set position(ms) { this.audio.currentTime = (this.song.trimStart + ms) / 1000 }
  /** O celular sabe a duração; se não souber, vale a do próprio arquivo. */
  get duration() { return this.song?.playMs || (Number.isFinite(this.audio.duration) ? this.audio.duration * 1000 - (this.song?.trimStart ?? 0) : 0) }

  play() { return this.audio.play().catch(() => { /* trocada antes de começar; os erros chegam pelo evento */ }) }
  pause() { this.audio.pause() }

  unload() {
    clearTimeout(this.stopping)
    this.uid = this.url = this.song = null
    this.audio.pause()
    // Solta a conexão com o celular.
    this.audio.removeAttribute('src')
    this.audio.load()
  }

  ramp(node, value, seconds) {
    const now = this.engine.context.currentTime
    node.gain.cancelScheduledValues(now)
    node.gain.setValueAtTime(node.gain.value, now)
    node.gain.linearRampToValueAtTime(value, now + seconds)
  }

  fadeIn(seconds) {
    const now = this.engine.context.currentTime
    this.fade.gain.cancelScheduledValues(now)
    if (seconds > 0) this.fade.gain.setValueCurveAtTime(Float32Array.from({ length: 32 }, (_, i) => Math.sin(i / 31 * Math.PI / 2)), now, seconds)
    else this.fade.gain.setValueAtTime(1, now)
  }

  fadeOut(seconds) {
    const now = this.engine.context.currentTime, from = this.fade.gain.value
    this.fade.gain.cancelScheduledValues(now)
    this.fade.gain.setValueCurveAtTime(Float32Array.from({ length: 32 }, (_, i) => from * Math.cos(i / 31 * Math.PI / 2)), now, Math.max(0.02, seconds))
    // Quem está saindo não avisa mais nada.
    this.uid = null
    clearTimeout(this.stopping)
    this.stopping = setTimeout(() => this.unload(), seconds * 1000 + 60)
  }
}

/** Os dois tocadores, a redução de voz, o equalizador e o volume. */
export class Engine {
  speed = 1

  constructor(onEvent, onMono) {
    this.onEvent = onEvent
    this.context = new AudioContext({ latencyHint: 'playback' })
    const c = this.context
    this.bus = c.createGain()
    this.filters = BANDS.map(([frequency]) => new BiquadFilterNode(c, { type: 'peaking', frequency, Q, gain: 0 }))
    this.preamp = c.createGain()
    this.master = c.createGain()
    this.bus.connect(this.filters[0])
    ;[...this.filters, this.preamp, this.master, c.destination].reduce((a, b) => a.connect(b))
    this.decks = [new Deck(this, this.bus), new Deck(this, this.bus)]
    this.amount = 0
    this.ready = c.audioWorklet.addModule('voice-worklet.js').then(() => {
      this.voice = new AudioWorkletNode(c, 'voice', { channelCount: 2, channelCountMode: 'explicit', outputChannelCount: [2] })
      this.voice.port.onmessage = ({ data }) => onMono(data.mono)
      this.voice.port.postMessage({ amount: this.amount })
      this.bus.disconnect()
      this.bus.connect(this.voice).connect(this.filters[0])
    }).catch(e => console.error('Redução de voz indisponível', e))
  }

  get active() { return this.decks[0] }
  get idle() { return this.decks[1] }

  /** Passa para outra música, com transição de [fade] segundos, e devolve o tocador dela. */
  start(item, { fade = 0, play = true, gain = 1 } = {}) {
    const prepared = this.idle.uid === item.uid && this.idle.url === item.url && !item.position
    this.decks.reverse()
    const next = this.active, old = this.idle
    if (!prepared) next.load(item)
    next.ramp(next.level, gain, 0.01)
    next.fadeIn(fade)
    if (old.uid !== null) old.fadeOut(fade || 0.02)
    this.voice?.port.postMessage({ song: true })
    if (play) this.play()
    return next
  }

  prepare(item) {
    if (this.idle.uid === item.uid && this.idle.url === item.url) return
    // O outro ainda está terminando a transição.
    if (!this.idle.audio.paused) return
    this.idle.load(item)
  }

  play() {
    clearTimeout(this.sleeping)
    this.context.resume()
    return this.active.play()
  }

  pause() {
    this.active.pause()
    if (this.idle.uid === null && this.idle.audio.src) this.idle.unload()
    // Parado de vez, libera a saída de som para o Windows poder suspender o computador.
    clearTimeout(this.sleeping)
    this.sleeping = setTimeout(() => this.context.suspend(), 3_000)
  }

  setLevel(gain) { if (this.active.uid !== null) this.active.ramp(this.active.level, gain, 0.4) }
  setSpeed(speed) { this.speed = speed; for (const d of this.decks) d.audio.playbackRate = d.audio.defaultPlaybackRate = speed }
  setVolume(volume) { this.master.gain.setTargetAtTime(volumeGain(volume), this.context.currentTime, 0.02) }
  setVoice(mode, prepared) { this.amount = prepared ? 0 : CUT[mode] ?? 0; this.voice?.port.postMessage({ amount: this.amount }) }

  setEqualizer(gains) {
    const now = this.context.currentTime
    this.filters.forEach((f, i) => f.gain.setTargetAtTime(gains?.[i] ?? 0, now, 0.03))
    this.preamp.gain.setTargetAtTime(gains ? preamp(gains, this.context.sampleRate) : 1, now, 0.03)
  }
}
