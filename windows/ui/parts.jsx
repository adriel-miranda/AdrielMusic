import { useSignal } from '@preact/signals'
import { useEffect, useLayoutEffect, useMemo, useRef } from 'preact/hooks'
import { placeholder } from './colors.js'
import { ICONS } from './icons.js'
import { albumOf, artistOf, formatTime, GENRES, LANGUAGES, ROCK_STYLES, languageName, searchable, videoUrl, typedGenre, mainArtist, seedOf, songCount } from './library.js'
import { AVATARS } from './listening.js'
import { current, enqueue, playing, playNext, playSongs } from './player.js'
import { addToPlaylist, coverUrl, createPlaylist, dialog, go, hasGenres, hasLanguages, hasNews, library, menu, offlineItem, playerColors, removeFromPlaylist, say, setFavorite, setGenre, setLanguage, settings } from './state.js'

export const Icon = ({ name, size = 24, class: c = '' }) =>
  <svg class={`icon ${c}`} width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" dangerouslySetInnerHTML={{ __html: ICONS[name] }} />

export const IconButton = ({ icon, label, size = 24, on, class: c = '', ...rest }) =>
  <button type="button" class={`icon-button ${on ? 'on' : ''} ${c}`} title={label} aria-label={label} aria-pressed={on === undefined ? undefined : !!on} {...rest}><Icon name={icon} size={size} /></button>

export const Wordmark = ({ size = 27 }) => <span class="wordmark" style={{ fontSize: `${size}px` }}>Adriel<b>Music</b></span>

export function Artwork({ cover, seed, icon = 'music_note', round, class: c = '', children }) {
  return <span class={`art ${round ? 'round' : ''} ${c}`} style={{ background: placeholder(seed ?? '') }}>
    <Icon name={icon} />
    {cover && <img key={cover} src={coverUrl(cover)} alt="" loading="lazy" draggable={false} onError={e => { e.currentTarget.hidden = true }} />}
    {children}
  </span>
}

/** O personagem das conquistas. Os estágios que ainda não chegaram aparecem só como sombra. */
export function Avatar({ level, shadow, class: c = '' }) {
  const id = useMemo(() => `avatar${Math.random().toString(36).slice(2)}`, []), { layers } = AVATARS[level]
  return <svg class={`avatar ${shadow ? 'shadow' : ''} ${c}`} viewBox="0 0 240 240" aria-hidden="true">
    {!shadow && <defs>{layers.map(([, [from, to]], i) => to && <linearGradient key={i} id={`${id}-${i}`} x1="0" y1="0" x2="0" y2="1"><stop stop-color={from} /><stop offset="1" stop-color={to} /></linearGradient>)}</defs>}
    {layers.map(([path, [from, to], opacity, width, part], i) => {
      if (shadow && opacity < 1) return null
      const paint = shadow ? 'currentColor' : to ? `url(#${id}-${i})` : from
      return <path key={i} class={part} d={path} opacity={opacity} style={{ '--o': opacity }} fill={width ? 'none' : paint} stroke={width ? paint : 'none'} stroke-width={width} stroke-linecap="round" stroke-linejoin="round" />
    })}
  </svg>
}

