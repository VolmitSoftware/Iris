import { BatchedMesh, Group, type BufferGeometry, type Material, type Matrix4 } from 'three'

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

/** How many vertices and instances a batch starts with room for, and the most vertices it grows to. */
export interface BatchCapacity {
  vertices: number
  mostVertices: number
  instances: number
}

// Past 65,535 vertices the batch indexes in 32 bits, which it keeps when it grows; starting there avoids the switch.
const FIRST_VERTICES = 1 << 16
// About 31 MB of corners and indices: what one batch copies and uploads at most when it grows or compacts.
const MOST_VERTICES = 1 << 21
const FIRST_INSTANCES = 256
const PAGE_CAPACITY: BatchCapacity = { vertices: FIRST_VERTICES, mostVertices: MOST_VERTICES, instances: FIRST_INSTANCES }
// Faces are quads: four corners and six indices each.
const INDICES_PER_VERTEX = 1.5
// Space is reserved in steps of an eighth of the geometry's size, rounded down to a power of two, so the space a tile
// leaves fits the slightly larger tile it is often rebuilt as.
const RESERVE_STEPS_PER_DOUBLING = 8
const SMALLEST_RESERVE = 64
// A freed slot is not handed to a geometry far smaller, whose leftover space would lie unused until it goes.
const MOST_RESERVE_PER_NEEDED = 2
// Once at least this share of a full batch's reserved space is free, it moves its geometries together to make room.
const COMPACT_FREE_SHARE = 0.25

/**
 * Geometries of one material and layout drawn as a single batched mesh: three.js does its per-draw work once for all of
 * them and the GPU draws them in one call. A geometry is copied into space the batch reserves for it, and space freed by
 * one taken out is given to the next that fits, so geometries coming and going upload only their own bytes. Making room
 * by growing or compacting uploads the whole batch, so a batch stays below a most size and its owner starts another.
 */
export class GeometryBatch {
  readonly mesh: BatchedMesh
  private readonly mostVertices: number
  private readonly freeSlots: Slot[] = []
  private freeVertices = 0
  private vertexCapacity: number
  private indexCapacity: number

  constructor(material: Material, capacity: BatchCapacity) {
    this.vertexCapacity = capacity.vertices
    this.indexCapacity = Math.ceil(capacity.vertices * INDICES_PER_VERTEX)
    this.mostVertices = capacity.mostVertices
    this.mesh = new BatchedMesh(capacity.instances, this.vertexCapacity, this.indexCapacity, material)
    // Each geometry is culled on its own; a sphere around the whole batch would go stale as geometries come and go.
    this.mesh.frustumCulled = false
    this.mesh.matrixAutoUpdate = false
  }

  get isEmpty(): boolean {
    return this.mesh.instanceCount === 0
  }

  /** Draws {@code geometry} placed by {@code matrix} if space is free for it without moving what the batch holds. */
  addInFreeSpace(geometry: BufferGeometry, matrix: Matrix4): BatchedGeometry | null {
    const { vertices, indices } = countsOf(geometry)
    const reused = this.takeFreeSlot(vertices, indices)
    if (reused !== null) {
      this.mesh.setGeometryAt(reused.geometryId, geometry)
      return this.place(reused, matrix)
    }
    if (!this.hasRoomFor(reserveFor(vertices), reserveFor(indices))) {
      return null
    }
    return this.place(this.reserveSlot(geometry, vertices, indices), matrix)
  }

  /** Draws {@code geometry} placed by {@code matrix} after growing or compacting the batch, if either makes room for it. */
  addMakingRoom(geometry: BufferGeometry, matrix: Matrix4): BatchedGeometry | null {
    const { vertices, indices } = countsOf(geometry)
    if (!this.makeRoomFor(reserveFor(vertices), reserveFor(indices))) {
      return null
    }
    return this.place(this.reserveSlot(geometry, vertices, indices), matrix)
  }

  remove(batched: BatchedGeometry): void {
    this.mesh.deleteInstance(batched.instance)
    this.freeSlots.push(batched.slot)
    this.freeVertices += batched.slot.vertices
  }

  dispose(): void {
    this.mesh.dispose()
  }

  private place(slot: Slot, matrix: Matrix4): BatchedGeometry {
    const instance = this.addInstance(slot.geometryId)
    this.mesh.setMatrixAt(instance, matrix)
    return { slot, instance }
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
    const geometryId = this.mesh.addGeometry(geometry, vertices, indices)
    return { geometryId, vertices, indices }
  }

