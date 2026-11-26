import type { ColumnArea } from './terrainTiles'

/** The cells of a cave tile: x, y, z and band for each, as the bridge lists them, in a box from the origin to {@code size}. */
export interface CaveCells {
  blocks: Int32Array
  size: [number, number, number]
  /** Each band's colour as 0xRRGGBB, by the band index the cells name. */
  bandColors: number[]
}

/**
 * A tile's cave faces, ready for a buffer geometry: per vertex its corner in cells and its colour, each padded to four
 * values, since the GPU converts vertex data that is not four-byte aligned again on every frame.
 */
export interface CaveFaces {
  positions: Uint16Array
  colors: Uint8Array
  indices: Uint32Array
}

// Each side's light, as Minecraft shades a cube: the top brightest, the bottom darkest.
const AXIS_LIGHTS: readonly [number, number][] = [
  [0.6, 0.6],
  [1, 0.5],
  [0.8, 0.8]
]
const CORNERS_PER_QUAD = 4
const INDICES_PER_QUAD = 6
const INTS_PER_CELL = 4
export const VALUES_PER_VERTEX = 4

/**
 * The outside of a tile's carved cells: a face wherever a cell has no carved neighbour, leaving out the cells in
 * {@code holes} that finer tiles draw. Faces of one band side by side in one plane are one quad, which more than halves
 * what the GPU draws for caves.
 */
export function caveFaces(cells: CaveCells, holes: ColumnArea[]): CaveFaces {
  const grid = new CellGrid(cells, holes)
  const quads = new QuadList()
  for (let axis = 0; axis < 3; axis++) {
    for (const sign of [1, -1] as const) {
      addMergedFaces(grid, axis, sign, cells.bandColors, quads)
    }
  }
  return quads.faces()
}

/** Which band each spot of the tile holds, plus one, or nothing where no carved cell is drawn. */
class CellGrid {
  readonly size: [number, number, number]
  private readonly bands: Uint8Array

  constructor(cells: CaveCells, holes: ColumnArea[]) {
    this.size = cells.size
    this.bands = new Uint8Array(this.size[0] * this.size[1] * this.size[2])
    const { blocks } = cells
    for (let offset = 0; offset < blocks.length; offset += INTS_PER_CELL) {
      const [x, y, z] = [blocks[offset], blocks[offset + 1], blocks[offset + 2]]
      if (!isInHole(x, z, holes)) {
        this.bands[this.indexOf(x, y, z)] = blocks[offset + 3] + 1
      }
    }
  }

  bandAt(position: number[]): number {
    const [x, y, z] = position
    if (x < 0 || y < 0 || z < 0 || x >= this.size[0] || y >= this.size[1] || z >= this.size[2]) {
      return 0
    }
    return this.bands[this.indexOf(x, y, z)]
  }

  private indexOf(x: number, y: number, z: number): number {
    return (x * this.size[1] + y) * this.size[2] + z
  }
}

function isInHole(x: number, z: number, holes: ColumnArea[]): boolean {
  return holes.some((hole) => x >= hole.fromColumn && x < hole.toColumn && z >= hole.fromRow && z < hole.toRow)
}

