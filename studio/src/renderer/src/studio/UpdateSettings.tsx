import { useEffect, useState } from 'react'
import { RotateCcw } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Switch } from '@/components/ui/switch'
import {
  AUTOMATIC_CHECK_INTERVAL_HOURS,
  DEFAULT_UPDATE_REMOTE,
  UPDATE_CHANNELS,
  updateFeed,
  type UpdateChannel,
  type UpdateSettings,
  type UpdateStatus
} from '../../../shared/updates'
import { Choice, SettingGroup, SettingRow, SettingsPage } from './SettingsLayout'

const CHANNEL_LABELS: Record<UpdateChannel, string> = { stable: 'Stable', beta: 'Beta' }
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
            <SettingRow label="Update remote" detail="GitHub owner/repo, or an https:// release folder">
              <RemoteInput remote={settings.remote} onCommit={(remote) => change({ remote })} />
            </SettingRow>
            <SettingRow label="Channel" detail="Beta gets test builds first">
              <Choice value={settings.channel} options={UPDATE_CHANNELS} label={(channel) => CHANNEL_LABELS[channel]} onChange={(channel) => change({ channel })} />
            </SettingRow>
          </SettingGroup>
          <SettingGroup title="Automatic">
            <SettingRow label="Check for updates" detail={`On start and every ${AUTOMATIC_CHECK_INTERVAL_HOURS} hours`}>
              <Switch aria-label="Check for updates" checked={settings.checkAutomatically} onCheckedChange={(checkAutomatically) => change({ checkAutomatically })} />
            </SettingRow>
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

/** Edits the remote as text and saves it on Enter or leaving the field, once it names a feed. */
function RemoteInput({ remote, onCommit }: { remote: string; onCommit(remote: string): void }): React.JSX.Element {
  const [draft, setDraft] = useState(remote)
  useEffect(() => setDraft(remote), [remote])
  const valid = updateFeed(draft) !== null
  const commit = (): void => {
    if (valid && draft.trim() !== remote) {
      onCommit(draft.trim())
    }
  }
  return (
    <div className="flex w-64 items-center gap-1">
      <Input
        aria-label="Update remote"
        aria-invalid={!valid}
        spellCheck={false}
        value={draft}
        placeholder={DEFAULT_UPDATE_REMOTE}
        onChange={(event) => setDraft(event.target.value)}
        onBlur={commit}
        onKeyDown={(event) => event.key === 'Enter' && commit()}
      />
      {remote !== DEFAULT_UPDATE_REMOTE && (
        <Button variant="ghost" size="icon-sm" title="Use the default remote" aria-label="Use the default remote" onClick={() => onCommit(DEFAULT_UPDATE_REMOTE)}>
          <RotateCcw />
        </Button>
      )}
    </div>
  )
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
