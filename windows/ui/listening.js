// As mesmas contas e os mesmos textos de Listening.kt, PeriodLabels.kt e Goals.kt, para os dois lados serem iguais.
import AVATARS from '../../app/src/main/assets/personagem.json' with { type: 'json' }

/** O personagem das conquistas: o nome, quantas conquistas pede e o desenho de cada estágio. */
export { AVATARS }
export const MONTHS = ['janeiro', 'fevereiro', 'março', 'abril', 'maio', 'junho', 'julho', 'agosto', 'setembro', 'outubro', 'novembro', 'dezembro']
export const UNLOCKED = a => a.value >= a.target

export const dayNumber = date => Math.round(Date.UTC(date.getFullYear(), date.getMonth(), date.getDate()) / 86_400_000)

/** Junta cada audição com a música e a data. */
export function readListens(data) {
  return (data?.listens ?? []).map(([startedAt, index, ms]) => {
    const date = new Date(startedAt)
    return { song: data.songs[index], index, ms, startedAt, date, day: dayNumber(date) }
  })
}

const total = list => list.reduce((sum, l) => sum + l.ms, 0)
const order = (a, b) => b.plays - a.plays || b.ms - a.ms

function rank(list, key, describe) {
  const groups = new Map()
  for (const l of list) { const k = key(l); if (k === null) continue; const g = groups.get(k); g ? g.push(l) : groups.set(k, [l]) }
  return [...groups.values()].map(same => ({ ...describe(same), plays: same.length, ms: total(same) })).sort(order)
}

/** Só das músicas com gênero que ainda estão na biblioteca; [genres] vai da música ao gênero dela. */
export const topGenres = (list, genres) => rank(list, l => genres.get(l.song.id) ?? null, same => ({ name: genres.get(same[0].song.id), cover: same.find(l => l.song.cover)?.song.cover ?? null }))
export const topArtists = list => rank(list, l => l.song.artist.trim() ? l.song.artist.toLowerCase() : null, same => ({ name: same.at(-1).song.artist, cover: same.find(l => l.song.cover)?.song.cover ?? null }))

const DAY = 86_400_000
/** O dia contado desde 1970, sem fuso: some 7 e caia no mesmo dia da outra semana. */
export const dateOf = day => { const d = new Date(day * DAY); return new Date(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate()) }
export const todayNumber = (now = new Date()) => dayNumber(now)

/** Os períodos das estatísticas. A semana vai de segunda a domingo (o dia 0 foi uma quinta). */
export const SPANS = {
  week: { start: day => day - (day + 3) % 7, move: (start, n) => start + 7 * n },
  month: { start: day => { const d = dateOf(day); return dayNumber(new Date(d.getFullYear(), d.getMonth(), 1)) }, move: (start, n) => { const d = dateOf(start); return dayNumber(new Date(d.getFullYear(), d.getMonth() + n, 1)) } },
  year: { start: day => dayNumber(new Date(dateOf(day).getFullYear(), 0, 1)), move: (start, n) => dayNumber(new Date(dateOf(start).getFullYear() + n, 0, 1)) },
}
export const endOf = (span, start) => SPANS[span].move(start, 1) - 1
export const yearStart = year => dayNumber(new Date(year, 0, 1))

function longestRun(days) {
  let best = 0, run = 0, previous = null
  for (const d of [...days].sort((a, b) => a - b)) { run = previous === d - 1 ? run + 1 : 1; best = Math.max(best, run); previous = d }
  return best
}

export function summarize(list, genres = new Map()) {
  const byDay = new Map(), byDayPart = [0, 0, 0, 0]
  for (const l of list) { byDay.set(l.day, (byDay.get(l.day) ?? 0) + l.ms); byDayPart[Math.floor(l.date.getHours() / 6)] += l.ms }
  return { plays: list.length, minutes: Math.floor(total(list) / 60_000), ms: total(list), days: byDay.size, streak: longestRun(byDay.keys()), byDay, byDayPart, songs: rank(list, l => l.index, same => same[0].song), artists: topArtists(list), genres: topGenres(list, genres) }
}
const EMPTY = summarize([])

/** O dia (sem [span]), a semana ou o mês com mais música: o começo dele e o tempo ouvido. */
export function bestOf(period, span) {
  const sums = new Map()
  for (const [day, ms] of [...period.byDay].sort((a, b) => a[0] - b[0])) { const k = span ? SPANS[span].start(day) : day; sums.set(k, (sums.get(k) ?? 0) + ms) }
  return [...sums].reduce((best, x) => !best || x[1] > best[1] ? x : best, null)
}

