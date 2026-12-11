/** Where the studio looks for new versions: a GitHub repository's releases, or a folder of release files on a web server. */
export type UpdateFeed = { provider: 'github'; owner: string; repo: string } | { provider: 'generic'; url: string }

export type UpdateSource = 'official' | 'custom'

export const UPDATE_SOURCES: readonly UpdateSource[] = ['official', 'custom']

export type UpdateChannel = 'stable' | 'beta'

export const UPDATE_CHANNELS: readonly UpdateChannel[] = ['stable', 'beta']

export interface UpdateSettings {
  source: UpdateSource
  /** Kept while the official source is chosen, so switching back finds it again; empty until one is entered. */
  customRemote: string
  channel: UpdateChannel
  checkAutomatically: boolean
  /** How long a running studio waits between automatic checks; one of CHECK_INTERVALS_MINUTES. */
  checkIntervalMinutes: number
  downloadAutomatically: boolean
  installOnQuit: boolean
}

export const OFFICIAL_UPDATE_REMOTE = 'VolmitSoftware/Iris'

export const CHECK_INTERVALS_MINUTES: readonly number[] = [15, 60, 360, 1440]

export const DEFAULT_UPDATE_SETTINGS: UpdateSettings = {
  source: 'official',
  customRemote: '',
  channel: 'stable',
  checkAutomatically: true,
  checkIntervalMinutes: 360,
  downloadAutomatically: true,
  installOnQuit: true
}

/** What the updater is doing, as the settings show it. */
export type UpdateStatus =
  | { phase: 'idle' }
  | { phase: 'unsupported' }
  | { phase: 'checking' }
  | { phase: 'up-to-date'; checkedMillis: number }
  | { phase: 'available'; version: string }
  | { phase: 'downloading'; version: string; percent: number }
  | { phase: 'ready'; version: string }
  | { phase: 'failed'; message: string }

const GITHUB_REPOSITORY = /^([A-Za-z0-9-]+)\/([A-Za-z0-9._-]+?)(?:\.git)?\/?$/
const GITHUB_HOSTS = ['github.com', 'www.github.com']
const LOOPBACK_HOSTS = ['localhost', '127.0.0.1', '[::1]']

/**
 * The feed a remote names: owner/repo or a github.com repository URL reads that repository's releases; any other
 * https URL is a folder of release files. Plain http is only taken for this machine, since the feed decides what
 * the studio installs.
 */
export function updateFeed(remote: string): UpdateFeed | null {
  const text = remote.trim()
  const repository = GITHUB_REPOSITORY.exec(text)
  if (repository !== null) {
    return { provider: 'github', owner: repository[1], repo: repository[2] }
  }
  let url: URL
  try {
    url = new URL(text)
  } catch {
    return null
  }
  if (url.protocol === 'https:' && GITHUB_HOSTS.includes(url.hostname)) {
    return githubFeedOf(url)
  }
  const trusted = url.protocol === 'https:' || (url.protocol === 'http:' && LOOPBACK_HOSTS.includes(url.hostname))
  return trusted ? { provider: 'generic', url: url.href } : null
}

function githubFeedOf(url: URL): UpdateFeed | null {
  const repository = GITHUB_REPOSITORY.exec(url.pathname.slice(1))
  return repository === null ? null : { provider: 'github', owner: repository[1], repo: repository[2] }
}

/** The remote the updater reads: the official releases, or the custom remote when that is chosen. */
export function chosenRemote(settings: UpdateSettings): string {
  return settings.source === 'custom' ? settings.customRemote : OFFICIAL_UPDATE_REMOTE
}

/** The update settings a settings file holds, each one that is missing or malformed back at its default. */
export function readUpdateSettings(stored: unknown): UpdateSettings {
  const settings = typeof stored === 'object' && stored !== null ? (stored as Record<string, unknown>) : {}
  const defaults = DEFAULT_UPDATE_SETTINGS
  const customRemote = validRemote(settings.customRemote) ?? validRemote(settings.remote) ?? defaults.customRemote
  return {
    ...sourceOf(settings, customRemote),
    channel: UPDATE_CHANNELS.includes(settings.channel as UpdateChannel) ? (settings.channel as UpdateChannel) : defaults.channel,
    checkAutomatically: booleanOr(settings.checkAutomatically, defaults.checkAutomatically),
    checkIntervalMinutes: CHECK_INTERVALS_MINUTES.includes(settings.checkIntervalMinutes as number)
      ? (settings.checkIntervalMinutes as number)
      : defaults.checkIntervalMinutes,
    downloadAutomatically: booleanOr(settings.downloadAutomatically, defaults.downloadAutomatically),
    installOnQuit: booleanOr(settings.installOnQuit, defaults.installOnQuit)
  }
}

function validRemote(value: unknown): string | null {
  return typeof value === 'string' && updateFeed(value) !== null && value.trim() !== OFFICIAL_UPDATE_REMOTE ? value.trim() : null
}

/** Custom only with a remote to read; files saved before the choice existed held just a remote, custom when it differs. */
function sourceOf(settings: Record<string, unknown>, customRemote: string): Pick<UpdateSettings, 'source' | 'customRemote'> {
  const stored = UPDATE_SOURCES.includes(settings.source as UpdateSource) ? (settings.source as UpdateSource) : null
  const wantsCustom = stored === 'custom' || (stored === null && validRemote(settings.remote) !== null)
  return { source: wantsCustom && customRemote !== '' ? 'custom' : 'official', customRemote }
}

function booleanOr(value: unknown, fallback: boolean): boolean {
  return typeof value === 'boolean' ? value : fallback
}
