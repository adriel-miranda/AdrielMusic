import { useSignal } from '@preact/signals'
import { useEffect, useLayoutEffect, useRef } from 'preact/hooks'
import { artistPage, artistPhoto, chooseCountry, loadWorld, world } from './artists.js'
import { hex, mix, parse } from './colors.js'
import { mainArtist, songCount } from './library.js'
import { Artwork, closeDialog, Empty, Icon, IconButton, Window } from './parts.jsx'
import { dialog, go, library, online, route, theme } from './state.js'
import { artistCount, countriesNamed, countryAt, countryName, MapView, MOST_ZOOM, placedArtist, readWorld, visiblePins } from './world.js'

/** O Windows não desenha as bandeiras dos emojis: aqui elas são imagens. */
export const Flag = ({ code, size = 26 }) => code ? <img class="flag" key={code} src={`bandeiras/${code.toLowerCase()}.svg`} width={size} height={Math.round(size * 2 / 3)} alt="" draggable={false} onError={e => { e.currentTarget.hidden = true }} /> : <Icon name="public" size={Math.round(size * 0.9)} class="soft" />

// ---- Mapa -------------------------------------------------------------------------------------------

let reading = null
const PIN = 11
const pathOf = (rings, close = true) => {
  const path = new Path2D()
  for (const ring of rings) { path.moveTo(ring[0], ring[1]); for (let i = 2; i < ring.length; i += 2) path.lineTo(ring[i], ring[i + 1]); if (close) path.closePath() }
  return path
}
const readMap = () => reading ??= fetch('mundo.bin').then(r => r.arrayBuffer()).then(buffer => {
  const map = readWorld(buffer)
  for (const c of map.countries) c.paths = [pathOf(c.simple), pathOf(c.detailed)]
  return { ...map, sea: pathOf([map.outline]), lines: pathOf(map.grid, false) }
})

function draw(canvas, map, view, counts, t, over) {
  const ratio = devicePixelRatio, { width, height, scale } = view, c = canvas.getContext('2d')
  const back = parse(t.background), text = parse(t.text), primary = parse(t.primary), land = mix(back, text, 0.36), most = Math.max(1, ...counts.values())
  c.setTransform(ratio, 0, 0, ratio, 0, 0)
  c.fillStyle = hex(mix(back, [0, 0, 0], t.dark ? 0.25 : 0.05)); c.fillRect(0, 0, width, height)
  c.setTransform(ratio * scale, 0, 0, ratio * scale, ratio * (width / 2 - view.x * scale), ratio * (height / 2 - view.y * scale))
  c.lineJoin = 'round'
  c.fillStyle = hex(mix(back, primary, 0.14)); c.fill(map.sea)
  c.strokeStyle = `rgb(${text.join(' ')} / 0.1)`; c.lineWidth = 0.6 / scale; c.stroke(map.lines)
  const [left, top] = view.toMap(0, 0), [right, bottom] = view.toMap(width, height)
  // De longe, menos pontos; de perto, só o que aparece.
  const seen = map.countries.filter(({ bounds: b }) => b.left < right && b.right > left && b.top < bottom && b.bottom > top)
  c.strokeStyle = hex(mix(back, text, 0.06)); c.lineWidth = 0.7 / scale
  for (const country of seen) {
    const path = country.paths[view.zoom < 2.2 ? 0 : 1], count = counts.get(country.code) ?? 0
    const paint = count ? mix(land, primary, 0.5 + 0.5 * Math.log(1 + count) / Math.log(1 + most)) : land
    c.fillStyle = hex(country.code && country.code === over ? mix(paint, text, 0.3) : paint)
    c.fill(path, 'evenodd'); c.stroke(path)
  }
  c.setTransform(ratio, 0, 0, ratio, 0, 0)
  c.textAlign = 'center'
  const placed = [], font = size => `600 ${size}px "Segoe UI", Roboto, sans-serif`
  const label = (name, x, y, size, alpha = 1) => {
    c.font = font(size)
    const half = c.measureText(name).width / 2, box = [x - half, y - size, x + half, y + size * 0.3]
    if (placed.some(p => p[0] < box[2] && p[2] > box[0] && p[1] < box[3] && p[3] > box[1])) return
    placed.push(box)
    c.strokeStyle = t.background; c.lineWidth = 3; c.strokeText(name, x, y)
    c.fillStyle = `rgb(${text.join(' ')} / ${alpha})`; c.fillText(name, x, y)
  }
  const pins = visiblePins(map, counts, view, PIN)
  for (const { x, y } of pins) placed.push([x - PIN, y - PIN, x + PIN, y + PIN])
  c.font = `700 12px "Segoe UI", Roboto, sans-serif`
  for (const { code, x, y } of pins) {
    c.fillStyle = t.text; c.beginPath(); c.arc(x, y, PIN, 0, 7); c.fill()
    c.fillStyle = t.background; c.fillText(counts.get(code), x, y + 4.3)
  }
  if (view.zoom < 2.2) return
  for (const { code, x, y } of pins) label(countryName(code), x, y + PIN + 14, 13)
  // O nome dos outros aparece quando cabe dentro deles.
  for (const country of seen) if (country.code && !counts.has(country.code)) {
    c.font = font(12)
    const name = countryName(country.code)
    if (c.measureText(name).width < (country.bounds.right - country.bounds.left) * scale || view.zoom > 25) label(name, ...view.toScreen(country.x, country.y), 12, 0.85)
  }
}

