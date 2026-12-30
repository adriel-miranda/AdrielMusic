const SIZE = 2048, HOP = SIZE / 4, KEEP = SIZE - HOP

class Fft {
  constructor(n) {
    this.n = n
    this.cos = Float32Array.from({ length: n / 2 }, (_, i) => Math.cos(2 * Math.PI * i / n))
    this.sin = Float32Array.from({ length: n / 2 }, (_, i) => -Math.sin(2 * Math.PI * i / n))
    this.reversed = new Uint32Array(n)
    for (let i = 1; i < n; i++) this.reversed[i] = (this.reversed[i >> 1] >> 1) | (i & 1 ? n >> 1 : 0)
  }

  forward(re, im) {
    const { n, cos, sin, reversed } = this
    for (let i = 0; i < n; i++) { const j = reversed[i]; if (j > i) { let t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
    for (let size = 2; size <= n; size *= 2) {
      const half = size / 2, step = n / size
      for (let start = 0; start < n; start += size) for (let a = start, k = 0; a < start + half; a++, k += step) {
        const b = a + half
        const x = re[b] * cos[k] - im[b] * sin[k], y = re[b] * sin[k] + im[b] * cos[k]
        re[b] = re[a] - x; im[b] = im[a] - y; re[a] += x; im[a] += y
      }
    }
  }
}

/**
 * A redução de voz do celular (CenterCut, em VoiceReducer.kt), para som contínuo: em cada frequência,
 * tira o que os dois lados têm em comum e deixa os graves. O som sai sempre com o mesmo atraso, de
 * [delay] amostras, para ligar e desligar sem falhas.
 */
export class CenterCut {
  delay = SIZE
  amount = 0

  constructor(sampleRate) {
    this.fft = new Fft(SIZE)
    this.window = Float32Array.from({ length: SIZE }, (_, i) => 0.5 - 0.5 * Math.cos(2 * Math.PI * i / SIZE))
    this.band = Float32Array.from({ length: SIZE / 2 }, (_, k) => {
      const f = k * sampleRate / SIZE
      return Math.min(1, Math.max(0, (f - 136) / 68)) * Math.min(1, Math.max(0, (14_300 - f) / 3_300))
    })
    for (const name of ['left', 'right', 're', 'im', 'sumLeft', 'sumRight']) this[name] = new Float32Array(SIZE)
    this.outLeft = new Float32Array(HOP); this.outRight = new Float32Array(HOP)
    this.filled = 0
  }

  /** Troca cada amostra dos vetores pela que entrou [delay] amostras antes, já tratada. */
  process(left, right, target) {
    for (let i = 0; i < left.length; i++) {
      const at = this.filled
      this.left[KEEP + at] = left[i]; this.right[KEEP + at] = right[i]
      left[i] = this.outLeft[at]; right[i] = this.outRight[at]
      if (++this.filled === HOP) this.#frame(target)
    }
  }

  #frame(target) {
    const { left, right, re, im, window, sumLeft, sumRight } = this
    this.amount = target > this.amount ? Math.min(target, this.amount + 1 / 16) : Math.max(target, this.amount - 1 / 16)
    let scale = 1 / 1.5
    for (let i = 0; i < SIZE; i++) { re[i] = left[i] * window[i]; im[i] = right[i] * window[i] }
    if (this.amount > 0) { this.#cut(); scale /= SIZE }
    for (let i = 0; i < SIZE; i++) { sumLeft[i] += re[i] * window[i] * scale; sumRight[i] += im[i] * window[i] * scale }
    this.outLeft.set(sumLeft.subarray(0, HOP)); this.outRight.set(sumRight.subarray(0, HOP))
    for (const a of [sumLeft, sumRight, left, right]) { a.copyWithin(0, HOP); a.fill(0, KEEP) }
    this.filled = 0
  }

  #cut() {
    const { re, im, band, amount } = this
    this.fft.forward(re, im)
    for (let k = 1; k < SIZE / 2; k++) {
      const gain = band[k] * amount
      if (!gain) continue
      const m = SIZE - k
      const lr = (re[k] + re[m]) / 2, li = (im[k] - im[m]) / 2, rr = (im[k] + im[m]) / 2, ri = (re[m] - re[k]) / 2
      const common = 2 * (lr * rr + li * ri) / (lr * lr + li * li + rr * rr + ri * ri + 1e-9)
      const g = Math.min(1, Math.max(0, common * 1.2)) * gain / 2
      const cr = (lr + rr) * g, ci = (li + ri) * g
      re[k] -= cr - ci; im[k] -= ci + cr
      re[m] -= cr + ci; im[m] -= cr - ci
    }
    this.fft.forward(im, re)
  }
}

/** Descobre se a gravação é mono: aí não há lados para comparar e a voz não sai. */
export class MonoCheck {
  constructor(sampleRate) { this.sampleRate = sampleRate; this.reset() }
  reset() { this.side = this.total = this.frames = 0; this.done = false }

  /** Devolve true ou false uma única vez, quando tem certeza; antes disso, null. */
  add(left, right) {
    if (this.done) return null
    for (let i = 0; i < left.length; i++) { const d = left[i] - right[i], s = left[i] + right[i]; this.side += d * d; this.total += s * s + d * d }
    this.frames += left.length
    const stereo = this.total > 1 && this.side > this.total * 1e-3
    const mono = this.frames > 4 * this.sampleRate && this.total > this.frames * 1e-4
    if (!stereo && !mono) return null
    this.done = true
    return !stereo
  }
}