// Slice by slice along the axis, the faces looking toward {@code sign} are laid out in a mask and merged greedily into
// the widest rectangles of one band.
function addMergedFaces(grid: CellGrid, axis: number, sign: 1 | -1, bandColors: number[], quads: QuadList): void {
  const across = (axis + 1) % 3
  const along = (axis + 2) % 3
  const [acrossSize, alongSize] = [grid.size[across], grid.size[along]]
  const mask = new Uint8Array(acrossSize * alongSize)
  const position = [0, 0, 0]
  const light = AXIS_LIGHTS[axis][sign === 1 ? 0 : 1]
  for (let slice = 0; slice < grid.size[axis]; slice++) {
    for (let i = 0; i < acrossSize; i++) {
      for (let j = 0; j < alongSize; j++) {
        position[axis] = slice
        position[across] = i
        position[along] = j
        const band = grid.bandAt(position)
        position[axis] = slice + sign
        mask[i * alongSize + j] = band !== 0 && grid.bandAt(position) === 0 ? band : 0
      }
    }
    const plane = sign === 1 ? slice + 1 : slice
    for (let i = 0; i < acrossSize; i++) {
      for (let j = 0; j < alongSize; ) {
        const band = mask[i * alongSize + j]
        if (band === 0) {
          j++
          continue
        }
        const width = runLength(mask, i * alongSize + j, alongSize - j, band)
        const height = rowsMatching(mask, i, j, width, acrossSize, alongSize, band)
        for (let row = i; row < i + height; row++) {
          mask.fill(0, row * alongSize + j, row * alongSize + j + width)
        }
        quads.add(axis, sign, plane, [i, i + height], [j, j + width], bandColors[band - 1], light)
        j += width
      }
    }
  }
}

function runLength(mask: Uint8Array, start: number, most: number, band: number): number {
  let length = 1
  while (length < most && mask[start + length] === band) {
    length++
  }
  return length
}

function rowsMatching(mask: Uint8Array, i: number, j: number, width: number, acrossSize: number, alongSize: number, band: number): number {
  let height = 1
  while (i + height < acrossSize) {
    const rowStart = (i + height) * alongSize + j
    for (let k = 0; k < width; k++) {
      if (mask[rowStart + k] !== band) {
        return height
      }
    }
    height++
  }
  return height
}

/** Quads gathered into growing arrays. */
class QuadList {
  private positions = new Uint16Array(4096 * CORNERS_PER_QUAD * VALUES_PER_VERTEX)
  private colors = new Uint8Array(4096 * CORNERS_PER_QUAD * VALUES_PER_VERTEX)
  private count = 0

  // The corners go around counter-clockwise seen from the side the face looks toward, so its front faces outward.
  add(axis: number, sign: 1 | -1, plane: number, acrossSpan: [number, number], alongSpan: [number, number], color: number, light: number): void {
    this.growFor(this.count + 1)
    const across = (axis + 1) % 3
    const along = (axis + 2) % 3
    const corners: [number, number][] = [
      [acrossSpan[0], alongSpan[0]],
      [acrossSpan[1], alongSpan[0]],
      [acrossSpan[1], alongSpan[1]],
      [acrossSpan[0], alongSpan[1]]
    ]
    if (sign === -1) {
      corners.reverse()
    }
    const rgb = [((color >> 16) & 0xff) * light, ((color >> 8) & 0xff) * light, (color & 0xff) * light]
    for (let corner = 0; corner < CORNERS_PER_QUAD; corner++) {
      const vertex = (this.count * CORNERS_PER_QUAD + corner) * VALUES_PER_VERTEX
      this.positions[vertex + axis] = plane
      this.positions[vertex + across] = corners[corner][0]
      this.positions[vertex + along] = corners[corner][1]
      this.colors.set(rgb, vertex)
    }
    this.count++
  }

  faces(): CaveFaces {
    const indices = new Uint32Array(this.count * INDICES_PER_QUAD)
    for (let quad = 0; quad < this.count; quad++) {
      const first = quad * CORNERS_PER_QUAD
      indices.set([first, first + 1, first + 2, first, first + 2, first + 3], quad * INDICES_PER_QUAD)
    }
    const vertexValues = this.count * CORNERS_PER_QUAD * VALUES_PER_VERTEX
    return { positions: this.positions.slice(0, vertexValues), colors: this.colors.slice(0, vertexValues), indices }
  }

  private growFor(quads: number): void {
    const needed = quads * CORNERS_PER_QUAD * VALUES_PER_VERTEX
    if (needed <= this.positions.length) {
      return
    }
    const positions = new Uint16Array(this.positions.length * 2)
    positions.set(this.positions)
    this.positions = positions
    const colors = new Uint8Array(this.colors.length * 2)
    colors.set(this.colors)
    this.colors = colors
  }
}