/** Arraste para mover; a roda do mouse, os dois cliques e os botões mudam o zoom. */
function WorldMap({ counts }) {
  const box = useRef(null), map = useSignal(null), view = useRef(new MapView()).current, zoom = useSignal(1), over = useSignal(null), act = useRef({})
  useEffect(() => { readMap().then(m => { map.value = m }) }, [])
  const paint = () => {
    cancelAnimationFrame(act.current.frame)
    act.current.frame = requestAnimationFrame(() => { zoom.value = view.zoom; if (box.current && map.value && view.width) draw(box.current, map.value, view, act.current.counts, theme.value, over.peek()?.code) })
  }
  act.current.counts = counts
  useEffect(paint, [counts, map.value, theme.value, over.value?.code])
  /** Chega ao zoom pedido aos poucos. */
  const zoomBy = (factor, x, y) => {
    const began = performance.now()
    let before = 1
    cancelAnimationFrame(act.current.moving)
    const step = now => {
      const part = Math.min(1, Math.max(0, now - began) / 240), eased = factor ** (1 - (1 - part) ** 3)
      view.change(eased / before, x, y); before = eased; paint()
      if (part < 1) act.current.moving = requestAnimationFrame(step)
    }
    act.current.moving = requestAnimationFrame(step)
  }
  useLayoutEffect(() => {
    const canvas = box.current
    const size = new ResizeObserver(() => {
      view.width = canvas.clientWidth; view.height = canvas.clientHeight
      canvas.width = Math.round(view.width * devicePixelRatio); canvas.height = Math.round(view.height * devicePixelRatio)
      view.change(1); paint()
    })
    size.observe(canvas)
    // Sem o preventDefault, a página rolaria junto.
    const wheel = e => { e.preventDefault(); cancelAnimationFrame(act.current.moving); view.change(Math.exp(-Math.max(-120, Math.min(120, e.deltaY)) * 0.0025), e.offsetX, e.offsetY); over.value = null; paint() }
    canvas.addEventListener('wheel', wheel, { passive: false })
    return () => { size.disconnect(); canvas.removeEventListener('wheel', wheel); cancelAnimationFrame(act.current.frame); cancelAnimationFrame(act.current.moving) }
  }, [])
  const at = e => {
    if (!map.value) return null
    // O número vem antes do chão: ele pode estar por cima do vizinho.
    const { offsetX: x, offsetY: y } = e.nativeEvent ?? e, pin = visiblePins(map.value, counts, view, PIN).find(p => Math.hypot(p.x - x, p.y - y) <= PIN + 2)
    return pin?.code ?? countryAt(map.value, ...view.toMap(x, y), 9 / view.scale)?.code ?? null
  }
  const move = e => {
    const { drag } = act.current
    if (drag) {
      const dx = e.clientX - drag.x, dy = e.clientY - drag.y
      if (!drag.moved && Math.hypot(dx, dy) < 4) return
      drag.moved = true; drag.x = e.clientX; drag.y = e.clientY; over.value = null
      view.change(1, 0, 0, dx, dy); paint()
      return
    }
    const code = at(e)
    over.value = code && { code, x: e.offsetX, y: e.offsetY }
  }
  const open = e => {
    if (act.current.moved) return
    const code = at(e)
    // Espera um instante: pode ser o primeiro dos dois cliques que aproximam.
    clearTimeout(act.current.click)
    if (code && counts.has(code) && e.detail === 1) act.current.click = setTimeout(() => go('country', { key: code }), 230)
  }
  useEffect(() => () => clearTimeout(act.current.click), [])
  const o = over.value, n = o && (counts.get(o.code) ?? 0)
  return <div class="map">
    <canvas ref={box} role="img" aria-label="Mapa-múndi com os artistas da biblioteca. A lista dos países está embaixo" class={n ? 'pick' : ''}
      onPointerDown={e => { if (e.button === 0) { cancelAnimationFrame(act.current.moving); act.current.drag = { x: e.clientX, y: e.clientY }; act.current.moved = false; e.currentTarget.setPointerCapture(e.pointerId) } }}
      onPointerMove={move} onPointerUp={() => { act.current.moved = !!act.current.drag?.moved; act.current.drag = null }} onPointerCancel={() => { act.current.drag = null }} onPointerLeave={() => { over.value = null }}
      onClick={open} onDblClick={e => { clearTimeout(act.current.click); zoomBy(2.5, e.offsetX, e.offsetY) }} />
    {o && <div class="map-tip" style={{ left: `${Math.min(Math.max(o.x, 90), view.width - 90)}px`, top: `${o.y}px` }} data-below={o.y < 60}><Flag code={o.code} size={21} />{countryName(o.code)}<span class="soft">{n ? artistCount(n) : 'nenhum artista'}</span></div>}
    <div class="map-buttons">
      {zoom.value > 1.01 && <IconButton icon="public" label="Ver o mundo inteiro" onClick={() => zoomBy(1 / view.zoom)} />}
      <IconButton icon="add" label="Aumentar o mapa" disabled={zoom.value >= MOST_ZOOM} onClick={() => zoomBy(2)} />
      <IconButton icon="remove" label="Diminuir o mapa" disabled={zoom.value <= 1.01} onClick={() => zoomBy(0.5)} />
    </div>
  </div>
}

