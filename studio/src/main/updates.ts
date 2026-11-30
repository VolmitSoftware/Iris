import { app } from 'electron'
import updaterModule, { type ProgressInfo, type UpdateInfo } from 'electron-updater'
import { chosenRemote, updateFeed, type UpdateSettings, type UpdateStatus } from '../shared/updates'

const { autoUpdater } = updaterModule

const MILLIS_PER_MINUTE = 60 * 1000
const STABLE_CHANNEL = 'latest'
const BETA_CHANNEL = 'beta'
const MAX_FAILURE_LENGTH = 160
const NO_RELEASE_CODES = new Set([
  'ERR_UPDATER_LATEST_VERSION_NOT_FOUND',
  'ERR_UPDATER_CHANNEL_FILE_NOT_FOUND',
  'ERR_UPDATER_NO_PUBLISHED_VERSIONS',
  'ERR_UPDATER_RELEASE_NOT_FOUND'
])
const NO_BUILD_CODE = 'ERR_UPDATER_ASSET_NOT_FOUND'
const UNREACHABLE = /ENOTFOUND|ECONNREFUSED|ECONNRESET|ETIMEDOUT|ERR_NAME_NOT_RESOLVED|ERR_INTERNET_DISCONNECTED|ERR_CONNECTION_/
/** A downloaded update still lets checks run, so a newer release published meanwhile replaces it. */
const BUSY_PHASES: ReadonlySet<UpdateStatus['phase']> = new Set(['checking', 'downloading'])

/** Finds, downloads and installs new studio versions from the remote the update settings name. */
export class StudioUpdater {
  private status: UpdateStatus = { phase: 'idle' }
  private settings: UpdateSettings | null = null
  private automaticChecks: ReturnType<typeof setInterval> | null = null
  private installing = false

  constructor(private readonly onStatus: (status: UpdateStatus) => void) {
    autoUpdater.on('checking-for-update', () => this.publish({ phase: 'checking' }))
    autoUpdater.on('update-not-available', () => this.publish({ phase: 'up-to-date', checkedMillis: Date.now() }))
    autoUpdater.on('update-available', (info: UpdateInfo) => this.publishFound(info))
    autoUpdater.on('download-progress', (progress: ProgressInfo) => this.publishProgress(progress))
    autoUpdater.on('update-downloaded', (info: UpdateInfo) => this.publish({ phase: 'ready', version: info.version }))
    autoUpdater.on('error', (error: Error) => this.publish({ phase: 'failed', message: describeFailure(error) }))
  }

  currentStatus(): UpdateStatus {
    return this.status
  }

  /** Points the updater at the settings' remote and channel; a new remote, or automatic checks just turned on, checks at once. */
  apply(settings: UpdateSettings): void {
    const previous = this.settings
    this.settings = settings
    autoUpdater.autoDownload = settings.downloadAutomatically
    autoUpdater.autoInstallOnAppQuit = settings.installOnQuit
    this.stopAutomaticChecks()
    if (!autoUpdater.isUpdaterActive()) {
      this.publish({ phase: 'unsupported' })
      return
    }
    const feedChanged = previous === null || chosenRemote(previous) !== chosenRemote(settings) || previous.channel !== settings.channel
    if (feedChanged) {
      this.followFeed(settings)
    }
    if (settings.checkAutomatically) {
      this.startAutomaticChecks(settings.checkIntervalMinutes, feedChanged || !previous?.checkAutomatically)
    }
  }

  check(): void {
    if (this.status.phase === 'unsupported' || BUSY_PHASES.has(this.status.phase)) {
      return
    }
    autoUpdater.checkForUpdates().catch(() => undefined)
  }

  download(): void {
    if (this.status.phase !== 'available') {
      return
    }
    this.publish({ phase: 'downloading', version: this.status.version, percent: 0 })
    autoUpdater.downloadUpdate().catch(() => undefined)
  }

  /**
   * Restarts into the newest release: the remote is checked first, as the downloaded update may be older than one
   * published since, and a newer one is downloaded before the restart. Without the remote it installs what it has.
   */
  async install(): Promise<void> {
    if (this.status.phase !== 'ready' || this.installing) {
      return
    }
    this.installing = true
    await this.downloadNewest()
    this.installing = false
    if (this.status.phase !== 'ready') {
      return
    }
    // Lets go of the single-instance lock first, or the updated studio could start while this one still holds it and quit.
    app.releaseSingleInstanceLock()
    autoUpdater.quitAndInstall(true, true)
  }

  /** A release the remote has, downloaded unless it already is; the downloaded one stays when the remote can't be read. */
  private async downloadNewest(): Promise<void> {
    const pending = this.status
    const found = await autoUpdater.checkForUpdates().catch(() => null)
    if (found === null || !found.isUpdateAvailable) {
      this.publish(pending)
      return
    }
    if (found.downloadPromise === undefined || found.downloadPromise === null) {
      this.publish({ phase: 'downloading', version: found.updateInfo.version, percent: 0 })
    }
    await (found.downloadPromise ?? autoUpdater.downloadUpdate()).catch(() => undefined)
  }

  private followFeed(settings: UpdateSettings): void {
    const feed = updateFeed(chosenRemote(settings))
    if (feed === null) {
      this.publish({ phase: 'failed', message: 'The update remote is not valid' })
      return
    }
    autoUpdater.setFeedURL(feed)
    autoUpdater.channel = settings.channel === 'beta' ? BETA_CHANNEL : STABLE_CHANNEL
    autoUpdater.allowPrerelease = settings.channel === 'beta'
    autoUpdater.allowDowngrade = false
    if (this.status.phase !== 'ready') {
      this.publish({ phase: 'idle' })
    }
  }

  private startAutomaticChecks(intervalMinutes: number, checkNow: boolean): void {
    if (checkNow) {
      this.check()
    }
    this.automaticChecks = setInterval(() => this.check(), intervalMinutes * MILLIS_PER_MINUTE)
  }

  private stopAutomaticChecks(): void {
    if (this.automaticChecks !== null) {
      clearInterval(this.automaticChecks)
      this.automaticChecks = null
    }
  }

  private publishFound(info: UpdateInfo): void {
    this.publish(autoUpdater.autoDownload ? { phase: 'downloading', version: info.version, percent: 0 } : { phase: 'available', version: info.version })
  }

  private publishProgress(progress: ProgressInfo): void {
    if (this.status.phase === 'downloading') {
      this.publish({ ...this.status, percent: Math.floor(progress.percent) })
    }
  }

  private publish(status: UpdateStatus): void {
    this.status = status
    this.onStatus(status)
  }
}

/** One short line for the settings; the updater logs the whole error to the console. */
function describeFailure(error: Error): string {
  const code = (error as { code?: unknown }).code
  if (typeof code === 'string' && NO_RELEASE_CODES.has(code)) {
    return 'No studio release at this remote'
  }
  if (code === NO_BUILD_CODE) {
    return 'The latest release has no build for this system'
  }
  if (UNREACHABLE.test(error.message)) {
    return 'Could not reach the update remote'
  }
  const firstLine = error.message.split('\n')[0]
  return firstLine.length > MAX_FAILURE_LENGTH ? firstLine.slice(0, MAX_FAILURE_LENGTH - 1) + '…' : firstLine
}
