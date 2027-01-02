// O mapa-múndi, igual ao do celular: contornos do Natural Earth, de domínio público, na projeção de Robinson.
import { searchable } from './library.js'

/** As medidas são as do arquivo: de −32000 a 32000, do oeste ao leste. */
export const HALF_WIDTH = 32_000, HALF_HEIGHT = 16_230, MOST_ZOOM = 60
/** O Vaticano some dentro da Itália: bem de perto, ele vem antes. */
const TINY = 30

/** Lê app/mundo.bin, feito por tools/mapa.py. */
export function readWorld(buffer) {
  const data = new DataView(buffer)
  let at = 0
  const count = () => { at += 2; return data.getUint16(at - 2) }
  const number = () => { at += 2; return data.getInt16(at - 2) }
  const list = (size, read) => Array.from({ length: size }, read)
  const rings = () => list(count(), () => Float32Array.from({ length: count() * 2 }, number))
  const countries = list(count(), () => {
    const code = String.fromCharCode(data.getUint8(at++), data.getUint8(at++)).trim()
    const country = { code, x: number(), y: number(), simple: rings(), detailed: rings() }
    let left = Infinity, top = Infinity, right = -Infinity, bottom = -Infinity
    for (const ring of country.detailed) for (let i = 0; i < ring.length; i += 2) { left = Math.min(left, ring[i]); right = Math.max(right, ring[i]); top = Math.min(top, ring[i + 1]); bottom = Math.max(bottom, ring[i + 1]) }
    return { ...country, bounds: { left, top, right, bottom } }
  })
  const [outline, ...grid] = rings()
  return { countries, outline, grid, byCode: new Map(countries.filter(c => c.code).map(c => [c.code, c])) }
}

/** Um país dentro de outro, como o Lesoto, é um buraco no de fora: cada contorno cruzado inverte a resposta. */
function contains({ bounds, detailed }, x, y) {
  if (x < bounds.left || x > bounds.right || y < bounds.top || y > bounds.bottom) return false
  let inside = false
  for (const ring of detailed) for (let i = 0, j = ring.length - 2; i < ring.length; j = i, i += 2) {
    const y1 = ring[i + 1], y2 = ring[j + 1]
    if (y1 > y !== y2 > y && x < (ring[j] - ring[i]) * (y - y1) / (y2 - y1) + ring[i]) inside = !inside
  }
  return inside
}

/** O país deste ponto ou, se for no mar, o mais próximo a até [reach]: uma ilha pequena é difícil de acertar. */
export function countryAt(world, x, y, reach) {
  const all = [...world.byCode.values()], far = c => Math.hypot(c.x - x, c.y - y)
  const near = all.reduce((best, c) => !best || far(c) < far(best) ? c : best, null)
  return all.find(c => c.bounds.right - c.bounds.left < TINY && far(c) <= Math.min(reach / 2, TINY)) ?? all.find(c => contains(c, x, y)) ?? (near && far(near) <= reach ? near : null)
}

/** Onde o mapa está: zoom 1 mostra o mundo inteiro; x e y são o ponto do mapa no meio da tela. */
export class MapView {
  zoom = 1; x = 0; y = 0; width = 0; height = 0
  /** Quantos pixels tem uma unidade do mapa. */
  get scale() { return Math.min(this.width / (2.04 * HALF_WIDTH), this.height / (2.04 * HALF_HEIGHT)) * this.zoom }
  toMap(x, y) { return [(x - this.width / 2) / this.scale + this.x, (y - this.height / 2) / this.scale + this.y] }
  toScreen(x, y) { return [(x - this.x) * this.scale + this.width / 2, (y - this.y) * this.scale + this.height / 2] }

  /** Muda o zoom sem tirar do lugar o ponto que está embaixo do mouse. */
  change(factor, x = this.width / 2, y = this.height / 2, panX = 0, panY = 0) {
    if (!this.width || !this.height) return
    const [underX, underY] = this.toMap(x, y)
    this.zoom = Math.min(MOST_ZOOM, Math.max(1, this.zoom * factor))
    const { scale, zoom } = this, room = (half, size) => Math.max(half - size / scale / 2, half * (1 - 1 / zoom))
    // O mundo não sai da tela.
    const keep = (value, most) => Math.min(most, Math.max(-most, value))
    this.x = keep(underX - (x + panX - this.width / 2) / scale, room(HALF_WIDTH, this.width))
    this.y = keep(underY - (y + panY - this.height / 2) / scale, room(HALF_HEIGHT, this.height))
  }
}

/** O número de artistas de cada país. Os que ficariam por cima de um maior só aparecem com mais zoom. */
export function visiblePins(world, counts, view, radius) {
  const shown = []
  for (const [code] of [...counts].sort((a, b) => b[1] - a[1] || (a[0] < b[0] ? -1 : 1))) {
    const country = world.byCode.get(code)
    if (!country) continue
    const [x, y] = view.toScreen(country.x, country.y)
    if (!shown.some(p => Math.hypot(p.x - x, p.y - y) < radius * 2.1)) shown.push({ code, x, y })
  }
  return shown
}

const CODES = `AD AE AF AG AI AL AM AO AQ AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BV BW BY BZ CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR
GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GS GT GU GW GY HK HM HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS MT MU MV MW MX MY MZ
NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TF TG TH TJ TK TL TM TN TO TR TT TV TW TZ UA UG UM US UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW`.split(/\s+/)
const region = new Intl.DisplayNames('pt-BR', { type: 'region', fallback: 'code' })
export const countryName = code => code ? region.of(code) : 'Sem país'
const collator = new Intl.Collator('pt-BR')
const named = CODES.map(code => [code, countryName(code)]).sort((a, b) => collator.compare(a[1], b[1]))
/** Em ordem alfabética, sem ligar para acentos. */
export const countriesNamed = query => named.filter(([, name]) => searchable(name).includes(searchable(query.trim())))
export const artistCount = n => n === 1 ? '1 artista' : `${n} artistas`

/** O que o celular sabe de um artista: o país, a frase sobre a origem e os integrantes. */
export function placedArtist(world, name) {
  const key = searchable(name.trim())
  for (const country of [...world?.countries ?? [], { code: '', artists: world?.unknown ?? [] }]) {
    const artist = country.artists.find(a => searchable(a.name) === key)
    if (artist) return { ...artist, country: country.code }
  }
  return null
}

/** Faz as tarefas de duas em duas, começando pela pedida por último: é a que está na tela agora. */
export function turns(most = 2) {
  const waiting = []
  let running = 0
  const next = () => {
    while (running < most && waiting.length) {
      const { task, done, failed } = waiting.pop()
      running++
      Promise.resolve().then(task).then(done, failed).finally(() => { running--; next() })
    }
  }
  return task => new Promise((done, failed) => { waiting.push({ task, done, failed }); next() })
}
