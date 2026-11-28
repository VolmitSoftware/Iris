/** Where the studio looks for new versions: a GitHub repository's releases, or a folder of release files on a web server. */
export type UpdateFeed = { provider: 'github'; owner: string; repo: string } | { provider: 'generic'; url: string }

export type UpdateChannel = 'stable' | 'beta'

export const UPDATE_CHANNELS: readonly UpdateChannel[] = ['stable', 'beta']

export interface UpdateSettings {
  /** A GitHub owner/repo, or the URL of a folder holding the release files electron-builder writes. */
  remote: string
  channel: UpdateChannel
  checkAutomatically: boolean
  downloadAutomatically: boolean
  installOnQuit: boolean
}

export const DEFAULT_UPDATE_REMOTE = 'VolmitSoftware/Iris'

export const AUTOMATIC_CHECK_INTERVAL_HOURS = 6

export const DEFAULT_UPDATE_SETTINGS: UpdateSettings = {
  remote: DEFAULT_UPDATE_REMOTE,
  channel: 'stable',
  checkAutomatically: true,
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

/** The update settings a settings file holds, each one that is missing or malformed back at its default. */
export function readUpdateSettings(stored: unknown): UpdateSettings {
  const settings = typeof stored === 'object' && stored !== null ? (stored as Record<string, unknown>) : {}
  const defaults = DEFAULT_UPDATE_SETTINGS
  return {
    remote: typeof settings.remote === 'string' && updateFeed(settings.remote) !== null ? settings.remote.trim() : defaults.remote,
    channel: UPDATE_CHANNELS.includes(settings.channel as UpdateChannel) ? (settings.channel as UpdateChannel) : defaults.channel,
    checkAutomatically: booleanOr(settings.checkAutomatically, defaults.checkAutomatically),
    downloadAutomatically: booleanOr(settings.downloadAutomatically, defaults.downloadAutomatically),
    installOnQuit: booleanOr(settings.installOnQuit, defaults.installOnQuit)
  }
}

function booleanOr(value: unknown, fallback: boolean): boolean {
  return typeof value === 'boolean' ? value : fallback
}
