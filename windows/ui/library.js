export const UNKNOWN_ARTIST = 'Artista desconhecido'
export const UNKNOWN_ALBUM = 'Álbum desconhecido'
export const SORTS = { TITLE: 'Nome', ARTIST: 'Artista', ALBUM: 'Álbum', RECENT: 'Adicionadas recentemente', DURATION: 'Duração' }

const collator = new Intl.Collator('pt-BR', { sensitivity: 'base', numeric: true })
/** Nomes desconhecidos (vazios) vão para o fim da lista. */
const names = (a, b) => !a.trim() !== !b.trim() ? (a.trim() ? -1 : 1) : collator.compare(a, b)
const by = pick => (a, b) => names(pick(a), pick(b))
const chain = (...orders) => (a, b) => { for (const o of orders) { const r = o(a, b); if (r) return r } return 0 }
const byTitle = by(s => s.title)
const byTrack = (a, b) => a.track - b.track

const ORDERS = {
  TITLE: byTitle,
  ARTIST: chain(by(s => s.artist), byTitle),
  ALBUM: chain(by(s => s.album), byTrack, byTitle),
  RECENT: chain((a, b) => b.added - a.added, byTitle),
  DURATION: chain((a, b) => a.playMs - b.playMs, byTitle),
}

export const artistOf = song => song.artist.trim() ? song.artist : UNKNOWN_ARTIST
export const albumOf = song => song.album.trim() ? song.album : UNKNOWN_ALBUM
export const NO_GENRE = 'Sem gênero'
export const genreName = genre => genre || NO_GENRE
export const NO_LANGUAGE = 'Sem idioma'
const languageNames = new Intl.DisplayNames(['pt-BR'], { type: 'language' })
/** O celular manda o código do idioma ("pt"); "zxx" é o código de quem não tem palavras. */
export function languageName(tag) {
  if (!tag) return NO_LANGUAGE
  if (tag === 'zxx') return 'Instrumental'
  const name = languageNames.of(tag)
  return name.charAt(0).toUpperCase() + name.slice(1)
}
// Os mesmos de Languages.kt.
export const LANGUAGES = ['pt', 'en', 'es', 'ja', 'ko', 'it', 'fr', 'de', 'zxx', ...('af sq am ar hy az eu be bn bs bg my ca ceb zh co hr cs da nl eo et fil fi gl cy ka el gn gu ht ha haw he hi hmn hu is ig id ga jv kn kk km ku ky lo la lv lt lb '
  + 'mk ms ml mg mt mi mr mn ne no ny ps fa pl pa ro ru sm gd sr st sn sd si sk sl so su sw sv tg ta te th tr uk ur uz vi fy xh yi yo zu').split(' ').sort((a, b) => collator.compare(languageName(a), languageName(b)))]
/** O vídeo de onde a música veio não é informado pelo celular: vale a pesquisa do clipe. */
export const videoUrl = song => `https://www.youtube.com/results?search_query=${encodeURIComponent([song.artist, song.title, 'clipe'].filter(t => t.trim()).join(' '))}`
export const seedOf = song => song.album.trim() ? song.album : song.title
const coverOf = songs => songs.find(s => s.cover)?.cover ?? null
const albumKey = song => song.album.trim() ? `${song.album}\u001F${song.albumArtist.trim() ? song.albumArtist : song.artist}` : ''

function group(items, key) {
  const groups = new Map()
  for (const item of items) { const k = key(item); groups.has(k) ? groups.get(k).push(item) : groups.set(k, [item]) }
  return groups
}

// As mesmas regras de Artists.kt.
const GUEST = String.raw`\s*[,;/]\s*|\s*\(?\s*\b(?:feat|ft|featuring|part)\b\.?\s*`
const PAIR = String.raw`\s*[&+]\s*|\s+(?:e|x|com|with|vs\.?)\s+`
/** Todas as músicas em que o artista aparece, sozinho ou com outros. */
export function songsWithArtist(songs, name) {
  const lower = name.toLowerCase(), named = new RegExp(`(?:^|${GUEST}|${PAIR})${lower.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?:$|\\)|${GUEST}|${PAIR})`)
  return lower.trim() ? songs.filter(s => { const a = s.artist.toLowerCase(); return a === lower || (a.includes(lower) && named.test(a)) }) : songs.filter(s => !s.artist.trim())
}
/** O artista principal: "linkin park" em "Linkin Park feat. Jay-Z". Só vale se ele existe sozinho na biblioteca. */
export function mainArtist(artist, artists) {
  const lower = artist.toLowerCase(), known = new Set(artists.map(a => a.key))
  for (const m of lower.matchAll(new RegExp(GUEST, 'g'))) { const name = lower.slice(0, m.index); if (name.trim() && known.has(name)) return name }
  return lower
}

