import { Box3, Frustum, Group, Matrix4, Vector3, type Camera, type Vector3Tuple } from 'three'
import { BufferGeometry, Mesh, NodeMaterial, StorageBufferAttribute, type Node, type Renderer, type StorageBufferNode } from 'three/webgpu'
import { storage, uniform, varying, vertexIndex, wgsl, wgslFn } from 'three/tsl'

/** How a layer's quads are packed: the words each takes and the WGSL that reads one. */
export interface QuadFormat {
  wordsPerQuad: 2 | 4
  /**
   * WGSL defining `fn readQuad(words: vec4<u32>, corner: u32) -> Quad`, of which only the first {@link wordsPerQuad}
   * words are set. A quad's corners are its origin, then along edgeU, then along both edges, then along edgeV, going
   * counter-clockwise seen from its front; all in the steps of its tile. Its colour is the one at {@code corner}; a
   * holeBlock of -1 lies in no hole block.
   */
  readQuad: string
}

/** Where a tile's quads lie: the world corner their steps count from, how long a step is along each axis, and the box they fill. */
export interface QuadTile {
  origin: Vector3Tuple
  scale: Vector3Tuple
  bounds: Box3
}

/** A tile's quads as the layer holds them, to change or take out again. */
export interface QuadHandle {
  readonly slot: number
}

/** Bits of a tile's hole mask: one per hole block, eight words of them. */
export const HOLE_MASK_WORDS = 8

// A tile's quads go in runs of this many, so a tile taken out leaves room any other tile can use, and the buffer never
// needs compacting.
const QUADS_PER_CHUNK = 2048
const VERTICES_PER_QUAD = 6
const MOST_TILES = 4096
const FIRST_CHUNKS = 512
const TILE_TEXELS = 4
const WORDS_PER_TEXEL = 4
const PLACE_TEXEL = 0
const STEP_TEXEL = 1
const HOLE_MASK_TEXEL = 2
const SLOT_BITS = 16
const SLOT_MASK = (1 << SLOT_BITS) - 1
const BYTES_PER_WORD = 4
// GPUBufferUsage's flags, as WebGPU defines them.
const BUFFER_COPY_SRC = 0x4
const BUFFER_COPY_DST = 0x8
const BUFFER_STORAGE = 0x80

interface Chunk {
  index: number
  quads: number
}

interface Tile {
  handle: QuadHandle
  chunks: Chunk[]
  bounds: Box3
  shown: boolean
}

interface Upload {
  tile: Tile
  quads: Uint32Array
}

/** A storage buffer the layer fills itself, which three.js binds as it is. */
interface OwnedBuffer {
  attribute: StorageBufferAttribute
  buffer: GPUBuffer
}

/** What the layer needs of three.js's WebGPU backend: its device, and its record of each storage buffer's GPU buffer. */
interface Backend {
  device?: GPUDevice
  get(attribute: StorageBufferAttribute): { buffer?: GPUBuffer }
}

interface Gpu {
  backend: Backend
  device: GPUDevice
  quads: OwnedBuffer
  chunkTiles: OwnedBuffer
  listedChunks: OwnedBuffer
  tiles: OwnedBuffer
}

/**
 * Quads drawn straight from a buffer of a few bytes each: the vertex shader builds a quad's corners from its packed
 * words, so the GPU holds no corners, colours or indices per tile, a tenth of what a mesh takes. Tiles' quads live in
 * fixed runs of one buffer that tiles coming and going reuse, and the buffer doubles when it fills; the runs of the
 * tiles in sight are listed each frame and drawn in one call.
 */
