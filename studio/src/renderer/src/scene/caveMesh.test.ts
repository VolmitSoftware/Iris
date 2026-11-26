import { describe, expect, it } from 'vitest'
import { caveFaces, faceOf, HOLE_BLOCK_VALUE, holeMaskOf, VALUES_PER_VERTEX, type CaveCells } from './caveMesh'

type Cell = [number, number, number, number]

const SIDES: readonly [number, 1 | -1][] = [0, 1, 2].flatMap((axis) => [[axis, 1], [axis, -1]] as [number, 1 | -1][])

/** Cells whose faces are drawn wherever no other listed cell is beside them, as the bridge marks them when all else is rock. */
function cellsOf(cells: Cell[], size: [number, number, number] = [4, 4, 4]): CaveCells {
  const listed = new Set(cells.map(([x, y, z]) => `${x},${y},${z}`))
  const drawnFaces = Uint8Array.from(cells, ([x, y, z]) =>
    SIDES.reduce((faces, [axis, sign]) => {
      const beside = [x, y, z]
      beside[axis] += sign
      return listed.has(beside.join(',')) ? faces : faces | (1 << faceOf(axis, sign))
    }, 0)
  )
  return { blocks: Int32Array.from(cells.flat()), drawnFaces, size, bandColors: [0xff0000, 0x0000ff] }
}

function quadCount(cells: CaveCells): number {
  return caveFaces(cells).indices.length / 6
}

describe('caveFaces', () => {
  it('draws the six sides of a lone cell', () => {
    expect(quadCount(cellsOf([[1, 1, 1, 0]]))).toBe(6)
  })

  it('merges the sides of a row of cells of one band into one quad each', () => {
    expect(quadCount(cellsOf([[0, 0, 0, 0], [1, 0, 0, 0], [2, 0, 0, 0]]))).toBe(6)
  })

  it('leaves out the faces the bridge does not mark, those against carved space', () => {
    const cells = cellsOf([[0, 0, 0, 0], [2, 0, 0, 0]])
    cells.drawnFaces[0] &= ~(1 << faceOf(0, 1))
    cells.drawnFaces[1] &= ~(1 << faceOf(0, -1))
    expect(quadCount(cells)).toBe(10)
  })

  it('keeps the faces of different bands apart', () => {
    expect(quadCount(cellsOf([[0, 0, 0, 0], [1, 0, 0, 1]]))).toBe(10)
  })

  it('splits faces at the edges of hole blocks, and marks each with its block', () => {
    const row = Array.from({ length: 16 }, (_, x): [number, number, number, number] => [x, 0, 0, 0])
    const { positions, indices } = caveFaces(cellsOf(row, [16, 1, 1]))
    expect(indices.length / 6).toBe(10)
    const blocks = new Set<number>()
    for (let vertex = 0; vertex < positions.length; vertex += VALUES_PER_VERTEX) {
      blocks.add(positions[vertex + HOLE_BLOCK_VALUE])
    }
    expect([...blocks].sort()).toEqual([0, 1])
  })

  it('faces each side outward', () => {
    const { positions, indices } = caveFaces(cellsOf([[1, 1, 1, 0]]))
    for (let first = 0; first < indices.length; first += 6) {
      const corner = (index: number): number[] => Array.from(positions.slice(indices[first + index] * VALUES_PER_VERTEX, indices[first + index] * VALUES_PER_VERTEX + 3))
      const [a, b, c] = [corner(0), corner(1), corner(2)]
      const ab = a.map((value, axis) => b[axis] - value)
      const ac = a.map((value, axis) => c[axis] - value)
      const normal = [ab[1] * ac[2] - ab[2] * ac[1], ab[2] * ac[0] - ab[0] * ac[2], ab[0] * ac[1] - ab[1] * ac[0]]
      const middle = [0, 1, 2].map((axis) => (a[axis] + c[axis]) / 2 - 1.5)
      expect(normal.reduce((sum, value, axis) => sum + value * middle[axis], 0)).toBeGreaterThan(0)
    }
  })

  it('puts the far side of a cell in its own hole block', () => {
    const { positions } = caveFaces(cellsOf([[7, 0, 0, 0]], [16, 1, 1]))
    for (let vertex = 0; vertex < positions.length; vertex += VALUES_PER_VERTEX) {
      expect(positions[vertex + HOLE_BLOCK_VALUE]).toBe(0)
    }
  })
})

describe('holeMaskOf', () => {
  it('sets the bits of the hole blocks a finer tile covers', () => {
    const mask = holeMaskOf([{ fromColumn: 64, fromRow: 0, toColumn: 128, toRow: 8 }])
    expect(mask[0]).toBe(0xff00)
    expect(Array.from(mask.slice(1))).toEqual([0, 0, 0, 0, 0, 0, 0])
  })
})
