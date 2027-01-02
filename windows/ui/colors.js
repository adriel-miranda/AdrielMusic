// As cores do player saem da capa, com as mesmas regras de CoverColors.kt.
export const BRAND = { black: '#07030F', violet: '#7A1CFF', purple: '#A24BFF', magenta: '#E02BFF', indigo: '#4B1BFF' }
export const parse = hex => [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16))
const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v))
export const hex = c => '#' + c.map(v => Math.round(clamp(v, 0, 255)).toString(16).padStart(2, '0')).join('')
export const mix = (a, b, t) => a.map((v, i) => v + (b[i] - v) * t)
export const brandColors = [BRAND.violet, BRAND.magenta, BRAND.violet].map(parse)

export function luminance(c) {
  const [r, g, b] = c.map(v => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4 })
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}
export const contrast = (a, b) => { const x = luminance(a), y = luminance(b); return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05) }

function toHsl([r, g, b]) {
  r /= 255; g /= 255; b /= 255
  const max = Math.max(r, g, b), min = Math.min(r, g, b), l = (max + min) / 2, d = max - min
  if (!d) return [0, 0, l]
  const h = max === r ? ((g - b) / d + 6) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4
  return [h * 60, d / (1 - Math.abs(2 * l - 1)), l]
}
function fromHsl([h, s, l]) {
  const c = (1 - Math.abs(2 * l - 1)) * s, x = c * (1 - Math.abs((h / 60) % 2 - 1)), m = l - c / 2
  const [r, g, b] = h < 60 ? [c, x, 0] : h < 120 ? [x, c, 0] : h < 180 ? [0, c, x] : h < 240 ? [0, x, c] : h < 300 ? [x, 0, c] : [c, 0, x]
  return [r, g, b].map(v => (v + m) * 255)
}
/** A cor mais presente na capa, escura o bastante para o texto branco, como em ShareCard.kt. */
export function cardColor(main) {
  let [h, s, l] = toHsl(main)
  l = clamp(l, 0.18, 0.36)
  while (contrast([255, 255, 255], fromHsl([h, s, l])) < 4.5 && l > 0.1) l -= 0.02
  return hex(fromHsl([h, s, l]))
}
const lightness = (c, change) => { const [h, s, l] = toHsl(c); return fromHsl([h, s, clamp(change(l))]) }

/** As três cores principais de uma imagem RGBA. Capas em preto e branco dão tons de cinza. */
export function mainColors(pixels) {
  const bins = Array.from({ length: 24 }, () => ({ w: 0, r: 0, g: 0, b: 0 }))
  const count = pixels.length / 4
  let colored = 0, light = 0
  for (let i = 0; i < pixels.length; i += 4) {
    const r = pixels[i], g = pixels[i + 1], b = pixels[i + 2]
    const max = Math.max(r, g, b), d = max - Math.min(r, g, b), v = max / 255, s = max ? d / max : 0
    light += v
    if (s < 0.25 || v < 0.2) continue
    colored++
    const h = 60 * (max === r ? ((g - b) / d + 6) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4)
    const bin = bins[Math.min(23, Math.floor(h / 15))], w = s * v
    bin.w += w; bin.r += w * r; bin.g += w * g; bin.b += w * b
  }
  let chosen
  if (colored < count * 0.03) {
    const base = clamp(light / Math.max(1, count), 0.35, 0.75)
    chosen = [base, Math.min(0.9, base + 0.2), base - 0.15].map(v => [v * 255, v * 255, v * 255])
  } else {
    const total = bins.reduce((sum, b) => sum + b.w, 0)
    const picked = []
    for (const i of bins.keys().toArray().sort((a, b) => bins[b].w - bins[a].w)) {
      const far = picked.every(j => Math.min(Math.abs(i - j), 24 - Math.abs(i - j)) >= 3)
      if (picked.length < 3 && far && bins[i].w >= total * 0.06) picked.push(i)
    }
    chosen = picked.map(i => { const { w, r, g, b } = bins[i]; return [r / w, g / w, b / w] })
  }
  const c = chosen.map(x => lightness(x, l => clamp(l, 0.38, 0.62)))
  return [c[0], c[1] ?? lightness(c[0], l => l + 0.14), c[2] ?? lightness(c[0], l => l - 0.1)]
}