export class QuadLayer {
  readonly object = new Group()
  private readonly mesh: Mesh
  private readonly quadsNode: StorageBufferNode<'uvec2' | 'uvec4'>
  private readonly chunkTilesNode: StorageBufferNode<'uint'>
  private readonly listedChunksNode: StorageBufferNode<'uint'>
  private readonly tilesNode: StorageBufferNode<'uvec4'>
  private readonly sight = uniform(new Matrix4())
  private readonly anchorFromCamera = uniform(new Vector3())
  private readonly tiles = new Map<number, Tile>()
  private readonly freeSlots: number[] = []
  private readonly freeChunks: number[] = []
  private readonly uploads: Upload[] = []
  private readonly tileWords = new Uint32Array(MOST_TILES * TILE_TEXELS * WORDS_PER_TEXEL)
  private readonly changedSlots = new Set<number>()
  private readonly frustum = new Frustum()
  private readonly cameraSight = new Matrix4()
  private readonly viewRotation = new Matrix4()
  private chunkTileWords: Uint32Array<ArrayBuffer> = new Uint32Array(FIRST_CHUNKS)
  private listedChunks: Uint32Array<ArrayBuffer> = new Uint32Array(FIRST_CHUNKS)
  private chunkCapacity = FIRST_CHUNKS
  private chunkTablesChanged = true
  private anchor: Vector3Tuple | null = null
  private nextSlot = 0
  private gpu: Gpu | null = null
  private disposed = false

  constructor(private readonly format: QuadFormat) {
    this.object.matrixAutoUpdate = false
    this.quadsNode = storage(placeholderOf(format.wordsPerQuad), wordsType(format.wordsPerQuad), 0).toReadOnly()
    this.chunkTilesNode = storage(placeholderOf(1), 'uint', 0).toReadOnly()
    this.listedChunksNode = storage(placeholderOf(1), 'uint', 0).toReadOnly()
    this.tilesNode = storage(placeholderOf(WORDS_PER_TEXEL), 'uvec4', 0).toReadOnly()
    const geometry = new BufferGeometry()
    geometry.setDrawRange(0, 0)
    this.mesh = new Mesh(geometry, this.materialOf(format))
    this.mesh.frustumCulled = false
    this.mesh.matrixAutoUpdate = false
    this.mesh.raycast = () => {}
    this.mesh.onBeforeRender = (renderer, _scene, camera) => this.prepare(renderer as unknown as Renderer, camera)
    this.object.add(this.mesh)
  }

  /** The bytes the layer's buffer of quads takes on the GPU. */
  get gpuBytes(): number {
    return this.chunkCapacity * QUADS_PER_CHUNK * this.format.wordsPerQuad * BYTES_PER_WORD
  }

  /** Takes {@code quads}, packed in this layer's format, to draw from the next frame on. */
  add(quads: Uint32Array, place: QuadTile): QuadHandle {
    const slot = this.takeSlot()
    const handle: QuadHandle = { slot }
    const tile: Tile = { handle, chunks: [], bounds: place.bounds.clone(), shown: true }
    this.tiles.set(slot, tile)
    this.anchor ??= place.origin.map(Math.round) as Vector3Tuple
    const fromAnchor = place.origin.map((value, axis) => value - this.anchor![axis])
    const first = slot * TILE_TEXELS * WORDS_PER_TEXEL
    this.tileWords.fill(0, first, first + TILE_TEXELS * WORDS_PER_TEXEL)
    this.tileWords.set(new Uint32Array(new Float32Array(fromAnchor).buffer), first + PLACE_TEXEL * WORDS_PER_TEXEL)
    this.tileWords.set(new Uint32Array(new Float32Array(place.scale).buffer), first + STEP_TEXEL * WORDS_PER_TEXEL)
    this.changedSlots.add(slot)
    if (quads.length > 0) {
      this.uploads.push({ tile, quads })
    }
    return handle
  }

  /** Draws the tile's quads or keeps them aside, still on the GPU, to draw again later. */
  show(handle: QuadHandle, shown: boolean): void {
    const tile = this.tiles.get(handle.slot)
    if (tile !== undefined) {
      tile.shown = shown
    }
  }

  /** Leaves out the quads of the tile's hole blocks set in {@code mask}, which finer tiles draw instead. */
  hideHoleBlocks(handle: QuadHandle, mask: Uint32Array): void {
    if (!this.tiles.has(handle.slot)) {
      return
    }
    const first = handle.slot * TILE_TEXELS * WORDS_PER_TEXEL + HOLE_MASK_TEXEL * WORDS_PER_TEXEL
    const masked = this.tileWords.subarray(first, first + HOLE_MASK_WORDS)
    if (masked.every((word, index) => word === mask[index])) {
      return
    }
    masked.set(mask.subarray(0, HOLE_MASK_WORDS))
    this.changedSlots.add(handle.slot)
  }