  private makeRoomFor(vertices: number, indices: number): boolean {
    if (this.hasRoomFor(vertices, indices)) {
      return true
    }
    if (this.freeVertices >= this.usedVertices() * COMPACT_FREE_SHARE) {
      this.compact()
      if (this.hasRoomFor(vertices, indices)) {
        return true
      }
    }
    return this.grow(vertices, indices)
  }

  private hasRoomFor(vertices: number, indices: number): boolean {
    return this.mesh.unusedVertexCount >= vertices && this.mesh.unusedIndexCount >= indices
  }

  private usedVertices(): number {
    return this.vertexCapacity - this.mesh.unusedVertexCount
  }

  private compact(): void {
    this.freeSlots.forEach((slot) => this.mesh.deleteGeometry(slot.geometryId))
    this.freeSlots.length = 0
    this.freeVertices = 0
    this.mesh.optimize()
  }

  private grow(vertices: number, indices: number): boolean {
    const neededVertices = this.usedVertices() + vertices
    const neededIndices = this.indexCapacity - this.mesh.unusedIndexCount + indices
    const grownVertices = Math.min(this.mostVertices, Math.max(this.vertexCapacity * 2, neededVertices))
    if (grownVertices < neededVertices || grownVertices === this.vertexCapacity) {
      return false
    }
    this.vertexCapacity = grownVertices
    this.indexCapacity = Math.max(Math.ceil(grownVertices * INDICES_PER_VERTEX), neededIndices)
    this.mesh.setGeometrySize(this.vertexCapacity, this.indexCapacity)
    return true
  }

  private addInstance(geometryId: number): number {
    if (this.mesh.instanceCount >= this.mesh.maxInstanceCount) {
      this.mesh.setInstanceCount(this.mesh.maxInstanceCount * 2)
    }
    return this.mesh.addInstance(geometryId)
  }
}

/** A geometry drawn in one of a material's batches. */
export interface PagedGeometry {
  batch: GeometryBatch
  geometry: BatchedGeometry
}

/**
 * The batches of one material and layout: as many as its geometries need, each kept small enough to grow or compact
 * in one go. A batch that empties is let go, so memory follows what is drawn.
 */
export class GeometryBatches {
  readonly object = new Group()
  private readonly batches: GeometryBatch[] = []

  constructor(
    private readonly material: Material,
    private readonly capacity: BatchCapacity = PAGE_CAPACITY
  ) {
    this.object.matrixAutoUpdate = false
  }

  get count(): number {
    return this.batches.length
  }

  add(geometry: BufferGeometry, matrix: Matrix4): PagedGeometry {
    for (const batch of this.batches) {
      const geometryInBatch = batch.addInFreeSpace(geometry, matrix)
      if (geometryInBatch !== null) {
        return { batch, geometry: geometryInBatch }
      }
    }
    for (const batch of this.batches) {
      const geometryInBatch = batch.addMakingRoom(geometry, matrix)
      if (geometryInBatch !== null) {
        return { batch, geometry: geometryInBatch }
      }
    }
    const batch = this.startBatchFor(geometry)
    return { batch, geometry: batch.addMakingRoom(geometry, matrix)! }
  }

  remove(paged: PagedGeometry): void {
    paged.batch.remove(paged.geometry)
    if (!paged.batch.isEmpty) {
      return
    }
    this.batches.splice(this.batches.indexOf(paged.batch), 1)
    this.object.remove(paged.batch.mesh)
    paged.batch.dispose()
  }

  dispose(): void {
    this.batches.forEach((batch) => batch.dispose())
    this.batches.length = 0
    this.object.clear()
  }

  // A geometry larger than a batch may grow to gets a batch its own size.
  private startBatchFor(geometry: BufferGeometry): GeometryBatch {
    const { vertices, indices } = countsOf(geometry)
    const ownSize = Math.max(reserveFor(vertices), Math.ceil(reserveFor(indices) / INDICES_PER_VERTEX))
    const batch = new GeometryBatch(this.material, {
      vertices: Math.max(this.capacity.vertices, Math.min(this.capacity.mostVertices, ownSize)),
      mostVertices: Math.max(this.capacity.mostVertices, ownSize),
      instances: this.capacity.instances
    })
    this.batches.push(batch)
    this.object.add(batch.mesh)
    return batch
  }
}

function countsOf(geometry: BufferGeometry): { vertices: number; indices: number } {
  return { vertices: geometry.getAttribute('position').count, indices: geometry.getIndex()?.count ?? 0 }
}

/** The space reserved for a geometry of {@code count} vertices or indices. */
export function reserveFor(count: number): number {
  if (count <= SMALLEST_RESERVE) {
    return SMALLEST_RESERVE
  }
  const step = 2 ** Math.floor(Math.log2(count)) / RESERVE_STEPS_PER_DOUBLING
  return Math.ceil(count / step) * step
}