/** Para a pesquisa ignorar acentos e maiúsculas: "coracao" encontra "Coração". */
export const searchable = text => text.normalize('NFD').replace(/\p{Mn}+/gu, '').toLowerCase()
export const wordsOf = query => searchable(query).split(' ').filter(Boolean)

// Os mesmos de Genres.kt.
export const GENRES = ['Axé', 'Blues', 'Bossa nova', 'Clássica', 'Country', 'Eletrônica', 'Folk', 'Forró', 'Funk', 'Gospel', 'Indie', 'Infantil', 'Jazz', 'K-pop', 'Latina', 'Lo-fi', 'Metal', 'MPB', 'Pagode', 'Phonk', 'Piseiro', 'Pop', 'Punk', 'R&B', 'Rap', 'Reggae', 'Reggaeton', 'Rock', 'Samba', 'Sertanejo', 'Soul', 'Trap', 'Trilha sonora']
/** As variações do rock. */
export const ROCK_STYLES = ['Black metal', 'Blues rock', 'Britpop', 'Death metal', 'Deathcore', 'Doom metal', 'Emo', 'Folk metal', 'Folk rock', 'Funk rock', 'Garage rock', 'Glam rock', 'Grunge', 'Hard rock', 'Hardcore', 'Heavy metal', 'Indie rock', 'J-rock', 'Metal alternativo', 'Metal gótico', 'Metal industrial', 'Metal progressivo', 'Metal sinfônico', 'Metalcore', 'Nu metal', 'Pop punk', 'Pop rock', 'Post-grunge', 'Post-hardcore', 'Post-punk', 'Post-rock', 'Power metal', 'Rap metal', 'Rap rock', 'Rock alternativo', 'Rock clássico', 'Rock cristão', 'Rock gótico', 'Rock nacional', 'Rock progressivo', 'Rock psicodélico', 'Rock and roll', 'Shoegaze', 'Thrash metal', 'Trap metal']
const ALSO = {
  Rap: 'rap hip hop hip-hop hiphop', 'R&B': 'r&b rnb r and b', 'K-pop': 'k-pop kpop k pop', 'Lo-fi': 'lo-fi lofi lo fi', 'Eletrônica': 'eletronica electronic edm',
  'Trilha sonora': 'trilha sonora soundtrack', MPB: 'mpb musica popular brasileira', 'Clássica': 'classica musica classica',
}
/** O que faz uma música aparecer na pesquisa pelo gênero: "hip hop" acha as de rap. */
export const genreWords = genre => ALSO[genre] ?? (/rock/i.test(genre) || ![...ROCK_STYLES, 'Metal', 'Punk'].includes(genre) ? genre : `${genre} rock`)
/** O gênero digitado fica como a pessoa escreveu, a não ser que já exista um igual. */
export function typedGenre(text, existing) {
  const name = text.trim().replace(/\s+/g, ' ').slice(0, 40), plain = searchable(name)
  return [...existing, ...GENRES, ...ROCK_STYLES].find(g => searchable(g) === plain) ?? name.charAt(0).toUpperCase() + name.slice(1)
}

