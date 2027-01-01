// O cartão de compartilhar, no formato dos Stories, com o mesmo desenho de ShareCard.kt e o mesmo movimento de ShareVideo.kt.
import { BlobSource, BufferTarget, CanvasSink, CanvasSource, Input, MATROSKA, MP4, Mp4OutputFormat, Output, QTFF, WEBM } from 'mediabunny'
import { cardColor, mainColors } from './colors.js'

export const WIDTH = 1080, HEIGHT = 1920, DRIFT_MS = 8_000, LONGEST_S = 15, FPS = 30
export const STYLES = {
  MOVING: 'Capa em movimento', SOLID: 'Cor lisa', GRADIENT: 'Degradê', PAPER: 'Cartão de papel', OWN: 'Sua foto ou vídeo', COVER: 'Cores da capa', PURPLE: 'Roxo', DARK: 'Escuro',
}
const FRAMED = ['MOVING', 'SOLID', 'GRADIENT', 'PAPER', 'OWN'], SOFT = 'rgb(255 255 255 / 0.843)', BRAND_CARD = '#5A1BC9'

/** O passeio lento do fundo: o fim emenda com o começo. [turn] vai de 0 a 1, e a imagem sempre cobre a tela. */
export function drift(turn) {
  const a = 2 * Math.PI * turn
  return { scale: 1.2 - 0.07 * Math.cos(a), x: 0.1 * Math.sin(a), y: 0.09 * Math.sin(2 * a) }
}

const surface = (w = WIDTH, h = HEIGHT) => { const canvas = new OffscreenCanvas(w, h), c = canvas.getContext('2d'); c.imageSmoothingQuality = 'high'; return [canvas, c] }
const sizeOf = image => [image.videoWidth ?? image.width, image.videoHeight ?? image.height]

/** Cobre a tela inteira, sem deformar. */
function fill(c, image) {
  const [w, h] = sizeOf(image), scale = Math.max(WIDTH / w, HEIGHT / h)
  c.drawImage(image, (WIDTH - w * scale) / 2, (HEIGHT - h * scale) / 2, w * scale, h * scale)
}

/** Abre a capa e a letra do cartão antes de desenhar. */
export async function openCover(url) {
  await Promise.all(['600 40px Montserrat', '700 40px Montserrat', 'italic 800 40px Montserrat'].map(font => document.fonts.load(font)))
  if (!url) return { image: null, color: BRAND_CARD }
  try {
    const image = new Image()
    image.src = url
    await image.decode()
    const [, c] = surface(48, 48)
    c.drawImage(image, 0, 0, 48, 48)
    return { image, color: cardColor(mainColors(c.getImageData(0, 0, 48, 48).data)[0]) }
  } catch { return { image: null, color: BRAND_CARD } }
}

// ---- Texto --------------------------------------------------------------------------------------

const WHITE = '#FFFFFF', LINE = 1.219, ASCENT = 0.968
const fontOf = (weight, size) => `${weight} ${size}px Montserrat, "Segoe UI", sans-serif`
/** Quebra em até [max] linhas; o que não cabe termina em reticências. Idiomas sem espaços quebram entre as letras. */
export function wrap(text, max, fits) {
  const parts = text.trim().replace(/\s+/g, ' ').match(/ |[^\s\p{sc=Han}\p{sc=Hiragana}\p{sc=Katakana}]+|./gu) ?? [], lines = []
  let line = ''
  for (let part of parts) {
    if (fits((line + part).trimEnd())) { line += part; continue }
    if (line.trim()) { lines.push(line.trimEnd()); line = '' }
    if (part === ' ') continue
    while (!fits(part)) {
      const letters = [...part]
      let n = letters.length - 1
      while (n > 1 && !fits(letters.slice(0, n).join(''))) n--
      if (n < 1) break
      lines.push(letters.slice(0, n).join('')); part = letters.slice(n).join('')
    }
    line = part
  }
  if (line.trim()) lines.push(line.trimEnd())
  if (lines.length <= max) return lines
  const last = [...lines.slice(max - 1).join(' ')]
  while (last.length && !fits(`${last.join('').trimEnd()}…`)) last.pop()
  return [...lines.slice(0, max - 1), `${last.join('').trimEnd()}…`]
}
function layout(c, text, size, weight, color, max, width) {
  c.font = fontOf(weight, size)
  const lines = wrap(text, max, t => c.measureText(t).width <= width)
  return { height: lines.length * size * LINE, draw(x, y, center) { c.font = fontOf(weight, size); c.fillStyle = color; c.textAlign = center ? 'center' : 'left'; lines.forEach((l, i) => c.fillText(l, center ? x + width / 2 : x, y + (i * LINE + ASCENT) * size)) } }
}

