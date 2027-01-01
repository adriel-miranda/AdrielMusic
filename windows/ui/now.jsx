import { computed, useComputed, useSignal } from '@preact/signals'
import { useEffect, useLayoutEffect, useRef } from 'preact/hooks'
import { cssColors, hex, readableOn } from './colors.js'
import { albumOf, artistOf, formatTime, seedOf, videoUrl } from './library.js'
import { line, lines, load, lyrics, setOffset, shift, toggleTranslation, translate, translation, verses } from './lyrics-state.js'
import { Artwork, Bars, Chips, Heart, Icon, IconButton, Slider, goToArtist, openSongMenu } from './parts.jsx'
import { current, cycleRepeat, duration, mono, moveInQueue, next, playAt, playing, position, prepareKaraoke, preparing, previous, queue, removeFromQueue, seek, setVolume, sleep, toggle, toggleMute, toggleShuffle, waiting } from './player.js'
import { desktop, dialog, library, menu, player as screens, playerColors, playerTheme, settings, update } from './state.js'

// ---- Controles ----------------------------------------------------------------------------------

const REPEAT = { off: 'Repetição desligada', all: 'Repetindo a lista', one: 'Repetindo esta música' }

function Buttons({ big }) {
  const q = queue.value
  return <div class={`transport ${big ? 'big' : ''}`}>
    <IconButton icon="shuffle" on={q.shuffle} class="mode" label={q.shuffle ? 'Aleatório ligado' : 'Aleatório desligado'} onClick={toggleShuffle} />
    <IconButton icon="skip_previous" size={big ? 40 : 28} label="Anterior" onClick={previous} />
    <button type="button" class={`play ${waiting.value && playing.value ? 'loading' : ''}`} title={playing.value ? 'Pausar' : 'Tocar'} aria-label={playing.value ? 'Pausar' : 'Tocar'} onClick={toggle}><Icon name={playing.value ? 'pause' : 'play_arrow'} size={big ? 40 : 28} /></button>
    <IconButton icon="skip_next" size={big ? 40 : 28} label="Próxima" onClick={next} />
    <IconButton icon={q.repeat === 'one' ? 'repeat_one' : 'repeat'} on={q.repeat !== 'off'} class="mode" label={REPEAT[q.repeat]} onClick={cycleRepeat} />
  </div>
}

function Progress() {
  const dragging = useSignal(null)
  const shown = dragging.value ?? Math.min(position.value, duration.value)
  return <div class="progress"><time>{formatTime(shown)}</time>
    <Slider label="Posição na música" text={formatTime(shown)} value={shown} max={duration.value} onInput={v => { dragging.value = v }} onChange={v => { seek(v); dragging.value = null }} />
    <time>{formatTime(duration.value)}</time></div>
}

function Volume() {
  const { volume, muted } = settings.value, shown = muted ? 0 : volume
  const wheel = e => setVolume(Math.round(Math.max(0, Math.min(1, shown - Math.sign(e.deltaY) * 0.05)) * 100) / 100)
  return <div class="volume" onWheel={wheel}><IconButton icon={shown === 0 ? 'volume_off' : shown < 0.5 ? 'volume_down' : 'volume_up'} size={22} label={muted ? 'Ligar o som' : 'Tirar o som'} onClick={toggleMute} /><Slider label="Volume" text={`${Math.round(shown * 100)}%`} value={shown} max={1} step={0.01} onInput={setVolume} /></div>
}

export function openPanel(panel) { if (screens.open.value && screens.panel.value === panel) screens.open.value = false; else { screens.panel.value = panel; screens.open.value = true } }

export function BottomBar() {
  const song = current.value
  return <footer class="bar">
    {song ? <div class="bar-song"><button type="button" class="bar-cover" title="Abrir o player" aria-label="Abrir o player" onClick={() => { screens.open.value = true }}><Artwork cover={song.cover} seed={seedOf(song)} class="medium" /></button><span class="song-text"><button type="button" class="title" onClick={() => { screens.open.value = true }}>{song.title}</button><button type="button" class="soft" title="Ver as músicas do artista" onClick={() => goToArtist(song)}>{artistOf(song)}</button></span><Heart song={song} /></div>
      : <div class="bar-song soft">Escolha uma música para começar</div>}
    <div class="bar-center"><Buttons /><Progress /></div>
    <div class="bar-end">{song && <><IconButton icon="lyrics" size={22} label="Letra" onClick={() => openPanel('lyrics')} /><IconButton icon="queue_music" size={22} label="Fila" onClick={() => openPanel('queue')} /></>}<Volume /></div>
  </footer>
}

// ---- Letra --------------------------------------------------------------------------------------