/** Branco ou preto, o que for mais legível sobre todas as cores. */
export function readableOn(colors) {
  const worst = text => Math.min(...colors.map(c => contrast(text, c)))
  const white = [255, 255, 255], black = [0, 0, 0]
  return worst(white) >= 3 || worst(white) >= worst(black) ? white : black
}

const ACCENTS = {
  PURPLE: { dark: '#B57BFF', light: '#7418E8', containerDark: '#3B1470', containerLight: '#ECDDFF' },
  MAGENTA: { dark: '#EE7BFF', light: '#A80FC4', containerDark: '#560F66', containerLight: '#FBDCFF' },
  INDIGO: { dark: '#9C8CFF', light: '#4A22E0', containerDark: '#28157A', containerLight: '#E2DEFF' },
}

/** As cores do programa inteiro, iguais às de Theme.kt. */
export function appTheme(theme, accent, systemDark) {
  const a = ACCENTS[accent] ?? ACCENTS.PURPLE
  const dark = theme === 'SYSTEM' ? systemDark : theme !== 'LIGHT'
  if (!dark) return { dark, primary: a.light, onPrimary: '#FFFFFF', container: a.containerLight, onContainer: '#26074F', background: '#FAF8FE', text: '#190F2B', soft: '#5D5073', layer1: '#F5F0FC', layer2: '#F0EAF9', layer3: '#EAE3F6', layer4: '#E3DAF2', line: '#D8CDE9' }
  const black = theme === 'BLACK'
  return { dark, primary: a.dark, onPrimary: '#1B0438', container: a.containerDark, onContainer: '#F3E8FF', background: black ? '#000000' : BRAND.black, text: '#F6F1FF', soft: '#B9ABD1', layer1: black ? '#0B0712' : '#110A1F', layer2: black ? '#0F0A18' : '#150D26', layer3: '#1C1230', layer4: '#261A3E', line: '#2E2147' }
}

/** O mesmo tema, vestido com as cores da capa: vale só na área de reprodução. */
export function coverTheme(base, colors) {
  const { dark } = base
  const main = colors[0]
  const back = base.background === '#000000' ? [0, 0, 0] : dark ? mix([6, 6, 6], main, 0.10) : mix([255, 255, 255], main, 0.06)
  let strong = main
  for (let i = 0; i < 20 && contrast(strong, back) < 5.5; i++) strong = lightness(strong, l => dark ? l + 0.04 : l - 0.04)
  const layer = t => hex(mix(back, mix(main, dark ? [255, 255, 255] : [0, 0, 0], 0.2), t))
  const text = dark ? '#F7F5F8' : '#161318'
  return { dark, primary: hex(strong), onPrimary: hex(readableOn([strong])), container: layer(0.25), onContainer: text, background: hex(back), text, soft: dark ? '#CFC9D2' : '#524D55', layer1: layer(0.04), layer2: layer(0.07), layer3: layer(0.10), layer4: layer(0.14), line: layer(0.2) }
}

export const cssColors = theme => Object.fromEntries(Object.entries(theme).filter(([k]) => k !== 'dark').map(([k, v]) => [`--${k}`, v]))

/** Sem capa, um degradê da marca que varia conforme o nome, como no celular. */
export function placeholder(seed) {
  let h = 0
  for (let i = 0; i < seed.length; i++) h = (Math.imul(31, h) + seed.charCodeAt(i)) | 0
  const t = (h & 0xFF) / 255
  return `linear-gradient(135deg, ${hex(mix(parse(BRAND.indigo), parse(BRAND.violet), t))}, ${hex(mix(parse('#2A0A5E'), parse('#8A1AA6'), t))})`
}
