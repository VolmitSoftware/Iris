import { Group, Mesh, type BufferGeometry, type Material, type Object3D } from 'three'
import { GeometryBatches, type PagedGeometry } from './geometryBatch'

/** A tile's meshes as drawn in the batches, to take out again. */
export interface BatchedTile {
  parts: { batches: GeometryBatches; geometry: PagedGeometry }[]
}

/**
 * Terrain tiles drawn in a few batches for each material and layout of their meshes, instead of a mesh for every part
 * of every tile: with a thousand tiles in sight, the work three.js does for each draw outweighed drawing them.
 */
export class TerrainBatches {
  readonly object = new Group()
  private readonly batches = new Map<string, GeometryBatches>()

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
      const batches = this.batchesFor(object.material as Material, object.geometry)
      parts.push({ batches, geometry: batches.add(object.geometry, object.matrixWorld) })
    })
    return { parts }
  }

  remove(tile: BatchedTile): void {
    tile.parts.forEach(({ batches, geometry }) => batches.remove(geometry))
  }

  dispose(): void {
    this.batches.forEach((batches) => batches.dispose())
    this.batches.clear()
    this.object.clear()
  }

  private batchesFor(material: Material, geometry: BufferGeometry): GeometryBatches {
    const key = `${material.uuid}/${layoutOf(geometry)}`
    const found = this.batches.get(key)
    if (found !== undefined) {
      return found
    }
    const batches = new GeometryBatches(material)
    this.batches.set(key, batches)
    this.object.add(batches.object)
    return batches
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