/** Barras do logotipo: movem-se só com a música tocando. */
export function Bars({ active, count = 32, class: c = '' }) {
  const canvas = useRef(null), state = useRef({ level: 0.18, time: 0 })
  const animate = active && settings.value.effects
  useEffect(() => {
    const el = canvas.current, s = state.current
    let frame, last = performance.now()
    const draw = at => {
      const ratio = devicePixelRatio, w = el.clientWidth, h = el.clientHeight
      if (el.width !== Math.round(w * ratio)) { el.width = Math.round(w * ratio); el.height = Math.round(h * ratio) }
      const dt = Math.min(0.1, (at - last) / 1000); last = at
      const goal = animate ? 1 : 0.18
      s.level += (goal - s.level) * Math.min(1, dt * 6)
      if (animate) s.time += dt
      const g = el.getContext('2d')
      g.setTransform(ratio, 0, 0, ratio, 0, 0)
      g.clearRect(0, 0, w, h)
      const gap = count < 6 ? 2 : 3, bar = (w - gap * (count - 1)) / count, seg = count < 6 ? 3 : 4, rows = Math.max(1, Math.floor(h / (seg + gap)))
      const [a, b] = playerColors.peek()
      for (let i = 0; i < count; i++) {
        const wave = Math.abs(Math.sin(s.time * (2.1 + i % 5 * 0.55) + i * 1.7)) * 0.7 + Math.abs(Math.sin(s.time * 1.3 + i * 0.6)) * 0.3
        for (let row = 0; row < Math.max(1, Math.round(wave * s.level * rows)); row++) {
          g.fillStyle = `rgb(${a.map((v, k) => Math.round(v + (b[k] - v) * row / rows)).join(' ')})`
          g.beginPath(); g.roundRect(i * (bar + gap), h - (row + 1) * (seg + gap), bar, seg, 1); g.fill()
        }
      }
      if (animate || Math.abs(s.level - goal) > 0.01) frame = requestAnimationFrame(draw)
    }
    frame = requestAnimationFrame(draw)
    return () => cancelAnimationFrame(frame)
  }, [animate, count, playerColors.value])
  return <canvas ref={canvas} class={`bars ${c}`} />
}

/** Controle deslizante com o preenchimento na cor de destaque. */
export function Slider({ value, max, step = 'any', label, text, onInput, onChange, class: c = '' }) {
  const part = max > 0 ? Math.min(100, value / max * 100) : 0
  return <input type="range" class={`slider ${c}`} min={0} max={max || 1} step={step} value={value} aria-label={label} aria-valuetext={text} style={{ '--part': `${part}%` }}
    onInput={e => onInput(e.currentTarget.valueAsNumber)} onChange={e => onChange?.(e.currentTarget.valueAsNumber)}
    // As setas continuam mudando de música e a barra de espaço, tocando e pausando.
    onKeyDown={e => { if (e.key === ' ') e.preventDefault() }} />
}

export const Chips = ({ options, value, onSelect, label }) => <div class="chips" role="group" aria-label={label}>
  {options.map(([key, text]) => <button type="button" key={key} class={`chip ${key === value ? 'on' : ''}`} aria-pressed={key === value} onClick={() => onSelect(key)}>{text}</button>)}
</div>

export const Empty = ({ icon, title, text, children }) => <div class="empty"><span class="bubble"><Icon name={icon} size={38} /></span><h2>{title}</h2><p>{text}</p>{children}</div>

// ---- Músicas ------------------------------------------------------------------------------------

export function openSongMenu(event, song, playlist) {
  event.preventDefault()
  const box = event.currentTarget.getBoundingClientRect()
  const at = event.type === 'contextmenu' ? { x: event.clientX, y: event.clientY } : { x: box.right, y: box.bottom, right: true }
  const known = song.album.trim()
  menu.value = { ...at, items: [
    { icon: 'skip_next', label: 'Tocar a seguir', run: () => playNext([song]) },
    { icon: 'queue_music', label: 'Adicionar à fila', run: () => enqueue([song]) },
    { icon: 'playlist_add', label: 'Adicionar a uma playlist', run: () => { dialog.value = { kind: 'playlists', songs: [song] } } },
    { icon: song.favorite ? 'favorite' : 'favorite_border', label: song.favorite ? 'Tirar das favoritas' : 'Favoritar', run: () => setFavorite(song, !song.favorite) },
    song.artist.trim() && { icon: 'person', label: 'Ir para o artista', run: () => goToArtist(song) },
    known && { icon: 'album', label: 'Ir para o álbum', run: () => goToAlbum(song) },
    hasNews.value && { icon: 'auto_awesome', label: 'Parecidas com esta', run: () => go('similar', { id: song.id }) },
    offlineItem(`s:${song.id}`, `“${song.title}”`),
    hasGenres.value && { icon: 'category', label: song.genre ? `Gênero: ${song.genre}` : 'Escolher o gênero', run: () => { dialog.value = { kind: 'genre', songs: [song] } } },
    hasLanguages.value && { icon: 'language', label: song.language ? `Idioma: ${languageName(song.language)}` : 'Escolher o idioma', run: () => { dialog.value = { kind: 'language', songs: [song] } } },
    { icon: 'share', label: 'Compartilhar', run: () => { dialog.value = { kind: 'share', song } } },
    { icon: 'smart_display', label: 'Ver clipe no YouTube', run: () => window.open(videoUrl(song)) },
    playlist && { icon: 'delete', label: 'Tirar desta playlist', run: () => removeFromPlaylist(playlist, song) },
  ].filter(Boolean) }
}
export const goToArtist = song => song.artist.trim() && go('artist', { key: mainArtist(song.artist, library.value.artists) })
export function goToAlbum(song) { const album = library.value.albums.find(a => a.songs.some(s => s.id === song.id)); if (album) go('album', { key: album.key }) }

