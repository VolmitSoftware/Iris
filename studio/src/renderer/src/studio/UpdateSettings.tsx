import { useEffect, useState } from 'react'
import { CircleFadingArrowUp } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Switch } from '@/components/ui/switch'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { cn } from '@/lib/utils'
import {
  CHECK_INTERVALS_MINUTES,
  OFFICIAL_UPDATE_REMOTE,
  UPDATE_CHANNELS,
  UPDATE_SOURCES,
  updateFeed,
  type UpdateChannel,
  type UpdateSettings,
  type UpdateSource,
  type UpdateStatus
} from '../../../shared/updates'
import { Choice, SettingGroup, SettingRow, SettingsPage } from './SettingsLayout'

const CHANNEL_LABELS: Record<UpdateChannel, string> = { stable: 'Stable', beta: 'Beta' }
const SOURCE_LABELS: Record<UpdateSource, string> = { official: 'Official', custom: 'Custom' }
const INTERVAL_LABELS: Record<number, string> = { 15: '15 min', 60: '1 hour', 360: '6 hours', 1440: 'Daily' }
const CHECK_TIME_FORMAT: Intl.DateTimeFormatOptions = { hour: '2-digit', minute: '2-digit' }

/** Where the studio gets new versions from, and how much of updating it does on its own. */
export function UpdatesPage(): React.JSX.Element {
  const [settings, change] = useUpdateSettings()
  const status = useUpdateStatus()
  const version = useAppVersion()
  return (
    <SettingsPage title="Updates" description="How the studio gets new versions.">
      <SettingGroup>{status !== null && settings !== null && <StatusRow status={status} version={version} installsOnQuit={settings.installOnQuit} />}</SettingGroup>
      {settings !== null && (
        <>
          <SettingGroup title="Source">
            <UpdateSourceSetting settings={settings} onChange={change} />
            <SettingRow label="Channel" detail="Beta gets test builds first">
              <Choice value={settings.channel} options={UPDATE_CHANNELS} label={(channel) => CHANNEL_LABELS[channel]} onChange={(channel) => change({ channel })} />
            </SettingRow>
          </SettingGroup>
          <SettingGroup title="Automatic">
            <SettingRow label="Check for updates" detail="On start and while the studio runs">
              <Switch aria-label="Check for updates" checked={settings.checkAutomatically} onCheckedChange={(checkAutomatically) => change({ checkAutomatically })} />
            </SettingRow>
            {settings.checkAutomatically && (
              <SettingRow label="Check every">
                <Choice
                  value={settings.checkIntervalMinutes}
                  options={CHECK_INTERVALS_MINUTES}
                  label={(minutes) => INTERVAL_LABELS[minutes]}
                  onChange={(checkIntervalMinutes) => change({ checkIntervalMinutes })}
                />
              </SettingRow>
            )}
            <SettingRow label="Download updates" detail="In the background, once found">
              <Switch aria-label="Download updates" checked={settings.downloadAutomatically} onCheckedChange={(downloadAutomatically) => change({ downloadAutomatically })} />
            </SettingRow>
            <SettingRow label="Install on quit" detail="A downloaded update installs when the studio closes">
              <Switch aria-label="Install on quit" checked={settings.installOnQuit} onCheckedChange={(installOnQuit) => change({ installOnQuit })} />
            </SettingRow>
          </SettingGroup>
        </>
      )}
    </SettingsPage>
  )
}

interface StatusRowProps {
  status: UpdateStatus
  version: string
  installsOnQuit: boolean
}

function StatusRow({ status, version, installsOnQuit }: StatusRowProps): React.JSX.Element {
  const current = `Iris Studio ${version}`
  const checkNow = (
    <Button variant="outline" size="sm" disabled={status.phase === 'checking'} onClick={() => window.studio.checkForUpdates()}>
      Check now
    </Button>
  )
  switch (status.phase) {
    case 'unsupported':
      return (
        <SettingRow label={current} detail="Updates work in the installed app">
          {null}
        </SettingRow>
      )
    case 'idle':
      return <SettingRow label={current} detail="Not checked yet">{checkNow}</SettingRow>
    case 'checking':
      return <SettingRow label={current} detail="Checking…">{checkNow}</SettingRow>
    case 'up-to-date':
      return (
        <SettingRow label={current} detail={`Up to date · checked ${new Date(status.checkedMillis).toLocaleTimeString([], CHECK_TIME_FORMAT)}`}>
          {checkNow}
        </SettingRow>
      )
    case 'failed':
      return <SettingRow label={current} detail={<span className="text-destructive">{status.message}</span>}>{checkNow}</SettingRow>
    case 'available':
      return (
        <SettingRow label={`Version ${status.version} available`} detail={current}>
          <Button variant="outline" size="sm" onClick={() => window.studio.downloadUpdate()}>
            Download
          </Button>
        </SettingRow>
      )
    case 'downloading':
      return (
        <SettingRow label={`Downloading ${status.version}`} detail={<span className="tabular-nums">{status.percent}%</span>}>
          {null}
        </SettingRow>
      )
    case 'ready':
      return (
        <SettingRow label={`Version ${status.version} ready`} detail={installsOnQuit ? 'Installs when the studio closes' : current}>
          <Button size="sm" onClick={() => window.studio.installUpdate()}>
            Restart to update
          </Button>
        </SettingRow>
      )
  }
}