// ---- Desenho ------------------------------------------------------------------------------------

function background(c, style, { image, color }) {
  const gradient = (x, y, ...colors) => { const g = c.createLinearGradient(0, 0, x, y); colors.forEach((v, i) => g.addColorStop(i / (colors.length - 1), v)); c.fillStyle = g }
  if (style === 'COVER' && image) {
    // Reduzir a capa a poucos pontos e ampliar deixa só as cores, sem desenho.
    const [few, f] = surface(5, 8), [soft, s] = surface(135, 240)
    f.drawImage(image, 0, 0, 5, 8)
    s.drawImage(few, 0.5, 0.5, 4, 7, 0, 0, 135, 240)
    c.drawImage(soft, 0, 0, WIDTH, HEIGHT)
    c.fillStyle = 'rgb(7 3 15 / 0.47)'
  } else if (style === 'SOLID') c.fillStyle = color
  else if (style === 'GRADIENT' || style === 'PAPER') gradient(0, HEIGHT, color, '#0A070C')
  else if (style === 'DARK') gradient(WIDTH * 0.6, HEIGHT, '#1B0A38', '#07030F', '#07030F')
  else gradient(WIDTH * 0.6, HEIGHT, '#4B1BFF', '#7A1CFF', '#2A0A5E')
  c.fillRect(0, 0, WIDTH, HEIGHT)
}

function cover(c, image, x, y, side, radius) {
  c.save()
  c.beginPath(); c.roundRect(x, y, side, side, radius); c.clip()
  if (image) {
    const [w, h] = sizeOf(image), cut = Math.min(w, h)
    c.drawImage(image, (w - cut) / 2, (h - cut) / 2, cut, cut, x, y, side, side)
  } else {
    const g = c.createLinearGradient(x, y, x + side, y + side)
    g.addColorStop(0, '#A24BFF'); g.addColorStop(1, '#E02BFF')
    c.fillStyle = g; c.fillRect(x, y, side, side)
    c.fillStyle = WHITE; c.textAlign = 'center'; c.font = fontOf(600, side / 2); c.fillText('♪', x + side / 2, y + side * 0.67)
  }
  c.restore()
}

/** A música em um quadro escuro sobre o fundo ou em um cartão de papel inclinado. */
function framed(c, song, style, image) {
  const paper = style === 'PAPER', ink = paper ? '#17131A' : WHITE
  const title = layout(c, song.title, 54, 700, ink, 2, 780), artist = layout(c, song.artist, 40, 600, paper ? '#5F5863' : SOFT, 1, 780)
  const height = 1040 + title.height + artist.height, top = (HEIGHT - height) / 2 - 40
  c.save()
  const box = (x, y, color) => { c.fillStyle = color; c.beginPath(); c.roundRect(x, y, 900, height, 36); c.fill() }
  if (paper) {
    c.translate(540, top + height / 2); c.rotate(-5 * Math.PI / 180); c.translate(-540, -top - height / 2)
    box(100, top + 18, 'rgb(0 0 0 / 0.275)')
  }
  box(90, top, paper ? '#F7F3E9' : 'rgb(12 8 14 / 0.59)')
  cover(c, image, 150, top + 60, 780, 16)
  title.draw(150, top + 880)
  artist.draw(150, top + 890 + title.height)
  c.fillStyle = ink; c.textAlign = 'left'; c.font = 'italic 800 44px Montserrat'
  c.fillText('AdrielMusic', 150, top + 900 + title.height + artist.height + 74)
  c.restore()
}

