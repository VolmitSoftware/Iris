import { Box3, Vector3 } from 'three'
import type { CompactArrays, CompactPlacement } from './compactGeometry'
import type { QuadFormat, QuadTile } from './quadLayer'

/** A part of a tile's ground packed as quads a quad layer draws ({@link TERRAIN_QUAD_FORMAT}), placed as its compact arrays were. */
export interface PackedTerrainPart {
  quads: Uint32Array
  placement: CompactPlacement
  /** The most steps any corner lies from the lowest one, along each axis. */
  extent: [number, number, number]
}

/**
 * Words a terrain quad is packed in: its lowest corner and side, its size along each axis, and its colours at the
 * bottom and the top, which differ on sides that sink under water.
 */
export const TERRAIN_WORDS_PER_QUAD = 4
const CORNERS_PER_QUAD = 4
const INDICES_PER_QUAD = 6
const COMPONENTS = 3
// Bits of each field: a tile is 2,048 steps across and a world at most 16,383 steps, of a sixteenth of a block, high.
const ACROSS_BITS = 12
const HEIGHT_BITS = 14
const ACROSS_MASK = (1 << ACROSS_BITS) - 1
const HEIGHT_MASK = (1 << HEIGHT_BITS) - 1
const FACE_SHIFT = 24
const ONE_COLOUR_BIT = 1 << 27
const TOP_SHIFT = 24
const RGB_MASK = 0xffffff

/**
 * The quads of a coloured geometry's compact arrays in four words each, a quarter of their corners, colours and
 * indices; or null when a face is not a rectangle in a plane of the axes, its colour changes other than upward, or the
 * tile is too large for the words, which only meshes draw.
 */
export function packTerrainQuads(arrays: CompactArrays): Uint32Array | null {
  const { position, color, index } = arrays
  if (color === null || index.length % INDICES_PER_QUAD !== 0 || !fitsTheWords(arrays.extent)) {
    return null
  }
  const quadCount = index.length / INDICES_PER_QUAD
  const words = new Uint32Array(quadCount * TERRAIN_WORDS_PER_QUAD)
  for (let quad = 0; quad < quadCount; quad++) {
    const packed = packedQuad(position, color, index, quad)
    if (packed === null) {
      return null
    }
    words.set(packed, quad * TERRAIN_WORDS_PER_QUAD)
  }
  return words
}

function fitsTheWords([x, y, z]: [number, number, number]): boolean {
  return x <= ACROSS_MASK && z <= ACROSS_MASK && y <= HEIGHT_MASK
}

/** Where a packed part's quads lie in the world, for the layer that draws them. */
export function quadTileOf(part: PackedTerrainPart): QuadTile {
  const { origin, scale } = part.placement
  const low = new Vector3(...origin)
  const high = new Vector3(...part.extent).multiply(new Vector3(...scale)).add(low)
  return { origin, scale, bounds: new Box3(low, high) }
}

// A face is four corners of its own, two of whose coordinates take both their lowest and highest values; its front is
// the side its first triangle turns counter-clockwise toward.
function packedQuad(position: Int16Array, color: Uint8Array, index: Uint32Array, quad: number): number[] | null {
  const firstCorner = quad * CORNERS_PER_QUAD
  for (let at = quad * INDICES_PER_QUAD; at < (quad + 1) * INDICES_PER_QUAD; at++) {
    if (index[at] < firstCorner || index[at] >= firstCorner + CORNERS_PER_QUAD) {
      return null
    }
  }
  const low = [Infinity, Infinity, Infinity]
  const high = [-Infinity, -Infinity, -Infinity]
  for (let corner = firstCorner; corner < firstCorner + CORNERS_PER_QUAD; corner++) {
    for (let axis = 0; axis < COMPONENTS; axis++) {
      low[axis] = Math.min(low[axis], position[corner * COMPONENTS + axis])
      high[axis] = Math.max(high[axis], position[corner * COMPONENTS + axis])
    }
  }
  const flatAxes = [0, 1, 2].filter((axis) => low[axis] === high[axis])
  if (flatAxes.length !== 1 || !isRectangle(position, firstCorner, low, high)) {
    return null
  }
  const axis = flatAxes[0]
  const facing = frontAlong(position, index, quad, axis)
  const colours = bottomAndTopColours(position, color, firstCorner, low[1])
  if (facing === 0 || colours === null) {
    return null
  }
  const [bottom, top] = colours
  const face = axis * 2 + (facing > 0 ? 0 : 1)
  const top565 = rgb565Of(top)
  return [
    low[0] | (low[2] << ACROSS_BITS) | (face << FACE_SHIFT) | (bottom === top ? ONE_COLOUR_BIT : 0),
    low[1] | ((high[1] - low[1]) << HEIGHT_BITS),
    (high[0] - low[0]) | ((high[2] - low[2]) << ACROSS_BITS) | ((top565 & 0xff) << TOP_SHIFT),
    bottom | ((top565 >> 8) << TOP_SHIFT)
  ].map((word) => word >>> 0)
}

