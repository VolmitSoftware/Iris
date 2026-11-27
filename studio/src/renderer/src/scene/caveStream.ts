import { Box3, Group, Vector3 } from 'three'
import type { Share } from '../map/census'
import type { CameraLink, ViewportContent } from '../studio/SceneViewport'
import { CameraSight } from './cameraSight'
import { caveQuadFormat, holeMaskOf, type CaveCells } from './caveMesh'
import { CaveMeshWorkers } from './caveMeshWorkers'
import { QuadLayer, type QuadHandle } from './quadLayer'
import { INTS_PER_BLOCK, type CaveScene } from './sceneDecoding'
import { planCover, type CoverBudget, type DrawnTile, type TileState } from './terrainCover'
import { blocksPerColumn, originXOf, originZOf, tileKey, type TerrainTile } from './terrainTiles'

/** The coarsest level the bridge carves caves at: its cells are a chunk wide (Iris WorldCaveTile). */
export const COARSEST_CAVE_LEVEL = 4

export interface CaveStreamOptions {
  fetchTile(tile: TerrainTile, signal: AbortSignal): Promise<CaveScene>
  /** The box the camera frames when the caves are first shown. */
  bounds: Box3
  /** The heights caves are looked for between: the dimension's bottom, where a tile's lowest cell lies, and a top. */
  floorY: number
  topY: number
  /** Told whenever the tiles drawn or the number still on their way change, with how much of the drawn caves lies in each band of heights. */
  onChange(pending: number, shares: Share[]): void
  onError(message: string): void
}

/**
 * The colour of each band of heights the caves are drawn in, from the highest down, as the bridge colours them
 * (Iris WorldCaveTile).
 */
const CAVE_BANDS: readonly { block: string; name: string; color: number }[] = [
  { block: 'minecraft:yellow_concrete', name: 'Y 64 and up', color: 0xf1af15 },
  { block: 'minecraft:orange_concrete', name: 'Y 32 to 63', color: 0xe06101 },
  { block: 'minecraft:red_concrete', name: 'Y 0 to 31', color: 0x8e2121 },
  { block: 'minecraft:magenta_concrete', name: 'Y −32 to −1', color: 0xa9309f },
  { block: 'minecraft:purple_concrete', name: 'Y −64 to −33', color: 0x64209c },
  { block: 'minecraft:blue_concrete', name: 'Below Y −64', color: 0x2c2e8f }
]

// A cave tile is a solid in 3D with many times the faces of a terrain tile, so detail stops once a cell is a few pixels wide.
const CAVE_BUDGET: CoverBudget = { mostColumnPixels: 2, mostColumnsPerPixel: 1, mostTilesInSight: 48 }
const TILES_IN_FLIGHT = 6
const PLAN_INTERVAL_MILLISECONDS = 100
const MISSING_BAND_COLOR = 0xff00ff
const MISSING_BAND = CAVE_BANDS.length
// Carved tiles kept for going back, beyond the ones in sight.
const KEPT_TILES = 384

/** A tile carved on the server: its cells until their quads are built, then only the quads, kept on the GPU. */
interface CarvedTile {
  tile: TerrainTile
  cells: CaveCells | null
  quads: QuadHandle | null
  /** How many blocks of ground each band's cells stand over, counted once when the tile arrives. */
  bandBlocks: Map<string, number>
  usedAt: number
}


/**
 * The caves where the camera looks, carved tile by tile on the server and picked the way the terrain picks its tiles
 * (planCover): a backdrop of coarse tiles out to the horizon and finer ones where their cells would look wider than a
 * pixel. A coarser tile leaves out the cells finer tiles draw, and tiles carved before stay kept, so going back is
 * instant.
 */
export class CaveStream {
  readonly content: ViewportContent
  private readonly group = new Group()
  private readonly quads = new QuadLayer(caveQuadFormat([...CAVE_BANDS.map((band) => band.color), MISSING_BAND_COLOR]))
  private readonly carved = new Map<string, CarvedTile>()
  private readonly workers = new CaveMeshWorkers()
  private readonly loading = new Map<string, AbortController>()
  private readonly building = new Set<string>()
  private wanted: TerrainTile[] = []
  private draws: DrawnTile[] = []
  private camera: CameraLink | null = null
  private plannedFrame: number | null = null
  private clock = 0
  private plannedAt = -Infinity
  private planTimer: ReturnType<typeof setTimeout> | null = null
  private disposed = false

