import { build } from 'esbuild'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../', import.meta.url))
await build({
  absWorkingDir: root, entryPoints: { ui: 'ui/main.jsx', 'voice-worklet': 'ui/voice-worklet.js' }, outdir: 'app', bundle: true, format: 'iife', minify: true,
  target: 'chrome140', jsx: 'automatic', jsxImportSource: 'preact', legalComments: 'none', logLevel: 'warning', charset: 'utf8',
})
