import { app, BrowserWindow, clipboard, ipcMain, nativeTheme, shell } from 'electron'
import { readFileSync } from 'node:fs'
import { mkdir, readdir, readFile, writeFile } from 'node:fs/promises'
import { homedir } from 'node:os'
import { dirname, join } from 'node:path'
import { DEFAULT_UI_SCALE, isUiScale, type AboutInfo, type GraphicsInfo, type LocalBridge, type StoredShortcuts, type ThemeChoice, type UiScale } from '../shared/bridge'
import { dedicatedGpuDriver, LINUX_VULKAN_SWITCHES, runsOnX11, showEveryVulkanDriver, showOnlyVulkanDriver, withX11 } from './dedicatedGpu'
import { PairedServerStore } from './remote/pairedServerStore'
import { RemoteStudio } from './remote/remoteStudio'
import { readUpdateSettings, type UpdateStatus } from '../shared/updates'
import { StudioUpdater } from './updates'

const CONNECTION_FOLDER = join(homedir(), '.iris', 'studio', 'bridges')
const SETTINGS_FILE = 'studio.json'
const PAIRED_SERVERS_FILE = 'paired-servers.json'
const SHORTCUTS_KEY = 'shortcuts'
const DEDICATED_GPU_KEY = 'dedicatedGpu'
const UI_SCALE_KEY = 'uiScale'
const UPDATES_KEY = 'updates'
const SETTINGS_INDENT = 2
const LINK_PREFIX = 'iris-studio://'
/** Where a server that starts the studio hands it the link, out of sight of other users, unlike the command line. */
const LINK_VARIABLE = 'IRIS_STUDIO_LINK'
const EXTERNAL_PROTOCOLS = ['https:', 'http:']
const DARK_BACKGROUND = '#1e1f22'
const WINDOW_SIZE = { width: 1440, height: 880, minWidth: 820, minHeight: 520 }

let window: BrowserWindow | null = null
let pendingLink: string | null = findLink(process.argv) ?? linkFrom(process.env[LINK_VARIABLE])
const dedicatedGpu = dedicatedGpuDriver()
const drawsOnDedicatedGpu = dedicatedGpu !== null && choosesDedicatedGpu()
const updater = new StudioUpdater((status: UpdateStatus) => window?.webContents.send('studio:update-status', status))

function findLink(argv: string[]): string | null {
  return argv.find((argument) => argument.startsWith(LINK_PREFIX)) ?? null
}

function linkFrom(value: unknown): string | null {
  return typeof value === 'string' && value.startsWith(LINK_PREFIX) ? value : null
}

/** The link a second start of the studio hands over, as {@link app.requestSingleInstanceLock} carries it. */
function handedLink(additionalData: unknown): string | null {
  return typeof additionalData === 'object' && additionalData !== null ? linkFrom((additionalData as { link?: unknown }).link) : null
}

function opensExternally(url: string): boolean {
  try {
    return EXTERNAL_PROTOCOLS.includes(new URL(url).protocol)
  } catch {
    return false
  }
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
async function listBridges(): Promise<LocalBridge[]> {
  let files: string[]
  try {
    files = (await readdir(CONNECTION_FOLDER)).filter((name) => name.endsWith('.json'))
  } catch {
    return []
  }
  const bridges = await Promise.all(files.map(readConnection))
  return bridges
    .filter((bridge): bridge is LocalBridge => bridge !== null)
    .sort((first, second) => (second.startedMillis ?? 0) - (first.startedMillis ?? 0))
}

async function readConnection(name: string): Promise<LocalBridge | null> {
  try {
    const file = JSON.parse(await readFile(join(CONNECTION_FOLDER, name), 'utf8'))
    if (!isRunning(file.pid) || typeof file.port !== 'number' || typeof file.token !== 'string') {
      return null
    }
    return { kind: 'local', world: String(file.world ?? ''), port: file.port, token: file.token, startedMillis: file.startedMillis }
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

// The GPU process takes the Vulkan drivers it may use from the environment it starts with, which the app passes on.
function showVulkanDriversFor(dedicated: boolean): void {
  if (dedicated && dedicatedGpu !== null) {
    showOnlyVulkanDriver(process.env, dedicatedGpu)
  } else {
    showEveryVulkanDriver(process.env)
  }
}

async function useDedicatedGpu(dedicated: boolean): Promise<void> {
  await saveSetting(DEDICATED_GPU_KEY, dedicated)
  showVulkanDriversFor(dedicated)
  // The restarted studio opens on the studio's own list, not the link it was started with.
  delete process.env[LINK_VARIABLE]
  relaunchWith(process.argv.slice(1))
  app.exit(0)
}

async function setUpdateSettings(settings: unknown): Promise<void> {
  const valid = readUpdateSettings(settings)
  await saveSetting(UPDATES_KEY, valid)
  updater.apply(valid)
}

function graphicsInfo(): GraphicsInfo {
  return { canUseDedicatedGpu: dedicatedGpu !== null, usesDedicatedGpu: drawsOnDedicatedGpu }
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
    if (opensExternally(url)) {
      void shell.openExternal(url)
    }
    return { action: 'deny' }
  })
  // The window only ever shows the studio: a file dropped on it, or a link followed in it, would replace the studio
  // with a page that still had the studio's host API.
  window.webContents.on('will-navigate', (event) => event.preventDefault())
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

const isLinux = process.platform === 'linux'
if (isLinux) {
  LINUX_VULKAN_SWITCHES.forEach(([name, value]) => app.commandLine.appendSwitch(name, value))
}
if (drawsOnDedicatedGpu) {
  showVulkanDriversFor(true)
}

if (isLinux && !runsOnX11(process.argv)) {
  relaunchWith(withX11(process.argv.slice(1)))
  app.exit(0)
} else if (!app.requestSingleInstanceLock({ link: pendingLink })) {
  app.quit()
} else {
  app.setAsDefaultProtocolClient('iris-studio')
  app.on('second-instance', (_event, argv, _workingDirectory, additionalData) => {
    const link = findLink(argv) ?? handedLink(additionalData)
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
  new RemoteStudio(new PairedServerStore(join(app.getPath('userData'), PAIRED_SERVERS_FILE)), () => window?.webContents ?? null).register(ipcMain)
  ipcMain.handle('studio:update-settings', async () => readUpdateSettings((await readSettings())[UPDATES_KEY]))
  ipcMain.on('studio:set-update-settings', (_event, settings: unknown) => void setUpdateSettings(settings))
  ipcMain.handle('studio:current-update-status', () => updater.currentStatus())
  ipcMain.on('studio:check-for-updates', () => updater.check())
  ipcMain.on('studio:download-update', () => updater.download())
  ipcMain.on('studio:install-update', () => void updater.install())

  void app.whenReady().then(() => {
    createWindow()
    updater.apply(readUpdateSettings(readSettingsNow()[UPDATES_KEY]))
  })
  app.on('window-all-closed', () => app.quit())
}
