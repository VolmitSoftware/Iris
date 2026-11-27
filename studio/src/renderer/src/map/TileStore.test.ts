import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { BridgeError } from '../bridge/BridgeClient'
import { TileStore, type TileSource } from './TileStore'
import type { TileAddress } from './viewport'

const TILE: TileAddress = { tileX: 0, tileZ: 0, blocksPerPixel: 4 }
const BUSY = new BridgeError(503, 'This address has its maximum of 16 editor connections open.')

/** A store whose view wants {@link TILE} again on every change, as the map does when it redraws. */
function storeAnswering(answers: (() => Promise<string>)[]): { store: TileStore<string, string, never>; errors: string[]; asked: () => number } {
  let asked = 0
  const errors: string[] = []
  const source: TileSource<string, string, never> = {
    layerKey: (layer) => layer,
    fetch: () => answers[Math.min(asked++, answers.length - 1)](),
    bytesOf: (tile) => tile.length
  }
  const store: TileStore<string, string, never> = new TileStore(source, () => store.want([TILE], 'height'), (message) => errors.push(message))
  return { store, errors, asked: () => asked }
}

describe('tile store', () => {
  beforeEach(() => vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'performance'] }))
  afterEach(() => vi.useRealTimers())

  it('asks a busy server for the tile again after a pause, and draws it once it arrives', async () => {
    const { store, errors, asked } = storeAnswering([() => Promise.reject(BUSY), () => Promise.resolve('heights')])

    store.want([TILE], 'height')
    await vi.advanceTimersByTimeAsync(0)
    expect(store.has(TILE, 'height')).toBe(false)
    expect(asked()).toBe(1)

    await vi.advanceTimersByTimeAsync(2_000)
    expect(asked()).toBe(2)
    expect(store.get(TILE, 'height')).toBe('heights')
    expect(errors).toEqual([])
  })

  it('gives up on a tile the server refuses outright, and tells why', async () => {
    const { store, errors, asked } = storeAnswering([() => Promise.reject(new BridgeError(400, 'No such view'))])

    store.want([TILE], 'height')
    await vi.advanceTimersByTimeAsync(10_000)

    expect(asked()).toBe(1)
    expect(store.has(TILE, 'height')).toBe(false)
    expect(errors).toEqual(['No such view'])
  })
})
