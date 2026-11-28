import { app, BrowserWindow, clipboard, ipcMain, nativeTheme, shell } from 'electron'
import { readFileSync } from 'node:fs'
import { mkdir, readdir, readFile, writeFile } from 'node:fs/promises'
import { homedir } from 'node:os'
import { dirname, join } from 'node:path'
import { DEFAULT_UI_SCALE, isUiScale, type AboutInfo, type BridgeConnection, type GraphicsInfo, type StoredShortcuts, type ThemeChoice, type UiScale } from '../shared/bridge'
import {
  dedicatedGpuDriver,
  runsOnDedicatedGpu,
  showEveryVulkanDriver,
  showOnlyVulkanDriver,
  withDedicatedGpuSwitches,
  withoutDedicatedGpuSwitches
} from './dedicatedGpu'

const CONNECTION_FOLDER = join(homedir(), '.iris', 'studio', 'bridges')
const SETTINGS_FILE = 'studio.json'
const SHORTCUTS_KEY = 'shortcuts'
const DEDICATED_GPU_KEY = 'dedicatedGpu'
const UI_SCALE_KEY = 'uiScale'
const SETTINGS_INDENT = 2
const LINK_PREFIX = 'iris-studio://'
const DARK_BACKGROUND = '#1e1f22'
const WINDOW_SIZE = { width: 1440, height: 880, minWidth: 820, minHeight: 520 }

let window: BrowserWindow | null = null
let pendingLink: string | null = findLink(process.argv)
const dedicatedGpu = dedicatedGpuDriver()

function findLink(argv: string[]): string | null {
  return argv.find((argument) => argument.startsWith(LINK_PREFIX)) ?? null
}

function isRunning(pid: unknown): boolean {
  if (typeof pid !== 'number') {
    return true
  }
  try {
    process.kill(pid, 0)
    return true
  } catch (error) {
    return (error as NodeJS.ErrnoException).code === 'EPERM'
  }
}

/** The bridges announced on this machine whose server still runs, newest first. */
async function listBridges(): Promise<BridgeConnection[]> {
  let files: string[]
  try {
    files = (await readdir(CONNECTION_FOLDER)).filter((name) => name.endsWith('.json'))
  } catch {
    return []
  }
  const bridges = await Promise.all(files.map(readConnection))
  return bridges
    .filter((bridge): bridge is BridgeConnection => bridge !== null)
    .sort((first, second) => (second.startedMillis ?? 0) - (first.startedMillis ?? 0))
}

async function readConnection(name: string): Promise<BridgeConnection | null> {
  try {
    const file = JSON.parse(await readFile(join(CONNECTION_FOLDER, name), 'utf8'))
    if (!isRunning(file.pid) || typeof file.port !== 'number' || typeof file.token !== 'string') {
      return null
    }
    return { world: String(file.world ?? ''), port: file.port, token: file.token, startedMillis: file.startedMillis }
  } catch {
    return null
  }
}

function settingsPath(): string {
  return join(app.getPath('userData'), SETTINGS_FILE)
}

async function readSettings(): Promise<Record<string, unknown>> {
  try {
    const settings: unknown = JSON.parse(await readFile(settingsPath(), 'utf8'))
    return typeof settings === 'object' && settings !== null && !Array.isArray(settings) ? (settings as Record<string, unknown>) : {}
  } catch {
    return {}
  }
}

async function saveSetting(key: string, value: unknown): Promise<void> {
  try {
    const settings = { ...(await readSettings()), [key]: value }
    await mkdir(dirname(settingsPath()), { recursive: true })
    await writeFile(settingsPath(), JSON.stringify(settings, null, SETTINGS_INDENT))
  } catch (failure) {
    console.error(`Could not save the studio setting ${key} to ${settingsPath()}`, failure)
  }
}

/** For settings needed before the app is ready or the window opens, when nothing can wait for a read. */
function readSettingsNow(): Record<string, unknown> {
  try {
    const settings: unknown = JSON.parse(readFileSync(settingsPath(), 'utf8'))
    return typeof settings === 'object' && settings !== null && !Array.isArray(settings) ? (settings as Record<string, unknown>) : {}
  } catch {
    return {}
  }
}

/** Read before the app is ready, as the GPU the studio draws on is chosen by how it was started. */
function choosesDedicatedGpu(): boolean {
  return readSettingsNow()[DEDICATED_GPU_KEY] === true
}

