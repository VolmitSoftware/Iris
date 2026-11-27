import { BufferAttribute, BufferGeometry } from 'three'
import { describe, expect, it } from 'vitest'
import { compacted } from './compactGeometry'
import { QuadBatch, type Vec3 } from './quadBatch'
import { packTerrainQuads, terrainQuadAt, TERRAIN_WORDS_PER_QUAD } from './terrainQuads'

const BLUE: Vec3 = [0.2, 0.4, 0.6]
const DARK: Vec3 = [0.1, 0.1, 0.2]

function normalOf([a, b, c]: number[][]): number[] {
  const ab = b.map((value, axis) => value - a[axis])
  const ac = c.map((value, axis) => value - a[axis])
  return [ab[1] * ac[2] - ab[2] * ac[1], ab[2] * ac[0] - ab[0] * ac[2], ab[0] * ac[1] - ab[1] * ac[0]]
}

function keyOf(corner: number[]): string {
  return corner.map((value) => value.toFixed(3)).join(',')
}

/** A top, a side sinking from dark to blue, and the side and bottom turned the other ways. */
function facesOfABlock(): BufferGeometry {
  const batch = new QuadBatch(true)
  batch.add([0, 1, 0], [0, 0, 1], [1, 0, 0], BLUE)
  batch.add([1, 0, 0], [0, 0, 1], [0, 1, 0], DARK, BLUE)
  batch.add([0, 0, 1], [0, 0, -1], [0, 1, 0], BLUE)
  batch.add([0, 0, 0], [1, 0, 0], [0, 0, 1], BLUE)
  return batch.geometry()
}

describe('packTerrainQuads', () => {
  it('keeps each face where it lay, turned the same way', () => {
    const geometry = facesOfABlock()
    const arrays = compacted(geometry, 1)
    const quads = packTerrainQuads(arrays)!
    expect(quads.length).toBe(4 * TERRAIN_WORDS_PER_QUAD)
    const { origin, scale } = arrays.placement
    const position = geometry.getAttribute('position')
    for (let quad = 0; quad < 4; quad++) {
      const placed = terrainQuadAt(quads, quad).corners.map((corner) => corner.map((value, axis) => origin[axis] + value * scale[axis]))
      const before = [0, 1, 2, 3].map((corner) => [position.getX(quad * 4 + corner), position.getY(quad * 4 + corner), position.getZ(quad * 4 + corner)])
      expect(new Set(placed.map(keyOf))).toEqual(new Set(before.map(keyOf)))
      const index = geometry.getIndex()!
      const firstTriangle = [0, 1, 2].map((corner) => before[index.getX(quad * 6 + corner) - quad * 4])
      const turned = normalOf(placed.slice(0, 3))
      const was = normalOf(firstTriangle)
      expect(turned.reduce((sum, value, axis) => sum + value * was[axis], 0)).toBeGreaterThan(0)
    }
  })

  it('colours a side from its bottom to its top', () => {
    const arrays = compacted(facesOfABlock(), 1)
    const quads = packTerrainQuads(arrays)!
    const { corners, colors } = terrainQuadAt(quads, 1)
    const blue = 0x336699
    for (let corner = 0; corner < 4; corner++) {
      const expected = corners[corner][1] > 0 ? blue : 0x1a1a33
      const difference = [16, 8, 0].map((shift) => Math.abs(((colors[corner] >> shift) & 0xff) - ((expected >> shift) & 0xff)))
      expect(Math.max(...difference)).toBeLessThanOrEqual(8)
    }
    expect(terrainQuadAt(quads, 0).colors).toEqual([blue, blue, blue, blue])
  })

  it('leaves faces that are not rectangles of the axes to meshes', () => {
    const geometry = new BufferGeometry()
    geometry.setAttribute('position', new BufferAttribute(new Float32Array([0, 0, 0, 1, 1, 0, 0, 1, 1, 1, 2, 1]), 3))
    geometry.setAttribute('color', new BufferAttribute(new Float32Array(12).fill(1), 3))
    geometry.setIndex([0, 1, 2, 2, 1, 3])
    expect(packTerrainQuads(compacted(geometry, 1))).toBeNull()
  })
})
