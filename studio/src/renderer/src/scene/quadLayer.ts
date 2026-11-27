import { Box3, BufferAttribute, BufferGeometry, Frustum, Matrix4, Mesh, MeshBasicMaterial, Vector3, type Camera, type Vector3Tuple, type WebGLRenderer } from 'three'

/** How a layer's quads are packed: the words each takes and the GLSL that reads one. */
export interface QuadFormat {
  wordsPerQuad: 2 | 4
  /**
   * GLSL defining {@code Quad readQuad(uvec4 words, int corner)}, of which only the first {@link wordsPerQuad} words are
   * set. A quad's corners are its origin, then along edgeU, then along both edges, then along edgeV, going
   * counter-clockwise seen from its front; all in the steps of its tile. Its colour is the one at {@code corner}.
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

const QUADS_PER_ROW = 4096
const QUAD_ROW_SHIFT = 12
const ROWS_PER_PAGE = 1024
// A tile's quads go in runs of this many, so a tile taken out leaves room any other tile can use, and a page never needs compacting.
const QUADS_PER_CHUNK = 2048
const CHUNKS_PER_ROW = QUADS_PER_ROW / QUADS_PER_CHUNK
const CHUNKS_PER_PAGE = ROWS_PER_PAGE * CHUNKS_PER_ROW
const VERTICES_PER_QUAD = 6
const MOST_TILES = 4096
const MOST_PAGES = 64
const TILE_TEXELS = 4
const PLACE_TEXEL = 0
const STEP_TEXEL = 1
const HOLE_MASK_TEXEL = 2
const QUAD_UNIT = 0
const TILE_UNIT = 1
const CHUNK_UNIT = 2
const CHUNK_SHIFT = 11

interface Chunk {
  page: Page
  index: number
  quads: number
}

interface Page {
  index: number
  texture: WebGLTexture
  freeChunks: number[]
  firsts: Int32Array
  counts: Int32Array
  draws: number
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

interface Gpu {
  gl: WebGL2RenderingContext
  program: WebGLProgram
  emptyVertices: WebGLVertexArrayObject
  tileTexture: WebGLTexture
  chunkTiles: WebGLTexture
  multiDraw: { multiDrawArraysWEBGL(mode: number, firsts: Int32Array, firstsOffset: number, counts: Int32Array, countsOffset: number, drawCount: number): void } | null
  uniforms: Record<'projection' | 'viewRotation' | 'anchorFromCamera' | 'quads' | 'tiles' | 'chunkTiles' | 'page', WebGLUniformLocation>
}

/**
 * Quads drawn straight from a texture of a few bytes each: the vertex shader builds a quad's corners from its packed
 * words, so the GPU holds no corners, colours or indices per tile, a tenth of what a mesh takes. Tiles' quads live in
 * fixed runs of a few big textures that tiles coming and going reuse, so the driver never holds on to freed buffers;
 * the tiles in sight are drawn with one call per texture.
 *
 * The layer draws itself while three.js draws its {@link object} among the opaque objects, through three's own GL
 * state so three's view of the state stays right.
 */
export class QuadLayer {
  readonly object: Mesh
  private readonly tiles = new Map<number, Tile>()
  private readonly freeSlots: number[] = []
  private readonly pages: Page[] = []
  private readonly uploads: Upload[] = []
  private readonly slotTexels = new Map<number, Uint32Array>()
  private readonly changedSlots = new Set<number>()
  private readonly drawState = new MeshBasicMaterial()
  private readonly frustum = new Frustum()
  private readonly sight = new Matrix4()
  private readonly viewRotation = new Matrix4()
  private anchor: Vector3Tuple | null = null
  private nextSlot = 0
  private gpu: Gpu | null = null
  private disposed = false

  constructor(private readonly format: QuadFormat) {
    const geometry = new BufferGeometry()
    geometry.setAttribute('position', new BufferAttribute(new Float32Array(9), 3))
    this.object = new Mesh(geometry, new MeshBasicMaterial({ colorWrite: false, depthWrite: false }))
    this.object.frustumCulled = false
    this.object.matrixAutoUpdate = false
    this.object.raycast = () => {}
    this.object.onBeforeRender = (renderer, _scene, camera) => this.draw(renderer, camera)
  }

