// Gera ui/icons.js com os desenhos usados na tela (Material Icons, do Google, licença Apache 2.0).
import { readFileSync, writeFileSync } from 'node:fs'

const NAMES = `add add_photo_alternate album arrow_back arrow_forward auto_awesome bar_chart bedtime category check check_circle chevron_right close computer content_copy delete directions_run download download_for_offline drag_handle edit emoji_events equalizer folder_open
favorite favorite_border graphic_eq help_outline home keyboard_arrow_down language library_music link_off local_fire_department lock lyrics mic mic_off more_vert music_note offline_pin open_in_new
pause person play_arrow playlist_add public queue_music refresh remove repeat repeat_one replay search settings share shuffle skip_next skip_previous smart_display smartphone sort sticky_note_2
translate volume_down volume_off volume_up wifi wifi_off`.split(/\s+/)
const folder = new URL('../node_modules/@material-design-icons/svg/round/', import.meta.url)
const lines = NAMES.map(name => {
  const svg = readFileSync(new URL(`${name}.svg`, folder), 'utf8')
  return `  ${name}: ${JSON.stringify(svg.replace(/^<svg[^>]*>|<\/svg>\s*$/g, '').replace(/<path d="M0 0h24v24H0[zV0]*" fill="none"\/>/g, ''))},`
})
writeFileSync(new URL('../ui/icons.js', import.meta.url), `// Gerado por build/icons.mjs\nexport const ICONS = {\n${lines.join('\n')}\n}\n`)
