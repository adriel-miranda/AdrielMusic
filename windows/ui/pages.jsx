import { useSignal } from '@preact/signals'
import { useEffect } from 'preact/hooks'
import { formatLong, formatNumber, genreName, languageName, mainArtist, plays, search, SORTS, songCount, songsWithArtist, artistOf, seedOf, UNKNOWN_ARTIST } from './library.js'
import { AVATARS, bestOf, comparison, dateOf, datesOf, DAY_PARTS, dayLabel, dayName, endOf, MONTHS, SPANS, titleOf, todayNumber, UNLOCKED, weekRange, yearStart } from './listening.js'
import { Artwork, Avatar, Chips, Empty, Icon, IconButton, SongList } from './parts.jsx'
import { current, enqueue, playAll, playing, playNext, playSongs, resume } from './player.js'
import { achievements, createPlaylist, dialog, go, hasGenres, hasLanguages, hasNews, hasWorkout, history, library, loadListens, menu, offline, offlineItem, online, phone, route, say, setting, settings, update } from './state.js'
import { Settings } from './settings.jsx'
import { findVerses, loadMixes, loadWorkout, mixes, similarTo, workout } from './artists.js'
import { ArtistPicture, ArtistStory, Countries, Country } from './world.jsx'

const capital = text => text[0].toUpperCase() + text.slice(1)
const minutes = n => n === 1 ? '1 minuto' : `${formatNumber(n)} minutos`
const days = n => n === 1 ? '1 dia' : `${formatNumber(n)} dias`

export function Card({ cover, seed, title, detail, icon = 'album', round, onClick, onPlay }) {
  return <div class={`card ${round ? 'centered' : ''}`}>
    <button type="button" class="card-main" onClick={onClick}>
      <Artwork cover={cover} seed={seed} icon={icon} round={round} />
      <span class="title">{title}</span><span class="soft">{detail}</span>
    </button>
    {onPlay && <button type="button" class="card-play" aria-label={`Tocar ${title}`} title={`Tocar ${title}`} onClick={onPlay}><Icon name="play_arrow" size={28} /></button>}
  </div>
}
const Shelf = ({ children }) => <div class="shelf">{children}</div>
const Section = ({ title, onAll, children }) => <section><header class="section"><h2>{title}</h2>{onAll && <button type="button" class="text-button" onClick={onAll}>Ver tudo</button>}</header>{children}</section>

const SongCards = ({ songs, list = songs }) => <Shelf>{songs.map(s => <Card key={s.id} cover={s.cover} seed={seedOf(s)} icon="music_note" title={s.title} detail={artistOf(s)} onClick={() => playSongs(list, list.indexOf(s))} />)}</Shelf>
const AlbumCard = ({ a }) => <Card cover={a.cover} seed={a.name} title={a.name} detail={a.artist || songCount(a.songs.length)} onClick={() => go('album', { key: a.key })} onPlay={() => playAll(a.songs, false)} />
const ArtistCard = ({ a }) => <Card cover={a.cover} seed={a.name} icon="person" round title={a.name} detail={songCount(a.songs.length)} onClick={() => go('artist', { key: a.key })} onPlay={() => playAll(a.songs, true)} />
const GenreCard = ({ g }) => <Card cover={g.cover} seed={genreName(g.name)} icon="category" title={genreName(g.name)} detail={songCount(g.songs.length)} onClick={() => go('genre', { key: g.name })} onPlay={() => playAll(g.songs, true)} />
const PlaylistCard = ({ p }) => <Card cover={p.cover} seed={p.name} icon="queue_music" title={p.name} detail={songCount(p.songs.length)} onClick={() => go('playlist', { id: p.id })} onPlay={p.songs.length ? () => playAll(p.songs, false) : null} />

const songsById = ids => ids.map(id => library.value.byId.get(id)).filter(Boolean)
function MixCard({ m }) {
  const songs = songsById(m.songs)
  return <Card cover={songs.find(s => s.cover)?.cover} seed={m.name} icon="auto_awesome" title={m.name} detail={songCount(songs.length)} onClick={() => go('mix', { key: m.id })} onPlay={songs.length ? () => playSongs(songs, 0, { shuffle: false }) : null} />
}

// ---- Início -------------------------------------------------------------------------------------