/**
 * Official or custom, with the custom remote's field shown only while custom is chosen. Choosing custom before a
 * remote was ever entered waits for one, so the updater never reads an empty remote.
 */
function UpdateSourceSetting({ settings, onChange }: { settings: UpdateSettings; onChange(change: Partial<UpdateSettings>): void }): React.JSX.Element {
  const [shown, setShown] = useState<UpdateSource>(settings.source)
  useEffect(() => setShown(settings.source), [settings.source])
  const choose = (source: UpdateSource): void => {
    setShown(source)
    if (source === 'official' || settings.customRemote !== '') {
      onChange({ source })
    }
  }
  const detail = shown === 'official' ? `Releases of ${OFFICIAL_UPDATE_REMOTE} on GitHub` : 'A remote you host, such as a fork or a test server'
  return (
    <>
      <SettingRow label="Update source" detail={detail}>
        <Choice value={shown} options={UPDATE_SOURCES} label={(source) => SOURCE_LABELS[source]} onChange={choose} />
      </SettingRow>
      {shown === 'custom' && <CustomRemoteField remote={settings.customRemote} onCommit={(customRemote) => onChange({ source: 'custom', customRemote })} />}
    </>
  )
}

/** The custom remote across the page's width, as addresses run long; saved on Enter or leaving the field, once valid. */
function CustomRemoteField({ remote, onCommit }: { remote: string; onCommit(remote: string): void }): React.JSX.Element {
  const [draft, setDraft] = useState(remote)
  const [checked, setChecked] = useState(false)
  useEffect(() => setDraft(remote), [remote])
  const text = draft.trim()
  const invalid = checked && text !== '' && updateFeed(text) === null
  const commit = (): void => {
    setChecked(true)
    if (updateFeed(text) !== null && text !== remote) {
      onCommit(text)
    }
  }
  return (
    <div className="flex flex-col gap-1 pb-2">
      <Input
        aria-label="Custom remote"
        aria-invalid={invalid}
        autoFocus={remote === ''}
        spellCheck={false}
        value={draft}
        placeholder="owner/repo or https://…"
        onChange={(event) => setDraft(event.target.value)}
        onBlur={commit}
        onKeyDown={(event) => event.key === 'Enter' && commit()}
      />
      <div className={invalid ? 'text-[12px] text-destructive' : 'text-[12px] text-muted-foreground'}>
        {invalid ? 'Use a GitHub owner/repo, or an https:// address' : 'A GitHub owner/repo, or an https:// folder of release files'}
      </div>
    </div>
  )
}

/** The top bar's sign that a new studio version is found, coming or waiting to install; it opens the updates page. */
export function UpdateButton({ onOpen }: { onOpen(): void }): React.JSX.Element | null {
  const status = useUpdateStatus()
  const hint = status === null ? null : updateHint(status)
  if (hint === null) {
    return null
  }
  return (
    <Tooltip>
      <TooltipTrigger asChild>
        <Button variant="ghost" size="icon-sm" className="size-[30px]" aria-label={hint} onClick={onOpen}>
          <CircleFadingArrowUp className={cn('size-5 text-primary', status?.phase === 'downloading' && 'motion-safe:animate-pulse')} />
        </Button>
      </TooltipTrigger>
      <TooltipContent>{hint}</TooltipContent>
    </Tooltip>
  )
}

function updateHint(status: UpdateStatus): string | null {
  switch (status.phase) {
    case 'available':
      return `Iris Studio ${status.version} available`
    case 'downloading':
      return `Downloading Iris Studio ${status.version} · ${status.percent}%`
    case 'ready':
      return `Iris Studio ${status.version} ready · restart to update`
    default:
      return null
  }
}

function useUpdateSettings(): [UpdateSettings | null, (change: Partial<UpdateSettings>) => void] {
  const [settings, setSettings] = useState<UpdateSettings | null>(null)
  useEffect(() => {
    void window.studio.updateSettings().then(setSettings)
  }, [])
  const change = (update: Partial<UpdateSettings>): void => {
    if (settings === null) {
      return
    }
    const next = { ...settings, ...update }
    setSettings(next)
    window.studio.setUpdateSettings(next)
  }
  return [settings, change]
}

function useUpdateStatus(): UpdateStatus | null {
  const [status, setStatus] = useState<UpdateStatus | null>(null)
  useEffect(() => {
    void window.studio.updateStatus().then(setStatus)
    return window.studio.onUpdateStatus(setStatus)
  }, [])
  return status
}

function useAppVersion(): string {
  const [version, setVersion] = useState('')
  useEffect(() => {
    void window.studio.about().then((about) => setVersion(about.version))
  }, [])
  return version
}