  /** The bytes the layer's textures of quads take on the GPU. */
  get gpuBytes(): number {
    return this.pages.length * QUADS_PER_ROW * ROWS_PER_PAGE * this.format.wordsPerQuad * 4
  }

  /** Takes {@code quads}, packed in this layer's format, to draw from the next frame on. */
  add(quads: Uint32Array, place: QuadTile): QuadHandle {
    const slot = this.takeSlot()
    const handle: QuadHandle = { slot }
    const tile: Tile = { handle, chunks: [], bounds: place.bounds.clone(), shown: true }
    this.tiles.set(slot, tile)
    this.anchor ??= place.origin.map(Math.round) as Vector3Tuple
    const texels = new Uint32Array(TILE_TEXELS * 4)
    const fromAnchor = place.origin.map((value, axis) => value - this.anchor![axis])
    texels.set(new Uint32Array(new Float32Array([...fromAnchor, 0]).buffer), PLACE_TEXEL * 4)
    texels.set(new Uint32Array(new Float32Array([...place.scale, 0]).buffer), STEP_TEXEL * 4)
    this.slotTexels.set(slot, texels)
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
    const texels = this.slotTexels.get(handle.slot)
    if (texels === undefined) {
      return
    }
    const masked = texels.subarray(HOLE_MASK_TEXEL * 4, HOLE_MASK_TEXEL * 4 + HOLE_MASK_WORDS)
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
    this.slotTexels.delete(handle.slot)
    this.changedSlots.delete(handle.slot)
    this.freeSlots.push(handle.slot)
    tile.chunks.forEach((chunk) => chunk.page.freeChunks.push(chunk.index))
    tile.chunks.length = 0
    this.dropEmptyLastPages()
    const pending = this.uploads.findIndex((upload) => upload.tile === tile)
    if (pending >= 0) {
      this.uploads.splice(pending, 1)
    }
  }

