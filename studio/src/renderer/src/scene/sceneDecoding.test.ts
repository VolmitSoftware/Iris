import { describe, expect, it } from 'vitest'
import { decodeCaveScene } from './sceneDecoding'

/** A cave tile as the bridge encodes it: header length, JSON header, padding, cells, then a byte of faces per cell. */
function encodedCaveTile(cells: number[][], faces: number[]): ArrayBuffer {
  const header = new TextEncoder().encode(JSON.stringify({ palette: ['minecraft:red_concrete'], blockCount: cells.length, min: [0, 0, 0], max: [4, 4, 4] }))
  const cellsAt = Math.ceil((4 + header.length) / 4) * 4
  const buffer = new ArrayBuffer(cellsAt + cells.length * 16 + faces.length)
  new DataView(buffer).setUint32(0, header.length, true)
  new Uint8Array(buffer, 4, header.length).set(header)
  new Int32Array(buffer, cellsAt, cells.length * 4).set(cells.flat())
  new Uint8Array(buffer, cellsAt + cells.length * 16).set(faces)
  return buffer
}

describe('decodeCaveScene', () => {
  it('reads the faces of each cell after the cells', () => {
    const scene = decodeCaveScene(encodedCaveTile([[1, 2, 3, 0], [3, 2, 1, 0]], [0b000100, 0b111111]))
    expect(Array.from(scene.blocks)).toEqual([1, 2, 3, 0, 3, 2, 1, 0])
    expect(Array.from(scene.drawnFaces)).toEqual([0b000100, 0b111111])
  })
})
