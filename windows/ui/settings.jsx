import { useSignal } from '@preact/signals'
import { current } from './player.js'
import { BANDS, MAX_DB, presetName, PRESETS, styleOf } from './sound.js'
import { Chips, Icon, Wordmark, Window, closeDialog } from './parts.jsx'
import { desktop, dialog, forgetPhone, hasWorkout, phone, setting, settings, update, version } from './state.js'

const Toggle = ({ title, detail, on, onChange }) => <label class="setting"><span><span class="title">{title}</span><span class="soft">{detail}</span></span><input type="checkbox" role="switch" checked={on} onChange={e => onChange(e.currentTarget.checked)} /></label>
const Choice = ({ title, ...rest }) => <div class="setting stacked"><span class="title">{title}</span><Chips label={title} {...rest} /></div>
const STATES = { online: 'Conectado', connecting: 'Conectando…', offline: 'Fora de alcance. Confira se “Ouvir no computador” está ligado nele e se os dois estão no mesmo Wi-Fi.' }

export function Settings() {
  const s = settings.value, leaving = useSignal(false)
  return <div class="settings">
    <h1>Configurações</h1>
    <h2>Celular</h2>
    <div class="setting"><span class="row"><Icon name="smartphone" size={30} class="accent" /><span><span class="title">{phone.value.name ?? 'Celular'}</span><span class="soft">{STATES[phone.value.state] ?? ''}</span></span></span>
      <span class="row">{phone.value.state !== 'online' && <button type="button" class="text-button" onClick={() => desktop.ask('check')}>Tentar agora</button>}<button type="button" class="text-button" onClick={() => { leaving.value = true }}>Desconectar</button></span></div>
    <h2>Aparência</h2>
    <Choice title="Tema" options={[['DARK', 'Escuro'], ['BLACK', 'Preto total'], ['LIGHT', 'Claro'], ['SYSTEM', 'Igual ao Windows']]} value={setting('theme')} onSelect={theme => update({ theme })} />
    <Choice title="Cor de destaque" options={[['PURPLE', 'Roxo neon'], ['MAGENTA', 'Magenta'], ['INDIGO', 'Índigo']]} value={setting('accent')} onSelect={accent => update({ accent })} />
    <Toggle title="Efeitos visuais" detail="Luzes e equalizador animados no player" on={s.effects} onChange={effects => update({ effects })} />
    <h2>Reprodução</h2>
    <div class="setting"><span><span class="title">Equalizador</span><span class="soft">{!s.equalizer ? 'Desligado' : s.eqAuto ? 'Automático' : presetName(s.eqGains)}</span></span><button type="button" class="text-button" onClick={() => { dialog.value = { kind: 'equalizer' } }}>Ajustar</button></div>
    <Toggle title="Equalizador conforme a música" detail="Usa o estilo do gênero de cada música, como Rock para nu metal. Sem um estilo que combine, o som fica normal" on={s.equalizer && s.eqAuto} onChange={on => update(on ? { equalizer: true, eqAuto: true } : { eqAuto: false })} />
    <Choice title="Velocidade" options={[0.75, 1, 1.25, 1.5, 2].map(v => [v, `${String(v).replace('.', ',')}x`])} value={s.speed} onSelect={speed => update({ speed })} />
    <Choice title="Transição suave entre músicas" options={[0, 2, 4, 6, 8, 12].map(v => [v, v ? `${v} s` : 'Desligada'])} value={s.crossfade} onSelect={crossfade => update({ crossfade })} />
    {hasWorkout.value && <Toggle title="Tocar sem parar" detail="Quando a fila acaba, continua com músicas parecidas da sua biblioteca" on={s.keepPlaying} onChange={keepPlaying => update({ keepPlaying })} />}
    <Toggle title="Volume equilibrado" detail="Abaixa as músicas gravadas muito altas, para todas tocarem parecido" on={setting('evenVolume')} onChange={evenVolume => update({ evenVolume })} />
    <Toggle title="Letra acompanhando a música" detail="Mostra os versos no player. O celular procura no LRCLIB pelo título e artista" on={s.liveLyrics} onChange={liveLyrics => update({ liveLyrics })} />
    <Toggle title="Continuar de onde parou" detail="Guarda a fila e a posição ao fechar o programa" on={s.rememberQueue} onChange={rememberQueue => update({ rememberQueue })} />
    <h2>Atalhos do teclado</h2>
    <dl class="keys">{[['Espaço', 'Tocar ou pausar'], ['Ctrl + →', 'Próxima música'], ['Ctrl + ←', 'Música anterior'], ['→ e ←', 'Avançar ou voltar 10 segundos'], ['Ctrl + ↑ e ↓', 'Aumentar ou abaixar o volume'], ['Ctrl + F', 'Pesquisar'], ['Esc', 'Fechar o player ou o karaokê']].map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl>
    <h2>Sobre</h2>
    <div class="about"><Wordmark size={24} /><p>Suas músicas, sempre com você!</p><p class="soft">Versão {version.value} para Windows. As músicas ficam no celular e tocam aqui pela sua rede Wi-Fi, sem passar pela internet. Neste computador ficam só os ajustes, a lista de músicas e as capas.<br />Fonte Montserrat, licença SIL OFL 1.1. Ícones Material Icons, licença Apache 2.0. Mapa do Natural Earth, de domínio público. Bandeiras do country-flag-icons, licença MIT. Países e integrantes do MusicBrainz, CC0. Vídeos do Compartilhar montados com o Mediabunny (github.com/Vanilagy/mediabunny), licença MPL 2.0.</p></div>
    {leaving.value && <Window title="Desconectar este celular?" onClose={() => { leaving.value = false }}><p>O programa esquece “{phone.value.name}” e volta à tela inicial. Suas músicas continuam no celular. Para voltar, será preciso digitar um código novo.</p><div class="buttons end"><button type="button" class="text-button" onClick={() => { leaving.value = false }}>Cancelar</button><button type="button" class="button" onClick={forgetPhone}>Desconectar</button></div></Window>}
  </div>
}

export function EqualizerDialog() {
  const s = settings.value, song = current.value, [style, styleGains] = styleOf(song), gains = s.eqAuto ? styleGains : s.eqGains
  // Mexer em qualquer ajuste já liga o equalizador e sai do automático.
  const choose = eqGains => update({ equalizer: true, eqAuto: false, eqGains })
  const set = (i, v) => choose(gains.map((g, k) => k === i ? v : g))
  const why = !song ? 'Muda sozinho com o gênero de cada música.' : style !== 'Normal' ? `${styleOf({ title: '', genre: song.genre })[0] === style ? song.genre : 'Versão acústica'}: usando o estilo ${style}.`
    : song.genre ? `${song.genre} não tem um estilo próprio aqui, então o som fica normal.` : `“${song.title}” está sem gênero, então o som fica normal.`
  return <Window title="Equalizador" onClose={closeDialog} wide>
    <Toggle title="Usar o equalizador" detail={!s.equalizer ? 'O som sai como foi gravado' : s.eqAuto ? why : presetName(s.eqGains)} on={s.equalizer} onChange={equalizer => update({ equalizer })} />
    <Chips label="Prontos" options={['Automático', ...PRESETS.map(([name]) => name)].map(name => [name, name])} value={!s.equalizer ? null : s.eqAuto ? 'Automático' : presetName(s.eqGains)} onSelect={name => name === 'Automático' ? update({ equalizer: true, eqAuto: true }) : choose(PRESETS.find(p => p[0] === name)[1])} />
    <div class={`bands ${s.equalizer ? '' : 'off'}`}>{BANDS.map(([hz, name], i) => <label key={hz}><output>{gains[i] > 0 ? '+' : ''}{gains[i]} dB</output><input type="range" class="vertical" min={-MAX_DB} max={MAX_DB} step={1} value={gains[i]} aria-label={name} onInput={e => set(i, e.currentTarget.valueAsNumber)} /><span>{name}</span><small class="soft">{hz >= 1000 ? `${String(hz / 1000).replace('.', ',')} kHz` : `${hz} Hz`}</small></label>)}</div>
  </Window>
}
