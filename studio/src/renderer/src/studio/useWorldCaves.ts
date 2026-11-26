import { useEffect, useState } from 'react'
import type { Box3 } from 'three'
import type { BridgeClient } from '../bridge/BridgeClient'
import type { Share } from '../map/census'
import { CaveStream } from '../scene/caveStream'
import type { ViewportContent } from './SceneViewport'

export interface WorldCaves {
  content: ViewportContent | null
  /** How much of the drawn caves lies in each band of heights. */
  shares: Share[]
  /** What the server is doing while caves are on their way, or null once those in sight are in. */
  status: string | null
}

/**
 * The caves of the world around where the camera looks, starting at {@code focus}, carved anew when the pack changes;
 * a null focus shows none. A stream that is replaced frees its meshes.
 */
export function useWorldCaves(
  client: BridgeClient,
  focus: Box3 | null,
  floorY: number,
  topY: number,
  packRevision: number,
  tell: (message: string) => void
): WorldCaves {
  const [stream, setStream] = useState<CaveStream | null>(null)
  const [pending, setPending] = useState(0)
  const [shares, setShares] = useState<Share[]>([])

  useEffect(() => {
    if (focus === null) {
      return
    }
    const created = new CaveStream({
      fetchTile: (tile, signal) => client.caveTile(tile.tileX, tile.tileZ, tile.level, signal),
      bounds: focus,
      floorY,
      topY,
      onChange: (left, drawnShares) => {
        setPending(left)
        setShares(drawnShares)
      },
      onError: tell
    })
    setStream(created)
    return () => {
      created.dispose()
      setStream(null)
      setPending(0)
      setShares([])
    }
  }, [client, focus, floorY, topY, packRevision, tell])

  return {
    content: stream?.content ?? null,
    shares,
    status: pending > 0 ? 'Carving the caves in sight' : null
  }
}