  remove(handle: QuadHandle): void {
    const tile = this.tiles.get(handle.slot)
    if (tile === undefined) {
      return
    }
    this.tiles.delete(handle.slot)
    this.changedSlots.delete(handle.slot)
    this.freeSlots.push(handle.slot)
    tile.chunks.forEach((chunk) => this.freeChunks.push(chunk.index))
    tile.chunks.length = 0
    const pending = this.uploads.findIndex((upload) => upload.tile === tile)
    if (pending >= 0) {
      this.uploads.splice(pending, 1)
    }
  }

  dispose(): void {
    this.disposed = true
    this.mesh.geometry.dispose()
    ;(this.mesh.material as NodeMaterial).dispose()
    this.uploads.length = 0
    this.tiles.clear()
    if (this.gpu === null) {
      return
    }
    const { quads, chunkTiles, listedChunks, tiles } = this.gpu
    ;[quads, chunkTiles, listedChunks, tiles].forEach((owned) => owned.buffer.destroy())
    this.gpu = null
  }

  private takeSlot(): number {
    const free = this.freeSlots.pop()
    if (free !== undefined) {
      return free
    }
    if (this.nextSlot >= MOST_TILES) {
      throw new Error(`A quad layer holds at most ${MOST_TILES} tiles`)
    }
    return this.nextSlot++
  }

  private prepare(renderer: Renderer, camera: Camera): void {
    if (this.disposed) {
      return
    }
    const gpu = this.gpuOf(renderer)
    this.uploadPending(gpu)
    this.uploadChangedTiles(gpu)
    const listed = this.listChunksInSight(camera)
    this.uploadChunkTables(gpu, listed)
    this.mesh.geometry.setDrawRange(0, listed * QUADS_PER_CHUNK * VERTICES_PER_QUAD)
    this.setCamera(camera)
  }

  private setCamera(camera: Camera): void {
    const anchor = this.anchor ?? [0, 0, 0]
    const position = new Vector3().setFromMatrixPosition(camera.matrixWorld)
    this.viewRotation.copy(camera.matrixWorldInverse).setPosition(0, 0, 0)
    this.sight.value.multiplyMatrices(camera.projectionMatrix, this.viewRotation)
    this.anchorFromCamera.value.set(anchor[0] - position.x, anchor[1] - position.y, anchor[2] - position.z)
  }

