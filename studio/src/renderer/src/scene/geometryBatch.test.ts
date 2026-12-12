import { BufferAttribute, BufferGeometry, Matrix4, MeshBasicMaterial } from 'three'
import { describe, expect, it } from 'vitest'
import { GeometryBatch, GeometryBatches, reserveFor, type BatchCapacity, type BatchedGeometry } from './geometryBatch'

/** A strip of quads with {@code quads} faces: four corners and six indices each, as terrain faces are. */
function quads(quads: number): BufferGeometry {
  const geometry = new BufferGeometry()
  geometry.setAttribute('position', new BufferAttribute(new Int16Array(quads * 4 * 3), 3))
  geometry.setIndex(new BufferAttribute(new Uint32Array(quads * 6), 1))
  return geometry
}

const SMALL: BatchCapacity = { vertices: 1024, mostVertices: 1024, instances: 4 }
const GROWING: BatchCapacity = { vertices: 1024, mostVertices: 4096, instances: 4 }

function add(batch: GeometryBatch, geometry: BufferGeometry, matrix = new Matrix4()): BatchedGeometry {
  return batch.addInFreeSpace(geometry, matrix) ?? batch.addMakingRoom(geometry, matrix)!
}

describe('GeometryBatch', () => {
  it('gives the space of a geometry taken out to the next one that fits', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    const first = add(batch, quads(40))
    const unused = batch.mesh.unusedVertexCount
    batch.remove(first)
    const second = add(batch, quads(38))
    expect(second.slot.geometryId).toBe(first.slot.geometryId)
    expect(batch.mesh.unusedVertexCount).toBe(unused)
    expect(batch.mesh.instanceCount).toBe(1)
  })

  it('reserves new space when no freed space fits', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    batch.remove(add(batch, quads(10)))
    const larger = add(batch, quads(60))
    expect(larger.slot.vertices).toBe(reserveFor(240))
    expect(batch.mesh.unusedVertexCount).toBe(1024 - reserveFor(40) - reserveFor(240))
  })

  it('does not hand a large freed space to a far smaller geometry', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    const large = add(batch, quads(200))
    batch.remove(large)
    expect(add(batch, quads(20)).slot.geometryId).not.toBe(large.slot.geometryId)
  })

  it('grows only when asked to make room, keeping what it draws', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), GROWING)
    const first = add(batch, quads(200), new Matrix4().makeTranslation(7, 0, 0))
    expect(batch.addInFreeSpace(quads(200), new Matrix4())).toBeNull()
    expect(batch.addMakingRoom(quads(200), new Matrix4())).not.toBeNull()
    expect(batch.mesh.getMatrixAt(first.instance, new Matrix4()).elements[12]).toBe(7)
    expect(batch.mesh.instanceCount).toBe(2)
  })

  it('does not grow past its most size', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    add(batch, quads(200))
    expect(batch.addMakingRoom(quads(200), new Matrix4())).toBeNull()
  })

  it('moves what it draws together to make room once enough of its space is free', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    const kept = add(batch, quads(60))
    batch.remove(add(batch, quads(100)))
    expect(batch.addInFreeSpace(quads(150), new Matrix4())).toBeNull()
    expect(batch.addMakingRoom(quads(150), new Matrix4())).not.toBeNull()
    expect(batch.mesh.unusedVertexCount).toBe(1024 - reserveFor(240) - reserveFor(600))
    expect(batch.mesh.getGeometryRangeAt(kept.slot.geometryId)!.vertexStart).toBe(0)
  })

  it('places each geometry by its own matrix', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    const placement = new Matrix4().makeScale(2, 0.0625, 2).setPosition(64, -64, 128)
    const placed = add(batch, quads(4), placement)
    expect(batch.mesh.getMatrixAt(placed.instance, new Matrix4()).equals(placement)).toBe(true)
  })
})

describe('GeometryBatches', () => {
  it('starts another batch once none can make room', () => {
    const batches = new GeometryBatches(new MeshBasicMaterial(), SMALL)
    batches.add(quads(200), new Matrix4())
    batches.add(quads(200), new Matrix4())
    expect(batches.count).toBe(2)
    expect(batches.object.children).toHaveLength(2)
  })

  it('lets go of a batch that empties', () => {
    const batches = new GeometryBatches(new MeshBasicMaterial(), SMALL)
    batches.add(quads(200), new Matrix4())
    const second = batches.add(quads(200), new Matrix4())
    batches.remove(second)
    expect(batches.count).toBe(1)
    expect(batches.object.children).toHaveLength(1)
  })

  it('gives a geometry larger than a batch a batch of its own', () => {
    const batches = new GeometryBatches(new MeshBasicMaterial(), SMALL)
    const large = batches.add(quads(2000), new Matrix4())
    expect(large.batch.mesh.instanceCount).toBe(1)
    expect(batches.count).toBe(1)
  })
})

describe('reserveFor', () => {
  it('rounds up in eighths of the power of two below, with a smallest step', () => {
    expect(reserveFor(10)).toBe(64)
    expect(reserveFor(1000)).toBe(1024)
    expect(reserveFor(1025)).toBe(1152)
  })
})