function Home() {
  const l = library.value, song = current.value
  useEffect(() => { if (online.value) { loadListens(); loadMixes() } }, [online.value, l])
  const today = new Date(), day = todayNumber(), h = history.value, week = h?.get('week', SPANS.week.start(day)), month = h?.get('month', SPANS.month.start(day))
  const special = today.getMonth() === 11 ? today.getFullYear() : today.getMonth() === 0 ? today.getFullYear() - 1 : null
  const tiles = [
    { title: 'Favoritas', icon: 'favorite', run: () => go('library', { tab: 'favorites' }) },
    { title: 'Tocar tudo no aleatório', icon: 'shuffle', run: () => playAll(l.songs, true) },
    ...l.playlists.slice(0, 4).map(p => ({ title: p.name, cover: p.cover, icon: 'queue_music', run: () => go('playlist', { id: p.id }) })),
    ...l.recentAlbums.map(a => ({ title: a.name, cover: a.cover, icon: 'album', run: () => go('album', { key: a.key }) })),
  ].slice(0, 8)
  const top = (month?.songs ?? []).slice(0, 12)
  return <>
    <div class="tiles">{tiles.map((t, i) => <button type="button" class="tile" key={i} onClick={t.run}><Artwork cover={t.cover} seed={t.title} icon={t.icon} /><span>{t.title}</span></button>)}</div>
    {song && !playing.value && <button type="button" class="resume" onClick={resume}>
      <Artwork cover={song.cover} seed={seedOf(song)} /><span class="song-text"><span>Continuar ouvindo</span><span class="title">{song.title}</span><span>{artistOf(song)}</span></span><Icon name="play_arrow" size={36} />
    </button>}
    {l.recentlyPlayed.length > 0 && <Section title="Tocadas recentemente"><SongCards songs={l.recentlyPlayed} /></Section>}
    {mixes.value?.length > 0 && <Section title="Feitas para você"><Shelf>{mixes.value.map(m => <MixCard key={m.id} m={m} />)}</Shelf></Section>}
    {hasWorkout.value && <button type="button" class="goals-card" onClick={() => go('workout')}><Icon name="directions_run" size={30} /><span class="song-text"><span class="title">Modo treino</span><span class="soft">Músicas escolhidas pelo ritmo, das calmas às agitadas</span></span></button>}
    {h && <button type="button" class="goals-card" onClick={() => go('stats')}><Icon name="bar_chart" size={30} /><span class="song-text"><span class="title">Sua semana em música</span><span class="soft">{week.plays ? `${minutes(week.minutes)} · ${week.songs[0].title}` : 'Ouça uma música para começar a semana.'}</span></span></button>}
    {special && h?.get('year', yearStart(special)).plays > 0 && <YearCard year={special} />}
    {h && <Section title={`Mais ouvidas de ${MONTHS[today.getMonth()]}`} onAll={() => go('stats', { span: 'month', start: SPANS.month.start(day), detail: 'songs' })}>
      {top.length ? <Shelf>{top.map(s => <Card key={s.title + s.artist} cover={s.cover} seed={s.title} icon="music_note" title={s.title} detail={plays(s.plays)} onClick={() => playTop(top, s)} />)}</Shelf> : <p class="soft">Aparecem aqui conforme você ouve suas músicas.</p>}
    </Section>}
    {achievements.value && <button type="button" class="goals-card" onClick={() => go('goals')}><Avatar level={achievements.value.level} /><span class="song-text"><span class="title">Metas e conquistas</span><span class="accent">{AVATARS[achievements.value.level].name}</span><span class="soft">{achievements.value.streak > 0 && `${streakText(achievements.value.streak)} · `}{monthText(achievements.value)}</span></span></button>}
    {l.playlists.length > 0 && <Section title="Suas playlists" onAll={() => go('library', { tab: 'playlists' })}><Shelf>{l.playlists.map(p => <PlaylistCard key={p.id} p={p} />)}</Shelf></Section>}
    {l.favorites.length > 0 && <Section title="Favoritas" onAll={() => go('library', { tab: 'favorites' })}><SongCards songs={l.favorites.slice(0, 15)} list={l.favorites} /></Section>}
    <Section title="Adicionadas recentemente"><SongCards songs={l.recentlyAdded} /></Section>
    {l.albums.some(a => a.key) && <Section title="Álbuns" onAll={() => go('library', { tab: 'albums' })}><Shelf>{l.albums.filter(a => a.key).slice(0, 15).map(a => <AlbumCard key={a.key} a={a} />)}</Shelf></Section>}
    {l.artists.some(a => a.known) && <Section title="Artistas" onAll={() => go('library', { tab: 'artists' })}><Shelf>{l.artists.filter(a => a.known).slice(0, 15).map(a => <ArtistCard key={a.key} a={a} />)}</Shelf></Section>}
  </>
}

// ---- Biblioteca ---------------------------------------------------------------------------------

const LanguageCard = ({ l }) => <Card cover={l.cover} seed={l.name} icon="language" title={l.name} detail={songCount(l.songs.length)} onClick={() => go('language', { key: l.tag })} onPlay={() => playAll(l.songs, true)} />
const TABS = [['songs', 'Músicas'], ['playlists', 'Playlists'], ['artists', 'Artistas'], ['albums', 'Álbuns'], ['genres', 'Gêneros'], ['languages', 'Idiomas'], ['countries', 'Países'], ['favorites', 'Favoritas'], ['recent', 'Recentes']]

const offlineText = (item, songs) => !offline.value?.has(item) ? '' : (away => away ? ` · Originais no celular: ${songs.length - away} de ${songs.length}` : ' · Offline no celular')(songs.filter(s => s.away || s.small).length)
const PlayBar = ({ songs, children }) => <div class="play-bar">{children}<span class="space" />
  <IconButton icon="shuffle" label="Tocar no aleatório" class="accent" onClick={() => playAll(songs, true)} />
  <button type="button" class="round-play" aria-label="Tocar em ordem" title="Tocar em ordem" onClick={() => playAll(songs, false)}><Icon name="play_arrow" size={28} /></button>
</div>

function SortButton() {
  const open = e => {
    const box = e.currentTarget.getBoundingClientRect()
    menu.value = { x: box.left, y: box.bottom, items: Object.entries(SORTS).map(([key, label]) => ({ icon: 'sort', label, on: settings.value.sort === key, run: () => update({ sort: key }) })) }
  }
  return <button type="button" class="text-button" onClick={open} aria-label={`Ordenar por: ${SORTS[settings.value.sort]}`}><Icon name="sort" size={20} />{SORTS[settings.value.sort]}</button>
}

function Library() {
  const l = library.value, tab = route.value.tab ?? 'songs'
  return <>
    <h1>Biblioteca</h1>
    <Chips label="Mostrar" options={TABS.filter(t => t[0] === 'genres' ? hasGenres.value : t[0] === 'languages' ? hasLanguages.value : t[0] === 'countries' ? hasNews.value : true)} value={tab} onSelect={t => { route.value = { page: 'library', tab: t } }} />
    {tab === 'songs' && <><PlayBar songs={l.songs}><SortButton /><span class="soft">{songCount(l.songs.length)}</span></PlayBar><SongList songs={l.songs} /></>}
    {tab === 'recent' && <><PlayBar songs={l.recentlyAdded}><span class="soft">Últimas adicionadas</span></PlayBar><SongList songs={l.recentlyAdded} /></>}
    {tab === 'favorites' && (l.favorites.length ? <><PlayBar songs={l.favorites}><span class="soft">{songCount(l.favorites.length)}{offlineText('favoritas', l.favorites)}</span>{(o => o && <IconButton icon={o.icon} label={o.label} on={offline.value.has('favoritas')} onClick={o.run} />)(offlineItem('favoritas', 'Tudo nas favoritas'))}</PlayBar><SongList songs={l.favorites} /></> : <Empty icon="favorite" title="Nenhuma favorita ainda" text="Clique no coração de uma música para guardá-la aqui." />)}
    {tab === 'playlists' && <Playlists />}
    {tab === 'artists' && <div class="grid">{l.artists.map(a => <ArtistCard key={a.key} a={a} />)}</div>}
    {tab === 'genres' && <div class="grid">{l.genres.map(g => <GenreCard key={g.name} g={g} />)}</div>}
    {tab === 'languages' && <div class="grid">{l.languages.map(x => <LanguageCard key={x.tag} l={x} />)}</div>}
    {tab === 'countries' && <Countries />}
    {tab === 'albums' && <div class="grid">{l.albums.map(a => <AlbumCard key={a.key} a={a} />)}</div>}
  </>
}

