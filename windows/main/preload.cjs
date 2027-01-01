const { contextBridge, ipcRenderer } = require('electron')

const ASKS = ['start', 'discover', 'look', 'pair', 'forget', 'check', 'api', 'send', 'save', 'playing', 'colors', 'fullscreen', 'save-card', 'copy-card', 'show-card']
const EVENTS = ['status', 'library', 'found', 'command']

contextBridge.exposeInMainWorld('desktop', {
  ask: (name, ...args) => ASKS.includes(name) ? ipcRenderer.invoke(name, ...args) : Promise.reject(new Error(name)),
  on: (name, listener) => {
    if (!EVENTS.includes(name)) throw new Error(name)
    const wrapped = (_, value) => listener(value)
    ipcRenderer.on(name, wrapped)
    return () => ipcRenderer.removeListener(name, wrapped)
  },
})