/** Enquanto o celular procura, o mapa vai se completando. */
function useWorld() {
  const waiting = world.value?.waiting > 0
  useEffect(() => { loadWorld(); const again = setInterval(loadWorld, waiting || !world.value ? 15_000 : 60_000); return () => clearInterval(again) }, [online.value, library.value, waiting])
  return world.value
}
const Waiting = () => online.value ? <div class="empty"><span class="spinner" /></div> : <Empty icon="wifi_off" title="Esperando o celular" text="Os países dos artistas ficam no celular e aparecem aqui quando ele estiver ao alcance." />

const CountryLine = ({ code, name = countryName(code), detail }) => <button type="button" class="line" onClick={() => go('country', { key: code })}><span class="flag-box"><Flag code={code} size={33} /></span><span class="song-text"><span class="title">{name}</span><span class="soft">{detail}</span></span><Icon name="chevron_right" class="soft" /></button>

/** Biblioteca, Países: o mapa em cima e, embaixo, a lista dos países. */
export function Countries() {
  const w = useWorld(), counts = useRef({})
  if (!w) return <Waiting />
  // O mesmo mapa de números enquanto nada muda, para não redesenhar à toa.
  if (counts.current.of !== w) counts.current = { of: w, map: new Map(w.countries.map(c => [c.code, c.artists.length])) }
  const total = w.countries.reduce((n, c) => n + c.artists.length, 0)
  return <>
    <WorldMap counts={counts.current.map} />
    <h2 class="world-total">{artistCount(total)} em {w.countries.length === 1 ? '1 país' : `${w.countries.length} países`}</h2>
    {w.waiting > 0 && <p class="soft">{w.searching ? `O celular está procurando o país de ${artistCount(w.waiting)}. Precisa de internet.` : 'A procura do país está desligada nas Configurações do celular.'}</p>}
    <div class="country-list">
      {w.countries.map(c => <CountryLine key={c.code} code={c.code} detail={artistCount(c.artists.length)} />)}
      {w.unknown.length > 0 && <CountryLine key="sem" code="" detail={`${artistCount(w.unknown.length)}. Clique para escolher`} />}
    </div>
  </>
}