function Synced() {
  const box = useRef(null), reading = useRef(0), placed = useRef(null)
  const now = line.value
  useEffect(() => {
    // Quem rola a letra tem alguns segundos para ler antes de ela voltar ao verso atual.
    if (Date.now() < reading.current) return
    const el = box.current?.children[Math.max(0, now)]
    el && box.current.scrollTo({ top: el.offsetTop - box.current.clientHeight * 0.36, behavior: placed.current === lines.value ? 'smooth' : 'instant' })
    placed.current = lines.value
  }, [now, lines.value, verses.value])
  return <div class="verses" ref={box} onWheel={() => { reading.current = Date.now() + 4_000 }} onPointerDown={() => { reading.current = Date.now() + 4_000 }}>
    {lines.value.map((l, i) => <button type="button" key={i} class={`verse ${i === now ? 'on' : i < now ? 'past' : ''}`} aria-current={i === now ? 'true' : undefined} title="Tocar deste verso" onClick={() => { reading.current = 0; seek(l.time + shift.value) }}>{l.text || '♪'}{verses.value[l.text] && <small>{verses.value[l.text]}</small>}</button>)}
    <p class="soft credit">Letra do LRCLIB</p>
  </div>
}

function Adjust() {
  const offset = lyrics.value.offset, first = lines.value.find(l => l.text)
  const label = offset ? `${offset > 0 ? '+' : ''}${(offset / 1000).toFixed(1).replace('.', ',')} s` : 'Em sincronia'
  return <div class="adjust"><button type="button" class="text-button" onClick={() => setOffset(offset - 500)}>Adiantar letra</button><button type="button" class="text-button" disabled={!offset} title="Voltar ao tempo original" onClick={() => setOffset(0)}>{label}</button><button type="button" class="text-button" onClick={() => setOffset(offset + 500)}>Atrasar letra</button>
    {first && <button type="button" class="text-button wide" onClick={() => setOffset(position.value + current.value.trimStart - first.time)}>A voz entrou agora: começar a letra aqui</button>}</div>
}

function TranslationNote() {
  const t = translation.value
  if (!settings.value.translate || !t || t.state === 'ready') return null
  const text = { working: t.download ? 'O celular está baixando o tradutor e traduzindo. Você pode continuar ouvindo.' : 'Traduzindo a letra no celular…', download: `Para traduzir do ${t.language}, o celular precisa baixar o tradutor (cerca de 30 MB por idioma).`, portuguese: 'Esta letra já está em português.', unknown: 'Não reconheci o idioma desta letra.', failed: 'Não foi possível traduzir. Confira a internet e o espaço livre no celular.' }[t.state]
  return <div class="note"><span>{text}</span>{t.state === 'working' && <span class="spinner small" />}{(t.state === 'download' || t.state === 'failed') && <button type="button" class="text-button" onClick={() => translate(true)}>{t.state === 'download' ? 'Baixar' : 'Tentar de novo'}</button>}</div>
}

function Lyrics() {
  const { state, text } = lyrics.value
  if (state === 'loading') return <div class="empty"><span class="spinner" /></div>
  if (state !== 'ready') return <div class="empty"><p>{{ none: 'Não encontrei a letra desta música.', internet: 'Não foi possível buscar a letra. Confira a internet do celular.', phone: 'A letra vem do celular, que está fora de alcance.' }[state]}</p>{state !== 'none' && <button type="button" class="text-button" onClick={load}>Tentar de novo</button>}</div>
  return <>
    <div class="lyrics-actions">
      {lines.value.length > 0 && <button type="button" class="chip" onClick={() => { screens.karaoke.value = true }}><Icon name="mic" size={18} />Karaokê</button>}
      <button type="button" class={`chip ${settings.value.translate ? 'on' : ''}`} aria-pressed={settings.value.translate} onClick={toggleTranslation}><Icon name="translate" size={18} />Traduzir</button>
    </div>
    <TranslationNote />
    {lines.value.length ? <><Synced key={lyrics.value.id} /><Adjust /></> : <div class="plain">{text.split('\n').map((l, i) => <p key={i}>{l || '\u00A0'}{verses.value[l.trim()] && <small>{verses.value[l.trim()]}</small>}</p>)}<p class="soft credit">Letra do LRCLIB</p></div>}
  </>
}

// ---- Fila ---------------------------------------------------------------------------------------