function savedUiScale(settings: Record<string, unknown>): UiScale {
  const scale = settings[UI_SCALE_KEY]
  return isUiScale(scale) ? scale : DEFAULT_UI_SCALE
}

function setUiScale(scale: unknown): void {
  if (!isUiScale(scale)) {
    return
  }
  window?.webContents.setZoomFactor(scale)
  void saveSetting(UI_SCALE_KEY, scale)
}

function aboutInfo(): AboutInfo {
  return { version: app.getVersion(), electron: process.versions.electron, chromium: process.versions.chrome }
}

/** An AppImage runs from a mount that goes away once this process exits, so the restart starts the AppImage file itself. */
function relaunchWith(args: string[]): void {
  app.relaunch({ execPath: process.env.APPIMAGE, args })
}

function restartOnGpu(dedicated: boolean): void {
  const args = process.argv.slice(1)
  if (dedicated && dedicatedGpu !== null) {
    showOnlyVulkanDriver(process.env, dedicatedGpu)
    relaunchWith(withDedicatedGpuSwitches(args))
  } else {
    showEveryVulkanDriver(process.env)
    relaunchWith(withoutDedicatedGpuSwitches(args))
  }
  app.exit(0)
}

async function useDedicatedGpu(dedicated: boolean): Promise<void> {
  await saveSetting(DEDICATED_GPU_KEY, dedicated)
  restartOnGpu(dedicated)
}

function graphicsInfo(): GraphicsInfo {
  return { canUseDedicatedGpu: dedicatedGpu !== null, usesDedicatedGpu: runsOnDedicatedGpu(process.argv) }
}

function createWindow(): void {
  window = new BrowserWindow({
    ...WINDOW_SIZE,
    title: 'Iris Studio',
    backgroundColor: DARK_BACKGROUND,
    autoHideMenuBar: true,
    show: false,
    webPreferences: {
      preload: join(import.meta.dirname, '../preload/index.cjs'),
      sandbox: true,
      contextIsolation: true,
      zoomFactor: savedUiScale(readSettingsNow())
    }
  })
  window.once('ready-to-show', () => window?.show())
  window.webContents.setWindowOpenHandler(({ url }) => {
    void shell.openExternal(url)
    return { action: 'deny' }
  })
  if (process.env.ELECTRON_RENDERER_URL) {
    void window.loadURL(process.env.ELECTRON_RENDERER_URL)
  } else {
    void window.loadFile(join(import.meta.dirname, '../renderer/index.html'))
  }
}

function deliverLink(link: string): void {
  if (window === null) {
    pendingLink = link
    return
  }
  window.webContents.send('studio:link', link)
  if (window.isMinimized()) {
    window.restore()
  }
  window.focus()
}

if (dedicatedGpu !== null && choosesDedicatedGpu() && !runsOnDedicatedGpu(process.argv)) {
  restartOnGpu(true)
} else if (!app.requestSingleInstanceLock()) {
  app.quit()
} else {
  app.setAsDefaultProtocolClient('iris-studio')
  app.on('second-instance', (_event, argv) => {
    const link = findLink(argv)
    if (link !== null) {
      deliverLink(link)
    } else {
      window?.focus()
    }
  })
  app.on('open-url', (event, url) => {
    event.preventDefault()
    deliverLink(url)
  })

  ipcMain.handle('studio:list-bridges', listBridges)
  ipcMain.handle('studio:initial-link', () => {
    const link = pendingLink
    pendingLink = null
    return link
  })
  ipcMain.on('studio:set-theme', (_event, theme: ThemeChoice) => {
    nativeTheme.themeSource = theme
  })
  ipcMain.handle('studio:load-shortcuts', async () => (await readSettings())[SHORTCUTS_KEY] ?? {})
  ipcMain.on('studio:save-shortcuts', (_event, shortcuts: StoredShortcuts) => void saveSetting(SHORTCUTS_KEY, shortcuts))
  ipcMain.handle('studio:graphics', graphicsInfo)
  ipcMain.on('studio:use-dedicated-gpu', (_event, dedicated: boolean) => void useDedicatedGpu(dedicated))
  ipcMain.handle('studio:ui-scale', async () => savedUiScale(await readSettings()))
  ipcMain.on('studio:set-ui-scale', (_event, scale: unknown) => setUiScale(scale))
  ipcMain.handle('studio:about', aboutInfo)
  ipcMain.on('studio:copy-text', (_event, text: string) => clipboard.writeText(text))

  void app.whenReady().then(createWindow)
  app.on('window-all-closed', () => app.quit())
}