// ---- Artista --------------------------------------------------------------------------------------------

/** A foto do artista. A capa só entra no lugar dela quando não há internet. */
export function ArtistPicture({ name, cover, class: c }) {
  const photo = artistPhoto(name).value
  useEffect(() => { artistPhoto(name, true) }, [name, online.value])
  return <Artwork cover={photo.state === 'offline' ? cover : null} seed={name} icon="person" round class={c}>{photo.url && <img key={photo.url} class="photo" src={photo.url} alt={`Foto de ${name}`} draggable={false} />}</Artwork>
}

const ONLY_FACTS = 'Resumo feito com dados da Deezer e do MusicBrainz: não encontramos uma biografia escrita.'
/** A mini biografia, que o celular procura e guarda. */
export function About({ name }) {
  // Quem volta à página, ou reencontra o celular, tenta outra vez.
  useEffect(() => { artistPage(name, true) }, [name, online.value])
  const page = artistPage(name).value, open = useSignal(false), long = useSignal(false), text = useRef(null)
  useLayoutEffect(() => { if (text.current && !open.value) long.value = text.current.scrollHeight > text.current.clientHeight + 2 }, [page])
  if (page.state === 'none') return <div class="about-card soft">Nenhum dos acervos pesquisados conhece um artista com este nome.</div>
  if (page.state === 'offline') return <div class="about-card soft row-between">Não deu para buscar a biografia agora. Confira a internet do celular.<button type="button" class="text-button" onClick={() => { artistPage(name, true); artistPhoto(name, true) }}>Tentar de novo</button></div>
  if (page.state !== 'found') return <div class="about-card soft">Procurando a biografia…</div>
  return <div class="about-card">
    {page.whose && <p class="accent">{page.whose}</p>}
    <h3>{page.summary || 'Biografia'}</h3>
    <p ref={text} class={`soft biography ${open.value ? '' : 'short'}`}>{page.text}</p>
    <div class="row">{long.value && <button type="button" class="text-button" onClick={() => { open.value = !open.value }}>{open.value ? 'Mostrar menos' : 'Ler mais'}</button>}<button type="button" class="text-button" title="Abrir no navegador" onClick={() => window.open(page.page)}>{page.source}<Icon name="open_in_new" size={16} /></button></div>
    {page.onlyFacts && <small class="soft">{ONLY_FACTS}</small>}
    {page.language !== 'pt' && <small class="soft">{page.translated ? 'Traduzido do inglês pelo celular.' : 'Este texto só existe em inglês.'}</small>}
  </div>
}

const FEW = 8
/** Cada integrante do grupo com a bandeira, o país e o que toca. */
export function Members({ artist }) {
  const all = useSignal(false), { members = [], group } = artist ?? {}
  if (!members.length) return group ? <p class="soft no-members">Os acervos não dizem quem são os integrantes.</p> : null
  const now = members.filter(m => !m.former), former = members.filter(m => m.former)
  const people = (title, list) => list.length > 0 && <><h3>{title}</h3><ul class="members">{list.map(m => <li key={m.name}><span class="flag-box"><Flag code={m.country} size={30} /></span><span><b>{m.name}</b><span class="soft">{m.origin}</span>{m.roles && <small class="soft">{m.roles[0].toUpperCase() + m.roles.slice(1)}</small>}</span></li>)}</ul></>
  return <div class="about-card">
    {people('Integrantes', all.value ? now : now.slice(0, FEW))}{people('Já fizeram parte', all.value ? former : former.slice(0, Math.max(0, FEW - now.length)))}
    {members.length > FEW && <button type="button" class="text-button" onClick={() => { all.value = !all.value }}>{all.value ? 'Mostrar menos' : `Ver todos os ${members.length}`}</button>}
  </div>
}
const choose = name => { dialog.value = { kind: 'country', artist: name } }

