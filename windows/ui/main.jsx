import { render } from 'preact'
import { useEffect, useLayoutEffect, useRef } from 'preact/hooks'
import { Connect } from './connect.jsx'
import { songCount } from './library.js'
import { BottomBar, Karaoke, NowPlaying } from './now.jsx'
import { Page } from './pages.jsx'
import { Artwork, Icon, IconButton, Menu, GenreDialog, LanguageDialog, PlaylistsDialog, CountingDialog, Wordmark, closeDialog } from './parts.jsx'
import { current, next, position, previous, restore, seek, setVolume, toggle } from './player.js'
import { EqualizerDialog } from './settings.jsx'
import { ShareDialog } from './share.jsx'
import { CountryDialog } from './world.jsx'
import { back, canBack, canForward, dialog, forward, go, hasNews, library, menu, phone, player, ready, route, setQuery, settings, start, toast } from './state.js'

const Nav = ({ icon, label, on, onClick }) => <button type="button" class={`nav ${on ? 'on' : ''}`} aria-current={on ? 'page' : undefined} onClick={onClick}><Icon name={icon} />{label}</button>

const STATES = { online: ['wifi', 'Conectado'], connecting: ['wifi', 'Conectando…'], offline: ['wifi_off', 'Fora de alcance'] }

function Sidebar() {
  const r = route.value, [icon, text] = STATES[phone.value.state] ?? STATES.connecting
  return <nav class="sidebar">
    <div class="brand"><Wordmark /></div>
    <Nav icon="home" label="Início" on={r.page === 'home'} onClick={() => go('home')} />
    <Nav icon="library_music" label="Biblioteca" on={r.page === 'library'} onClick={() => go('library', { tab: 'songs' })} />
    <Nav icon="bar_chart" label="Estatísticas" on={r.page === 'stats' || r.page === 'year'} onClick={() => go('stats')} />
    <Nav icon="emoji_events" label="Metas" on={r.page === 'goals'} onClick={() => go('goals')} />
    <header><h2>Playlists</h2><IconButton icon="add" size={20} label="Nova playlist" onClick={() => { dialog.value = { kind: 'playlists', songs: [] } }} /></header>
    <div class="side-list">
      <button type="button" class="line" onClick={() => go('library', { tab: 'favorites' })}><Artwork seed="Favoritas" icon="favorite" class="small" /><span class="song-text"><span class="title">Favoritas</span><span class="soft">{songCount(library.value.favorites.length)}</span></span></button>
      {library.value.playlists.map(p => <button type="button" key={p.id} class={`line ${r.page === 'playlist' && r.id === p.id ? 'on' : ''}`} onClick={() => go('playlist', { id: p.id })}><Artwork cover={p.cover} seed={p.name} icon="queue_music" class="small" /><span class="song-text"><span class="title">{p.name}</span><span class="soft">{songCount(p.songs.length)}</span></span></button>)}
    </div>
    <button type="button" class={`phone ${phone.value.state}`} title="Configurações do celular" onClick={() => go('settings')}><Icon name="smartphone" size={22} /><span class="song-text"><span class="title">{phone.value.name}</span><span class="soft"><Icon name={icon} size={14} />{text}</span></span></button>
  </nav>
}

function TopBar() {
  const box = useRef(null), { page, query } = route.value
  useEffect(() => { const focus = () => { player.open.value = false; box.current?.focus(); box.current?.select() }; addEventListener('buscar', focus); return () => removeEventListener('buscar', focus) }, [])
  return <header class="top">
    <IconButton icon="arrow_back" label="Voltar" disabled={!canBack.value} onClick={back} /><IconButton icon="arrow_forward" label="Avançar" disabled={!canForward.value} onClick={forward} />
    <label class="search"><Icon name="search" size={20} /><input ref={box} type="search" placeholder={hasNews.value ? 'Música, artista, álbum, gênero ou um trecho da letra' : 'Música, artista, álbum ou gênero'} aria-label="Pesquisar na biblioteca" value={page === 'search' ? query : ''} onInput={e => setQuery(e.currentTarget.value)} /></label>
    <IconButton icon="settings" label="Configurações" onClick={() => go('settings')} />
  </header>
}

function Shell() {
  const page = useRef(null), r = route.value
  useLayoutEffect(() => { page.current.scrollTop = r.scroll ?? 0 }, [r.page, r.id, r.key, r.tab, r.year, r.span, r.start, r.detail])
  return <div class="shell"><Sidebar /><TopBar /><main class="page" ref={page} key="page"><Page /></main><BottomBar /></div>
}

function App() {
  if (!ready.value) return null
  const connected = phone.value.state !== 'new' && phone.value.state !== 'removed'
  const d = dialog.value
  return <>
    {connected ? <><Shell /><NowPlaying /><Karaoke /></> : <Connect />}
    {d?.kind === 'playlists' && <PlaylistsDialog songs={d.songs} />}{d?.kind === 'genre' && <GenreDialog songs={d.songs} />}{d?.kind === 'language' && <LanguageDialog songs={d.songs} />}{d?.kind === 'equalizer' && <EqualizerDialog />}{d?.kind === 'share' && <ShareDialog key={d.song.id} song={d.song} />}{d?.kind === 'country' && <CountryDialog artist={d.artist} />}{d?.kind === 'counting' && <CountingDialog />}
    <Menu />
    <div class="toasts" role="status">{toast.value && <p key={toast.value.at}>{toast.value.text}</p>}</div>
  </>
}

addEventListener('keydown', e => {
  const writing = e.target.matches?.('input:not([type=range]):not([type=checkbox])')
  if (e.key === 'Escape') {
    if (menu.value) menu.value = null
    else if (dialog.value) closeDialog()
    else if (player.karaoke.value) player.karaoke.value = false
    else if (player.open.value) player.open.value = false
    return
  }
  if (e.ctrlKey && e.key.toLowerCase() === 'f') { e.preventDefault(); dispatchEvent(new Event('buscar')); return }
  if (!current.value || dialog.value || menu.value) return
  const { volume } = settings.value
  if (e.ctrlKey && !writing) {
    const run = { ArrowRight: next, ArrowLeft: previous, ArrowUp: () => setVolume(Math.min(1, Math.round(volume * 100 + 5) / 100)), ArrowDown: () => setVolume(Math.max(0, Math.round(volume * 100 - 5) / 100)) }[e.key]
    if (run) { e.preventDefault(); run() }
    return
  }
  if (writing || e.altKey || e.metaKey) return
  // Em um botão escolhido com o Tab, o espaço aciona o próprio botão.
  if (e.key === ' ' && !e.target.matches?.('button:focus-visible')) { e.preventDefault(); toggle() }
  if ((e.key === 'ArrowRight' || e.key === 'ArrowLeft') && !e.target.matches?.('input')) { e.preventDefault(); seek(position.value + (e.key === 'ArrowRight' ? 10_000 : -10_000)) }
})
// O botão do meio e os laterais do mouse navegam, em vez de rolar ou abrir janelas.
addEventListener('mouseup', e => { if (e.button === 3) back(); if (e.button === 4) forward() })
addEventListener('dragover', e => e.preventDefault())
addEventListener('drop', e => e.preventDefault())

start().then(() => { restore(); render(<App />, document.getElementById('app')) })