function plain(c, song, image) {
  layout(c, 'OUVINDO AGORA', 34, 600, SOFT, 1, 900).draw(90, 330, true)
  cover(c, image, 170, 410, 740, 44)
  const title = layout(c, song.title, 66, 700, WHITE, 2, 900)
  title.draw(90, 1200, true)
  layout(c, song.artist, 42, 600, SOFT, 1, 900).draw(90, 1214 + title.height, true)
  c.fillStyle = WHITE; c.textAlign = 'center'; c.font = 'italic 800 58px Montserrat'; c.fillText('AdrielMusic', WIDTH / 2, 1570)
  layout(c, 'Suas músicas, sempre com você!', 28, 600, SOFT, 1, 900).draw(90, 1588, true)
}

/**
 * O cartão pronto para ser mostrado ou gravado: [paint] desenha o instante [turn] (0 a 1) sobre o fundo [frame], quando ele é um vídeo.
 * [own] é a foto ou o vídeo da pessoa: { image } ou { file, video }.
 */
export function drawCard(song, style, art, own) {
  const picture = style === 'OWN' ? own?.image : style === 'MOVING' ? art.image : null
  const filmed = style === 'OWN' && !!own?.file, over = !!picture || filmed
  const [front, c] = surface()
  if (over) { c.fillStyle = 'rgb(0 0 0 / 0.196)'; c.fillRect(0, 0, WIDTH, HEIGHT) }
  if (FRAMED.includes(style)) framed(c, song, style, art.image); else plain(c, song, art.image)
  const [back, b] = surface()
  if (picture) fill(b, picture); else if (!filmed) background(b, style, art)
  const moves = style === 'MOVING' && !!picture
  return {
    video: moves || filmed, filmed: filmed ? own.file : null,
    paint(target, turn = 0, frame = null) {
      if (frame) fill(target, frame)
      else if (moves) {
        const d = drift(turn)
        target.save()
        target.translate(WIDTH / 2 * (1 + d.x), HEIGHT / 2 * (1 - d.y)); target.scale(d.scale, d.scale); target.drawImage(back, -WIDTH / 2, -HEIGHT / 2)
        target.restore()
      } else if (!filmed) target.drawImage(back, 0, 0)
      else { target.fillStyle = '#07030F'; target.fillRect(0, 0, WIDTH, HEIGHT) }
      target.drawImage(front, 0, 0)
    },
  }
}

export async function toPicture(card) {
  const [canvas, c] = surface()
  card.paint(c)
  return (await canvas.convertToBlob({ type: 'image/png' })).arrayBuffer()
}

/** Grava o cartão em MP4, sem som. [onProgress] recebe de 0 a 1; [signal] cancela. */
export async function toVideo(card, onProgress, signal) {
  const [canvas, c] = surface(), target = new BufferTarget()
  const output = new Output({ format: new Mp4OutputFormat({ fastStart: 'in-memory' }), target })
  const track = new CanvasSource(canvas, { codec: 'avc', bitrate: 8_000_000, keyFrameInterval: 2 })
  output.addVideoTrack(track, { frameRate: FPS })
  const input = card.filmed && new Input({ source: new BlobSource(card.filmed), formats: [MP4, QTFF, WEBM, MATROSKA] })
  try {
    await output.start()
    if (!input) {
      const frames = DRIFT_MS / 1000 * FPS
      for (let i = 0; i < frames; i++) {
        signal.throwIfAborted()
        card.paint(c, i / frames)
        await track.add(i / FPS, 1 / FPS)
        onProgress((i + 1) / frames)
      }
    } else {
      const video = await input.getPrimaryVideoTrack()
      if (!video || !await video.canDecode()) throw new Error('formato')
      const start = await video.getFirstTimestamp(), length = Math.min(LONGEST_S, await video.computeDuration() - start), frames = Math.max(1, Math.floor(length * FPS))
      const sink = new CanvasSink(video, { width: WIDTH, height: HEIGHT, fit: 'cover', poolSize: 2 })
      let i = 0
      for await (const frame of sink.canvasesAtTimestamps(Array.from({ length: frames }, (_, k) => start + k / FPS))) {
        signal.throwIfAborted()
        if (frame) card.paint(c, 0, frame.canvas)
        await track.add(i / FPS, 1 / FPS)
        onProgress(++i / frames)
      }
    }
    await output.finalize()
    return target.buffer
  } catch (e) {
    if (output.state !== 'finalized' && output.state !== 'canceled') await output.cancel().catch(() => {})
    throw e
  } finally { input?.dispose?.() }
}