function Playlists() {
  const { playlists, favorites } = library.value
  return <>
    <div class="play-bar"><button type="button" class="button" onClick={() => { dialog.value = { kind: 'playlists', songs: [] } }}><Icon name="add" size={20} />Nova playlist</button></div>
    <div class="grid">
      <Card seed="Favoritas" icon="favorite" title="Favoritas" detail={songCount(favorites.length)} onClick={() => { route.value = { page: 'library', tab: 'favorites' } }} />
      {playlists.map(p => <PlaylistCard key={p.id} p={p} />)}
    </div>
  </>
}

function Detail({ kind, title, detail, cover, icon, round, songs, playlist, empty, genre, language, picture, save, children }) {
  const more = e => {
    const box = e.currentTarget.getBoundingClientRect()
    menu.value = { x: box.left, y: box.bottom, items: [
      { icon: 'skip_next', label: 'Tocar a seguir', run: () => playNext(songs) }, { icon: 'queue_music', label: 'Adicionar à fila', run: () => enqueue(songs) },
      { icon: 'playlist_add', label: 'Adicionar a uma playlist', run: () => { dialog.value = { kind: 'playlists', songs } } },
      ...(playlist && offline.value ? [offlineItem(`p:${playlist.id}`, `“${playlist.name}”`)] : []),
      ...(genre !== undefined ? [{ icon: 'category', label: genre ? 'Trocar o gênero de todas' : 'Escolher o gênero de todas', run: () => { dialog.value = { kind: 'genre', songs } } }] : []),
      ...(language !== undefined ? [{ icon: 'language', label: language ? 'Trocar o idioma de todas' : 'Escolher o idioma de todas', run: () => { dialog.value = { kind: 'language', songs } } }] : []),
    ] }
  }
  return <>
    <header class="detail">{picture ?? <Artwork cover={cover} seed={title} icon={icon} round={round} />}<div><span class="soft">{kind}</span><h1>{title}</h1><p class="soft">{detail}</p>
      {songs.length > 0 && <div class="buttons"><button type="button" class="button" onClick={() => playAll(songs, false)}><Icon name="play_arrow" size={22} />Tocar</button><button type="button" class="button outline" onClick={() => playAll(songs, true)}><Icon name="shuffle" size={20} />Aleatório</button>{save && <button type="button" class="button outline" onClick={save}><Icon name="playlist_add" size={20} />Salvar como playlist</button>}<IconButton icon="more_vert" label="Mais opções" onClick={more} /></div>}
    </div></header>
    {children}
    {songs.length ? <SongList songs={songs} playlist={playlist} numbered /> : <p class="soft none">{empty}</p>}
  </>
}
const length = songs => `${songCount(songs.length)} · ${formatLong(songs.reduce((t, s) => t + s.playMs, 0))}`
const Gone = () => <Empty icon="library_music" title="Não está mais na biblioteca" text="Isso foi removido ou mudou de nome no celular." />

function Album() {
  const a = library.value.albums.find(x => x.key === route.value.key)
  return a ? <Detail kind="Álbum" title={a.name} detail={[a.artist, length(a.songs)].filter(Boolean).join(' · ')} cover={a.cover} icon="album" songs={a.songs} /> : <Gone />
}
function Artist() {
  const l = library.value, a = l.artists.find(x => x.key === route.value.key)
  if (!a) return <Gone />
  // As músicas dele primeiro; depois, as que ele divide com outros artistas.
  const shared = a.known ? songsWithArtist(l.songs, a.name).filter(s => !a.songs.includes(s)) : []
  const albums = l.albums.filter(x => x.key && x.songs.some(s => a.songs.includes(s)))
  return <><Detail kind="Artista" title={a.name} detail={length([...a.songs, ...shared]) + (shared.length ? ` · ${formatNumber(shared.length)} com outros artistas` : '')} cover={a.cover} icon="person" round songs={[...a.songs, ...shared]} picture={hasNews.value && a.known && <ArtistPicture name={a.name} cover={a.cover} />}>{hasNews.value && a.known && <ArtistStory name={a.name} />}</Detail>{albums.length > 0 && <Section title="Álbuns"><Shelf>{albums.map(x => <AlbumCard key={x.key} a={x} />)}</Shelf></Section>}</>
}
const saveAs = (name, songs) => async () => { const id = await createPlaylist(name.slice(0, 80), songs); if (id !== null) go('playlist', { id }) }
function Mix() {
  useEffect(() => { loadMixes() }, [online.value])
  const m = mixes.value?.find(x => x.id === route.value.key), songs = m && songsById(m.songs)
  return m ? <Detail kind="Feita para você" title={m.name} detail={[m.detail, length(songs)].filter(Boolean).join(' · ')} cover={songs.find(s => s.cover)?.cover} icon="auto_awesome" songs={songs} save={saveAs(m.name, songs)} /> : mixes.value ? <Empty icon="auto_awesome" title="Este mix mudou" text="Os mixes se renovam conforme você ouve. Os de agora estão em Início." /> : <Loading />
}
function Similar() {
  const { id } = route.value, song = library.value.byId.get(id), found = useSignal(null)
  useEffect(() => { let on = true; found.value = null; if (song && online.value) similarTo(song).then(list => { if (on) found.value = list ?? [] }); return () => { on = false } }, [id, online.value])
  if (!song) return <Gone />
  if (!found.value) return <Loading />
  const songs = songsById(found.value), title = `Parecidas com “${song.title}”`
  return <Detail kind="Feita para você" title={title} detail={`Pelo gênero, artista, idioma e o que você ouve junto · ${length(songs)}`} cover={song.cover} icon="auto_awesome" songs={songs} save={songs.length ? saveAs(title, songs) : null} empty="Nenhuma parecida na biblioteca por enquanto. Escolher o gênero da música ajuda." />
}

