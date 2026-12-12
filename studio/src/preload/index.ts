import { contextBridge, ipcRenderer, type IpcRendererEvent } from 'electron'
import type { RemoteResult, StoredShortcuts, StudioHost, ThemeChoice, UiScale } from '../shared/bridge'
import type { UpdateSettings, UpdateStatus } from '../shared/updates'

const host: StudioHost = {
  listBridges: () => ipcRenderer.invoke('studio:list-bridges'),
  initialLink: () => ipcRenderer.invoke('studio:initial-link'),
  onLink: (listener) => {
    const forward = (_event: IpcRendererEvent, link: string): void => listener(link)
    ipcRenderer.on('studio:link', forward)
    return () => ipcRenderer.removeListener('studio:link', forward)
  },
  setTheme: (theme: ThemeChoice) => ipcRenderer.send('studio:set-theme', theme),
  copyText: (text: string) => ipcRenderer.send('studio:copy-text', text),
  loadShortcuts: () => ipcRenderer.invoke('studio:load-shortcuts'),
  saveShortcuts: (shortcuts: StoredShortcuts) => ipcRenderer.send('studio:save-shortcuts', shortcuts),
  graphics: () => ipcRenderer.invoke('studio:graphics'),
  useDedicatedGpu: (dedicated: boolean) => ipcRenderer.send('studio:use-dedicated-gpu', dedicated),
  uiScale: () => ipcRenderer.invoke('studio:ui-scale'),
  setUiScale: (scale: UiScale) => ipcRenderer.send('studio:set-ui-scale', scale),
  about: () => ipcRenderer.invoke('studio:about'),
  pairServer: (code) => ipcRenderer.invoke('studio:remote-pair', code),
  pairedServers: () => ipcRenderer.invoke('studio:remote-servers'),
  forgetServer: (serverId) => ipcRenderer.invoke('studio:remote-forget', serverId),
  remoteWorlds: (serverId) => ipcRenderer.invoke('studio:remote-worlds', serverId),
  remoteFetch: (serverId, world, endpoint, method, body, requestId) => ipcRenderer.invoke('studio:remote-fetch', serverId, world, endpoint, method, body, requestId),
  remoteCancel: (requestId) => ipcRenderer.send('studio:remote-cancel', requestId),
  remoteListen,
  updateSettings: () => ipcRenderer.invoke('studio:update-settings'),
  setUpdateSettings: (settings: UpdateSettings) => ipcRenderer.send('studio:set-update-settings', settings),
  updateStatus: () => ipcRenderer.invoke('studio:current-update-status'),
  onUpdateStatus: (listener) => {
    const forward = (_event: IpcRendererEvent, status: UpdateStatus): void => listener(status)
    ipcRenderer.on('studio:update-status', forward)
    return () => ipcRenderer.removeListener('studio:update-status', forward)
  },
  checkForUpdates: () => ipcRenderer.send('studio:check-for-updates'),
  downloadUpdate: () => ipcRenderer.send('studio:download-update'),
  installUpdate: () => ipcRenderer.send('studio:install-update')
}

interface EarlyEvent {
  streamId: number
  name: string
  data: unknown
}

/**
 * The main process sends a stream's first events as soon as the server accepts it, which can be before the page
 * learns the stream's id, so they wait here until it does.
 */
async function remoteListen(
  serverId: string,
  world: string,
  onEvent: (name: string, data: unknown) => void,
  onClosed: () => void
): Promise<RemoteResult<() => void>> {
  let streamId: number | null = null
  const early: EarlyEvent[] = []
  const closedEarly = new Set<number>()
  const forwardEvent = (_event: IpcRendererEvent, id: number, name: string, data: unknown): void => {
    if (streamId === null) {
      early.push({ streamId: id, name, data })
    } else if (id === streamId) {
      onEvent(name, data)
    }
  }
  const forwardClosed = (_event: IpcRendererEvent, id: number): void => {
    if (streamId === null) {
      closedEarly.add(id)
    } else if (id === streamId) {
      stopListening()
      onClosed()
    }
  }
  const stopListening = (): void => {
    ipcRenderer.removeListener('studio:remote-event', forwardEvent)
    ipcRenderer.removeListener('studio:remote-closed', forwardClosed)
  }
  ipcRenderer.on('studio:remote-event', forwardEvent)
  ipcRenderer.on('studio:remote-closed', forwardClosed)
  const opened: RemoteResult<number> = await ipcRenderer.invoke('studio:remote-listen', serverId, world)
  if (!opened.ok) {
    stopListening()
    return opened
  }
  const id = opened.value
  streamId = id
  early.filter((event) => event.streamId === id).forEach((event) => onEvent(event.name, event.data))
  if (closedEarly.has(id)) {
    stopListening()
    onClosed()
  }
  return {
    ok: true,
    value: () => {
      stopListening()
      ipcRenderer.send('studio:remote-unlisten', id)
    }
  }
}

contextBridge.exposeInMainWorld('studio', host)