/** Todas as audições, resumidas por semana, mês e ano. Cada período é achado pelo seu primeiro dia. */
export function listeningHistory(listens, genres) {
  const periods = Object.fromEntries(Object.entries(SPANS).map(([span, { start }]) => {
    const groups = new Map(), starts = new Map()
    for (const l of listens) {
      if (!starts.has(l.day)) starts.set(l.day, start(l.day))
      const k = starts.get(l.day), g = groups.get(k)
      g ? g.push(l) : groups.set(k, [l])
    }
    return [span, new Map([...groups].map(([k, list]) => [k, summarize(list, genres)]))]
  }))
  return {
    get: (span, start) => periods[span].get(start) ?? EMPTY,
    /** Os períodos antes de [start], do mais recente ao primeiro com música. Os vazios entram no meio. */
    before(span, start) {
      const first = Math.min(...periods[span].keys()), list = []
      for (let at = SPANS[span].move(start, -1); at >= first && first !== Infinity; at = SPANS[span].move(at, -1)) list.push(at)
      return list
    },
  }
}

const DAYS = ['segunda', 'terça', 'quarta', 'quinta', 'sexta', 'sábado', 'domingo']
const short = d => `${MONTHS[d.getMonth()].slice(0, 3)}.`
export const dayName = day => DAYS[(day + 3) % 7]
/** "sábado, 19 de dez." */
export const dayLabel = day => { const d = dateOf(day); return `${dayName(day)}, ${d.getDate()} de ${short(d)}` }

/** "14 – 20 de dez."; o ano só aparece quando não é o atual ou quando a semana passa de um para o outro. */
export function weekRange(start, today) {
  const a = dateOf(start), b = dateOf(start + 6)
  if (a.getFullYear() !== b.getFullYear()) return `${a.getDate()} de ${short(a)} de ${a.getFullYear()} – ${b.getDate()} de ${short(b)} de ${b.getFullYear()}`
  return `${a.getDate()}${a.getMonth() === b.getMonth() ? '' : ` de ${short(a)}`} – ${b.getDate()} de ${short(b)}${b.getFullYear() === dateOf(today).getFullYear() ? '' : ` de ${b.getFullYear()}`}`
}
export function datesOf(span, start, today) {
  if (span === 'week') return weekRange(start, today)
  const d = dateOf(start), name = MONTHS[d.getMonth()]
  return span === 'month' ? `${name[0].toUpperCase()}${name.slice(1)} de ${d.getFullYear()}` : `${d.getFullYear()}`
}
export const titleOf = (span, start, today) => start === SPANS[span].start(today) ? { week: 'Esta semana', month: 'Este mês', year: 'Este ano' }[span] : datesOf(span, start, today)

const inMinutes = n => n === 1 ? '1 minuto' : `${n.toLocaleString('pt-BR')} minutos`
/** Compara com o período anterior. Enquanto o atual não termina, só diz quanto foi o outro, porque a diferença enganaria. */
export function comparison(history, span, start, today) {
  const before = history.get(span, SPANS[span].move(start, -1)).minutes, now = history.get(span, start).minutes
  const name = { week: 'na semana anterior', month: 'no mês anterior', year: 'no ano anterior' }[span]
  if (!before) return null
  if (start === SPANS[span].start(today)) return `N${name.slice(1)}: ${inMinutes(before)}`
  return now === before ? `O mesmo que ${name}` : `${inMinutes(Math.abs(now - before))} a ${now > before ? 'mais' : 'menos'} que ${name}`
}
export const DAY_PARTS = [['Madrugada', 'da meia-noite às 6h'], ['Manhã', 'das 6h ao meio-dia'], ['Tarde', 'do meio-dia às 18h'], ['Noite', 'das 18h à meia-noite']]

export function goals(listens, now = new Date(), genres = new Map()) {
  const today = dayNumber(now)
  const has = new Set(listens.map(l => l.day))
  const best = longestRun(has)
  let streak = 0
  for (let d = has.has(today) ? today : today - 1; has.has(d); d--) streak++
  const minutes = list => Math.floor(total(list) / 60_000)
  const month = listens.filter(l => l.date.getFullYear() === now.getFullYear() && l.date.getMonth() === now.getMonth())
  const week = listens.filter(l => l.day > today - 7 && l.day <= today)
  const list = listAchievements(listens, best, genres), unlocked = list.filter(UNLOCKED).length
  return {
    streak, best, today: has.has(today), monthMinutes: minutes(month), weekMinutes: minutes(week), weekArtist: topArtists(week)[0] ?? null, weekGenre: topGenres(week, genres)[0] ?? null,
    achievements: list, unlocked, level: AVATARS.findLastIndex(a => a.at <= unlocked),
  }
}