const PACES = { LIGHT: ['Leve', 'As mais calmas: caminhada e alongamento'], MEDIUM: ['Médio', 'As do meio: musculação e bicicleta'], STRONG: ['Forte', 'As mais agitadas: corrida e treino intenso'], RISING: ['Crescente', 'Começa calmo, acelera e desacelera no fim'] }
function Workout() {
  const { pace, minutes: time, list, failed } = workout.value
  useEffect(() => { if (online.value && !workout.value.list?.ready) loadWorkout() }, [online.value])
  if (!hasWorkout.value) return <Empty icon="directions_run" title="Modo treino" text="Atualize o AdrielMusic do celular para usar o modo treino aqui." />
  const again = <button type="button" class="button" onClick={() => loadWorkout()}><Icon name="refresh" size={20} />Tentar de novo</button>
  if (!list) return failed || !online.value ? <Empty icon="wifi_off" title="O celular não respondeu" text="É ele que escolhe as músicas pelo ritmo. Tente de novo quando ele estiver por perto.">{again}</Empty> : <Loading />
  const total = library.value.songs.length, measuring = list.measuring && list.checked < total
  if (!list.ready) return list.measuring ? <Empty icon="directions_run" title="Medindo o ritmo" text={`O celular já mediu ${formatNumber(list.checked)} de ${songCount(total)}. Com umas 10 prontas, o treino já funciona.`}>{again}</Empty>
    : <Empty icon="directions_run" title="Falta medir o ritmo" text="No celular, ligue Configurações > Medir o ritmo das músicas. Ele ouve cada uma uma vez e nada é enviado.">{again}</Empty>
  const songs = songsById(list.songs), { slowest: a, fastest: b } = list
  return <div class="workout">
    <h1>Modo treino</h1>
    <h2>Ritmo</h2>
    <Chips label="Ritmo" options={Object.entries(PACES).map(([key, [name]]) => [key, name])} value={pace} onSelect={pace => loadWorkout({ pace })} />
    <p class="soft">{PACES[pace][1]}</p>
    <h2>Duração</h2>
    <Chips label="Duração" options={[15, 30, 45, 60, 90].map(m => [m, `${m} min`])} value={time} onSelect={minutes => loadWorkout({ minutes })} />
    <div class="buttons"><button type="button" class="button" disabled={!songs.length} onClick={() => playAll(songs, false)}><Icon name="play_arrow" size={22} />Começar</button><button type="button" class="button outline" onClick={() => loadWorkout()}><Icon name="refresh" size={20} />Trocar</button>{songs.length > 0 && <button type="button" class="button outline" onClick={saveAs(`Treino ${PACES[pace][0].toLowerCase()}`, songs)}><Icon name="playlist_add" size={20} />Salvar como playlist</button>}</div>
    <p class="soft">{failed ? 'O celular não respondeu. Esta é a lista anterior.' : [length(songs), b > 0 && (a === b ? `${a} batidas por minuto` : `de ${a} a ${b} batidas por minuto`), measuring && `ainda medindo: ${formatNumber(list.checked)} de ${formatNumber(total)}`].filter(Boolean).join(' · ')}</p>
    <SongList songs={songs} numbered />
  </div>
}
function Genre() {
  const { key } = route.value, g = library.value.genres.find(x => x.name === key)
  return g ? <Detail kind="Gênero" title={genreName(g.name)} detail={length(g.songs)} cover={g.cover} icon="category" songs={g.songs} genre={g.name} /> : <Empty icon="category" title={genreName(key)} text={key ? 'Nenhuma música deste gênero.' : 'Todas as suas músicas têm gênero.'} />
}
function Language() {
  const { key } = route.value, l = library.value.languages.find(x => x.tag === key)
  return l ? <Detail kind="Idioma" title={l.name} detail={length(l.songs)} cover={l.cover} icon="language" songs={l.songs} language={l.tag} /> : <Empty icon="language" title={languageName(key)} text={key ? 'Nenhuma música neste idioma.' : 'Todas as suas músicas têm idioma.'} />
}
function Playlist() {
  const p = library.value.playlists.find(x => x.id === route.value.id)
  return p ? <Detail kind="Playlist" title={p.name} detail={p.songs.length ? length(p.songs) + offlineText(`p:${p.id}`, p.songs) : songCount(0)} cover={p.cover} icon="queue_music" songs={p.songs} playlist={p} empty="Esta playlist está vazia. Clique com o botão direito em uma música para adicioná-la." /> : <Gone />
}

// ---- Pesquisa -----------------------------------------------------------------------------------

/** As letras ficam no celular: a pergunta sai quando a pessoa para de digitar. */
function useVerses(query) {
  const text = query.trim(), found = useSignal({ text: '', list: [] })
  useEffect(() => {
    if (!hasNews.value || text.length < 2) { found.value = { text, list: [] }; return }
    let on = true
    const wait = setTimeout(async () => { const list = await findVerses(text); if (on) found.value = { text, list } }, 350)
    return () => { on = false; clearTimeout(wait) }
  }, [text, hasNews.value])
  return { list: found.value.list.map(f => ({ ...f, song: library.value.byId.get(f.id) })).filter(f => f.song), asking: found.value.text !== text }
}
const Verses = ({ list }) => <Section title="Na letra"><div class="found-verses">{list.map((f, i) => <button type="button" class="line" key={f.id} onClick={() => playSongs(list.map(x => x.song), i, { shuffle: false })}><Artwork cover={f.song.cover} seed={seedOf(f.song)} class="small" /><span class="song-text"><span class="title">{f.song.title} <span class="soft">· {artistOf(f.song)}</span></span><span class="accent">“{f.verse}”</span></span><Icon name="play_arrow" class="soft" /></button>)}</div></Section>