  dispose(): void {
    this.disposed = true
    this.object.geometry.dispose()
    ;(this.object.material as MeshBasicMaterial).dispose()
    this.drawState.dispose()
    this.uploads.length = 0
    this.tiles.clear()
    if (this.gpu === null) {
      return
    }
    const { gl } = this.gpu
    this.pages.forEach((page) => gl.deleteTexture(page.texture))
    gl.deleteTexture(this.gpu.tileTexture)
    gl.deleteTexture(this.gpu.chunkTiles)
    gl.deleteProgram(this.gpu.program)
    gl.deleteVertexArray(this.gpu.emptyVertices)
    this.pages.length = 0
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

  private draw(renderer: WebGLRenderer, camera: Camera): void {
    if (this.disposed) {
      return
    }
    const gpu = this.gpuOf(renderer)
    const { gl } = gpu
    renderer.state.setMaterial(this.drawState, false, 0)
    renderer.state.useProgram(gpu.program)
    // Packed quads are read as they are, whatever three last unpacked a picture with.
    resetUnpacking(gl)
    this.uploadPending(renderer, gpu)
    this.uploadChangedTiles(renderer, gpu)
    this.listTilesInSight(camera)
    gl.bindVertexArray(gpu.emptyVertices)
    this.setCamera(gpu, camera)
    renderer.state.activeTexture(gl.TEXTURE0 + TILE_UNIT)
    renderer.state.bindTexture(gl.TEXTURE_2D, gpu.tileTexture)
    renderer.state.activeTexture(gl.TEXTURE0 + CHUNK_UNIT)
    renderer.state.bindTexture(gl.TEXTURE_2D, gpu.chunkTiles)
    for (const page of this.pages) {
      if (page.draws === 0) {
        continue
      }
      gl.uniform1i(gpu.uniforms.page, page.index)
      renderer.state.activeTexture(gl.TEXTURE0 + QUAD_UNIT)
      renderer.state.bindTexture(gl.TEXTURE_2D, page.texture)
      if (gpu.multiDraw !== null) {
        gpu.multiDraw.multiDrawArraysWEBGL(gl.TRIANGLES, page.firsts, 0, page.counts, 0, page.draws)
        continue
      }
      for (let draw = 0; draw < page.draws; draw++) {
        gl.drawArrays(gl.TRIANGLES, page.firsts[draw], page.counts[draw])
      }
    }
    gl.bindVertexArray(null)
  }

  private setCamera(gpu: Gpu, camera: Camera): void {
    const { gl, uniforms } = gpu
    const anchor = this.anchor ?? [0, 0, 0]
    const position = new Vector3().setFromMatrixPosition(camera.matrixWorld)
    this.viewRotation.copy(camera.matrixWorldInverse).setPosition(0, 0, 0)
    gl.uniformMatrix4fv(uniforms.projection, false, camera.projectionMatrix.elements)
    gl.uniformMatrix4fv(uniforms.viewRotation, false, this.viewRotation.elements)
    gl.uniform3f(uniforms.anchorFromCamera, anchor[0] - position.x, anchor[1] - position.y, anchor[2] - position.z)
    gl.uniform1i(uniforms.quads, QUAD_UNIT)
    gl.uniform1i(uniforms.tiles, TILE_UNIT)
    gl.uniform1i(uniforms.chunkTiles, CHUNK_UNIT)
  }

  // Runs of one tile that follow each other in a page are drawn as one.
  private listTilesInSight(camera: Camera): void {
    this.sight.multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse)
    this.frustum.setFromProjectionMatrix(this.sight)
    this.pages.forEach((page) => (page.draws = 0))
    for (const tile of this.tiles.values()) {
      if (!tile.shown || tile.chunks.length === 0 || !this.frustum.intersectsBox(tile.bounds)) {
        continue
      }
      for (const chunk of tile.chunks) {
        addDraw(chunk.page, chunk.index * QUADS_PER_CHUNK * VERTICES_PER_QUAD, chunk.quads * VERTICES_PER_QUAD)
      }
    }
  }

  private uploadPending(renderer: WebGLRenderer, gpu: Gpu): void {
    if (this.uploads.length === 0) {
      return
    }
    const { gl } = gpu
    for (const { tile, quads } of this.uploads.splice(0)) {
      const words = this.format.wordsPerQuad
      const quadCount = quads.length / words
      for (let first = 0; first < quadCount; first += QUADS_PER_CHUNK) {
        const chunk = this.takeChunk(renderer, gpu, Math.min(QUADS_PER_CHUNK, quadCount - first))
        tile.chunks.push(chunk)
        renderer.state.activeTexture(gl.TEXTURE0 + QUAD_UNIT)
        renderer.state.bindTexture(gl.TEXTURE_2D, chunk.page.texture)
        const firstQuad = chunk.index * QUADS_PER_CHUNK
        gl.texSubImage2D(gl.TEXTURE_2D, 0, firstQuad % QUADS_PER_ROW, firstQuad >> QUAD_ROW_SHIFT, chunk.quads, 1, this.integerFormat(gl), gl.UNSIGNED_INT, quads, first * words)
        renderer.state.activeTexture(gl.TEXTURE0 + CHUNK_UNIT)
        renderer.state.bindTexture(gl.TEXTURE_2D, gpu.chunkTiles)
        gl.texSubImage2D(gl.TEXTURE_2D, 0, chunk.index, chunk.page.index, 1, 1, gl.RED_INTEGER, gl.UNSIGNED_SHORT, Uint16Array.of(tile.handle.slot))
      }
    }
  }

  // Pages are dropped from the end only, so every other page keeps its place in the table of chunks' tiles.
  private dropEmptyLastPages(): void {
    let last = this.pages.at(-1)
    while (last !== undefined && last.freeChunks.length === CHUNKS_PER_PAGE) {
      this.pages.pop()
      this.gpu?.gl.deleteTexture(last.texture)
      last = this.pages.at(-1)
    }
  }

