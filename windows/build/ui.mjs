import { build } from 'esbuild'
import { copyFileSync, mkdirSync, readdirSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../', import.meta.url))
await build({
  absWorkingDir: root, entryPoints: { ui: 'ui/main.jsx', 'voice-worklet': 'ui/voice-worklet.js' }, outdir: 'app', bundle: true, format: 'iife', minify: true,
  target: 'chrome140', jsx: 'automatic', jsxImportSource: 'preact', legalComments: 'none', logLevel: 'warning', charset: 'utf8',
})
// O Windows não tem as bandeiras dos emojis: vão como desenhos (country-flag-icons, licença MIT).
const flags = `${root}node_modules/country-flag-icons/3x2/`
mkdirSync(`${root}app/bandeiras`, { recursive: true })
for (const name of readdirSync(flags)) if (/^[A-Z]{2}\.svg$/.test(name)) copyFileSync(flags + name, `${root}app/bandeiras/${name.toLowerCase()}`)
copyFileSync(`${root}node_modules/country-flag-icons/LICENSE`, `${root}app/bandeiras/LICENSE`)
