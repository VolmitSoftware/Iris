import type { UpdateSettings, UpdateStatus } from './updates'

/** A bridge a server on this machine opened, as its connection file or a studio link describes it. */
export interface LocalBridge {
  kind: 'local'
  world: string
  port: number
  token: string
  startedMillis?: number
}

/** A world on a server this app paired with, reached through the app's main process. */
export interface RemoteBridge {
  kind: 'remote'
  serverId: string
  world: string
}

export type BridgeConnection = LocalBridge | RemoteBridge

/** A server this app paired with; its id is the fingerprint of the key it proved. */
export interface PairedServer {
  id: string
  name: string
}

export type RemoteResult<T> = { ok: true; value: T } | { ok: false; error: string }

/** A world bridge's answer from a paired server: its status, content type and bytes. */
export interface RemoteAnswer {
  status: number
  type: string
  body: Uint8Array
}

/** Tells two connections apart, as React keys and lists need. */
export function connectionKey(connection: BridgeConnection): string {
  return connection.kind === 'local' ? `local:${connection.port}` : `remote:${connection.serverId}:${connection.world}`
}

/** The keys the user rebound, by shortcut id, each a list of key chords. */
export type StoredShortcuts = Record<string, string[]>

export type ThemeChoice = 'system' | 'light' | 'dark'

/** How large the studio draws its text and controls, as a zoom factor of the window. */
export const UI_SCALES = [0.9, 1, 1.1, 1.25] as const
export type UiScale = (typeof UI_SCALES)[number]
export const DEFAULT_UI_SCALE: UiScale = 1

export function isUiScale(value: unknown): value is UiScale {
  return UI_SCALES.includes(value as UiScale)
}

/** The studio's version and the runtime it is built on. */
export interface AboutInfo {
  version: string
  electron: string
  chromium: string
}

export interface GraphicsInfo {
  /** Whether this machine has an NVIDIA GPU the studio can be asked to draw on. */
  canUseDedicatedGpu: boolean
  usesDedicatedGpu: boolean
}

/** What the preload script hands the renderer. */
export interface StudioHost {
  listBridges(): Promise<LocalBridge[]>
  /** The studio link the app was started with, if any. */
  initialLink(): Promise<string | null>
  onLink(listener: (link: string) => void): () => void
  setTheme(theme: ThemeChoice): void
  copyText(text: string): void
  /** The rebound shortcuts from the studio settings, as the file holds them, for the caller to check. */
  loadShortcuts(): Promise<unknown>
  saveShortcuts(shortcuts: StoredShortcuts): void
  graphics(): Promise<GraphicsInfo>
  /** Saves the choice and restarts the studio, which only picks its GPU when it starts. */
  useDedicatedGpu(dedicated: boolean): void
  uiScale(): Promise<UiScale>
  /** Saves the scale and applies it to the window at once. */
  setUiScale(scale: UiScale): void
  about(): Promise<AboutInfo>
  /** Pairs with the server a code from {@code /iris studio pair} names. */
  pairServer(code: string): Promise<RemoteResult<PairedServer>>
  pairedServers(): Promise<PairedServer[]>
  forgetServer(serverId: string): Promise<void>
  remoteWorlds(serverId: string): Promise<RemoteResult<string[]>>
  /** {@code requestId} is the page's own number for the request, which {@link remoteCancel} ends it by. */
  remoteFetch(serverId: string, world: string, endpoint: string, method: 'GET' | 'POST', body: unknown, requestId: number): Promise<RemoteAnswer>
  remoteCancel(requestId: number): void
  /** Streams the world's events until the returned stop is called; {@code onClosed} runs when the server ends them. */
  remoteListen(serverId: string, world: string, onEvent: (name: string, data: unknown) => void, onClosed: () => void): Promise<RemoteResult<() => void>>
  updateSettings(): Promise<UpdateSettings>
  /** Saves the settings and points the updater at them, checking at once when the remote or channel changed. */
  setUpdateSettings(settings: UpdateSettings): void
  updateStatus(): Promise<UpdateStatus>
  onUpdateStatus(listener: (status: UpdateStatus) => void): () => void
  checkForUpdates(): void
  downloadUpdate(): void
  /** Quits, installs the downloaded update and starts the new version. */
  installUpdate(): void
}

const LINK_PROTOCOL = 'iris-studio:'

/** What {@code /iris studio pair} codes start with. */
export const PAIRING_CODE_PREFIX = 'IRIS1.'

export function isPairingCode(text: string): boolean {
  return text.trim().startsWith(PAIRING_CODE_PREFIX)
}

/** The bridge a link such as {@code iris-studio://127.0.0.1:44503/?token=...} names; null for anything else. */
export function parseStudioLink(text: string): BridgeConnection | null {
  let url: URL
  try {
    url = new URL(text.trim())
  } catch {
    return null
  }
  const port = Number(url.port)
  const token = url.searchParams.get('token')
  if (url.protocol !== LINK_PROTOCOL || !Number.isInteger(port) || port <= 0 || !token) {
    return null
  }
  return { kind: 'local', world: url.searchParams.get('world') ?? '', port, token }
}
