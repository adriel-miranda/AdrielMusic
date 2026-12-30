// Botões da miniatura na barra de tarefas do Windows, a partir dos mesmos ícones da tela.
import { createRequire } from 'node:module'
import { ICONS } from '../ui/icons.js'
const { chromium } = createRequire(import.meta.url)('playwright')
const browser = await chromium.launch()
const page = await browser.newPage({ viewport: { width: 32, height: 32 } })
for (const [name, icon] of Object.entries({ previous: 'skip_previous', play: 'play_arrow', pause: 'pause', next: 'skip_next' })) {
  await page.setContent(`<style>body{margin:0}svg{display:block;fill:#fff}</style><svg width="32" height="32" viewBox="3 3 18 18">${ICONS[icon]}</svg>`)
  await page.screenshot({ path: new URL(`../app/barra/${name}.png`, import.meta.url).pathname, omitBackground: true })
}
await browser.close()
