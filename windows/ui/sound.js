import { soundStyle } from './genres.js'

/** Faixas do equalizador, iguais às do celular. */
export const BANDS = [[60, 'Graves'], [230, 'Médio-graves'], [910, 'Médios'], [3_600, 'Médio-agudos'], [14_000, 'Agudos']]
export const MAX_DB = 12
export const PRESETS = [
  ['Normal', [0, 0, 0, 0, 0]], ['Mais graves', [7, 4, 0, 0, 0]], ['Mais agudos', [0, 0, 0, 4, 7]], ['Voz', [-4, -1, 4, 4, 0]],
  ['Rock', [5, 2, -2, 3, 5]], ['Pop', [-1, 2, 4, 2, -1]], ['Eletrônica', [6, 3, -1, 2, 5]], ['Acústico', [3, 1, 1, 3, 3]],
]
export const Q = 0.8
export const presetName = gains => PRESETS.find(([, g]) => g.every((v, i) => v === gains[i]))?.[0] ?? 'Personalizado'

/** O ajuste do gênero da música; normal quando nenhum combina. */
export const styleOf = song => PRESETS.find(([name]) => name === soundStyle(song)) ?? PRESETS[0]
/** Os ganhos para esta música: os do gênero dela, no automático, ou os escolhidos pela pessoa. Nulo: som original. */
export function gainsFor(settings, song) {
  const gains = settings.eqAuto ? styleOf(song)[1] : settings.eqGains
  return settings.equalizer && gains.some(g => g) ? gains : null
}
/** Quem já tinha um ajuste próprio continua com ele; para os outros, o automático começa ligado. */
export const withAuto = saved => !saved || saved.eqAuto !== undefined ? saved : saved.equalizer && saved.eqGains?.some(g => g) ? { ...saved, eqAuto: false } : { ...saved, equalizer: true, eqAuto: true }

/** Quanto um filtro de sino multiplica uma frequência (a mesma fórmula RBJ que o navegador usa). */
export function response(center, gainDb, frequency, sampleRate) {
  const a = 10 ** (gainDb / 40), w0 = 2 * Math.PI * center / sampleRate, alpha = Math.sin(w0) / (2 * Q)
  const b = [1 + alpha * a, -2 * Math.cos(w0), 1 - alpha * a], d = [1 + alpha / a, -2 * Math.cos(w0), 1 - alpha / a]
  const w = 2 * Math.PI * frequency / sampleRate
  const size = c => Math.hypot(c[0] + c[1] * Math.cos(w) + c[2] * Math.cos(2 * w), c[1] * Math.sin(w) + c[2] * Math.sin(2 * w))
  return size(b) / size(d)
}

/** Abaixa o conjunto na medida do maior reforço (as faixas se somam), para o som não distorcer. */
export function preamp(gains, sampleRate) {
  let peak = 1
  for (let i = 0; i <= 60; i++) {
    const f = 20 * 1000 ** (i / 60)
    peak = Math.max(peak, gains.reduce((t, g, k) => g ? t * response(BANDS[k][0], g, f, sampleRate) : t, 1))
  }
  return 1 / peak
}

/** Volume equilibrado: só abaixa as gravações mais altas que -16 LUFS. */
export const levelGain = lufs => lufs === null || lufs === undefined ? 1 : Math.min(1, Math.max(0.05, 10 ** ((-16 - lufs) / 20)))

/** O controle vai de 0 a 1; o ouvido percebe o volume em curva. */
export const volumeGain = volume => volume ** 2