/** As conquistas, por assunto e da mais fácil à mais difícil. As mesmas estão em Goals.kt, do celular. */
function listAchievements(listens, best, genres) {
  const list = [], group = (title, value, ...steps) => { for (const [name, detail, target] of steps) list.push({ group: title, name, detail, value, target }) }
  /** O maior total entre os grupos de [key]; sem [value], conta as audições. */
  const most = (key, value = () => 1, from = listens) => { const sums = new Map(); let top = 0; for (const l of from) { const k = key(l), n = (sums.get(k) ?? 0) + value(l); sums.set(k, n); top = Math.max(top, n) } return top }
  const mostMinutes = key => Math.floor(most(key, l => l.ms) / 60_000), different = (key, from = listens) => new Set(from.map(key)).size
  const between = (from, to) => listens.filter(l => l.date.getHours() >= from && l.date.getHours() < to).length
  const named = listens.filter(l => l.song.artist.trim()), artist = l => l.song.artist.toLowerCase(), month = l => l.date.getFullYear() * 12 + l.date.getMonth()

  const plays = listens.length, hours = Math.floor(total(listens) / 3_600_000)
  const dayMinutes = mostMinutes(l => l.day), dayPlays = most(l => l.day), daySong = most(l => `${l.day} ${l.index}`), weekMost = mostMinutes(l => SPANS.week.start(l.day)), monthMost = mostMinutes(month)
  const songs = different(l => l.index), artists = different(artist, named), favorite = most(l => l.index), idol = most(artist, () => 1, named)
  const styled = listens.filter(l => genres.has(l.song.id)), genre = l => genres.get(l.song.id), styles = different(genre, styled), style = most(genre, () => 1, styled)
  const night = between(0, 5), dawn = between(5, 9), lunch = between(12, 14), sunset = between(17, 19)
  const parts = new Map(); for (const l of listens) parts.set(l.day, (parts.get(l.day) ?? new Set()).add(Math.floor(l.date.getHours() / 6)))
  const fullDay = Math.max(0, ...[...parts.values()].map(p => p.size)), weekends = different(l => SPANS.week.start(l.day), listens.filter(l => l.day - SPANS.week.start(l.day) >= 5)), months = different(month)

  group('Dias seguidos', best,
    ['Pegando o ritmo', 'Ouça 3 dias seguidos', 3],
    ['No embalo', 'Ouça 7 dias seguidos', 7],
    ['Duas semanas no tom', 'Ouça 14 dias seguidos', 14],
    ['Todo santo dia', 'Ouça 30 dias seguidos', 30],
    ['Cem dias de som', 'Ouça 100 dias seguidos', 100],
    ['Um ano inteiro', 'Ouça 365 dias seguidos', 365],
  )
  group('Vezes que você ouviu', plays,
    ['Primeiro play', 'Ouça a primeira música', 1],
    ['Aquecendo', 'Ouça 10 vezes', 10],
    ['Cem plays', 'Ouça 100 vezes', 100],
    ['Quinhentos plays', 'Ouça 500 vezes', 500],
    ['Mil plays', 'Ouça 1.000 vezes', 1_000],
    ['Cinco mil plays', 'Ouça 5.000 vezes', 5_000],
  )
  group('Horas de música', hours,
    ['Primeira hora', 'Some 1 hora de música', 1],
    ['Dez horas', 'Some 10 horas de música', 10],
    ['Cinquenta horas', 'Some 50 horas de música', 50],
    ['Cem horas', 'Some 100 horas de música', 100],
    ['Quinhentas horas', 'Some 500 horas de música', 500],
    ['Mil horas', 'Some 1.000 horas de música', 1_000],
  )
  group('Grandes dias', dayMinutes,
    ['Hora do som', 'Ouça 60 minutos em um só dia', 60],
    ['Maratona', 'Ouça 180 minutos em um só dia', 180],
    ['Dia de festival', 'Ouça 300 minutos em um só dia', 300],
  )
  group('Grandes dias', dayPlays, ['Sem parar', 'Ouça 50 vezes em um só dia', 50])
  group('Grandes dias', daySong, ['Só mais uma vez', 'Ouça a mesma música 5 vezes no mesmo dia', 5])
  group('Grandes dias', weekMost, ['Semana cheia', 'Ouça 600 minutos em uma semana, de segunda a domingo', 600])
  group('Grandes dias', monthMost, ['Mês de ouro', 'Ouça 2.000 minutos em um mês', 2_000])
  group('Descobertas', songs,
    ['Primeiras descobertas', 'Ouça 10 músicas diferentes', 10],
    ['Explorador', 'Ouça 50 músicas diferentes', 50],
    ['Cem descobertas', 'Ouça 100 músicas diferentes', 100],
    ['Coleção viva', 'Ouça 250 músicas diferentes', 250],
  )
  group('Descobertas', artists,
    ['Boa companhia', 'Ouça 5 artistas diferentes', 5],
    ['Eclético', 'Ouça 20 artistas diferentes', 20],
    ['Palco aberto', 'Ouça 50 artistas diferentes', 50],
    ['Cem vozes', 'Ouça 100 artistas diferentes', 100],
  )
  group('Descobertas', styles,
    ['De tudo um pouco', 'Ouça 5 gêneros diferentes', 5],
    ['Sem fronteiras', 'Ouça 10 gêneros diferentes', 10],
  )
  group('Do coração', favorite,
    ['Queridinha', 'Ouça a mesma música 10 vezes', 10],
    ['No repeat', 'Ouça a mesma música 25 vezes', 25],
    ['Fã de verdade', 'Ouça a mesma música 50 vezes', 50],
    ['Hino pessoal', 'Ouça a mesma música 100 vezes', 100],
  )
  group('Do coração', idol,
    ['Fã-clube', 'Ouça o mesmo artista 50 vezes', 50],
    ['Primeira fila', 'Ouça o mesmo artista 200 vezes', 200],
  )
  group('Do coração', style,
    ['Meu estilo', 'Ouça o mesmo gênero 100 vezes', 100],
    ['Sangue musical', 'Ouça o mesmo gênero 500 vezes', 500],
  )
  group('A qualquer hora', night, ['Coruja', 'Ouça 10 vezes entre meia-noite e 5 da manhã', 10])
  group('A qualquer hora', dawn, ['Bom dia com música', 'Ouça 25 vezes entre 5 e 9 da manhã', 25])
  group('A qualquer hora', lunch, ['Trilha do almoço', 'Ouça 25 vezes entre meio-dia e 14h', 25])
  group('A qualquer hora', sunset, ['Pôr do sol', 'Ouça 25 vezes entre 17h e 19h', 25])
  group('A qualquer hora', fullDay, ['Dia completo', 'Ouça de madrugada, de manhã, à tarde e à noite no mesmo dia', 4])
  group('A qualquer hora', weekends, ['Fim de semana animado', 'Ouça em 10 fins de semana diferentes', 10])
  group('A qualquer hora', months, ['Doze meses de som', 'Ouça em 12 meses diferentes', 12])
  return list
}