function QueueList() {
  const q = queue.value, dragged = useSignal(null), over = useSignal(null)
  const drop = i => { if (dragged.value !== null) moveInQueue(dragged.value, i); dragged.value = over.value = null }
  const keys = (e, i) => { if (e.altKey && (e.key === 'ArrowUp' || e.key === 'ArrowDown')) { e.preventDefault(); moveInQueue(i, i + (e.key === 'ArrowUp' ? -1 : 1)) } }
  const from = Math.max(0, q.index - 20), shown = q.items.slice(from, q.index + 200)
  const box = useRef(null)
  useLayoutEffect(() => { const now = box.current.querySelector('h3'); if (now) box.current.scrollTop = now.offsetTop }, [q.current?.uid])
  return <div class="queue" ref={box}>
    {shown.map((item, k) => {
      const i = from + k, song = library.value.byId.get(item.id)
      if (!song) return null
      return <div key={item.uid}>
        {i === q.index && <h3>Tocando agora</h3>}{i === q.index + 1 && <h3>A seguir</h3>}
        <div class={`line ${i === q.index ? 'now' : i < q.index ? 'past' : ''} ${over.value === i ? 'over' : ''}`} draggable onDragStart={() => { dragged.value = i }} onDragEnd={() => { dragged.value = over.value = null }} onDragOver={e => { e.preventDefault(); over.value = i }} onDrop={() => drop(i)} onContextMenu={e => openSongMenu(e, song)}>
          <button type="button" class="line-main" title="Arraste para mudar a ordem" onKeyDown={e => keys(e, i)} onClick={() => i === q.index ? toggle() : playAt(i)}><Artwork cover={song.cover} seed={seedOf(song)} class="small" /><span class="song-text"><span class="title">{song.title}</span><span class="soft">{artistOf(song)}</span></span></button>
          <span class="soft">{formatTime(song.playMs)}</span><IconButton icon="close" size={20} label={`Tirar ${song.title} da fila`} onClick={() => removeFromQueue(item.uid)} />
        </div>
      </div>
    })}
    {q.items.length > q.index + 200 && <p class="soft none">e mais {q.items.length - q.index - 200} músicas</p>}
  </div>
}

// ---- Timer --------------------------------------------------------------------------------------

export function openSleep(e) {
  const box = e.currentTarget.getBoundingClientRect()
  const set = (value, text) => ({ icon: 'bedtime', label: text, run: () => { sleep.value = value } })
  const minutes = n => ({ icon: 'bedtime', label: `${n} minutos`, run: () => { sleep.value = { until: Date.now() + n * 60_000 } } })
  menu.value = { x: box.right, y: box.bottom, right: true, items: [minutes(15), minutes(30), minutes(45), minutes(60), set({ song: true }, 'No fim desta música'), ...(sleep.value ? [{ icon: 'close', label: 'Desligar o timer', run: () => { sleep.value = null } }] : [])] }
}
const sleepText = () => !sleep.value ? 'Timer para dormir' : sleep.value.song ? 'Para no fim desta música' : `Para às ${new Date(sleep.value.until).toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' })}`

// ---- Player em tela cheia -------------------------------------------------------------------------

const rgb = (c, a) => `rgb(${c.map(Math.round).join(' ')} / ${a})`
export function Glow({ still }) {
  const [a, b, c] = playerColors.value, cover = playerTheme.value !== null && current.value?.cover
  return <div class={`glow ${still || !settings.value.effects || !playing.value ? 'still' : ''}`} aria-hidden="true" style={{ '--a': rgb(a, cover ? 0.46 : 0.34), '--b': rgb(b, cover ? 0.38 : 0.16), '--c': rgb(c, cover ? 0.36 : 0) }}><i /><i /><i /></div>
}
const dress = computed(() => { const [a, b] = playerColors.value; return { ...cssColors(playerTheme.value), '--from': hex(a), '--to': hex(b), '--onPlay': hex(readableOn([a, b])) } })

export function NowPlaying() {
  const song = current.value
  if (!song || !screens.open.value) return null
  const close = () => { screens.open.value = false }
  return <div class="now-playing" role="dialog" aria-label="Player" style={dress.value}>
    <Glow />
    <header class="now-top"><IconButton icon="keyboard_arrow_down" size={32} label="Fechar o player" onClick={close} /><span class="soft">{song.album.trim() ? albumOf(song) : ''}</span><span class="space" />
      <IconButton icon="bedtime" label={sleepText()} on={!!sleep.value} onClick={openSleep} /><IconButton icon="equalizer" label="Equalizador" on={settings.value.equalizer} onClick={() => { dialog.value = { kind: 'equalizer' } }} /><IconButton icon="share" label="Compartilhar" onClick={() => { dialog.value = { kind: 'share', song } }} /><IconButton icon="more_vert" label="Opções da música" onClick={e => openSongMenu(e, song)} /></header>
    <div class="now-body">
      <section class="now-left">
        <Artwork cover={song.cover} seed={seedOf(song)} class={`now-cover ${playing.value ? 'playing' : ''}`} />
        {settings.value.effects && <Bars active={playing.value && !waiting.value} class="now-bars" />}
        <div class="now-title"><span class="song-text"><h1>{song.title}</h1><button type="button" class="soft" title="Ver as músicas do artista" disabled={!song.artist.trim()} onClick={() => { close(); goToArtist(song) }}>{artistOf(song)}</button><button type="button" class="video" onClick={() => window.open(videoUrl(song))}><Icon name="smart_display" size={18} />Ver clipe no YouTube</button></span><IconButton icon="playlist_add" size={28} label="Adicionar a uma playlist" onClick={() => { dialog.value = { kind: 'playlists', songs: [song] } }} /><Heart song={song} size={28} /></div>
        <Progress /><Buttons big /><Volume />
      </section>
      <section class="now-right"><Chips label="Painel" options={[['lyrics', 'Letra'], ['queue', 'Fila']]} value={screens.panel.value} onSelect={p => { screens.panel.value = p }} />{screens.panel.value === 'lyrics' ? <Lyrics /> : <QueueList />}</section>
    </div>
  </div>
}