// Corners at the bottom share one colour and those at the top another; a face lying flat has one colour throughout.
function bottomAndTopColours(position: Int16Array, color: Uint8Array, firstCorner: number, bottomY: number): [number, number] | null {
  const found: (number | null)[] = [null, null]
  for (let corner = firstCorner; corner < firstCorner + CORNERS_PER_QUAD; corner++) {
    const rgb = (color[corner * COMPONENTS] << 16) | (color[corner * COMPONENTS + 1] << 8) | color[corner * COMPONENTS + 2]
    const end = position[corner * COMPONENTS + 1] === bottomY ? 0 : 1
    if (found[end] !== null && found[end] !== rgb) {
      return null
    }
    found[end] = rgb
  }
  const bottom = found[0]!
  return [bottom, found[1] ?? bottom]
}

// The top colour takes 16 bits, red and blue in five and green in six; where it equals the bottom, the bottom's is used.
function rgb565Of(rgb: number): number {
  return (((rgb >> 19) & 0x1f) << 11) | (((rgb >> 10) & 0x3f) << 5) | ((rgb >> 3) & 0x1f)
}

function rgbOf565(packed: number): number {
  const red = (packed >> 11) & 0x1f
  const green = (packed >> 5) & 0x3f
  const blue = packed & 0x1f
  return (Math.round((red * 255) / 31) << 16) | (Math.round((green * 255) / 63) << 8) | Math.round((blue * 255) / 31)
}

function isRectangle(position: Int16Array, firstCorner: number, low: number[], high: number[]): boolean {
  const seen = new Set<string>()
  for (let corner = firstCorner; corner < firstCorner + CORNERS_PER_QUAD; corner++) {
    const at = position.subarray(corner * COMPONENTS, corner * COMPONENTS + COMPONENTS)
    if (!at.every((value, axis) => value === low[axis] || value === high[axis])) {
      return false
    }
    seen.add(at.join(','))
  }
  return seen.size === CORNERS_PER_QUAD
}

function frontAlong(position: Int16Array, index: Uint32Array, quad: number, axis: number): number {
  const [a, b, c] = [0, 1, 2].map((corner) => Array.from(position.subarray(index[quad * INDICES_PER_QUAD + corner] * COMPONENTS, index[quad * INDICES_PER_QUAD + corner] * COMPONENTS + COMPONENTS)))
  const ab = b.map((value, at) => value - a[at])
  const ac = c.map((value, at) => value - a[at])
  const normal = [ab[1] * ac[2] - ab[2] * ac[1], ab[2] * ac[0] - ab[0] * ac[2], ab[0] * ac[1] - ab[1] * ac[0]]
  return Math.sign(normal[axis])
}

