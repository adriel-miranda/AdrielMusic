import { useSignal } from '@preact/signals'
import { useEffect, useRef } from 'preact/hooks'
import { Glow } from './now.jsx'
import { Icon, Wordmark } from './parts.jsx'
import { desktop, forgetPhone, phone } from './state.js'

const PROBLEMS = {
  codigo: 'Esse código não confere. Veja o que está na tela do celular agora.',
  fechado: 'O celular não está esperando um código. Deixe aberta nele a tela “Ouvir no computador”.',
  bloqueado: 'O código foi errado cinco vezes. No celular, toque em “Mostrar outro código”.',
  rede: 'O celular parou de responder. Confira se “Ouvir no computador” está ligado e se os dois estão no mesmo Wi-Fi.',
}

/** Primeira vez: acha o celular na rede e pede o código que ele mostra. */
export function Connect() {
  const found = useSignal([]), searching = useSignal(false), chosen = useSignal(null), code = useSignal(''), problem = useSignal(null), busy = useSignal(false)
  const typing = useSignal(false), address = useSignal(''), alive = useRef(true), input = useRef(null)
  const add = p => { found.value = [...found.value.filter(x => x.id !== p.id), p]; if (!chosen.value) chosen.value = p.id }

  useEffect(() => {
    const off = desktop.on('found', add)
    alive.current = true
    ;(async () => {
      // Continua procurando: a pessoa pode ligar a função no celular só agora.
      while (alive.current) {
        searching.value = true
        await desktop.ask('discover')
        searching.value = false
        await new Promise(done => setTimeout(done, found.value.length ? 8_000 : 1_500))
      }
    })()
    return () => { alive.current = false; off() }
  }, [])
  const target = found.value.find(p => p.id === chosen.value)
  useEffect(() => { if (target) input.current?.focus() }, [target?.id])

  const pair = async text => {
    code.value = text.replace(/\D/g, '').slice(0, 6)
    problem.value = null
    if (code.value.length < 6 || busy.value) return
    busy.value = true
    const failed = await desktop.ask('pair', { address: target.address, port: target.port }, code.value)
    busy.value = false
    if (failed) { problem.value = PROBLEMS[failed] ?? PROBLEMS.rede; code.value = ''; setTimeout(() => input.current?.focus()) }
  }
  const look = async e => {
    e.preventDefault()
    problem.value = null
    busy.value = true
    const phoneAt = await desktop.ask('look', address.value)
    busy.value = false
    if (phoneAt) { chosen.value = phoneAt.id; add(phoneAt); typing.value = false } else problem.value = 'Nenhum AdrielMusic respondeu nesse endereço. Confira os números na tela do celular.'
  }

  return <main class="connect">
    <Glow />
    <div class="connect-box">
      <Wordmark size={46} /><p class="slogan">Suas músicas, sempre com você!</p>
      {phone.value.state === 'removed' && <p class="note">Este computador foi removido no celular. Digite um código novo para conectar de novo.</p>}
      <ol>
        <li>No celular, abra o <b>AdrielMusic</b> (versão 2.8.0 ou mais nova) e vá em <b>Configurações › Ouvir no computador</b>.</li>
        <li>Ligue a função. Os dois precisam estar <b>no mesmo Wi-Fi</b>.</li>
        <li>Digite aqui o código que aparece no celular.</li>
      </ol>
      {target ? <div class="pair">
        {found.value.length > 1 ? <div class="chips">{found.value.map(p => <button type="button" key={p.id} class={`chip ${p.id === chosen.value ? 'on' : ''}`} onClick={() => { chosen.value = p.id }}><Icon name="smartphone" size={18} />{p.name}</button>)}</div>
          : <p class="found"><Icon name="smartphone" size={22} />{target.name}</p>}
        <input ref={input} class="code" inputMode="numeric" autoComplete="off" placeholder="000 000" aria-label="Código de 6 números" value={code.value.replace(/^(\d{3})(?=\d)/, '$1 ')} disabled={busy.value} onInput={e => pair(e.currentTarget.value)} />
      </div> : <p class="searching"><span class="spinner small" />Procurando o celular na rede…</p>}
      {problem.value && <p class="problem" role="alert">{problem.value}</p>}
      {typing.value ? <form class="address" onSubmit={look}><input type="text" placeholder="192.168.0.12" aria-label="Endereço do celular" value={address} onInput={e => { address.value = e.currentTarget.value }} /><button class="button" disabled={busy.value || !address.value.trim()}>Conectar</button></form>
        : <button type="button" class="text-button" onClick={() => { typing.value = true }}>O celular não aparece? Digitar o endereço dele</button>}
      {phone.value.state === 'removed' && <button type="button" class="text-button" onClick={forgetPhone}>Usar outro celular</button>}
    </div>
  </main>
}
