import { useCallback, useEffect, useState } from 'react'
import { connectionKey, isPairingCode, parseStudioLink, type BridgeConnection } from '../../shared/bridge'
import { BridgeClient } from './bridge/BridgeClient'
import { protocolProblem } from './bridge/protocol'
import type { WorldInfo } from './bridge/types'
import { ConnectScreen } from './studio/ConnectScreen'
import { MapStudio } from './studio/MapStudio'
import { useTheme } from './studio/theme'
import { shortcutStore } from './studio/useBindings'

interface Session {
  client: BridgeClient
  world: WorldInfo
}

/** The session with the client's world, once the studio knows it speaks the server's protocol. */
async function openSession(client: BridgeClient): Promise<Session> {
  const world = await client.world()
  const problem = protocolProblem(world.protocol)
  if (problem !== null) {
    throw new Error(problem)
  }
  return { client, world }
}

/** The studio: a connect screen until a bridge answers, then the map of its world. */
export function App(): React.JSX.Element {
  const theme = useTheme()
  const [session, setSession] = useState<Session | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [connecting, setConnecting] = useState(false)
  const [pairings, setPairings] = useState(0)

  const connect = useCallback(async (connection: BridgeConnection) => {
    setConnecting(true)
    setError(null)
    const client = new BridgeClient(connection)
    try {
      setSession(await openSession(client))
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure))
    } finally {
      setConnecting(false)
    }
  }, [])

  const openPack = useCallback(async (client: BridgeClient, packKey: string) => {
    setSession(await openSession(new BridgeClient(await client.openPack(packKey))))
  }, [])

  /** Pairs with the code's server, then opens its world when it has only one. */
  const pair = useCallback(
    async (code: string) => {
      setConnecting(true)
      setError(null)
      const paired = await window.studio.pairServer(code)
      if (!paired.ok) {
        setError(paired.error)
        setConnecting(false)
        return
      }
      setPairings((count) => count + 1)
      const worlds = await window.studio.remoteWorlds(paired.value.id)
      setConnecting(false)
      if (worlds.ok && worlds.value.length === 1) {
        void connect({ kind: 'remote', serverId: paired.value.id, world: worlds.value[0] })
      }
    },
    [connect]
  )

  const connectLink = useCallback(
    (link: string) => {
      if (isPairingCode(link)) {
        void pair(link)
        return
      }
      const connection = parseStudioLink(link)
      if (connection === null) {
        setError('That is not a studio link or pairing code')
        return
      }
      void connect(connection)
    },
    [connect, pair]
  )

  useEffect(() => {
    void shortcutStore.load()
  }, [])

  useEffect(() => {
    void window.studio.initialLink().then((link) => link !== null && connectLink(link))
    return window.studio.onLink(connectLink)
  }, [connectLink])

  if (session === null) {
    return <ConnectScreen connecting={connecting} error={error} pairings={pairings} onConnect={connect} onLink={connectLink} theme={theme} />
  }
  return (
    <MapStudio
      key={connectionKey(session.client.connection)}
      client={session.client}
      world={session.world}
      theme={theme}
      onOpenPack={(packKey) => openPack(session.client, packKey)}
      onDisconnect={() => setSession(null)}
    />
  )
}
