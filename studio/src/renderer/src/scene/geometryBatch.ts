import { BatchedMesh, type BufferGeometry, type Material, type Matrix4 } from 'three'

/** Space a batch reserved for one geometry, kept for the next geometry that fits once the first is taken out. */
interface Slot {
  geometryId: number
  vertices: number
  indices: number
}

/** A geometry drawn in a batch: the slot holding its corners and the instance that places them. */
export interface BatchedGeometry {
  slot: Slot
  instance: number
}

/** How many vertices and instances a batch has room for before it first grows. */
export interface BatchCapacity {
  vertices: number
  instances: number
}

const FIRST_CAPACITY: BatchCapacity = { vertices: 1 << 20, instances: 1024 }
// Faces are quads: four corners and six indices each.
const INDICES_PER_VERTEX = 1.5
// Space is reserved in steps of an eighth of the geometry's size, rounded down to a power of two, so the space a tile
// leaves fits the slightly larger tile it is often rebuilt as.
const RESERVE_STEPS_PER_DOUBLING = 8
const SMALLEST_RESERVE = 64
// A freed slot is not handed to a geometry far smaller, whose leftover space would lie unused until it goes.
const MOST_RESERVE_PER_NEEDED = 2
// Once at least this share of the reserved space is free, a full batch moves its geometries together instead of growing.
const COMPACT_FREE_SHARE = 0.5

/**
 * Geometries of one material and layout drawn as a single batched mesh: three.js does its per-draw work once for all of
 * them and the GPU draws them in one call. A geometry is copied into space the batch reserves for it, and space freed by
 * one taken out is given to the next that fits, so geometries coming and going upload only their own bytes. Only when
 * the batch runs out of space does it compact or grow, which uploads everything once.
 */
export class GeometryBatch {
  readonly mesh: BatchedMesh
  private readonly freeSlots: Slot[] = []
  private freeVertices = 0
  private vertexCapacity: number
  private indexCapacity: number

  constructor(material: Material, capacity: BatchCapacity = FIRST_CAPACITY) {
    this.vertexCapacity = capacity.vertices
    this.indexCapacity = Math.ceil(capacity.vertices * INDICES_PER_VERTEX)
    this.mesh = new BatchedMesh(capacity.instances, this.vertexCapacity, this.indexCapacity, material)
    // Each geometry is culled on its own; a sphere around the whole batch would go stale as geometries come and go.
    this.mesh.frustumCulled = false
    this.mesh.matrixAutoUpdate = false
  }

  /** Draws {@code geometry} placed by {@code matrix}; returns what to hand {@link remove} to take it out again. */
  add(geometry: BufferGeometry, matrix: Matrix4): BatchedGeometry {
    const vertices = geometry.getAttribute('position').count
    const indices = geometry.getIndex()?.count ?? 0
    const reused = this.takeFreeSlot(vertices, indices)
    if (reused !== null) {
      this.mesh.setGeometryAt(reused.geometryId, geometry)
    }
    const slot = reused ?? this.reserveSlot(geometry, vertices, indices)
    const instance = this.addInstance(slot.geometryId)
    this.mesh.setMatrixAt(instance, matrix)
    return { slot, instance }
  }

  remove(batched: BatchedGeometry): void {
    this.mesh.deleteInstance(batched.instance)
    this.freeSlots.push(batched.slot)
    this.freeVertices += batched.slot.vertices
  }

  dispose(): void {
    this.mesh.dispose()
  }

  private takeFreeSlot(vertices: number, indices: number): Slot | null {
    const mostVertices = reserveFor(vertices) * MOST_RESERVE_PER_NEEDED
    let best = -1
    this.freeSlots.forEach((slot, index) => {
      const fits = slot.vertices >= vertices && slot.indices >= indices && slot.vertices <= mostVertices
      if (fits && (best === -1 || slot.vertices < this.freeSlots[best].vertices)) {
        best = index
      }
    })
    if (best === -1) {
      return null
    }
    const [slot] = this.freeSlots.splice(best, 1)
    this.freeVertices -= slot.vertices
    return slot
  }

  private reserveSlot(geometry: BufferGeometry, neededVertices: number, neededIndices: number): Slot {
    const vertices = reserveFor(neededVertices)
    const indices = reserveFor(neededIndices)
    this.makeRoomFor(vertices, indices)
    const geometryId = this.mesh.addGeometry(geometry, vertices, indices)
    return { geometryId, vertices, indices }
  }

  private makeRoomFor(vertices: number, indices: number): void {
    if (this.hasRoomFor(vertices, indices)) {
      return
    }
    const usedVertices = this.vertexCapacity - this.mesh.unusedVertexCount
    if (this.freeVertices >= usedVertices * COMPACT_FREE_SHARE) {
      this.compact()
      if (this.hasRoomFor(vertices, indices)) {
        return
      }
    }
    this.grow(vertices, indices)
  }

  private hasRoomFor(vertices: number, indices: number): boolean {
    return this.mesh.unusedVertexCount >= vertices && this.mesh.unusedIndexCount >= indices
  }

  private compact(): void {
    this.freeSlots.forEach((slot) => this.mesh.deleteGeometry(slot.geometryId))
    this.freeSlots.length = 0
    this.freeVertices = 0
    this.mesh.optimize()
  }

  private grow(vertices: number, indices: number): void {
    const usedVertices = this.vertexCapacity - this.mesh.unusedVertexCount
    const usedIndices = this.indexCapacity - this.mesh.unusedIndexCount
    this.vertexCapacity = Math.max(this.vertexCapacity * 2, usedVertices + vertices)
    this.indexCapacity = Math.max(this.indexCapacity * 2, usedIndices + indices)
    this.mesh.setGeometrySize(this.vertexCapacity, this.indexCapacity)
  }

  private addInstance(geometryId: number): number {
    if (this.mesh.instanceCount >= this.mesh.maxInstanceCount) {
      this.mesh.setInstanceCount(this.mesh.maxInstanceCount * 2)
    }
    return this.mesh.addInstance(geometryId)
  }
}

/** The space reserved for a geometry of {@code count} vertices or indices. */
export function reserveFor(count: number): number {
  if (count <= SMALLEST_RESERVE) {
    return SMALLEST_RESERVE
  }
  const step = 2 ** Math.floor(Math.log2(count)) / RESERVE_STEPS_PER_DOUBLING
  return Math.ceil(count / step) * step
}