  private uploadChangedTiles(renderer: WebGLRenderer, gpu: Gpu): void {
    if (this.changedSlots.size === 0) {
      return
    }
    const { gl } = gpu
    renderer.state.activeTexture(gl.TEXTURE0 + TILE_UNIT)
    renderer.state.bindTexture(gl.TEXTURE_2D, gpu.tileTexture)
    for (const slot of this.changedSlots) {
      gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, slot, TILE_TEXELS, 1, gl.RGBA_INTEGER, gl.UNSIGNED_INT, this.slotTexels.get(slot)!)
    }
    this.changedSlots.clear()
  }

  private takeChunk(renderer: WebGLRenderer, gpu: Gpu, quads: number): Chunk {
    let page = this.pages.find((candidate) => candidate.freeChunks.length > 0)
    if (page === undefined) {
      if (this.pages.length >= MOST_PAGES) {
        throw new Error(`A quad layer holds at most ${MOST_PAGES * CHUNKS_PER_PAGE * QUADS_PER_CHUNK} quads`)
      }
      page = this.newPage(renderer, gpu)
      this.pages.push(page)
    }
    return { page, index: page.freeChunks.pop()!, quads }
  }

  private newPage(renderer: WebGLRenderer, gpu: Gpu): Page {
    const { gl } = gpu
    const texture = gl.createTexture()!
    renderer.state.bindTexture(gl.TEXTURE_2D, texture)
    gl.texStorage2D(gl.TEXTURE_2D, 1, this.format.wordsPerQuad === 2 ? gl.RG32UI : gl.RGBA32UI, QUADS_PER_ROW, ROWS_PER_PAGE)
    setNearest(gl)
    // Taken from the end, so the first chunks handed out lie first and a tile's runs follow each other.
    const freeChunks = Array.from({ length: CHUNKS_PER_PAGE }, (_, index) => CHUNKS_PER_PAGE - 1 - index)
    return { index: this.pages.length, texture, freeChunks, firsts: new Int32Array(CHUNKS_PER_PAGE), counts: new Int32Array(CHUNKS_PER_PAGE), draws: 0 }
  }

  private integerFormat(gl: WebGL2RenderingContext): number {
    return this.format.wordsPerQuad === 2 ? gl.RG_INTEGER : gl.RGBA_INTEGER
  }

  private gpuOf(renderer: WebGLRenderer): Gpu {
    const gl = renderer.getContext() as WebGL2RenderingContext
    if (this.gpu !== null && this.gpu.gl === gl) {
      return this.gpu
    }
    if (this.gpu !== null) {
      throw new Error('A quad layer is drawn by one renderer only')
    }
    const program = linkProgram(gl, vertexShaderOf(this.format), FRAGMENT_SHADER)
    const tileTexture = gl.createTexture()!
    renderer.state.activeTexture(gl.TEXTURE0 + TILE_UNIT)
    renderer.state.bindTexture(gl.TEXTURE_2D, tileTexture)
    gl.texStorage2D(gl.TEXTURE_2D, 1, gl.RGBA32UI, TILE_TEXELS, MOST_TILES)
    setNearest(gl)
    const chunkTiles = gl.createTexture()!
    renderer.state.activeTexture(gl.TEXTURE0 + CHUNK_UNIT)
    renderer.state.bindTexture(gl.TEXTURE_2D, chunkTiles)
    gl.texStorage2D(gl.TEXTURE_2D, 1, gl.R16UI, CHUNKS_PER_PAGE, MOST_PAGES)
    setNearest(gl)
    const location = (name: string): WebGLUniformLocation => gl.getUniformLocation(program, name)!
    const names = ['projection', 'viewRotation', 'anchorFromCamera', 'quads', 'tiles', 'chunkTiles', 'page'] as const
    this.gpu = {
      gl,
      program,
      emptyVertices: gl.createVertexArray()!,
      tileTexture,
      chunkTiles,
      multiDraw: gl.getExtension('WEBGL_multi_draw'),
      uniforms: Object.fromEntries(names.map((name) => [name, location(name)])) as Gpu['uniforms']
    }
    return this.gpu
  }
}