  // Each run of a tile in sight is drawn whole; the corners past a run's last quad fall outside the view.
  private listChunksInSight(camera: Camera): number {
    this.cameraSight.multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse)
    this.frustum.setFromProjectionMatrix(this.cameraSight, camera.coordinateSystem)
    let listed = 0
    for (const tile of this.tiles.values()) {
      if (!tile.shown || tile.chunks.length === 0 || !this.frustum.intersectsBox(tile.bounds)) {
        continue
      }
      for (const chunk of tile.chunks) {
        this.listedChunks[listed++] = chunk.index
      }
    }
    return listed
  }

  private uploadPending(gpu: Gpu): void {
    if (this.uploads.length === 0) {
      return
    }
    const words = this.format.wordsPerQuad
    for (const { tile, quads } of this.uploads.splice(0)) {
      const quadCount = quads.length / words
      for (let first = 0; first < quadCount; first += QUADS_PER_CHUNK) {
        const chunk = { index: this.takeChunk(gpu), quads: Math.min(QUADS_PER_CHUNK, quadCount - first) }
        tile.chunks.push(chunk)
        this.chunkTileWords[chunk.index] = tile.handle.slot | (chunk.quads << SLOT_BITS)
        const byteOffset = chunk.index * QUADS_PER_CHUNK * words * BYTES_PER_WORD
        gpu.device.queue.writeBuffer(gpu.quads.buffer, byteOffset, quads, first * words, chunk.quads * words)
      }
    }
    this.chunkTablesChanged = true
  }

  private uploadChangedTiles(gpu: Gpu): void {
    for (const slot of this.changedSlots) {
      const first = slot * TILE_TEXELS * WORDS_PER_TEXEL
      gpu.device.queue.writeBuffer(gpu.tiles.buffer, first * BYTES_PER_WORD, this.tileWords, first, TILE_TEXELS * WORDS_PER_TEXEL)
    }
    this.changedSlots.clear()
  }

  private uploadChunkTables(gpu: Gpu, listed: number): void {
    if (this.chunkTablesChanged) {
      gpu.device.queue.writeBuffer(gpu.chunkTiles.buffer, 0, this.chunkTileWords)
      this.chunkTablesChanged = false
    }
    if (listed > 0) {
      gpu.device.queue.writeBuffer(gpu.listedChunks.buffer, 0, this.listedChunks, 0, listed)
    }
  }

  private takeChunk(gpu: Gpu): number {
    if (this.freeChunks.length === 0) {
      this.growChunks(gpu)
    }
    return this.freeChunks.pop()!
  }

  // The quads move to a buffer twice the size on the GPU; the tables of chunks grow alongside.
  private growChunks(gpu: Gpu): void {
    const before = this.chunkCapacity
    const after = before * 2
    const quads = boundBuffer(gpu.backend, gpu.device, after * QUADS_PER_CHUNK * this.format.wordsPerQuad)
    const copying = gpu.device.createCommandEncoder()
    copying.copyBufferToBuffer(gpu.quads.buffer, 0, quads.buffer, 0, gpu.quads.buffer.size)
    gpu.device.queue.submit([copying.finish()])
    gpu.quads.buffer.destroy()
    gpu.quads = quads
    this.quadsNode.value = quads.attribute
    gpu.chunkTiles.buffer.destroy()
    gpu.listedChunks.buffer.destroy()
    gpu.chunkTiles = boundBuffer(gpu.backend, gpu.device, after)
    gpu.listedChunks = boundBuffer(gpu.backend, gpu.device, after)
    this.chunkTilesNode.value = gpu.chunkTiles.attribute
    this.listedChunksNode.value = gpu.listedChunks.attribute
    this.chunkTileWords = grownTo(this.chunkTileWords, after)
    this.listedChunks = new Uint32Array(after)
    this.chunkTablesChanged = true
    this.chunkCapacity = after
    for (let index = after - 1; index >= before; index--) {
      this.freeChunks.push(index)
    }
  }

  private gpuOf(renderer: Renderer): Gpu {
    const backend = renderer.backend as unknown as Backend
    const device = backend.device
    if (device === undefined) {
      throw new Error('A quad layer is drawn by a WebGPU renderer only')
    }
    if (this.gpu !== null) {
      if (this.gpu.backend !== backend) {
        throw new Error('A quad layer is drawn by one renderer only')
      }
      return this.gpu
    }
    this.gpu = {
      backend,
      device,
      quads: boundBuffer(backend, device, this.chunkCapacity * QUADS_PER_CHUNK * this.format.wordsPerQuad),
      chunkTiles: boundBuffer(backend, device, this.chunkCapacity),
      listedChunks: boundBuffer(backend, device, this.chunkCapacity),
      tiles: boundBuffer(backend, device, MOST_TILES * TILE_TEXELS * WORDS_PER_TEXEL)
    }
    this.quadsNode.value = this.gpu.quads.attribute
    this.chunkTilesNode.value = this.gpu.chunkTiles.attribute
    this.listedChunksNode.value = this.gpu.listedChunks.attribute
    this.tilesNode.value = this.gpu.tiles.attribute
    for (let index = this.chunkCapacity - 1; index >= 0; index--) {
      this.freeChunks.push(index)
    }
    return this.gpu
  }

  private materialOf(format: QuadFormat): NodeMaterial {
    const quadVertex = wgslFn(vertexShaderOf(format), [wgsl(QUAD_STRUCT), wgsl(format.readQuad)])
    const placed = (quadVertex({
      vertex: vertexIndex,
      quads: this.quadsNode,
      chunkTiles: this.chunkTilesNode,
      listedChunks: this.listedChunksNode,
      tiles: this.tilesNode,
      sight: this.sight,
      anchorFromCamera: this.anchorFromCamera
    }) as unknown as PlacedQuadNode).toVar('placedQuad')
    const material = new NodeMaterial()
    material.vertexNode = placed.element(0)
    material.fragmentNode = varying(placed.element(1), 'quadColor')
    return material
  }
}