export const Heart = ({ song, size = 20 }) =>
  <IconButton icon={song.favorite ? 'favorite' : 'favorite_border'} size={size} label={song.favorite ? 'Tirar das favoritas' : 'Favoritar'} on={song.favorite > 0} class="heart" onClick={() => setFavorite(song, !song.favorite)} />

const ROW = 60

function SongRow({ song, index, onPlay, playlist, number }) {
  const now = current.value?.id === song.id
  return <div class={`song ${now ? 'now' : ''} ${song.missing ? 'missing' : ''}`} style={{ transform: `translateY(${index * ROW}px)` }} onContextMenu={e => openSongMenu(e, song, playlist)}>
    <button type="button" class="song-main" onClick={() => onPlay(index)} aria-label={`Tocar ${song.title}, ${artistOf(song)}`}>
      <span class="song-number">{number}</span>
      <Artwork cover={song.cover} seed={seedOf(song)} class="small">{now ? <span class="veil"><Bars active={playing.value} count={3} /></span> : <span class="veil hover"><Icon name="play_arrow" /></span>}</Artwork>
      <span class="song-text"><span class="title">{song.title}</span><span class="soft">{song.missing ? 'Arquivo não encontrado · ' : song.away ? 'No Google Drive · ' : ''}{artistOf(song)}</span></span>
      <span class="song-album soft">{song.album.trim() ? albumOf(song) : ''}</span>
    </button>
    <Heart song={song} />
    <span class="song-time soft">{formatTime(song.playMs)}</span>
    <IconButton icon="more_vert" size={20} label={`Opções de ${song.title}`} onClick={e => openSongMenu(e, song, playlist)} />
  </div>
}

/** Só desenha as linhas visíveis: bibliotecas de milhares de músicas abrem na hora. */
export function SongList({ songs, playlist, numbered }) {
  const box = useRef(null), range = useSignal([0, 24])
  useLayoutEffect(() => {
    const page = box.current.closest('.page')
    const measure = () => {
      const top = page.getBoundingClientRect().top - box.current.getBoundingClientRect().top
      const from = Math.max(0, Math.floor(top / ROW) - 6), to = Math.min(songs.length, Math.ceil((top + page.clientHeight) / ROW) + 6)
      if (from !== range.peek()[0] || to !== range.peek()[1]) range.value = [from, to]
    }
    measure()
    page.addEventListener('scroll', measure, { passive: true })
    const size = new ResizeObserver(measure)
    size.observe(page)
    return () => { page.removeEventListener('scroll', measure); size.disconnect() }
  }, [songs])
  const [from, to] = range.value
  return <div class={`songs ${numbered ? 'numbered' : ''}`} ref={box} style={{ height: `${songs.length * ROW}px` }}>
    {songs.slice(from, to).map((song, i) => <SongRow key={song.id} song={song} index={from + i} number={numbered ? from + i + 1 : ''} playlist={playlist} onPlay={at => playSongs(songs, at)} />)}
  </div>
}