function addDraw(page: Page, first: number, count: number): void {
  const last = page.draws - 1
  if (last >= 0 && page.firsts[last] + page.counts[last] === first) {
    page.counts[last] += count
    return
  }
  page.firsts[page.draws] = first
  page.counts[page.draws] = count
  page.draws++
}

function setNearest(gl: WebGL2RenderingContext): void {
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST)
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST)
}

function resetUnpacking(gl: WebGL2RenderingContext): void {
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false)
  gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false)
  gl.pixelStorei(gl.UNPACK_ALIGNMENT, 4)
}

function vertexShaderOf(format: QuadFormat): string {
  return `#version 300 es
precision highp float;
precision highp int;
precision highp usampler2D;
uniform usampler2D quads;
uniform usampler2D tiles;
uniform usampler2D chunkTiles;
uniform int page;
uniform mat4 projection;
uniform mat4 viewRotation;
uniform vec3 anchorFromCamera;
out vec3 vColor;
struct Quad {
  vec3 origin;
  vec3 edgeU;
  vec3 edgeV;
  vec3 color;
  int holeBlock;
};
${format.readQuad}
const int CORNER_OF_VERTEX[6] = int[6](0, 1, 2, 0, 2, 3);
void main() {
  int quadIndex = gl_VertexID / ${VERTICES_PER_QUAD};
  int corner = CORNER_OF_VERTEX[gl_VertexID - quadIndex * ${VERTICES_PER_QUAD}];
  Quad quad = readQuad(texelFetch(quads, ivec2(quadIndex & ${QUADS_PER_ROW - 1}, quadIndex >> ${QUAD_ROW_SHIFT}), 0), corner);
  int slot = int(texelFetch(chunkTiles, ivec2(quadIndex >> ${CHUNK_SHIFT}, page), 0).r);
  vColor = quad.color;
  if (quad.holeBlock >= 0) {
    uvec4 mask = texelFetch(tiles, ivec2(${HOLE_MASK_TEXEL} + (quad.holeBlock >> 7), slot), 0);
    if (((mask[(quad.holeBlock >> 5) & 3] >> uint(quad.holeBlock & 31)) & 1u) == 1u) {
      gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
      return;
    }
  }
  vec3 place = uintBitsToFloat(texelFetch(tiles, ivec2(${PLACE_TEXEL}, slot), 0).xyz);
  vec3 step = uintBitsToFloat(texelFetch(tiles, ivec2(${STEP_TEXEL}, slot), 0).xyz);
  vec3 steps = quad.origin + (corner == 1 || corner == 2 ? quad.edgeU : vec3(0.0)) + (corner >= 2 ? quad.edgeV : vec3(0.0));
  gl_Position = projection * viewRotation * vec4(place + steps * step + anchorFromCamera, 1.0);
}
`
}

const FRAGMENT_SHADER = `#version 300 es
precision highp float;
in vec3 vColor;
out vec4 fragColor;
void main() {
  fragColor = vec4(vColor, 1.0);
}
`

function linkProgram(gl: WebGL2RenderingContext, vertexSource: string, fragmentSource: string): WebGLProgram {
  const program = gl.createProgram()!
  gl.attachShader(program, compileShader(gl, gl.VERTEX_SHADER, vertexSource))
  gl.attachShader(program, compileShader(gl, gl.FRAGMENT_SHADER, fragmentSource))
  gl.linkProgram(program)
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
    throw new Error(`Quad shaders did not link: ${gl.getProgramInfoLog(program)}`)
  }
  return program
}

function compileShader(gl: WebGL2RenderingContext, type: number, source: string): WebGLShader {
  const shader = gl.createShader(type)!
  gl.shaderSource(shader, source)
  gl.compileShader(shader)
  if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
    throw new Error(`Quad shader did not compile: ${gl.getShaderInfoLog(shader)}`)
  }
  return shader
}
