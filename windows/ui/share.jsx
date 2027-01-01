import { useSignal } from '@preact/signals'
import { useEffect, useMemo, useRef } from 'preact/hooks'
import { DRIFT_MS, drawCard, HEIGHT, LONGEST_S, openCover, STYLES, toPicture, toVideo, WIDTH } from './card.js'
import { artistOf } from './library.js'
import { closeDialog, Icon, Window } from './parts.jsx'
import { coverUrl, desktop, say } from './state.js'

const BACKS = { PAPER: '#F7F3E9', PURPLE: 'linear-gradient(135deg, #4B1BFF, #7A1CFF, #2A0A5E)', DARK: 'linear-gradient(135deg, #1B0A38, #07030F)' }

/** Um fundo para escolher, mostrado como ele é. */
function Swatch({ style, on, art, own, onClick }) {
  const back = style === 'SOLID' ? art.color : style === 'GRADIENT' ? `linear-gradient(${art.color}, #0A070C)` : BACKS[style]
  return <button type="button" role="radio" class="swatch" aria-checked={on} aria-label={STYLES[style]} title={STYLES[style]} onClick={onClick}><span style={{ background: back }}>
    {(style === 'MOVING' || style === 'COVER') && <img src={art.image.src} alt="" class={style === 'COVER' ? 'blurred' : ''} />}
    {style === 'PAPER' && <Icon name="sticky_note_2" size={20} />}
    {style === 'OWN' && (own?.image ? <img src={own.url} alt="" /> : <Icon name="add_photo_alternate" size={20} />)}
  </span></button>
}

export function ShareDialog({ song }) {
  const art = useSignal(null), chosen = useSignal(null), own = useSignal(null), problem = useSignal(null), progress = useSignal(null), saved = useSignal(false)
  const canvas = useRef(null), film = useRef(null), picker = useRef(null), work = useRef(null)
  const name = artistOf(song)
  useEffect(() => { let here = true; openCover(song.cover && coverUrl(song.cover)).then(a => { if (here) art.value = a }); return () => { here = false; work.current?.abort() } }, [])
  useEffect(() => () => { if (own.value) URL.revokeObjectURL(own.value.url) }, [own.value])

  const styles = art.value ? Object.keys(STYLES).filter(s => art.value.image || (s !== 'MOVING' && s !== 'COVER')) : []
  const style = chosen.value === 'OWN' && !own.value ? styles[0] : chosen.value ?? styles[0]
  const card = useMemo(() => art.value && drawCard({ title: song.title, artist: name }, style, art.value, own.value), [art.value, style, own.value])
  useEffect(() => {
    if (!card) return
    const el = canvas.current, c = el.getContext('2d'), begin = performance.now()
    c.imageSmoothingQuality = 'high'
    let frame
    const draw = at => {
      const v = film.current
      if (v && v.currentTime >= LONGEST_S) v.currentTime = 0
      c.setTransform(el.width / WIDTH, 0, 0, el.height / HEIGHT, 0, 0)
      card.paint(c, Math.max(0, at - begin) % DRIFT_MS / DRIFT_MS, card.filmed && v?.readyState >= 2 ? v : null)
      if (card.video) frame = requestAnimationFrame(draw)
    }
    draw(begin)
    return () => cancelAnimationFrame(frame)
  }, [card])

  const choose = s => { if (progress.value !== null) return; problem.value = null; saved.value = false; if (s === 'OWN') picker.current.click(); else chosen.value = s }
  async function pick(e) {
    const file = e.currentTarget.files[0]
    e.currentTarget.value = ''
    if (!file) return
    const video = file.type.startsWith('video/')
    try {
      own.value = { url: URL.createObjectURL(file), image: video ? null : await createImageBitmap(file), file: video ? file : null }
      chosen.value = 'OWN'
    } catch { problem.value = 'Não foi possível abrir essa foto.' }
  }

  /** Cria a imagem ou o vídeo e entrega a [use]. */
  async function make(use) {
    if (progress.value !== null) return
    work.current = new AbortController()
    const { signal } = work.current
    problem.value = null; saved.value = false; progress.value = 0
    try {
      const bytes = card.video ? await toVideo(card, p => { progress.value = p }, signal) : await toPicture(card)
      signal.throwIfAborted()
      await use(bytes)
    } catch (e) {
      if (signal.aborted) return
      problem.value = !card.video ? 'Não foi possível criar a imagem.' : card.filmed ? 'Não foi possível usar esse vídeo. Tente outro, de preferência em MP4.' : 'Não foi possível criar o vídeo neste computador. Tente a cor lisa ou o degradê, que são imagens.'
    } finally { progress.value = null }
  }
  const save = () => make(async bytes => {
    const result = await desktop.ask('save-card', `${song.title} - ${name}`, bytes, card.video)
    if (result === 'failed') problem.value = 'Não foi possível salvar nessa pasta. Veja se há espaço livre ou escolha outra.'
    saved.value = result === 'saved'
  })
  const copy = () => make(async bytes => { await desktop.ask('copy-card', bytes); say('Imagem copiada. Cole com Ctrl + V no WhatsApp ou onde quiser.') })

  const busy = progress.value !== null
  return <Window title="Compartilhar" onClose={closeDialog}>
    <div class="share">
      <canvas ref={canvas} width={432} height={768} class="card" role="img" aria-label={`Prévia do cartão de ${song.title}`} />
      {card?.filmed && <video ref={film} src={own.value.url} muted autoplay loop playsInline class="film" onError={() => { problem.value = 'Este computador não consegue abrir esse vídeo. Tente outro, de preferência em MP4.' }} />}
      <div class="swatches" role="radiogroup" aria-label="Fundo do cartão">{styles.map(s => <Swatch key={s} style={s} on={s === style} art={art.value} own={own.value} onClick={() => choose(s)} />)}</div>
      <input ref={picker} type="file" accept="image/*,video/*" hidden aria-label="Escolher sua foto ou vídeo" onChange={pick} />
      <p class="soft">{style && STYLES[style]}{card?.filmed ? `. Vídeo sem som, com até ${LONGEST_S} segundos.` : card?.video ? `. Vira um vídeo de ${DRIFT_MS / 1000} segundos, sem som.` : ''}</p>
      {problem.value && <p class="problem" role="alert">{problem.value}</p>}
      {busy && card.video && <div class="making"><p>Preparando o vídeo… {Math.floor(progress.value * 100)}%</p><progress max={1} value={progress.value} aria-label="Preparo do vídeo" /></div>}
      <div class="buttons">
        <button type="button" class="button" disabled={!card || busy} onClick={save}><Icon name="download" size={20} />{card?.video ? 'Salvar vídeo' : 'Salvar imagem'}</button>
        {card && !card.video && <button type="button" class="button outline" disabled={busy} onClick={copy}><Icon name="content_copy" size={20} />Copiar</button>}
        {saved.value && <button type="button" class="button outline" onClick={() => desktop.ask('show-card')}><Icon name="folder_open" size={20} />Mostrar na pasta</button>}
      </div>
    </div>
  </Window>
}
