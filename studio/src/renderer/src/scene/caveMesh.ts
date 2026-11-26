import type { ColumnArea } from './terrainTiles'

/** A tile's columns are grouped in blocks this many wide, the smallest hole a finer tile cuts in a cave tile. */
export const HOLE_BLOCK_CELLS = 8
/** Hole blocks along one side of a tile. */
export const HOLE_BLOCKS_ACROSS = 16
/** The hole mask of a tile: one bit per hole block, set where finer tiles draw instead. */
export const HOLE_MASK_WORDS = (HOLE_BLOCKS_ACROSS * HOLE_BLOCKS_ACROSS) / 32

/** The cells of a cave tile: x, y, z and band for each, as the bridge lists them, in a box from the origin to {@code size}. */
export interface CaveCells {
  blocks: Int32Array
  /** Per cell the faces to draw, one bit per side as the bridge sends them (CaveScene). */
  drawnFaces: Uint8Array
  size: [number, number, number]
  /** Each band's colour as 0xRRGGBB, by the band index the cells name. */
  bandColors: number[]
}

/**
 * A tile's cave faces, ready for a buffer geometry: per vertex its corner in cells and the hole block its face lies in,
 * and its colour padded to four bytes, since the GPU converts vertex data that is not four-byte aligned on every frame.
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
/** Where in a vertex's four position values its hole block is. */
export const HOLE_BLOCK_VALUE = 3

/**
 * The outside of a tile's carved cells: the faces the bridge marks, those against rock and on the tile's sides, and never
 * one against carved space it left out because no rock is near. Faces of one band side by side
 * in one plane are one quad, which more than halves what the GPU draws for caves; a quad never spans two hole blocks,
 * so finer tiles can hide the blocks they draw without the faces being built again.
 */
export function caveFaces(cells: CaveCells): CaveFaces {
  const grid = new CellGrid(cells)
  const quads = new QuadList()
  for (let axis = 0; axis < 3; axis++) {
    for (const sign of [1, -1] as const) {
      addMergedFaces(grid, axis, sign, cells.bandColors, quads)
    }
  }
  return quads.faces()
}

/** Which band each spot of the tile holds, plus one, or nothing where no carved cell is drawn, and which faces it draws. */
class CellGrid {
  readonly size: [number, number, number]
  private readonly bands: Uint8Array
  private readonly drawnFaces: Uint8Array

  constructor(cells: CaveCells) {
    this.size = cells.size
    this.bands = new Uint8Array(this.size[0] * this.size[1] * this.size[2])
    this.drawnFaces = new Uint8Array(this.bands.length)
    const { blocks } = cells
    for (let offset = 0; offset < blocks.length; offset += INTS_PER_CELL) {
      const index = this.indexOf(blocks[offset], blocks[offset + 1], blocks[offset + 2])
      this.bands[index] = blocks[offset + 3] + 1
      this.drawnFaces[index] = cells.drawnFaces[offset / INTS_PER_CELL]
    }
  }

  /** The band plus one of the cell at {@code position} when it draws its face {@code face}, or else nothing. */
  bandFacing(position: number[], face: number): number {
    const index = this.indexOf(position[0], position[1], position[2])
    return (this.drawnFaces[index] >> face) & 1 ? this.bands[index] : 0
  }

  private indexOf(x: number, y: number, z: number): number {
    return (x * this.size[1] + y) * this.size[2] + z
  }
}

/** The mask that hides the hole blocks under {@code holes}. */
export function holeMaskOf(holes: ColumnArea[]): Uint32Array {
  const mask = new Uint32Array(HOLE_MASK_WORDS)
  for (const hole of holes) {
    for (let row = hole.fromRow; row < hole.toRow; row += HOLE_BLOCK_CELLS) {
      for (let column = hole.fromColumn; column < hole.toColumn; column += HOLE_BLOCK_CELLS) {
        const block = holeBlockOf(column, row)
        mask[block >> 5] |= 1 << (block & 31)
      }
    }
  }
  return mask
}

function holeBlockOf(x: number, z: number): number {
  return Math.floor(z / HOLE_BLOCK_CELLS) * HOLE_BLOCKS_ACROSS + Math.floor(x / HOLE_BLOCK_CELLS)
}

// A run of faces stops at the edge of a hole block along x and z; y has no hole blocks.
function blockEdgeAfter(axis: number, start: number): number {
  return axis === 1 ? Infinity : (Math.floor(start / HOLE_BLOCK_CELLS) + 1) * HOLE_BLOCK_CELLS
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
  const face = faceOf(axis, sign)
  for (let slice = 0; slice < grid.size[axis]; slice++) {
    for (let i = 0; i < acrossSize; i++) {
      for (let j = 0; j < alongSize; j++) {
        position[axis] = slice
        position[across] = i
        position[along] = j
        mask[i * alongSize + j] = grid.bandFacing(position, face)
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
        const width = runLength(mask, i * alongSize + j, Math.min(alongSize, blockEdgeAfter(along, j)) - j, band)
        const height = rowsMatching(mask, i, j, width, Math.min(acrossSize, blockEdgeAfter(across, i)), alongSize, band)
        for (let row = i; row < i + height; row++) {
          mask.fill(0, row * alongSize + j, row * alongSize + j + width)
        }
        quads.add(axis, sign, plane, [i, i + height], [j, j + width], bandColors[band - 1], light)
        j += width
      }
    }
  }
}

/** The bit of a cell's drawn faces for the side looking toward {@code sign} along {@code axis}. */
export function faceOf(axis: number, sign: 1 | -1): number {
  return axis * 2 + (sign === 1 ? 0 : 1)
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
    // A face on a cell's far side lies on the next cell's plane, but belongs to the hole block of its own cell.
    const start = [0, 0, 0]
    start[axis] = sign === 1 ? plane - 1 : plane
    start[across] = acrossSpan[0]
    start[along] = alongSpan[0]
    const block = holeBlockOf(start[0], start[2])
    for (let corner = 0; corner < CORNERS_PER_QUAD; corner++) {
      const vertex = (this.count * CORNERS_PER_QUAD + corner) * VALUES_PER_VERTEX
      this.positions[vertex + axis] = plane
      this.positions[vertex + across] = corners[corner][0]
      this.positions[vertex + along] = corners[corner][1]
      this.positions[vertex + HOLE_BLOCK_VALUE] = block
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