/** Na página do artista: de onde é, a biografia e os integrantes. */
export function ArtistStory({ name }) {
  const placed = placedArtist(useWorld(), name)
  return <div class="story">
    {placed && <div class="origin"><button type="button" class="chip" onClick={() => go('country', { key: placed.country })}><Flag code={placed.country} size={21} />{countryName(placed.country)}</button>{placed.detail && <span class="soft">{placed.detail}</span>}<IconButton icon="edit" size={18} label={`Escolher o país de ${name}`} onClick={() => choose(name)} /></div>}
    <About key={name} name={name} /><Members key={`${name} `} artist={placed} />
  </div>
}

/** Só procura a foto e a biografia de quem chega à tela. */
function CountryArtist({ artist }) {
  const box = useRef(null), seen = useSignal(false), { name, songs, detail } = artist, { byId, artists } = library.value
  useEffect(() => { const look = new IntersectionObserver(([e]) => { if (e.isIntersecting) { seen.value = true; look.disconnect() } }, { rootMargin: '200px' }); look.observe(box.current); return () => look.disconnect() }, [])
  const cover = songs.map(id => byId.get(id)?.cover).find(Boolean), key = mainArtist(name, artists)
  return <article class="country-artist" ref={box}>
    <header><button type="button" class="line" onClick={() => go('artist', { key })}>{seen.value ? <ArtistPicture name={name} cover={cover} class="portrait" /> : <Artwork seed={name} icon="person" round class="portrait" />}<span class="song-text"><span class="title">{name}</span>{detail && <span class="soft">{detail}</span>}<span class="soft">{songCount(songs.length)}</span></span></button><IconButton icon="edit" size={20} label={`Escolher o país de ${name}`} onClick={() => choose(name)} /></header>
    {seen.value ? <About name={name} /> : <div class="about-card soft">Procurando a biografia…</div>}<Members artist={artist} />
  </article>
}

/** Os artistas de um país, cada um com a biografia. Sem código, os que estão sem país. */
export function Country() {
  const w = useWorld(), { key } = route.value
  if (!w) return <Waiting />
  const artists = key ? w.countries.find(c => c.code === key)?.artists ?? [] : w.unknown
  return <>
    <header class="country-top"><Flag code={key} size={54} /><div><h1>{countryName(key)}</h1><p class="soft">{artistCount(artists.length)}{key ? '' : '. Os acervos não dizem de onde são. Clique no lápis para escolher.'}</p></div></header>
    {artists.length ? artists.map(a => <CountryArtist key={a.name} artist={a} />) : <Empty icon="public" title="Nenhum artista" text={key ? 'Nenhum artista da sua biblioteca é deste país.' : 'Todos os artistas têm país.'} />}
  </>
}

export function CountryDialog({ artist }) {
  const query = useSignal(''), found = countriesNamed(query.value)
  const pick = ([code, name]) => { closeDialog(); chooseCountry(artist, code, name) }
  return <Window title={`País de ${artist}`} onClose={closeDialog}>
    <form class="new-playlist" onSubmit={e => { e.preventDefault(); if (found.length === 1) pick(found[0]) }}><input type="text" maxLength={60} placeholder="Nome do país" aria-label="Nome do país" value={query} onInput={e => { query.value = e.currentTarget.value }} /></form>
    <div class="pick countries">{found.map(c => <button type="button" class="line" key={c[0]} onClick={() => pick(c)}><span class="flag-box"><Flag code={c[0]} size={27} /></span>{c[1]}</button>)}{!found.length && <p class="soft">Nenhum país com esse nome.</p>}</div>
  </Window>
}