  constructor(private readonly options: CaveStreamOptions) {
    this.group.matrixAutoUpdate = false
    this.group.add(this.quads.object)
    this.content = { object: this.group, bounds: options.bounds, isGround: true, follow: (camera) => this.follow(camera) }
  }

  dispose(): void {
    this.disposed = true
    if (this.plannedFrame !== null) {
      cancelAnimationFrame(this.plannedFrame)
    }
    if (this.planTimer !== null) {
      clearTimeout(this.planTimer)
    }
    this.loading.forEach((loading) => loading.abort())
    this.workers.dispose()
    this.carved.clear()
    this.quads.dispose()
  }

  private follow(camera: CameraLink): () => void {
    this.camera = camera
    const stop = camera.onMoved(() => this.requestPlan())
    this.planNextFrame()
    return () => {
      stop()
      this.camera = null
    }
  }

  // The camera moves and tiles arrive many times a frame, and a plan of hundreds of tiles takes milliseconds: planning
  // at most every so often keeps up with both without spending each frame on it.
  private requestPlan(): void {
    const wait = this.plannedAt + PLAN_INTERVAL_MILLISECONDS - performance.now()
    if (wait <= 0) {
      this.planNextFrame()
      return
    }
    if (this.planTimer === null) {
      this.planTimer = setTimeout(() => {
        this.planTimer = null
        this.planNextFrame()
      }, wait)
    }
  }

  private planNextFrame(): void {
    if (this.plannedFrame !== null || this.disposed) {
      return
    }
    this.plannedFrame = requestAnimationFrame(() => {
      this.plannedFrame = null
      this.plan()
    })
  }

  private plan(): void {
    if (this.camera === null) {
      return
    }
    this.plannedAt = performance.now()
    const sight = new CameraSight(this.camera.view(), this.options.floorY, this.options.topY)
    const stateOf = (tile: TerrainTile): TileState => (this.carved.has(tileKey(tile)) ? 'fresh' : 'none')
    const cover = planCover(sight, stateOf, COARSEST_CAVE_LEVEL, undefined, CAVE_BUDGET)
    this.clock++
    this.draws = cover.draws
    this.wanted = cover.wanted
    for (const draw of cover.draws) {
      const kept = this.carved.get(tileKey(draw.tile))
      if (kept !== undefined) {
        kept.usedAt = this.clock
      }
    }
    this.cancelUnwanted()
    this.loadWanted()
    this.redraw()
    this.forgetOldest()
  }

  private cancelUnwanted(): void {
    const wantedKeys = new Set(this.wanted.map(tileKey))
    for (const [key, loading] of this.loading) {
      if (!wantedKeys.has(key)) {
        loading.abort()
        this.loading.delete(key)
      }
    }
  }

  private loadWanted(): void {
    for (const tile of this.wanted) {
      if (this.loading.size >= TILES_IN_FLIGHT) {
        return
      }
      const key = tileKey(tile)
      if (!this.carved.has(key) && !this.loading.has(key)) {
        this.load(tile, key)
      }
    }
  }

  private load(tile: TerrainTile, key: string): void {
    const loading = new AbortController()
    this.loading.set(key, loading)
    this.options
      .fetchTile(tile, loading.signal)
      .then((scene) => {
        if (!loading.signal.aborted) {
          this.carved.set(key, carvedTile(tile, scene, this.clock))
        }
      })
      .catch((failure: Error) => !loading.signal.aborted && this.options.onError(failure.message))
      .finally(() => {
        if (this.loading.get(key) === loading) {
          this.loading.delete(key)
        }
        if (!this.disposed) {
          this.requestPlan()
        }
      })
  }

