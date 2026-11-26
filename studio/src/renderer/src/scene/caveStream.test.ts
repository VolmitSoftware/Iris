import { describe, expect, it } from 'vitest'
import { withoutColumns } from './caveStream'
import type { BlockScene } from './sceneDecoding'

function sceneOf(cells: [number, number, number][]): BlockScene {
  return { palette: ['minecraft:yellow_concrete'], blocks: Int32Array.from(cells.flatMap(([x, y, z]) => [x, y, z, 0])), min: [0, 0, 0], max: [128, 8, 128] }
}

describe('withoutColumns', () => {
  it('leaves out the cells under the columns finer tiles draw', () => {
    const scene = sceneOf([
      [0, 1, 0],
      [63, 2, 63],
      [64, 3, 0],
      [127, 4, 127]
    ])
    const kept = withoutColumns(scene, [{ fromColumn: 0, fromRow: 0, toColumn: 64, toRow: 64 }])
    expect(Array.from(kept.blocks)).toEqual([64, 3, 0, 0, 127, 4, 127, 0])
  })

  it('keeps the scene as it is without holes', () => {
    const scene = sceneOf([[5, 5, 5]])
    expect(withoutColumns(scene, [])).toBe(scene)
  })
})