function Search() {
  const { query } = route.value, r = search(library.value, query), verses = useVerses(query)
  if (!r) return null
  if (!r.songs.length && !r.artists.length && !r.albums.length && !r.playlists.length && !r.genres.length && !r.languages.length && !verses.list.length) return verses.asking ? <Loading /> : <Empty icon="search" title={`Nenhum resultado para “${query.trim()}”`} text="Procure pelo nome da música, do artista, do álbum, pelo gênero, pelo idioma ou por um trecho da letra." />
  // Em blocos baixos, para as músicas encontradas já aparecerem na tela.
  const tiles = [
    ...r.genres.slice(0, 6).map(g => ({ kind: 'Gênero', name: g.name, cover: g.cover, icon: 'category', run: () => go('genre', { key: g.name }) })),
    ...r.languages.slice(0, 6).map(l => ({ kind: 'Idioma', name: l.name, cover: l.cover, icon: 'language', run: () => go('language', { key: l.tag }) })),
    ...r.artists.slice(0, 6).map(a => ({ kind: 'Artista', name: a.name, cover: a.cover, icon: 'person', round: true, run: () => go('artist', { key: a.key }) })),
    ...r.albums.slice(0, 6).map(a => ({ kind: 'Álbum', name: a.name, cover: a.cover, icon: 'album', run: () => go('album', { key: a.key }) })),
    ...r.playlists.slice(0, 6).map(p => ({ kind: 'Playlist', name: p.name, cover: p.cover, icon: 'queue_music', run: () => go('playlist', { id: p.id }) })),
  ]
  return <>
    {tiles.length > 0 && <div class="tiles found-tiles">{tiles.map(t => <button type="button" class="tile" key={t.kind + t.name} onClick={t.run}><Artwork cover={t.cover} seed={t.name} icon={t.icon} round={t.round} /><span class="song-text"><span>{t.name}</span><small class="soft">{t.kind}</small></span></button>)}</div>}
    {r.songs.length > 0 && <Section title="Músicas"><SongList songs={r.songs} /></Section>}
    {verses.list.length > 0 && <Verses list={verses.list} />}
  </>
}

// ---- Estatísticas -------------------------------------------------------------------------------

const songsOf = top => top.map(t => library.value.byId.get(t.id)).filter(Boolean)
function playTop(top, chosen) {
  const songs = songsOf(top), song = library.value.byId.get(chosen.id)
  song ? playSongs(songs, songs.indexOf(song), { shuffle: false }) : say(`“${chosen.title}” não está mais na biblioteca.`)
}
function openTopArtist(name) {
  const key = mainArtist(name, library.value.artists)
  library.value.artists.some(a => a.key === key) ? go('artist', { key }) : say(`Não há mais músicas de ${name} na biblioteca.`)
}
const artistName = s => s.artist.trim() ? s.artist : UNKNOWN_ARTIST
const msMinutes = ms => minutes(Math.floor(ms / 60_000))

const YearCard = ({ year }) => <button type="button" class="year-card" onClick={() => go('year', { year })}><span><b>Retrospectiva {year}</b><span>{year === new Date().getFullYear() && new Date().getMonth() < 11 ? 'Seu ano em música, até agora' : 'Seu ano em música'}</span></span><Icon name="auto_awesome" size={30} /></button>

const Ranking = ({ items, artists, genres, onPick }) => <ol class="ranking">{items.map((s, i) => {
  const body = <><span class="place">{i + 1}</span><Artwork cover={s.cover} seed={s.title ?? s.name} icon={artists ? 'person' : genres ? 'category' : 'music_note'} round={artists} class="small" /><span class="song-text"><span class="title">{s.title ?? s.name}</span><span class="soft">{artists || genres ? `${plays(s.plays)} · ${msMinutes(s.ms)}` : `${artistName(s)} · ${plays(s.plays)}`}</span></span></>
  return <li key={(s.title ?? s.name) + s.artist}>{onPick ? <button type="button" class="line" onClick={() => onPick(s)}>{body}</button> : <div class="line">{body}</div>}</li>
})}</ol>

const Loading = () => online.value ? <div class="empty"><span class="spinner" /></div> : <Empty icon="wifi_off" title="Esperando o celular" text="O histórico fica no celular e aparece aqui quando ele estiver ao alcance." />

const SPAN_TABS = [['week', 'Semana'], ['month', 'Mês'], ['year', 'Ano']]
const EARLIER = { week: 'Semanas anteriores', month: 'Meses anteriores', year: 'Anos anteriores' }
const NOTHING = { week: 'nesta semana', month: 'neste mês', year: 'neste ano' }

function StatCard({ label, onClick, icon = 'chevron_right', action, outlined, class: c = '', children }) {
  const Box = onClick ? 'button' : 'div'
  return <Box {...(onClick ? { type: 'button', onClick, title: action } : {})} class={`stat ${outlined ? 'outlined' : ''} ${c}`}><span class="stat-label soft"><span>{label}</span>{onClick && <Icon name={icon} size={22} />}</span>{children}</Box>
}
const Mystery = ({ round }) => <span class={`mystery ${round ? 'round' : ''}`} aria-hidden="true">?</span>
const Covers = ({ items, round, names }) => <><span class="covers">{items.slice(0, 4).map(x => <Artwork key={x.title ?? x.name} cover={x.cover} seed={x.title ?? x.name} icon={round ? 'person' : 'music_note'} round={round} />)}</span>
  <span class="title">{names.slice(0, 2).join(', ')}{names.length > 2 && ` e mais ${formatNumber(names.length - 2)}`}</span></>
const Winner = ({ name, detail, cover, round, empty, icon = round ? 'person' : 'music_note' }) => <span class="winner">
  {name ? <Artwork cover={cover} seed={name} icon={icon} round={round} /> : <span class={`art blank ${round ? 'round' : ''}`}><Icon name={icon} size={44} /></span>}
  <span class="song-text"><span class={name ? 'winner-name' : 'soft'}>{name ?? empty}</span>{detail && <span class="soft">{detail}</span>}</span></span>

