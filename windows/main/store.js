import { mkdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs'
import { dirname } from 'node:path'

/** Preferências em um arquivo JSON. Grava em um arquivo novo e troca, para uma queda de luz não estragar o que existe. */
export class Store {
  #file; #data = {}; #timer = null

  constructor(file) {
    this.#file = file
    try { this.#data = JSON.parse(readFileSync(file, 'utf8')) ?? {} } catch { /* primeira vez, ou arquivo ilegível */ }
  }

  get(key, fallback = null) { return this.#data[key] ?? fallback }

  set(key, value) {
    if (value === null || value === undefined) delete this.#data[key]
    else this.#data[key] = value
    this.#timer ??= setTimeout(() => this.flush(), 400)
  }

  flush() {
    clearTimeout(this.#timer)
    this.#timer = null
    writeSafely(this.#file, JSON.stringify(this.#data))
  }
}

export function writeSafely(file, content) {
  try {
    mkdirSync(dirname(file), { recursive: true })
    writeFileSync(file + '.tmp', content)
    renameSync(file + '.tmp', file)
  } catch (e) { console.error('Não foi possível gravar', file, e.message) }
}