// ---- Menu, janelas e avisos -----------------------------------------------------------------------

export function Menu() {
  const m = menu.value, box = useRef(null)
  useLayoutEffect(() => {
    if (!m) return
    const { offsetWidth: w, offsetHeight: h } = box.current
    const x = m.right ? m.x - w : m.x
    box.current.style.left = `${Math.max(8, Math.min(x, innerWidth - w - 8))}px`
    box.current.style.top = `${Math.max(8, m.y + h > innerHeight - 8 ? m.y - h - (m.right ? 40 : 0) : m.y)}px`
    box.current.querySelector('button')?.focus()
  }, [m])
  if (!m) return null
  const close = () => { menu.value = null }
  const keys = e => {
    const all = [...box.current.querySelectorAll('button')], at = all.indexOf(document.activeElement)
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { e.preventDefault(); all[(at + (e.key === 'ArrowDown' ? 1 : all.length - 1)) % all.length].focus() }
    if (e.key === 'Tab') close()
  }
  return <div class="menu-back" onMouseDown={close} onContextMenu={e => { e.preventDefault(); close() }}>
    <div class="menu" role="menu" ref={box} onMouseDown={e => e.stopPropagation()} onKeyDown={keys}>
      {m.items.map(i => <button type="button" role="menuitem" key={i.label} onClick={() => { close(); i.run() }}><Icon name={i.icon} size={20} />{i.label}{i.on && <Icon name="check" size={20} class="end" />}</button>)}
    </div>
  </div>
}

export function Window({ title, onClose, children, wide }) {
  const box = useRef(null)
  useEffect(() => { const before = document.activeElement; box.current.querySelector('input, button:not(.close)')?.focus(); return () => before?.focus?.() }, [])
  return <div class="window-back" onMouseDown={onClose}>
    <div class={`window ${wide ? 'wide' : ''}`} role="dialog" aria-modal="true" aria-label={title} ref={box} onMouseDown={e => e.stopPropagation()}>
      <header><h2>{title}</h2><IconButton icon="close" label="Fechar" class="close" onClick={onClose} /></header>
      {children}
    </div>
  </div>
}

export const closeDialog = () => { dialog.value = null }

export const CountingDialog = () => <Window title="Como a contagem funciona" onClose={closeDialog}>
  <p>Cada música conta depois de 30 segundos ouvidos, ou da metade, se ela tiver menos de 1 minuto. A semana vai de segunda a domingo.</p>
  <p class="soft">O que você ouve aqui e no celular entra na mesma conta. O histórico fica no celular, e dá para apagá-lo nas Configurações dele.</p>
</Window>

export function GenreDialog({ songs }) {
  const existing = library.value.genres.map(g => g.name).filter(Boolean), before = new Set(songs.map(s => s.genre)).size === 1 ? songs[0].genre : ''
  const chosen = useSignal(before), other = useSignal(''), result = other.value.trim() ? typedGenre(other.value, existing) : chosen.value
  const save = e => { e.preventDefault(); closeDialog(); setGenre(songs, result) }
  const chip = g => <button type="button" key={g} class={`chip ${g === result ? 'on' : ''}`} aria-pressed={g === result} onClick={() => { other.value = ''; chosen.value = chosen.value === g ? '' : g }}>{g}</button>
  return <Window title="Gênero" onClose={closeDialog}>
    <form onSubmit={save}>
      <p>{songs.length === 1 ? `Qual é o gênero de “${songs[0].title}”?` : `O gênero escolhido vale para ${songCount(songs.length)}.`}</p>
      <div class="genre-chips">
        <div class="chips" role="group" aria-label="Gêneros">{[...new Set([...existing.filter(g => !ROCK_STYLES.includes(g)), ...GENRES])].map(chip)}</div>
        <h3>Variações do rock</h3>
        <div class="chips" role="group" aria-label="Variações do rock">{ROCK_STYLES.map(chip)}</div>
      </div>
      <div class="new-playlist"><input type="text" maxLength={40} placeholder="Escrever outro" aria-label="Escrever outro gênero" value={other} onInput={e => { other.value = e.currentTarget.value }} /><button class="button" disabled={result === before && songs.length === 1}>Salvar</button></div>
    </form>
  </Window>
}

