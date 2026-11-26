import { BufferAttribute, BufferGeometry, Matrix4, MeshBasicMaterial } from 'three'
import { describe, expect, it } from 'vitest'
import { GeometryBatch, reserveFor } from './geometryBatch'

/** A strip of quads with {@code quads} faces: four corners and six indices each, as terrain faces are. */
function quads(quads: number): BufferGeometry {
  const geometry = new BufferGeometry()
  geometry.setAttribute('position', new BufferAttribute(new Int16Array(quads * 4 * 3), 3))
  geometry.setIndex(new BufferAttribute(new Uint32Array(quads * 6), 1))
  return geometry
}

const SMALL = { vertices: 1024, instances: 4 }

describe('GeometryBatch', () => {
  it('gives the space of a geometry taken out to the next one that fits', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    const first = batch.add(quads(40), new Matrix4())
    const unused = batch.mesh.unusedVertexCount
    batch.remove(first)
    const second = batch.add(quads(38), new Matrix4())
    expect(second.slot.geometryId).toBe(first.slot.geometryId)
    expect(batch.mesh.unusedVertexCount).toBe(unused)
    expect(batch.mesh.instanceCount).toBe(1)
  })

  it('reserves new space when no freed space fits', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    batch.remove(batch.add(quads(10), new Matrix4()))
    const larger = batch.add(quads(60), new Matrix4())
    expect(larger.slot.vertices).toBe(reserveFor(240))
    expect(batch.mesh.unusedVertexCount).toBe(1024 - reserveFor(40) - reserveFor(240))
  })

  it('does not hand a large freed space to a far smaller geometry', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    const large = batch.add(quads(200), new Matrix4())
    batch.remove(large)
    expect(batch.add(quads(20), new Matrix4()).slot.geometryId).not.toBe(large.slot.geometryId)
  })

  it('grows once full, keeping what it draws', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    const placed = [100, 100, 100, 100, 100].map((count) => batch.add(quads(count), new Matrix4().makeTranslation(count, 0, 0)))
    expect(batch.mesh.instanceCount).toBe(5)
    expect(batch.mesh.maxInstanceCount).toBeGreaterThanOrEqual(5)
    expect(batch.mesh.getMatrixAt(placed[4].instance, new Matrix4()).elements[12]).toBe(100)
    expect(batch.mesh.unusedVertexCount).toBeGreaterThanOrEqual(0)
  })

  it('moves what it draws together instead of growing once most of its space is free', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    const kept = batch.add(quads(60), new Matrix4())
    batch.remove(batch.add(quads(100), new Matrix4()))
    batch.remove(batch.add(quads(100), new Matrix4()))
    batch.add(quads(150), new Matrix4())
    expect(batch.mesh.unusedVertexCount).toBe(1024 - reserveFor(240) - reserveFor(600))
    expect(batch.mesh.getGeometryRangeAt(kept.slot.geometryId)!.vertexStart).toBe(0)
  })

  it('places each geometry by its own matrix', () => {
    const batch = new GeometryBatch(new MeshBasicMaterial(), SMALL)
    const placement = new Matrix4().makeScale(2, 0.0625, 2).setPosition(64, -64, 128)
    const placed = batch.add(quads(4), placement)
    expect(batch.mesh.getMatrixAt(placed.instance, new Matrix4()).equals(placement)).toBe(true)
  })
})

describe('reserveFor', () => {
  it('rounds up in eighths of the power of two below, with a smallest step', () => {
    expect(reserveFor(10)).toBe(64)
    expect(reserveFor(1000)).toBe(1024)
    expect(reserveFor(1025)).toBe(1152)
  })
})