function PeriodCards({ span, start, today }) {
  const h = history.value, p = h.get(span, start), some = p.plays > 0, song = p.songs[0], artist = p.artists[0], genre = p.genres[0], versus = comparison(h, span, start, today)
  const detail = name => some ? () => go('stats', { span, start, detail: name }) : null
  return <>
    {span === 'year' && some && <YearCard year={dateOf(start).getFullYear()} />}
    <div class="stats">
      <StatCard label="Minutos ouvidos" onClick={detail('minutes')} class="wide"><strong class="huge">{formatNumber(p.minutes)}</strong>{some && <span class="soft">{plays(p.plays)} · {songCount(p.songs.length)} · {days(p.days)}</span>}{versus && <span class="soft">{versus}</span>}</StatCard>
      <StatCard label="Artistas mais ouvidos" onClick={artist && detail('artists')}>{artist ? <Covers items={p.artists} round names={p.artists.map(a => a.name)} /> : <Mystery round />}</StatCard>
      <StatCard label="Músicas mais ouvidas" onClick={detail('songs')}>{some ? <Covers items={p.songs} names={p.songs.map(s => s.title)} /> : <Mystery />}</StatCard>
      <StatCard label="Música mais ouvida" outlined={!song} onClick={song && (() => playTop(p.songs, song))} icon="play_arrow" action="Tocar"><Winner name={song?.title} detail={song && `${artistName(song)} · ${plays(song.plays)}`} cover={song?.cover} empty="Ouça suas músicas para saber qual é a sua favorita" /></StatCard>
      <StatCard label="Artista mais ouvido" outlined={!artist} onClick={artist && (() => openTopArtist(artist.name))} action="Ver as músicas do artista"><Winner name={artist?.name} detail={artist && `${plays(artist.plays)} · ${msMinutes(artist.ms)}`} cover={artist?.cover} round empty="Ouça suas músicas para saber quem é o seu artista favorito" /></StatCard>
      {hasGenres.value && <StatCard label="Gênero mais ouvido" outlined={!genre} onClick={genre && detail('genres')} class="two">{genre ? <span class="genre-stat"><Winner name={genre.name} detail={`${plays(genre.plays)} · ${msMinutes(genre.ms)}`} cover={genre.cover} icon="category" />{p.genres.length > 1 && <Shares genres={p.genres} />}</span> : <Winner icon="category" empty={some ? 'As músicas deste período estão sem gênero. Escolha em Biblioteca, Gêneros.' : 'Ouça suas músicas para saber qual é o seu gênero favorito'} />}</StatCard>}
    </div>
  </>
}

/** Mostra a música que se destacou ou, se nenhuma se repetiu, o artista. */
function PastPeriod({ span, start, today }) {
  const p = history.value.get(span, start), song = p.songs[0], artist = song?.plays === 1 && p.artists[0]?.plays > 1 ? p.artists[0] : null
  if (!song) return <div class="period-line none-here"><span class="art blank"><Icon name="music_note" /></span><span class="song-text"><span class="title">{datesOf(span, start, today)}</span><span class="soft">Nenhuma música {NOTHING[span]}</span></span></div>
  return <button type="button" class="period-line" onClick={() => go('stats', { span, start })}>
    <Artwork cover={(artist ?? song).cover} seed={artist?.name ?? song.title} icon={artist ? 'person' : 'music_note'} round={!!artist} />
    <span class="song-text"><span class="title">{datesOf(span, start, today)}</span><span class="soft">{artist?.name ?? song.title}</span><span class="soft">{artist ? 'Artista mais ouvido' : plays(song.plays)} · {minutes(p.minutes)}</span></span><Icon name="chevron_right" class="soft" />
  </button>
}
const PastList = ({ title, span, starts, today }) => starts.length > 0 && <Section title={title}><div class="past-list">{starts.map(s => <PastPeriod key={s} span={span} start={s} today={today} />)}</div></Section>

/** O mês aberto semana a semana. A primeira e a última podem ter dias do mês vizinho. */
function weeksOf(month, today) {
  const list = []
  for (let at = SPANS.week.start(month); at <= Math.min(today, endOf('month', month)); at += 7) list.push(at)
  return list
}

function Stats() {
  useEffect(() => { loadListens() }, [online.value])
  if (!history.value) return <Loading />
  const { span = 'week', start: chosen, detail } = route.value, today = todayNumber(), start = chosen ?? SPANS[span].start(today)
  if (detail) return <StatsDetail span={span} start={start} detail={detail} today={today} />
  return <>
    <h1>{chosen === undefined ? 'Estatísticas musicais' : datesOf(span, start, today)}</h1>
    {chosen === undefined && <><Chips label="Período" options={SPAN_TABS} value={span} onSelect={s => { route.value = { page: 'stats', span: s } }} />
      <div class="period"><h2>{titleOf(span, start, today)}</h2><IconButton icon="help_outline" size={20} label="Como a contagem funciona" onClick={() => { dialog.value = { kind: 'counting' } }} /><p>{datesOf(span, start, today)}</p></div></>}
    <PeriodCards span={span} start={start} today={today} />
    {span === 'month' && history.value.get(span, start).plays > 0 && <PastList title="Semana a semana" span="week" starts={weeksOf(start, today)} today={today} />}
    {chosen === undefined && <PastList title={EARLIER[span]} span={span} starts={history.value.before(span, start)} today={today} />}
  </>
}

const DETAILS = { minutes: 'Minutos ouvidos', songs: 'Mais ouvidas', artists: 'Artistas mais ouvidos', genres: 'Gêneros mais ouvidos' }
function StatsDetail({ span, start, detail, today }) {
  const p = history.value.get(span, start), dates = datesOf(span, start, today), others = p.plays - p.genres.reduce((n, g) => n + g.plays, 0)
  if (!p.plays) return <><h1>{DETAILS[detail]}</h1><Empty icon="bar_chart" title="Sua história começa agora" text="Ouça suas músicas: a partir de 30 segundos, cada uma entra na contagem da semana, do mês e do ano." /></>
  return <>
    <h1>{DETAILS[detail]}</h1>
    {detail === 'songs' && <><PlayBar songs={songsOf(p.songs)}><div><h2>{dates}</h2><span class="soft">{minutes(p.minutes)} · {songCount(p.songs.length)} em {days(p.days)}</span></div></PlayBar><Ranking items={p.songs.slice(0, 50)} onPick={s => playTop(p.songs, s)} /></>}
    {detail === 'artists' && <><h2 class="dates">{dates}</h2><Ranking items={p.artists.slice(0, 50)} artists onPick={a => openTopArtist(a.name)} /></>}
    {detail === 'genres' && <><h2 class="dates">{dates}</h2><Ranking items={p.genres} genres onPick={g => go('genre', { key: g.name })} />{others > 0 && <p class="soft">Sem gênero ou fora da biblioteca: {plays(others)}.</p>}</>}
    {detail === 'minutes' && <Minutes span={span} start={start} p={p} dates={dates} today={today} />}
  </>
}

