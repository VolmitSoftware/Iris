import type { QuadFormat } from './quadLayer'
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
  /** Each band's place in the colours the caves are drawn in ({@link caveQuadFormat}), by the band index the cells name. */
  bands: number[]
}

// Each side's light by face (faceOf), as Minecraft shades a cube: the top brightest, the bottom darkest.
const FACE_LIGHTS = [0.6, 0.6, 1, 0.5, 0.8, 0.8]
const INTS_PER_CELL = 4

/** Words a cave quad is packed in: its corner, side and band, then its size. */
export const CAVE_WORDS_PER_QUAD = 2
const X_SHIFT = 0
const Z_SHIFT = 8
const Y_SHIFT = 16
const FACE_SHIFT = 26
const BAND_SHIFT = 29
const ACROSS_SHIFT = 0
const ALONG_SHIFT = 10
const HORIZONTAL_MASK = 0xff
const VERTICAL_MASK = 0x3ff
const FACE_MASK = 0x7

/**
 * The outside of a tile's carved cells: the faces the bridge marks, those against rock and on the tile's sides, and never
 * one against carved space it left out because no rock is near. Faces of one band side by side
 * in one plane are one quad, which more than halves what the GPU draws for caves; a quad never spans two hole blocks,
 * so finer tiles can hide the blocks they draw without the faces being built again.
 */
export function caveFaces(cells: CaveCells): Uint32Array {
  const grid = new CellGrid(cells)
  const quads = new QuadList()
  for (let axis = 0; axis < 3; axis++) {
    for (const sign of [1, -1] as const) {
      addMergedFaces(grid, axis, sign, cells.bands, quads)
    }
  }
  return quads.words()
}

/**
 * How a quad layer reads cave quads ({@link caveFaces}): each face lit by its side, in the colour of its band among
 * {@code bandColors}, and in the hole block of the cell it is a side of.
 */
export function caveQuadFormat(bandColors: readonly number[]): QuadFormat {
  const colors = bandColors.map((color) => `vec3(${[16, 8, 0].map((shift) => (((color >> shift) & 0xff) / 255).toFixed(4)).join(', ')})`)
  return {
    wordsPerQuad: CAVE_WORDS_PER_QUAD,
    readQuad: `
const vec3 BAND_COLORS[${colors.length}] = vec3[${colors.length}](${colors.join(', ')});
const float FACE_LIGHTS[6] = float[6](${FACE_LIGHTS.map((light) => light.toFixed(2)).join(', ')});
vec3 unitAlong(int axis) {
  return axis == 0 ? vec3(1.0, 0.0, 0.0) : axis == 1 ? vec3(0.0, 1.0, 0.0) : vec3(0.0, 0.0, 1.0);
}
Quad readQuad(uvec4 words, int corner) {
  Quad quad;
  int face = int((words.x >> ${FACE_SHIFT}u) & ${FACE_MASK}u);
  int axis = face >> 1;
  bool positive = (face & 1) == 0;
  ivec3 low = ivec3(words.x >> ${X_SHIFT}u & ${HORIZONTAL_MASK}u, words.x >> ${Y_SHIFT}u & ${VERTICAL_MASK}u, words.x >> ${Z_SHIFT}u & ${HORIZONTAL_MASK}u);
  vec3 along = unitAlong((axis + 2) % 3) * float(words.y >> ${ALONG_SHIFT}u & ${VERTICAL_MASK}u);
  quad.origin = vec3(low) + (positive ? vec3(0.0) : along);
  quad.edgeU = unitAlong((axis + 1) % 3) * float(words.y >> ${ACROSS_SHIFT}u & ${VERTICAL_MASK}u);
  quad.edgeV = positive ? along : -along;
  quad.color = BAND_COLORS[int(words.x >> ${BAND_SHIFT}u)] * FACE_LIGHTS[face];
  int cellX = low.x - (axis == 0 && positive ? 1 : 0);
  int cellZ = low.z - (axis == 2 && positive ? 1 : 0);
  quad.holeBlock = (cellZ / ${HOLE_BLOCK_CELLS}) * ${HOLE_BLOCKS_ACROSS} + cellX / ${HOLE_BLOCK_CELLS};
  return quad;
}
`
  }
}

/** A cave quad's corners in cells, in the order it is drawn, and the hole block it lies in, read as the GPU reads it. */
export function caveQuadAt(quads: Uint32Array, index: number): { corners: number[][]; holeBlock: number; band: number } {
  const low = quads[index * CAVE_WORDS_PER_QUAD]
  const high = quads[index * CAVE_WORDS_PER_QUAD + 1]
  const face = (low >>> FACE_SHIFT) & FACE_MASK
  const axis = face >> 1
  const positive = (face & 1) === 0
  const corner = [(low >>> X_SHIFT) & HORIZONTAL_MASK, (low >>> Y_SHIFT) & VERTICAL_MASK, (low >>> Z_SHIFT) & HORIZONTAL_MASK]
  const across = [0, 0, 0]
  const along = [0, 0, 0]
  across[(axis + 1) % 3] = (high >>> ACROSS_SHIFT) & VERTICAL_MASK
  along[(axis + 2) % 3] = (high >>> ALONG_SHIFT) & VERTICAL_MASK
  const origin = positive ? corner : corner.map((value, at) => value + along[at])
  const edgeV = positive ? along : along.map((value) => -value)
  const corners = [origin, origin.map((value, at) => value + across[at]), origin.map((value, at) => value + across[at] + edgeV[at]), origin.map((value, at) => value + edgeV[at])]
  const cellX = corner[0] - (axis === 0 && positive ? 1 : 0)
  const cellZ = corner[2] - (axis === 2 && positive ? 1 : 0)
  return { corners, holeBlock: holeBlockOf(cellX, cellZ), band: low >>> BAND_SHIFT }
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
function addMergedFaces(grid: CellGrid, axis: number, sign: 1 | -1, bands: number[], quads: QuadList): void {
  const across = (axis + 1) % 3
  const along = (axis + 2) % 3
  const [acrossSize, alongSize] = [grid.size[across], grid.size[along]]
  const mask = new Uint8Array(acrossSize * alongSize)
  const position = [0, 0, 0]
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
        const corner = [0, 0, 0]
        corner[axis] = plane
        corner[across] = i
        corner[along] = j
        quads.add(corner, face, height, width, bands[band - 1])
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

/** Quads packed into a growing array of words. */
class QuadList {
  private packed = new Uint32Array(4096 * CAVE_WORDS_PER_QUAD)
  private count = 0

  // A face lies at its lowest corner and runs {@code across} and {@code along} the two axes after its own.
  add(corner: number[], face: number, across: number, along: number, band: number): void {
    this.growFor(this.count + 1)
    const at = this.count * CAVE_WORDS_PER_QUAD
    this.packed[at] = (corner[0] << X_SHIFT) | (corner[2] << Z_SHIFT) | (corner[1] << Y_SHIFT) | (face << FACE_SHIFT) | (band << BAND_SHIFT)
    this.packed[at + 1] = (across << ACROSS_SHIFT) | (along << ALONG_SHIFT)
    this.count++
  }

  words(): Uint32Array {
    return this.packed.slice(0, this.count * CAVE_WORDS_PER_QUAD)
  }

  private growFor(quads: number): void {
    if (quads * CAVE_WORDS_PER_QUAD <= this.packed.length) {
      return
    }
    const packed = new Uint32Array(this.packed.length * 2)
    packed.set(this.packed)
    this.packed = packed
  }
}
