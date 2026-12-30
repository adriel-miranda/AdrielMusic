const TIME = /^\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]/
const OFFSET = /\[offset:\s*([+-]?\d{1,6})\s*\]/i
const WORD = /<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>/g

/** Lê o formato LRC: "[01:23.45] verso". Um verso repetido pode ter vários tempos na mesma linha. */
export function parseLrc(text) {
  const shift = Number(OFFSET.exec(text)?.[1] ?? 0)
  return text.split(/\r?\n/).flatMap(line => {
    const times = []
    let rest = line.trim()
    for (let tag; (tag = TIME.exec(rest));) {
      times.push(Number(tag[1]) * 60_000 + Number(tag[2]) * 1000 + Number((tag[3] ?? '').padEnd(3, '0')))
      rest = rest.slice(tag[0].length).trimStart()
    }
    const verse = rest.replace(WORD, '').replace(/\s+/g, ' ').trim()
    return times.map(t => ({ time: Math.max(0, t - shift), text: verse }))
  }).sort((a, b) => a.time - b.time)
}

/** Índice do verso em andamento, ou -1 antes do primeiro. */
export function lineAt(lines, position) {
  let low = 0, high = lines.length
  while (low < high) { const mid = (low + high) >> 1; lines[mid].time <= position ? low = mid + 1 : high = mid }
  return low - 1
}