/** A packed terrain quad's corners in steps, in the order it is drawn, and each corner's colour, read as the GPU reads it. */
export function terrainQuadAt(quads: Uint32Array, quad: number): { corners: number[][]; colors: number[] } {
  const [first, second, size, colours] = quads.subarray(quad * TERRAIN_WORDS_PER_QUAD, (quad + 1) * TERRAIN_WORDS_PER_QUAD)
  const face = (first >>> FACE_SHIFT) & 0x7
  const axis = face >> 1
  const positive = (face & 1) === 0
  const low = [first & ACROSS_MASK, second & HEIGHT_MASK, (first >>> ACROSS_BITS) & ACROSS_MASK]
  const extent = [size & ACROSS_MASK, (second >>> HEIGHT_BITS) & HEIGHT_MASK, (size >>> ACROSS_BITS) & ACROSS_MASK]
  const across = [0, 0, 0]
  const along = [0, 0, 0]
  across[(axis + 1) % 3] = extent[(axis + 1) % 3]
  along[(axis + 2) % 3] = extent[(axis + 2) % 3]
  const origin = positive ? low : low.map((value, at) => value + along[at])
  const edgeV = positive ? along : along.map((value) => -value)
  const corners = [origin, origin.map((value, at) => value + across[at]), origin.map((value, at) => value + across[at] + edgeV[at]), origin.map((value, at) => value + edgeV[at])]
  const bottom = colours & RGB_MASK
  const top = first & ONE_COLOUR_BIT ? bottom : rgbOf565(((colours >>> TOP_SHIFT) << 8) | (size >>> TOP_SHIFT))
  return { corners, colors: corners.map((corner) => (corner[1] > low[1] ? top : bottom)) }
}

/** How a quad layer reads terrain quads: each corner in its colour, which already holds its side's shade. */
export const TERRAIN_QUAD_FORMAT: QuadFormat = {
  wordsPerQuad: TERRAIN_WORDS_PER_QUAD,
  readQuad: `
fn unitAlong(axis: u32) -> vec3<f32> {
  return select(select(vec3<f32>(0.0, 0.0, 1.0), vec3<f32>(0.0, 1.0, 0.0), axis == 1u), vec3<f32>(1.0, 0.0, 0.0), axis == 0u);
}
fn rgbOf(packed: u32) -> vec3<f32> {
  return vec3<f32>(f32((packed >> 16u) & 255u), f32((packed >> 8u) & 255u), f32(packed & 255u)) / 255.0;
}
fn rgbOf565(packed: u32) -> vec3<f32> {
  return vec3<f32>(f32((packed >> 11u) & 31u) / 31.0, f32((packed >> 5u) & 63u) / 63.0, f32(packed & 31u) / 31.0);
}
fn readQuad(words: vec4<u32>, corner: u32) -> Quad {
  var quad: Quad;
  let face = (words.x >> ${FACE_SHIFT}u) & 7u;
  let axis = face >> 1u;
  let positive = (face & 1u) == 0u;
  let low = vec3<f32>(f32(words.x & ${ACROSS_MASK}u), f32(words.y & ${HEIGHT_MASK}u), f32((words.x >> ${ACROSS_BITS}u) & ${ACROSS_MASK}u));
  let extent = vec3<f32>(f32(words.z & ${ACROSS_MASK}u), f32((words.y >> ${HEIGHT_BITS}u) & ${HEIGHT_MASK}u), f32((words.z >> ${ACROSS_BITS}u) & ${ACROSS_MASK}u));
  let along = unitAlong((axis + 2u) % 3u) * extent;
  quad.origin = low + select(along, vec3<f32>(0.0), positive);
  quad.edgeU = unitAlong((axis + 1u) % 3u) * extent;
  quad.edgeV = select(-along, along, positive);
  let bottom = rgbOf(words.w & ${RGB_MASK}u);
  let top = select(rgbOf565(((words.w >> ${TOP_SHIFT}u) << 8u) | (words.z >> ${TOP_SHIFT}u)), bottom, (words.x & ${ONE_COLOUR_BIT}u) != 0u);
  let cornerY = quad.origin.y + select(0.0, quad.edgeU.y, corner == 1u || corner == 2u) + select(0.0, quad.edgeV.y, corner >= 2u);
  quad.color = select(bottom, top, cornerY > low.y);
  quad.holeBlock = -1;
  return quad;
}
`
}
