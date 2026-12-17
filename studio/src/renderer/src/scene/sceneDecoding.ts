/** What a mark over the blocks says, shown as its colour (Iris SceneMark.Tone). */
export type MarkTone = 'outline' | 'open' | 'linked' | 'broken' | 'failure' | 'limit'

/** A line drawing over the blocks, in their coordinates: a box from corner to corner, or an arrow from its tail to its head. */
export interface SceneMark {
  shape: 'box' | 'arrow'
  tone: MarkTone
  /** The part it lights up with, or NO_PART. */
  part: number
  from: [number, number, number]
  to: [number, number, number]
}

/** What the scene says about one of its parts: its name, and the entry it opens in another view. */
export interface ScenePartInfo {
  name: string
  view?: string
  key?: string
}

/** A block scene as the bridge encodes it (Iris SceneEncoding). */
export interface BlockScene {
  /** The block states the scene uses, once each. */
  palette: string[]
  /** Four numbers per block: x, y, z from the scene's anchor, then the index of its state in the palette. */
  blocks: Int32Array
  /** The lowest corner from the anchor, inclusive; {@code max} the highest, exclusive. */
  min: [number, number, number]
  max: [number, number, number]
  marks: SceneMark[]
  /** By part number; a part the scene says nothing about is missing. */
  parts: Record<string, ScenePartInfo>
}

interface Header {
  palette: string[]
  blockCount: number
  min: [number, number, number]
  max: [number, number, number]
  marks?: SceneMark[]
  parts?: Record<string, ScenePartInfo>
}

/**
 * A cave tile as the bridge encodes it (Iris WorldCaveTile): its outside cells as a block scene, then a byte per cell
 * in the same order naming the faces to draw, bit i for the face toward +x, -x, +y, -y, +z, -z in turn.
 */
export interface CaveScene extends BlockScene {
  drawnFaces: Uint8Array
}

export const INTS_PER_BLOCK = 4
const ALIGNMENT_BYTES = 4

export function decodeScene(buffer: ArrayBuffer): BlockScene {
  const headerLength = new DataView(buffer).getUint32(0, true)
  const header = JSON.parse(new TextDecoder().decode(new Uint8Array(buffer, 4, headerLength))) as Header
  const blocksAt = Math.ceil((4 + headerLength) / ALIGNMENT_BYTES) * ALIGNMENT_BYTES
  return {
    palette: header.palette,
    blocks: new Int32Array(buffer, blocksAt, header.blockCount * INTS_PER_BLOCK),
    min: header.min,
    max: header.max,
    marks: header.marks ?? [],
    parts: header.parts ?? {}
  }
}

export function decodeCaveScene(buffer: ArrayBuffer): CaveScene {
  const scene = decodeScene(buffer)
  const facesAt = scene.blocks.byteOffset + scene.blocks.byteLength
  return { ...scene, drawnFaces: new Uint8Array(buffer, facesAt, scene.blocks.length / INTS_PER_BLOCK) }
}