function Minutes({ span, start, p, dates, today }) {
  const day = bestOf(p), week = bestOf(p, 'week'), month = bestOf(p, 'month'), versus = comparison(history.value, span, start, today)
  const facts = [
    ['Músicas tocadas', plays(p.plays)], ['Músicas diferentes', formatNumber(p.songs.length)], ['Artistas diferentes', formatNumber(p.artists.length)],
    ['Dias com música', days(p.days)], ['Média por dia com música', minutes(Math.floor(p.minutes / p.days))], ['Dia com mais música', `${dayLabel(day[0])} · ${msMinutes(day[1])}`],
    ...(span === 'year' ? [['Semana com mais música', `${weekRange(week[0], start)} · ${msMinutes(week[1])}`], ['Mês com mais música', `${MONTHS[dateOf(month[0]).getMonth()]} · ${msMinutes(month[1])}`]] : []),
    ['Maior sequência', streakText(p.streak)],
  ]
  return <>
    <h2 class="dates">{dates}</h2><strong class="huge">{formatNumber(p.minutes)}</strong>{versus && <p class="soft">{versus}</p>}
    <BarChart key={`${span}${start}`} bars={barsOf(span, start, p)} />
    <div class="facts"><dl>{facts.map(([name, value]) => <div key={name}><dt class="soft">{name}</dt><dd>{value}</dd></div>)}</dl><section><h2>Quando você mais ouve</h2><DayParts p={p} /></section></div>
  </>
}

function barsOf(span, start, p) {
  if (span === 'year') return MONTHS.map((name, i) => ({ mark: name.slice(0, 3), name: capital(name), ms: [...p.byDay].reduce((t, [d, ms]) => t + (dateOf(d).getMonth() === i ? ms : 0), 0) }))
  return Array.from({ length: endOf(span, start) - start + 1 }, (_, i) => ({ mark: span === 'week' ? dayName(start + i).slice(0, 3) : i % 7 ? '' : `${i + 1}`, name: capital(dayLabel(start + i)), ms: p.byDay.get(start + i) ?? 0 }))
}
/** Passe o mouse ou clique em uma barra para ver o dia ou o mês dela. Começa na maior. */
function BarChart({ bars }) {
  const most = Math.max(1, ...bars.map(b => b.ms)), top = Math.max(0, bars.findIndex(b => b.ms === most)), chosen = useSignal(top), over = useSignal(null)
  const shown = bars[over.value ?? chosen.value]
  return <div class="chart"><p class="title" aria-live="polite">{shown.name} · {msMinutes(shown.ms)}</p>
    <div class="bars-row" onPointerLeave={() => { over.value = null }}>{bars.map((b, i) => <button type="button" key={i} aria-label={`${b.name}: ${msMinutes(b.ms)}`} aria-pressed={i === chosen.value} class={b === shown ? 'on' : ''} onPointerMove={() => { over.value = i }} onClick={() => { chosen.value = i }}><span style={{ height: b.ms ? `${Math.max(2.5, b.ms / most * 100)}%` : '0' }} /></button>)}</div>
    <div class="marks soft" aria-hidden="true">{bars.map((b, i) => <span key={i} class={bars.length > 12 ? 'left' : ''}>{b.mark}</span>)}</div>
  </div>
}
const ShareRow = ({ name, title, share }) => <div title={title}><span>{name}</span><span class="track"><i style={{ width: share ? `${Math.max(3, share * 100)}%` : '0' }} /></span><b>{Math.round(share * 100)}%</b></div>
const DayParts = ({ p }) => <div class="day-parts">{DAY_PARTS.map(([name, hours], i) => <ShareRow key={name} name={name} title={`${name}, ${hours}: ${msMinutes(p.byDayPart[i])}`} share={p.byDayPart[i] / Math.max(1, p.ms)} />)}</div>
/** Os gêneros mais ouvidos, com a fatia do tempo que cada um teve. */
function Shares({ genres }) {
  const total = Math.max(1, genres.reduce((t, g) => t + g.ms, 0))
  return <div class="day-parts">{genres.slice(0, 4).map(g => <ShareRow key={g.name} name={g.name} title={`${g.name}: ${msMinutes(g.ms)}`} share={g.ms / total} />)}</div>
}

// ---- Retrospectiva e metas ------------------------------------------------------------------------

function Year() {
  useEffect(() => { loadListens() }, [online.value])
  if (!history.value) return <Loading />
  const { year } = route.value, start = yearStart(year), t = history.value.get('year', start)
  if (!t.plays) return <Gone />
  const song = t.songs[0], artist = t.artists[0], genre = t.genres[0], months = barsOf('year', start, t), most = Math.max(...months.map(m => m.ms)), best = months.findIndex(m => m.ms === most)
  const day = bestOf(t), week = bestOf(t, 'week'), part = t.byDayPart.indexOf(Math.max(...t.byDayPart))
  const save = async () => { const id = await createPlaylist(`Mais ouvidas de ${year}`, songsOf(t.songs.slice(0, 50))); if (id !== null) go('playlist', { id }) }
  return <div class="year">
    <header><h1>Seu {year}<br />em música</h1><div><strong>{minutes(t.minutes)}</strong><p>Foram {songCount(t.songs.length)} diferentes, em {days(t.days)} com música.</p></div></header>
    <div class="year-grid">
      <article><p>A sua música do ano</p><Artwork cover={song.cover} seed={song.title} /><h2>{song.title}</h2><p>{artistName(song)} · ouvida {plays(song.plays)}</p></article>
      {artist && <article><p>Quem mais tocou para você</p><Artwork cover={artist.cover} seed={artist.name} icon="person" round /><h2>{artist.name}</h2><p>{plays(artist.plays)}, {msMinutes(artist.ms)}</p></article>}
      {genre && <article><p>O seu gênero do ano</p><h2 class="big-genre">{genre.name}</h2><p>{plays(genre.plays)}, {msMinutes(genre.ms)}</p>{t.genres.length > 1 && <Shares genres={t.genres} />}</article>}
      <article><h2>Suas mais ouvidas</h2><Ranking items={t.songs.slice(0, 5)} onPick={s => playTop(t.songs, s)} /></article>
      {t.artists.length > 1 && <article><h2>Seus artistas</h2><Ranking items={t.artists.slice(0, 5)} artists onPick={a => openTopArtist(a.name)} /></article>}
      <article><h2>Seus recordes</h2><dl class="records"><div><dt>O dia com mais música</dt><dd>{capital(dayLabel(day[0]))}</dd><dd>{msMinutes(day[1])}</dd></div><div><dt>A semana mais musical</dt><dd>{weekRange(week[0], start)}</dd><dd>{msMinutes(week[1])}</dd></div><div><dt>A maior sequência</dt><dd>{streakText(t.streak)}</dd></div></dl></article>
      <article><p>O seu horário da música</p><h2>{DAY_PARTS[part][0]}</h2><p>Você ouve mais {DAY_PARTS[part][1]}.</p><DayParts p={t} /></article>
      <article class="whole"><h2>Mês a mês</h2><p>{months[best].name} foi o seu mês mais musical.</p>
        <div class="months">{months.map((m, i) => <div key={m.name} title={`${m.name}: ${msMinutes(m.ms)}`}><span class={i === best ? 'best' : ''} style={{ height: `${Math.max(3, m.ms / most * 100)}%` }} /><small>{m.name[0]}</small></div>)}</div>
      </article>
    </div>
    <div class="buttons"><button type="button" class="button white" onClick={() => playSongs(songsOf(t.songs.slice(0, 50)), 0, { shuffle: false })}><Icon name="play_arrow" size={22} />Tocar as mais ouvidas</button><button type="button" class="button outline" onClick={save}>Criar uma playlist com elas</button></div>
  </div>
}