/** Organiza o que veio do celular do mesmo jeito que o app dele. */
export function buildLibrary(data, sort = 'TITLE') {
  const songs = (data?.songs ?? []).map(s => ({ ...s, playMs: Math.max(0, (s.trimEnd > 0 ? s.trimEnd : s.duration) - s.trimStart), text: searchable(`${s.title} ${s.artist} ${s.album} ${genreWords(s.genre ?? '')} ${s.language ? languageName(s.language) : ''}`) }))
  const byId = new Map(songs.map(s => [s.id, s]))
  const albums = [...group(songs, albumKey)].map(([key, list]) => {
    const first = list[0]
    const ordered = [...list].sort(chain(byTrack, byTitle))
    return { key, name: key ? first.album : UNKNOWN_ALBUM, artist: key ? (first.albumArtist.trim() ? first.albumArtist : artistOf(first)) : '', songs: ordered, cover: coverOf(ordered) }
  }).sort((a, b) => !a.key !== !b.key ? (a.key ? -1 : 1) : names(a.name, b.name))
  const artists = [...group(songs, s => s.artist.toLowerCase())].map(([key, list]) => {
    const ordered = [...list].sort(byTitle)
    return { key, name: artistOf(list[0]), known: !!list[0].artist.trim(), songs: ordered, cover: coverOf(ordered) }
  }).sort((a, b) => a.known !== b.known ? (a.known ? -1 : 1) : names(a.name, b.name))
  // Do que tem mais músicas ao que tem menos; as sem gênero ficam no fim. Um celular com a versão antiga não informa o gênero.
  const genres = songs.some(s => s.genre === undefined) ? [] : [...group(songs, s => s.genre)].map(([name, list]) => {
    const ordered = [...list].sort(byTitle)
    return { name, songs: ordered, cover: coverOf(ordered) }
  }).sort((a, b) => !a.name - !b.name || b.songs.length - a.songs.length || collator.compare(a.name, b.name))
  const languages = songs.some(s => s.language === undefined) ? [] : [...group(songs, s => s.language)].map(([tag, list]) => {
    const ordered = [...list].sort(byTitle)
    return { tag, name: languageName(tag), songs: ordered, cover: coverOf(ordered) }
  }).sort((a, b) => !a.tag - !b.tag || b.songs.length - a.songs.length || collator.compare(a.name, b.name))
  const playlists = (data?.playlists ?? []).map(p => {
    const list = p.songs.map(id => byId.get(id)).filter(Boolean)
    return { id: p.id, name: p.name, songs: list, cover: p.cover ?? coverOf(list) }
  }).sort((a, b) => collator.compare(a.name, b.name))
  const lastPlayed = list => Math.max(...list.map(s => s.played))
  return {
    loaded: !!data, byId, artists, albums, playlists, genres, languages,
    songs: [...songs].sort(ORDERS[sort] ?? byTitle),
    favorites: songs.filter(s => s.favorite > 0).sort((a, b) => b.favorite - a.favorite),
    recentlyPlayed: songs.filter(s => s.played > 0).sort((a, b) => b.played - a.played).slice(0, 20),
    recentlyAdded: [...songs].sort((a, b) => b.added - a.added).slice(0, 20),
    recentAlbums: albums.filter(a => a.key && lastPlayed(a.songs) > 0).sort((a, b) => lastPlayed(b.songs) - lastPlayed(a.songs)).slice(0, 6),
  }
}

export function search(library, query) {
  const words = wordsOf(query)
  if (!words.length) return null
  const has = text => words.every(w => text.includes(w))
  return {
    songs: library.songs.filter(s => has(s.text)),
    artists: library.artists.filter(a => has(searchable(a.name))),
    albums: library.albums.filter(a => has(searchable(`${a.name} ${a.artist}`))),
    playlists: library.playlists.filter(p => has(searchable(p.name))),
    genres: library.genres.filter(g => g.name && has(searchable(genreWords(g.name)))),
    languages: library.languages.filter(l => l.tag && has(searchable(l.name))),
  }
}

const number = new Intl.NumberFormat('pt-BR')
export const formatNumber = n => number.format(n)
export const songCount = n => n === 1 ? '1 música' : `${number.format(n)} músicas`
export const plays = n => n === 1 ? '1 vez' : `${number.format(n)} vezes`

export function formatTime(ms) {
  const total = Math.max(0, Math.floor(ms / 1000))
  const h = Math.floor(total / 3600), m = Math.floor(total / 60) % 60, s = String(total % 60).padStart(2, '0')
  return h ? `${h}:${String(m).padStart(2, '0')}:${s}` : `${m}:${s}`
}

/** "3 h 12 min" para o total de uma lista. */
export function formatLong(ms) {
  const minutes = Math.round(ms / 60_000)
  return minutes >= 60 ? `${Math.floor(minutes / 60)} h ${minutes % 60 ? `${minutes % 60} min` : ''}`.trim() : `${Math.max(1, minutes)} min`
}