// ---- Karaokê ------------------------------------------------------------------------------------

const VOICES = [['NORMAL', 'Com a voz'], ['LOW', 'Voz baixinha'], ['OFF', 'Sem a voz']]
const percent = p => `${Math.floor(p * 100)}%`

function VoicePanel({ song, onClose }) {
  const work = preparing.value.get(song.id), mode = settings.value.karaokeVoice
  return <><div class="cover-all" onClick={onClose} /><div class="voice-panel">
    {VOICES.map(([key, label]) => <button type="button" key={key} role="radio" aria-checked={key === mode} onClick={() => { update({ karaokeVoice: key }); onClose() }}>{label}{key === mode && <Icon name="check" class="accent" />}</button>)}
    <hr />
    {song.karaoke ? <p class="soft">Esta música já está preparada no celular: a voz foi separada com inteligência artificial.</p>
      : <button type="button" class="prepare" onClick={() => { prepareKaraoke(song); onClose() }}><Icon name="auto_awesome" class="accent" /><span><span>{work ? `Preparando o karaokê${work.progress === null ? '' : `: ${percent(work.progress)}`}` : 'Preparar karaokê'}</span><small class="soft">{work ? 'Clique para cancelar' : 'Separa melhor a voz com inteligência artificial, no celular. Leva alguns minutos e gasta bateria'}</small></span></button>}
  </div></>
}

export function Karaoke() {
  const song = current.value, on = screens.karaoke.value && !!song, panel = useSignal(false)
  useEffect(() => { if (!on) return; desktop.ask('fullscreen', true); return () => { desktop.ask('fullscreen', false) } }, [on])
  // Outra música sem letra com tempo: não há o que cantar.
  useEffect(() => { if (on && lyrics.value.state !== 'loading' && !lines.value.length) screens.karaoke.value = false }, [on, lyrics.value.state, lines.value.length])
  const now = useComputed(() => lines.value[line.value]?.text ?? '')
  const upcoming = useComputed(() => lines.value.find((l, i) => i > line.value && l.text))
  const count = useComputed(() => { if (now.value || !upcoming.value) return null; const s = Math.ceil((upcoming.value.time + shift.value - position.value) / 1000); return s >= 1 && s <= 3 ? s : null })
  if (!on) return null
  const mode = settings.value.karaokeVoice, work = preparing.value.get(song.id)
  const close = () => { screens.karaoke.value = false }
  return <div class="karaoke" role="dialog" aria-label="Karaokê" style={dress.value}>
    <Glow still />
    <header><IconButton icon="close" size={28} label="Sair do karaokê" onClick={close} /><span class="soft">{song.title} · {artistOf(song)}</span>
      <button type="button" class="text-button" aria-expanded={panel.value} onClick={() => { panel.value = !panel.value }}><Icon name={mode === 'OFF' ? 'mic_off' : 'mic'} size={20} />{VOICES.find(v => v[0] === mode)[1]}</button>
      <IconButton icon="replay" size={28} label="Recomeçar" onClick={() => seek(0)} /><IconButton icon={playing.value ? 'pause' : 'play_arrow'} size={32} label={playing.value ? 'Pausar' : 'Tocar'} onClick={toggle} /></header>
    {work ? <p class="soft notice">{work.progress === null ? 'Esta música está na fila de preparo do celular.' : `O celular está preparando o karaokê: ${percent(work.progress)}. Pode ir cantando.`}</p>
      : mono.value && mode !== 'NORMAL' && !song.karaoke && <button type="button" class="text-button notice" onClick={() => prepareKaraoke(song)}>Nesta gravação a voz não sai na hora. Clique para preparar com inteligência artificial.</button>}
    <div class="sing" key={line.value}><p>{now.value || count.value || '♪'}</p>{verses.value[now.value] && <small>{verses.value[now.value]}</small>}</div>
    <p class="next soft">{upcoming.value?.text ?? ''}</p>
    {panel.value && <VoicePanel song={song} onClose={() => { panel.value = false }} />}
  </div>
}
