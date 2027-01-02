import { app, BrowserWindow, clipboard, ClipboardItem, dialog, ipcMain, Menu, nativeImage, nativeTheme, protocol, safeStorage, screen, session, shell } from 'electron'
import { readFileSync } from 'node:fs'
import { writeFile } from 'node:fs/promises'
import os from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { createFiles } from './files.js'
import { Phone } from './phone.js'
import { Store, writeSafely } from './store.js'

const root = dirname(dirname(fileURLToPath(import.meta.url)))
const appDir = join(root, 'app')
const HOME = 'adrielmusic://app/'

// Pasta separada nos testes; no uso normal, a do usuário do Windows.
if (process.env.ADRIELMUSIC_DATA && !app.isPackaged) app.setPath('userData', process.env.ADRIELMUSIC_DATA)
app.setAppUserModelId('com.adrielmusic.windows')
protocol.registerSchemesAsPrivileged([{ scheme: 'adrielmusic', privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true } }])

if (!app.requestSingleInstanceLock()) app.quit()
else run()

/** A chave do celular fica cifrada pelo Windows, ligada ao usuário deste computador. */
function sealed(store) {
  return {
    get(key, fallback) {
      const value = store.get(key, fallback)
      if (key !== 'phone' || !value?.sealed) return value
      try { return { ...value, key: safeStorage.decryptString(Buffer.from(value.sealed, 'base64')), sealed: undefined } } catch { return null }
    },
    set(key, value) {
      if (key === 'phone' && value?.key && safeStorage.isEncryptionAvailable()) value = { ...value, sealed: safeStorage.encryptString(value.key).toString('base64'), key: undefined }
      store.set(key, value)
    },
    flush: () => store.flush(),
  }
}