const streakText = n => n === 1 ? '1 dia seguido' : `${formatNumber(n)} dias seguidos`
const monthText = g => { const goal = setting('monthGoal') ?? 0; return goal > 0 ? `${formatNumber(g.monthMinutes)} de ${formatNumber(goal)} min no mês` : `${formatNumber(g.monthMinutes)} min no mês` }

/** O personagem que evolui com as conquistas, e os estágios que ainda vêm. */
function Character({ g }) {
  const stage = AVATARS[g.level], next = AVATARS[g.level + 1], left = next && next.at - g.unlocked
  return <section class="character">
    <div class="character-now"><Avatar level={g.level} class={settings.value.effects ? 'animated' : ''} /><div><p class="soft">Nível {g.level + 1} de {AVATARS.length}</p><h2>{stage.name}</h2>
      {next ? <><progress max={next.at - stage.at} value={g.unlocked - stage.at} aria-label="Próximo nível" /><p class="soft">{left === 1 ? 'Falta 1 conquista' : `Faltam ${left} conquistas`} para virar {next.name}.</p></> : <p class="accent">Você completou as {g.achievements.length} conquistas!</p>}</div></div>
    <ol>{AVATARS.map((a, i) => <li key={a.name} class={i === g.level ? 'on' : i > g.level ? 'later' : ''}><Avatar level={i} shadow={i > g.level} /><span class="title">{a.name}</span><small class="soft">{a.at === 0 ? 'O começo' : a.at === 1 ? '1 conquista' : `${a.at} conquistas`}</small></li>)}</ol>
  </section>
}

function Goals() {
  useEffect(() => { loadListens() }, [online.value])
  const g = achievements.value, goal = setting('monthGoal') ?? 0
  if (!g) return <Loading />
  return <>
    <h1>Metas e conquistas</h1>
    <Character g={g} />
    <div class="panels">
      <article class="panel row"><Icon name="local_fire_department" size={44} class={g.today ? 'accent' : 'soft'} /><div><h2>{g.streak ? streakText(g.streak) : 'Comece hoje'}</h2><p class="soft">{!g.streak ? 'Ouça uma música para iniciar a sequência.' : g.today ? 'Hoje já conta.' : 'Ouça uma música hoje para não perder a sequência.'}{g.best > g.streak && ` Seu recorde é de ${streakText(g.best)}.`}</p></div></article>
      <article class="panel"><h2>{monthText(g)}</h2>{goal > 0 ? <><progress max={goal} value={Math.min(goal, g.monthMinutes)} aria-label="Meta do mês" /><p class="soft">{g.monthMinutes >= goal ? 'Meta batida!' : `Faltam ${formatNumber(goal - g.monthMinutes)} minutos.`}</p></> : <p class="soft">Escolha uma meta para o mês no celular, em Metas e conquistas.</p>}</article>
      {g.weekArtist && <article class="panel row"><Artwork cover={g.weekArtist.cover} seed={g.weekArtist.name} icon="person" round class="medium" /><div><p class="soft">Artista da semana</p><h2>{g.weekArtist.name}</h2><p class="soft">{plays(g.weekArtist.plays)} nos últimos 7 dias, de {formatNumber(g.weekMinutes)} min no total</p></div></article>}
      {g.weekGenre && <button type="button" class="panel row" title="Ver as músicas do gênero" onClick={() => go('genre', { key: g.weekGenre.name })}><Artwork cover={g.weekGenre.cover} seed={g.weekGenre.name} icon="category" class="medium" /><div><p class="soft">Gênero da semana</p><h2>{g.weekGenre.name}</h2><p class="soft">{plays(g.weekGenre.plays)} nos últimos 7 dias</p></div></button>}
    </div>
    <Section title={`Conquistas · ${g.unlocked} de ${g.achievements.length}`}>
      {Object.entries(Object.groupBy(g.achievements, a => a.group)).map(([name, list]) => <div key={name}><h3 class="group">{name}<span class="soft">{list.filter(UNLOCKED).length} de {list.length}</span></h3>
        <div class="achievements">{list.map(a => { const on = UNLOCKED(a); return <article key={a.name} class={on ? 'on' : ''}><span class="bubble"><Icon name={on ? 'emoji_events' : 'lock'} /></span><div><span class="title">{a.name}</span><span class="soft">{a.detail}{!on && ` · ${formatNumber(a.value)} de ${formatNumber(a.target)}`}</span>{!on && a.value > 0 && <progress max={a.target} value={a.value} aria-label={a.name} />}</div></article> })}</div></div>)}
    </Section>
  </>
}

const PAGES = { home: Home, library: Library, album: Album, artist: Artist, genre: Genre, language: Language, playlist: Playlist, mix: Mix, similar: Similar, workout: Workout, country: Country, search: Search, stats: Stats, year: Year, goals: Goals, settings: Settings }

export function Page() {
  const l = library.value, r = route.value
  if (r.page !== 'settings') {
    if (!l.loaded) return phone.value.state === 'offline' ? <Empty icon="wifi_off" title="Celular fora de alcance" text="Ligue “Ouvir no computador” no celular e deixe os dois na mesma rede Wi-Fi." /> : <div class="empty"><span class="spinner" /></div>
    if (!l.songs.length) return <Empty icon="library_music" title="Nenhuma música no celular ainda" text="Adicione músicas no AdrielMusic do celular. Elas aparecem aqui sozinhas." />
  }
  const Now = PAGES[r.page]
  return <Now />
}
