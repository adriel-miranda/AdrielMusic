// A letra da página que a pessoa está vendo, um verso por linha. O que ela selecionou vale mais do que o que o app adivinha.
(function () {
  const selected = String(window.getSelection() || '').trim()
  if (selected.length >= 20 && selected.includes('\n')) return selected
  const verse = line => line.length <= 110 && /\p{L}/u.test(line)
  const linesOf = text => text.split('\n').map(line => line.trim())
  // Só o que está direto no bloco ou em parágrafos dele, para o menu e os comentários ao redor não entrarem.
  const textOf = block => {
    const parts = ['']
    for (const node of block.childNodes) {
      if (node.nodeType === 3) parts[parts.length - 1] += node.textContent.replace(/\s+/g, ' ')
      else if (node.nodeName === 'BR') parts.push('')
      else if (/^(P|SPAN|B|I|EM|STRONG|A|MARK)$/.test(node.nodeName)) {
        const text = node.innerText || ''
        if (node.nodeName === 'P') parts.push(...linesOf(text), '', '')
        else { const [first, ...rest] = text.split('\n'); parts[parts.length - 1] += first; parts.push(...rest) }
      }
    }
    return parts.map(line => line.trim()).join('\n')
  }
  let best = null
  let most = 5
  for (const block of document.querySelectorAll('div, article, section, pre, p')) {
    if (!block.querySelector('br') && block.querySelectorAll(':scope > p').length < 6 && block.nodeName !== 'PRE') continue
    if (!block.offsetParent) continue
    const text = block.nodeName === 'PRE' ? block.innerText : textOf(block)
    const lines = linesOf(text).filter(Boolean)
    const good = lines.filter(verse).length
    // Um texto corrido tem linhas compridas; uma letra, quase nenhuma.
    if (good > most && good >= lines.length * 0.85) { most = good; best = block }
  }
  if (!best) return ''
  // Alguns sites partem a letra em vários blocos iguais, com anúncios no meio.
  const same = best.className ? [...best.parentElement.children].filter(other => other.nodeName === best.nodeName && other.className === best.className) : [best]
  return same.map(block => block.nodeName === 'PRE' ? block.innerText : textOf(block)).join('\n\n').replace(/\n{3,}/g, '\n\n').trim()
})()
