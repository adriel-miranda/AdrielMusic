let last = 0
const entry = id => ({ uid: ++last, id })

export function shuffled(list, random = Math.random) {
  const a = [...list]
  for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(random() * (i + 1)); [a[i], a[j]] = [a[j], a[i]] }
  return a
}

/** A fila, sempre na ordem em que vai tocar. Cada mudança devolve uma fila nova. */
export class Queue {
  constructor({ items = [], index = 0, shuffle = false, repeat = 'off', original = null } = {}) {
    Object.assign(this, { items, index, shuffle, repeat, original })
  }

  static of(ids, start, { shuffle = false, repeat = 'off' } = {}, random) {
    const items = ids.map(entry)
    if (!shuffle) return new Queue({ items, index: Math.max(0, start), repeat })
    const first = items[start >= 0 ? start : Math.floor((random ?? Math.random)() * items.length)]
    return new Queue({ items: [first, ...shuffled(items.filter(i => i !== first), random)].filter(Boolean), index: 0, shuffle, repeat, original: items })
  }

  #with(change) { return new Queue({ ...this, ...change }) }
  get current() { return this.items[this.index] ?? null }

  /** Posição da próxima. [auto]: a música acabou sozinha, então "repetir uma" vale. */
  next(auto) {
    if (auto && this.repeat === 'one') return this.index
    if (this.index + 1 < this.items.length) return this.index + 1
    return this.repeat === 'off' || !this.items.length ? null : 0
  }

  previous() { return this.index > 0 ? this.index - 1 : this.repeat === 'off' ? null : this.items.length - 1 }
  at(index) { return this.#with({ index }) }
  setRepeat(repeat) { return this.#with({ repeat }) }

  toggleShuffle(random) {
    const now = this.current
    if (this.shuffle) {
      const items = this.original ?? this.items
      return this.#with({ items, index: Math.max(0, items.indexOf(now)), shuffle: false, original: null })
    }
    const items = now ? [now, ...shuffled(this.items.filter(i => i !== now), random)] : []
    return this.#with({ items, index: 0, shuffle: true, original: this.items })
  }

  playNext(ids) {
    const added = ids.map(entry)
    const after = (list, i) => [...list.slice(0, i + 1), ...added, ...list.slice(i + 1)]
    return this.#with({ items: after(this.items, this.items.length ? this.index : -1), original: this.original && after(this.original, this.original.indexOf(this.current)) })
  }

  add(ids) {
    const added = ids.map(entry)
    return this.#with({ items: [...this.items, ...added], original: this.original && [...this.original, ...added] })
  }

  remove(uid) {
    const at = this.items.findIndex(i => i.uid === uid)
    if (at < 0) return this
    const items = this.items.filter(i => i.uid !== uid)
    return this.#with({ items, index: Math.min(at < this.index ? this.index - 1 : this.index, Math.max(0, items.length - 1)), original: this.original?.filter(i => i.uid !== uid) ?? null })
  }

  move(from, to) {
    if (from === to || !this.items[from] || !this.items[to]) return this
    const now = this.current
    const items = [...this.items]
    items.splice(to, 0, ...items.splice(from, 1))
    return this.#with({ items, index: items.indexOf(now) })
  }

  /** Tira o que não existe mais na biblioteca. */
  keep(exists) {
    if (this.items.every(i => exists(i.id))) return this
    const now = this.current
    const before = this.items.slice(0, this.index).filter(i => exists(i.id)).length
    const items = this.items.filter(i => exists(i.id))
    return this.#with({ items, index: Math.max(0, items.includes(now) ? items.indexOf(now) : Math.min(before, items.length - 1)), original: this.original?.filter(i => exists(i.id)) ?? null })
  }

  save(positionMs) {
    const place = new Map(this.items.map((item, i) => [item, i]))
    return { ids: this.items.map(i => i.id), index: this.index, position: Math.round(positionMs), shuffle: this.shuffle, repeat: this.repeat, original: this.original?.map(i => place.get(i)) ?? null }
  }

  static restore(saved) {
    if (!Array.isArray(saved?.ids)) return new Queue()
    const items = saved.ids.map(entry)
    const original = saved.shuffle && Array.isArray(saved.original) ? saved.original.map(i => items[i]).filter(Boolean) : null
    return new Queue({ items, index: Math.min(saved.index ?? 0, Math.max(0, items.length - 1)), shuffle: !!saved.shuffle, repeat: saved.repeat ?? 'off', original })
  }
}
