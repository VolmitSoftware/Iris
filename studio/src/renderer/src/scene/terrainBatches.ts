import { Group, Mesh, type BufferGeometry, type Material, type Object3D } from 'three'
import { GeometryBatch, type BatchedGeometry } from './geometryBatch'

/** A tile's meshes as drawn in the batches, to take out again. */
export interface BatchedTile {
  parts: { batch: GeometryBatch; geometry: BatchedGeometry }[]
}

/**
 * Terrain tiles drawn in a few batches, one for each material and layout of their meshes, instead of a mesh for every
 * part of every tile: with a thousand tiles in sight, the work three.js does for each draw outweighed drawing them.
 */
export class TerrainBatches {
  readonly object = new Group()
  private readonly batches = new Map<string, GeometryBatch>()

  constructor() {
    this.object.matrixAutoUpdate = false
  }

  /** Copies the meshes of {@code tile} into their batches, where they stay until {@link remove}; the tile itself is not drawn. */
  add(tile: Object3D): BatchedTile {
    tile.updateMatrixWorld(true)
    const parts: BatchedTile['parts'] = []
    tile.traverse((object) => {
      if (!(object instanceof Mesh) || isEmpty(object.geometry)) {
        return
      }
      const batch = this.batchFor(object.material as Material, object.geometry)
      parts.push({ batch, geometry: batch.add(object.geometry, object.matrixWorld) })
    })
    return { parts }
  }

  remove(tile: BatchedTile): void {
    tile.parts.forEach(({ batch, geometry }) => batch.remove(geometry))
  }

  dispose(): void {
    this.batches.forEach((batch) => batch.dispose())
    this.batches.clear()
    this.object.clear()
  }

  private batchFor(material: Material, geometry: BufferGeometry): GeometryBatch {
    const key = `${material.uuid}/${layoutOf(geometry)}`
    const found = this.batches.get(key)
    if (found !== undefined) {
      return found
    }
    const batch = new GeometryBatch(material)
    this.batches.set(key, batch)
    this.object.add(batch.mesh)
    return batch
  }
}

function isEmpty(geometry: BufferGeometry): boolean {
  return (geometry.getIndex()?.count ?? geometry.getAttribute('position')?.count ?? 0) === 0
}

/** What a batch's geometries must share: each attribute's name, array type, size and normalization, and an index. */
function layoutOf(geometry: BufferGeometry): string {
  const attributes = Object.entries(geometry.attributes).map(([name, attribute]) => `${name}:${attribute.array.constructor.name}:${attribute.itemSize}:${attribute.normalized}`)
  return [...attributes.sort(), geometry.getIndex() === null ? 'unindexed' : 'indexed'].join(',')
}