async function run() {
  let window = null
  app.on('second-instance', () => { if (window) { if (window.isMinimized()) window.restore(); window.focus() } })
  app.on('window-all-closed', () => app.quit())
  await app.whenReady()

  const data = app.getPath('userData')
  const store = new Store(join(data, 'adrielmusic.json'))
  const libraryFile = join(data, 'biblioteca.json')
  let saved = {}
  try { saved = JSON.parse(readFileSync(libraryFile, 'utf8')) } catch { /* ainda não há */ }
  const testing = process.env.ADRIELMUSIC_NEIGHBOURS && !app.isPackaged ? { candidates: () => process.env.ADRIELMUSIC_NEIGHBOURS.split(',') } : {}
  const phone = new Phone(sealed(store), { library: saved.library ?? null, etag: saved.etag ?? null, ...testing })

  // Sem isto, o Chromium buscaria dicionários na internet.
  session.defaultSession.setSpellCheckerLanguages([])
  session.defaultSession.setSpellCheckerEnabled(false)
  protocol.handle('adrielmusic', createFiles({ phone, appDir, coverDir: join(data, 'capas') }))
  Menu.setApplicationMenu(null)

  const send = (name, value) => { if (window && !window.isDestroyed()) window.webContents.send(name, value) }
  phone.on('status', status => send('status', status))
  phone.on('library', library => { writeSafely(libraryFile, JSON.stringify({ library, etag: phone.etag })); send('library', library) })

  let playing = false
  const active = () => phone.setActive(playing || (!!window && window.isVisible() && !window.isMinimized() && window.isFocused()))

  // ---- Pedidos da tela ----------------------------------------------------------------------------
  const answer = (name, work) => ipcMain.handle(name, (event, ...args) => {
    if (!event.senderFrame?.url.startsWith(HOME)) throw new Error('Origem desconhecida')
    return work(...args)
  })
  answer('start', () => {
    phone.check()
    return { status: phone.status(), library: phone.library, clock: phone.info?.clock ?? 0, settings: store.get('settings', {}), queue: store.get('queue'), version: app.getVersion() }
  })
  answer('discover', () => phone.discover(found => send('found', found)))
  answer('look', address => phone.lookAt(String(address)))
  answer('pair', ({ address, port }, code) => phone.pair({ address: String(address), port: Number(port) }, String(code), os.hostname()))
  answer('forget', () => phone.forget())
  answer('check', () => phone.check())
  answer('api', (method, path, body, timeout) => method === 'GET' || method === 'POST' ? phone.api(method, String(path), body, timeout) : null)
  answer('send', (path, body) => phone.send(String(path), body))
  answer('save', (key, value) => { if (key === 'settings' || key === 'queue') store.set(key, value) })
  // O cartão de compartilhar: a pessoa escolhe onde guardar, e só o último salvo pode ser mostrado na pasta.
  let card = null
  answer('save-card', async (name, bytes, video) => {
    const extension = video ? 'mp4' : 'png'
    const clean = String(name).replace(/[<>:"/\\|?*\u0000-\u001f]/g, ' ').replace(/\s+/g, ' ').trim().slice(0, 80).replace(/[. ]+$/, '') || 'AdrielMusic'
    const { filePath } = await dialog.showSaveDialog(window, {
      defaultPath: join(app.getPath(video ? 'videos' : 'pictures'), `${clean}.${extension}`), filters: [{ name: video ? 'Vídeo MP4' : 'Imagem PNG', extensions: [extension] }],
    })
    if (!filePath) return 'cancelled'
    try { await writeFile(filePath, Buffer.from(bytes)) } catch { return 'failed' }
    card = filePath
    return 'saved'
  })
  answer('copy-card', bytes => clipboard.write([new ClipboardItem({ 'image/png': new Blob([bytes], { type: 'image/png' }) })]))
  answer('show-card', () => { if (card) shell.showItemInFolder(card) })
  answer('fullscreen', on => window.setFullScreen(!!on))
  answer('colors', ({ background, text, dark }) => {
    nativeTheme.themeSource = dark ? 'dark' : 'light'
    window.setBackgroundColor(background)
    if (process.platform !== 'darwin') window.setTitleBarOverlay({ color: '#00000000', symbolColor: text, height: 44 })
  })
  answer('playing', state => {
    playing = !!state.playing
    window.setTitle(state.title ? `${state.title} · ${state.artist}` : 'AdrielMusic')
    taskbar(state)
    active()
  })

  /** Voltar, tocar e avançar na miniatura da barra de tarefas. */
  function taskbar(state) {
    if (process.platform !== 'win32') return
    const icon = name => nativeImage.createFromPath(join(appDir, 'barra', `${name}.png`))
    const button = (name, tooltip, command) => ({ icon: icon(name), tooltip, click: () => send('command', command) })
    window.setThumbarButtons(state.title ? [button('previous', 'Anterior', 'previous'), state.playing ? button('pause', 'Pausar', 'toggle') : button('play', 'Tocar', 'toggle'), button('next', 'Próxima', 'next')] : [])
  }

  // ---- Janela -------------------------------------------------------------------------------------
  const bounds = store.get('window')
  const visible = bounds && screen.getAllDisplays().some(({ workArea: a }) => bounds.x < a.x + a.width - 100 && bounds.x + bounds.width > a.x + 100 && bounds.y >= a.y - 10 && bounds.y < a.y + a.height - 100)
  window = new BrowserWindow({
    width: 1280, height: 820, ...(visible ? { x: bounds.x, y: bounds.y, width: bounds.width, height: bounds.height } : {}),
    minWidth: 940, minHeight: 620, show: false, title: 'AdrielMusic', backgroundColor: '#07030F', icon: join(appDir, 'icone.png'),
    titleBarStyle: 'hidden', titleBarOverlay: { color: '#00000000', symbolColor: '#F6F1FF', height: 44 },
    webPreferences: { preload: join(root, 'main', 'preload.cjs'), sandbox: true, contextIsolation: true, nodeIntegration: false, backgroundThrottling: false, autoplayPolicy: 'no-user-gesture-required', spellcheck: false, devTools: !app.isPackaged },
  })
  if (visible && bounds.maximized) window.maximize()
  window.once('ready-to-show', () => window.show())
  for (const event of ['focus', 'blur', 'show', 'hide', 'minimize', 'restore']) window.on(event, active)
  window.on('close', () => store.set('window', { ...window.getNormalBounds(), maximized: window.isMaximized() }))
  window.on('page-title-updated', event => event.preventDefault())
  // As páginas das biografias, só nos acervos que o celular pesquisa.
  const ABOUT = /^https:\/\/((pt|en)\.wikipedia\.org|www\.deezer\.com|musicbrainz\.org|www\.theaudiodb\.com)\/[^\s\\]*$/
  window.webContents.setWindowOpenHandler(({ url }) => { if (url === 'https://lrclib.net/' || url.startsWith('https://www.youtube.com/results?search_query=') || ABOUT.test(url)) shell.openExternal(url); return { action: 'deny' } })
  window.webContents.on('will-navigate', event => event.preventDefault())
  window.webContents.session.setPermissionRequestHandler((_, __, allow) => allow(false))
  window.webContents.session.setPermissionCheckHandler(() => false)

  let leaving = false
  app.on('before-quit', event => {
    if (leaving) return
    leaving = true
    event.preventDefault()
    // Dá um instante para a tela mandar o que foi ouvido por último.
    setTimeout(() => { store.flush(); phone.close(); app.exit(0) }, 300)
  })
  await window.loadURL(HOME)
}
