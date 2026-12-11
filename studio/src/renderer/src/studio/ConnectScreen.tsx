import { useEffect, useRef, useState } from 'react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import type { BridgeConnection, LocalBridge, PairedServer } from '../../../shared/bridge'
import { Glyph } from './Glyph'
import { SettingsDialog, useSettingsOpening } from './SettingsDialog'
import type { Theme } from './theme'
import { UpdateButton } from './UpdateSettings'

const BRIDGE_POLL_MILLIS = 2000
/** Paired servers are asked over the network, so less often than the files on this machine are read. */
const PAIRED_SERVER_POLL_MILLIS = 5000

interface ConnectScreenProps {
  connecting: boolean
  error: string | null
  /** Changes when a server was paired, so the list asks again at once. */
  pairings: number
  onConnect(connection: BridgeConnection): void
  onLink(link: string): void
  theme: Theme
}

/** A paired server's studio worlds, or why they could not be listed. */
interface ServerWorlds {
  server: PairedServer
  worlds: string[]
  error: string | null
}

/**
 * Lists the worlds servers on this machine and paired servers opened to the studio, and takes a pasted link or
 * pairing code for any other. A single world on this machine is opened right away, once. The settings open here
 * too, as a studio too old for the server can only be updated before it connects.
 */
export function ConnectScreen({ connecting, error, pairings, onConnect, onLink, theme }: ConnectScreenProps): React.JSX.Element {
  const bridges = useLocalBridges(onConnect)
  const [servers, forget] = usePairedServers(pairings)
  const settings = useSettingsOpening()
  const [link, setLink] = useState('')
  const nothingFound = bridges.length === 0 && servers.length === 0

  return (
    <div className="relative flex h-full items-center justify-center">
      <div className="absolute top-1.5 right-1.5 flex items-center gap-1">
        <UpdateButton onOpen={() => settings.show('updates')} />
        <Button variant="ghost" size="icon" title="Settings" aria-label="Settings" onClick={() => settings.show()}>
          <Glyph glyph="settings" large />
        </Button>
      </div>
      <SettingsDialog open={settings.open} openOn={settings.openOn} onOpenChange={settings.onOpenChange} views={[]} theme={theme} />
      <div className="w-[440px] rounded-lg bg-card p-6">
        <h1 className="text-[15px] font-semibold">Open a world</h1>
        <p className="mt-1 text-secondary-text">
          Run <code className="rounded bg-secondary px-1 font-mono text-[12px]">/iris studio map</code> in game or in the
          server console. For a server on another machine, paste the code from{' '}
          <code className="rounded bg-secondary px-1 font-mono text-[12px]">/iris studio pair</code>.
        </p>

        <div className="mt-4 flex flex-col gap-1">
          {nothingFound && (
            <div className="flex items-center gap-2 rounded-md px-3 py-2 text-muted-foreground">
              <Glyph glyph="refresh" className="animate-spin" /> Waiting for a server on this machine
            </div>
          )}
          {bridges.map((bridge) => (
            <WorldButton key={bridge.port} world={bridge.world} detail={`port ${bridge.port}`} disabled={connecting} onClick={() => onConnect(bridge)} />
          ))}
          {servers.map(({ server, worlds, error: unreachable }) => (
            <div key={server.id} className="flex flex-col gap-1">
              <div className="flex items-center gap-2 px-3 pt-2 text-[11px] text-muted-foreground">
                <span className="flex-1 truncate">{server.name}</span>
                <button className="hover:text-foreground" onClick={() => forget(server.id)}>
                  Forget
                </button>
              </div>
              {unreachable !== null && <div className="px-3 py-1 text-[12px] text-destructive">{unreachable}</div>}
              {unreachable === null && worlds.length === 0 && <div className="px-3 py-1 text-[12px] text-muted-foreground">No studio world open</div>}
              {worlds.map((world) => (
                <WorldButton
                  key={world}
                  world={world}
                  detail="remote"
                  disabled={connecting}
                  onClick={() => onConnect({ kind: 'remote', serverId: server.id, world })}
                />
              ))}
            </div>
          ))}
        </div>

        <form
          className="mt-4 flex gap-2"
          onSubmit={(event) => {
            event.preventDefault()
            onLink(link)
          }}
        >
          <Input value={link} onChange={(event) => setLink(event.target.value)} placeholder="Studio link or pairing code" className="h-8" />
          <Button type="submit" size="sm" disabled={connecting || link.trim() === ''}>
            {connecting ? <Glyph glyph="refresh" className="animate-spin" /> : 'Connect'}
          </Button>
        </form>
        {error !== null && <p className="mt-2 text-[12px] text-destructive">{error}</p>}
      </div>
    </div>
  )
}

function WorldButton({ world, detail, disabled, onClick }: { world: string; detail: string; disabled: boolean; onClick(): void }): React.JSX.Element {
  return (
    <button disabled={disabled} onClick={onClick} className="flex items-center gap-3 rounded-md px-3 py-2 text-left hover:bg-accent disabled:opacity-60">
      <Glyph glyph="web" />
      <span className="flex-1 truncate font-medium">{world}</span>
      <span className="text-[11px] text-muted-foreground">{detail}</span>
    </button>
  )
}

/** The bridges servers on this machine announced; opens the only one right away, once. */
function useLocalBridges(onConnect: (connection: BridgeConnection) => void): LocalBridge[] {
  const [bridges, setBridges] = useState<LocalBridge[]>([])
  const openedOnItsOwn = useRef(false)

  useEffect(() => {
    let active = true
    const refresh = (): void => {
      void window.studio.listBridges().then((found) => {
        if (!active) {
          return
        }
        setBridges(found)
        if (found.length === 1 && !openedOnItsOwn.current) {
          openedOnItsOwn.current = true
          onConnect(found[0])
        }
      })
    }
    refresh()
    const timer = window.setInterval(refresh, BRIDGE_POLL_MILLIS)
    return () => {
      active = false
      window.clearInterval(timer)
    }
  }, [onConnect])

  return bridges
}

function usePairedServers(pairings: number): [ServerWorlds[], (serverId: string) => void] {
  const [servers, setServers] = useState<ServerWorlds[]>([])
  const [forgotten, setForgotten] = useState(0)

  useEffect(() => {
    let active = true
    const refresh = async (): Promise<void> => {
      const paired = await window.studio.pairedServers()
      const listed = await Promise.all(paired.map(listWorlds))
      if (active) {
        setServers(listed)
      }
    }
    void refresh()
    const timer = window.setInterval(() => void refresh(), PAIRED_SERVER_POLL_MILLIS)
    return () => {
      active = false
      window.clearInterval(timer)
    }
  }, [pairings, forgotten])

  const forget = (serverId: string): void => {
    void window.studio.forgetServer(serverId).then(() => setForgotten((count) => count + 1))
  }
  return [servers, forget]
}

async function listWorlds(server: PairedServer): Promise<ServerWorlds> {
  const worlds = await window.studio.remoteWorlds(server.id)
  return worlds.ok ? { server, worlds: worlds.value, error: null } : { server, worlds: [], error: worlds.error }
}