  // A tile's quads are built once and stay on the GPU while the tile is kept, drawn only while it is in the plan; finer
  // tiles hide parts of it through its hole mask, which costs the GPU nothing to change.
  private redraw(): void {
    const drawnKeys = new Set<string>()
    for (const draw of this.draws) {
      const key = tileKey(draw.tile)
      drawnKeys.add(key)
      const kept = this.carved.get(key)
      if (kept?.quads === null) {
        this.build(key, kept)
        continue
      }
      if (kept !== undefined) {
        this.quads.hideHoleBlocks(kept.quads, holeMaskOf(draw.holes))
      }
    }
    for (const [key, kept] of this.carved) {
      if (kept.quads !== null) {
        this.quads.show(kept.quads, drawnKeys.has(key))
      }
    }
    this.camera?.redraw()
    this.options.onChange(this.wanted.length, this.bandShares())
  }

  // Once built, the cells go: the quads hold all that is drawn of them, in a fraction of the memory.
  private build(key: string, kept: CarvedTile): void {
    const { cells } = kept
    if (cells === null || this.building.has(key)) {
      return
    }
    this.building.add(key)
    this.workers
      .build(cells)
      .then((quads) => {
        if (this.disposed || this.carved.get(key) !== kept) {
          return
        }
        kept.quads = this.placed(quads, kept.tile, cells.size)
        kept.cells = null
        this.redraw()
      })
      .catch((failure: Error) => !this.disposed && this.options.onError(failure.message))
      .finally(() => this.building.delete(key))
  }

  /** A tile's quads where its tile lies, its cells scaled to the blocks they stand for. */
  private placed(quads: Uint32Array, tile: TerrainTile, size: CaveCells['size']): QuadHandle {
    const cellBlocks = blocksPerColumn(tile.level)
    const origin = new Vector3(originXOf(tile), this.options.floorY, originZOf(tile))
    const far = new Vector3(...size).multiplyScalar(cellBlocks).add(origin)
    return this.quads.add(quads, { origin: origin.toArray(), scale: [cellBlocks, cellBlocks, cellBlocks], bounds: new Box3(origin, far) })
  }

  private bandShares(): Share[] {
    const counts = new Map<string, number>()
    let total = 0
    for (const draw of this.draws) {
      this.carved.get(tileKey(draw.tile))?.bandBlocks.forEach((blocks, band) => {
        counts.set(band, (counts.get(band) ?? 0) + blocks)
        total += blocks
      })
    }
    return CAVE_BANDS.flatMap((band) => {
      const count = counts.get(band.block) ?? 0
      return count === 0 ? [] : [{ subject: { kind: 'HEIGHT' as const, key: band.block, name: band.name }, color: band.color, fraction: count / total }]
    })
  }

  private forgetOldest(): void {
    const inSight = new Set(this.draws.map((draw) => tileKey(draw.tile)))
    const spare = [...this.carved.entries()].filter(([key]) => !inSight.has(key)).sort(([, a], [, b]) => a.usedAt - b.usedAt)
    for (const [key, kept] of spare.slice(0, Math.max(0, spare.length - KEPT_TILES))) {
      if (kept.quads !== null) {
        this.quads.remove(kept.quads)
      }
      this.carved.delete(key)
    }
  }
}

/** A tile as it arrives: its cells as the mesh workers read them, and its band counts for the legend. */
function carvedTile(tile: TerrainTile, scene: CaveScene, usedAt: number): CarvedTile {
  const cellArea = blocksPerColumn(tile.level) ** 2
  const cellsPerBand = new Array<number>(scene.palette.length).fill(0)
  for (let offset = 3; offset < scene.blocks.length; offset += INTS_PER_BLOCK) {
    cellsPerBand[scene.blocks[offset]]++
  }
  const bandBlocks = new Map(scene.palette.map((block, index) => [block, cellsPerBand[index] * cellArea]))
  const bands = scene.palette.map((block) => {
    const band = CAVE_BANDS.findIndex((candidate) => candidate.block === block)
    return band < 0 ? MISSING_BAND : band
  })
  return { tile, cells: { blocks: scene.blocks, drawnFaces: scene.drawnFaces, size: scene.max, bands }, quads: null, bandBlocks, usedAt }
}