export function LanguageDialog({ songs }) {
  const before = new Set(songs.map(s => s.language)).size === 1 ? songs[0].language : '', chosen = useSignal(before), query = useSignal('')
  const options = [...new Set([...library.value.languages.map(l => l.tag).filter(Boolean), ...LANGUAGES])].filter(t => searchable(languageName(t)).includes(searchable(query.value.trim())))
  const save = e => { e.preventDefault(); closeDialog(); setLanguage(songs, chosen.value) }
  return <Window title="Idioma" onClose={closeDialog}>
    <form onSubmit={save}>
      <p>{songs.length === 1 ? `Em que idioma “${songs[0].title}” é cantada?` : `O idioma escolhido vale para ${songCount(songs.length)}.`}</p>
      <div class="genre-chips"><div class="chips" role="group" aria-label="Idiomas">{options.map(t => <button type="button" key={t} class={`chip ${t === chosen.value ? 'on' : ''}`} aria-pressed={t === chosen.value} onClick={() => { chosen.value = chosen.value === t ? '' : t }}>{languageName(t)}</button>)}{!options.length && <p class="soft">Nenhum idioma com esse nome.</p>}</div></div>
      <div class="new-playlist"><input type="text" maxLength={40} placeholder="Procurar idioma" aria-label="Procurar idioma" value={query} onInput={e => { query.value = e.currentTarget.value }} /><button class="button" disabled={chosen.value === before && songs.length === 1}>Salvar</button></div>
    </form>
  </Window>
}

export function PlaylistsDialog({ songs }) {
  const name = useSignal('')
  const create = async e => {
    e.preventDefault()
    const text = name.value.trim()
    if (!text) return
    closeDialog()
    const id = await createPlaylist(text, songs)
    if (id === null) return
    if (songs.length) say(`Playlist “${text}” criada com ${songCount(songs.length)}.`); else go('playlist', { id })
  }
  const inside = p => songs.filter(s => p.songs.some(x => x.id === s.id)).length, full = library.value.playlists.filter(p => songs.length && inside(p) === songs.length)
  return <Window title={songs.length ? 'Adicionar a uma playlist' : 'Nova playlist'} onClose={closeDialog}>
    {full.length > 0 && <p class="accent">{songs.length === 1 ? 'Já está em ' : 'Já estão em '}{new Intl.ListFormat('pt-BR').format(full.map(p => `“${p.name}”`))}.</p>}
    <form class="new-playlist" onSubmit={create}>
      <input type="text" maxLength={80} placeholder="Nome da nova playlist" aria-label="Nome da nova playlist" value={name} onInput={e => { name.value = e.currentTarget.value }} />
      <button class="button" disabled={!name.value.trim()}>Criar</button>
    </form>
    {songs.length > 0 && <div class="pick">
      {library.value.playlists.map(p => { const n = inside(p), all = n === songs.length; return <button type="button" class={`line ${all ? 'inside' : ''}`} key={p.id} disabled={all} onClick={() => { closeDialog(); addToPlaylist(p, songs) }}>
        <Artwork cover={p.cover} seed={p.name} icon="queue_music" class="small" /><span class="song-text"><span class="title">{p.name}</span><span class="soft">{all ? 'Já está nesta playlist · ' : n ? `${n} de ${songs.length} já estão aqui · ` : ''}{songCount(p.songs.length)}</span></span>{all && <Icon name="check_circle" class="accent" />}
      </button> })}
    </div>}
  </Window>
}