/**
 * What the layer reads of the matrix its vertex function returns: its first column is the corner's place on the screen,
 * its second the corner's colour. three.js leaves a native function's result untyped.
 */
interface PlacedQuadNode {
  toVar(name: string): PlacedQuadNode
  element(column: number): Node
}

function wordsType(words: number): 'uvec2' | 'uvec4' {
  return words === 2 ? 'uvec2' : 'uvec4'
}

// Bound until the layer has a device to make its buffers on.
function placeholderOf(itemSize: number): StorageBufferAttribute {
  return new StorageBufferAttribute(new Uint32Array(itemSize), itemSize)
}

// three.js binds the buffer it has on record for an attribute and makes none of its own, so the attribute needs no copy
// of the buffer's contents.
function boundBuffer(backend: Backend, device: GPUDevice, words: number): OwnedBuffer {
  const buffer = device.createBuffer({ size: words * BYTES_PER_WORD, usage: BUFFER_STORAGE | BUFFER_COPY_DST | BUFFER_COPY_SRC })
  const attribute = new StorageBufferAttribute(new Uint32Array(1), 1)
  backend.get(attribute).buffer = buffer
  return { attribute, buffer }
}

function grownTo(words: Uint32Array, length: number): Uint32Array<ArrayBuffer> {
  const grown = new Uint32Array(length)
  grown.set(words)
  return grown
}

const QUAD_STRUCT = `
struct Quad {
  origin: vec3<f32>,
  edgeU: vec3<f32>,
  edgeV: vec3<f32>,
  color: vec3<f32>,
  holeBlock: i32,
}
`

function vertexShaderOf(format: QuadFormat): string {
  const words = format.wordsPerQuad
  const wordsOf = words === 2 ? 'vec4<u32>((*quads)[quad], 0u, 0u)' : '(*quads)[quad]'
  return `
fn quadVertex(vertex: u32, quads: ptr<storage, array<vec${words}<u32>>, read>, chunkTiles: ptr<storage, array<u32>, read>,
    listedChunks: ptr<storage, array<u32>, read>, tiles: ptr<storage, array<vec4<u32>>, read>, sight: mat4x4<f32>,
    anchorFromCamera: vec3<f32>) -> mat4x4<f32> {
  var cornerOfVertex = array<u32, 6>(0u, 1u, 2u, 0u, 2u, 3u);
  var placed = mat4x4<f32>(vec4<f32>(2.0, 2.0, 2.0, 1.0), vec4<f32>(0.0), vec4<f32>(0.0), vec4<f32>(0.0));
  let listedQuad = vertex / ${VERTICES_PER_QUAD}u;
  let corner = cornerOfVertex[vertex % ${VERTICES_PER_QUAD}u];
  let chunk = (*listedChunks)[listedQuad / ${QUADS_PER_CHUNK}u];
  let chunkTile = (*chunkTiles)[chunk];
  let quadInChunk = listedQuad % ${QUADS_PER_CHUNK}u;
  if (quadInChunk >= (chunkTile >> ${SLOT_BITS}u)) {
    return placed;
  }
  let slot = chunkTile & ${SLOT_MASK}u;
  let quad = chunk * ${QUADS_PER_CHUNK}u + quadInChunk;
  let read = readQuad(${wordsOf}, corner);
  let tile = slot * ${TILE_TEXELS}u;
  if (read.holeBlock >= 0) {
    let mask = (*tiles)[tile + ${HOLE_MASK_TEXEL}u + u32(read.holeBlock >> 7)];
    if (((mask[(read.holeBlock >> 5) & 3] >> u32(read.holeBlock & 31)) & 1u) == 1u) {
      return placed;
    }
  }
  let place = bitcast<vec3<f32>>((*tiles)[tile + ${PLACE_TEXEL}u].xyz);
  let step = bitcast<vec3<f32>>((*tiles)[tile + ${STEP_TEXEL}u].xyz);
  let steps = read.origin + select(vec3<f32>(0.0), read.edgeU, corner == 1u || corner == 2u) + select(vec3<f32>(0.0), read.edgeV, corner >= 2u);
  placed[0] = sight * vec4<f32>(place + steps * step + anchorFromCamera, 1.0);
  placed[1] = vec4<f32>(read.color, 1.0);
  return placed;
}
`
}