/** As mesmas regras do celular: vale como audição com 30 segundos, ou metade de uma música curta. */
export class ListenTracker {
  constructor(clock, wallClock, onListen) { Object.assign(this, { clock, wallClock, onListen, songId: null, startedAt: 0, listened: 0, reported: 0, since: null, duration: 0 }) }

  songChanged(id, duration = 0) {
    this.#report(true)
    this.songId = id
    this.duration = duration
    this.startedAt = this.since !== null ? this.wallClock() : 0
    this.listened = this.reported = 0
    if (this.since !== null) this.since = this.clock()
  }

  playing(on) {
    if (on === (this.since !== null)) return
    this.#update()
    this.since = on ? this.clock() : null
    if (on && !this.startedAt) this.startedAt = this.wallClock()
    if (!on) this.#report(true)
  }

  tick() { this.#report(false) }

  #update() { if (this.since === null) return; const now = this.clock(); this.listened += now - this.since; this.since = now }

  #report(force) {
    this.#update()
    const enough = this.duration > 0 && this.duration < 60_000 ? this.duration / 2 : 30_000
    if (this.songId === null || this.listened < enough || this.listened === this.reported) return
    if (!force && this.reported > 0 && this.listened - this.reported < 30_000) return
    this.reported = this.listened
    this.onListen(this.songId, Math.round(this.startedAt), Math.round(this.listened))
  }
}
