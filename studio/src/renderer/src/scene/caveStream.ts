import { Group, type Box3 } from 'three'
import type { Share } from '../map/census'
import type { CameraLink, ViewportContent } from '../studio/SceneViewport'
import { CameraSight } from './cameraSight'
import { INTS_PER_BLOCK, type BlockScene } from './sceneDecoding'
import type { SceneMesh } from './sceneMesh'
import { planCover, type DrawnTile, type TileState } from './terrainCover'
import { blocksPerColumn, originXOf, originZOf, tileKey, type ColumnArea, type TerrainTile } from './terrainTiles'

/** The coarsest level the bridge carves caves at: its cells are a chunk wide (Iris WorldCaveTile). */
export const COARSEST_CAVE_LEVEL = 4

export interface CaveStreamOptions {
  fetchTile(tile: TerrainTile, signal: AbortSignal): Promise<BlockScene>
  buildMesh(scene: BlockScene): Promise<SceneMesh>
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

const TILES_IN_FLIGHT = 6
// Carved tiles kept for going back, beyond the ones in sight.
const KEPT_TILES = 384

interface DrawnCave {
  holes: string
  placed: Group
  mesh: SceneMesh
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
  private readonly carved = new Map<string, { tile: TerrainTile; scene: BlockScene; usedAt: number }>()
  private readonly loading = new Map<string, AbortController>()
  private readonly drawn = new Map<string, DrawnCave>()
  private readonly building = new Set<string>()
  private wanted: TerrainTile[] = []
  private draws: DrawnTile[] = []
  private camera: CameraLink | null = null
  private plannedFrame: number | null = null
  private clock = 0
  private disposed = false

  constructor(private readonly options: CaveStreamOptions) {
    this.content = { object: this.group, bounds: options.bounds, isGround: true, follow: (camera) => this.follow(camera) }
  }

  dispose(): void {
    this.disposed = true
    if (this.plannedFrame !== null) {
      cancelAnimationFrame(this.plannedFrame)
    }
    this.loading.forEach((loading) => loading.abort())
    this.drawn.forEach((drawn) => drawn.mesh.dispose())
    this.drawn.clear()
  }

  private follow(camera: CameraLink): () => void {
    this.camera = camera
    const stop = camera.onMoved(() => this.planNextFrame())
    this.planNextFrame()
    return () => {
      stop()
      this.camera = null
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
    const sight = new CameraSight(this.camera.view(), this.options.floorY, this.options.topY)
    const stateOf = (tile: TerrainTile): TileState => (this.carved.has(tileKey(tile)) ? 'fresh' : 'none')
    const cover = planCover(sight, stateOf, COARSEST_CAVE_LEVEL)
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
          this.carved.set(key, { tile, scene, usedAt: this.clock })
        }
      })
      .catch((failure: Error) => !loading.signal.aborted && this.options.onError(failure.message))
      .finally(() => {
        if (this.loading.get(key) === loading) {
          this.loading.delete(key)
        }
        if (!this.disposed) {
          this.planNextFrame()
        }
      })
  }

  // A tile's mesh is built again when the cells finer tiles take from it change; the old one stays until then.
  private redraw(): void {
    const drawnKeys = new Set<string>()
    for (const draw of this.draws) {
      const key = tileKey(draw.tile)
      drawnKeys.add(key)
      const holes = JSON.stringify(draw.holes)
      if (this.drawn.get(key)?.holes !== holes) {
        this.build(draw, key, holes)
      }
    }
    for (const [key, drawn] of this.drawn) {
      if (!drawnKeys.has(key)) {
        drawn.mesh.dispose()
        this.drawn.delete(key)
      }
    }
    this.group.clear()
    this.drawn.forEach((drawn) => this.group.add(drawn.placed))
    this.camera?.redraw()
    this.options.onChange(this.wanted.length, this.bandShares())
  }

  private build(draw: DrawnTile, key: string, holes: string): void {
    const signature = key + holes
    const kept = this.carved.get(key)
    if (kept === undefined || this.building.has(signature)) {
      return
    }
    this.building.add(signature)
    this.options
      .buildMesh(withoutColumns(kept.scene, draw.holes))
      .then((mesh) => {
        const stillDrawn = this.draws.some((other) => tileKey(other.tile) === key && JSON.stringify(other.holes) === holes)
        if (this.disposed || !stillDrawn) {
          mesh.dispose()
          return
        }
        this.drawn.get(key)?.mesh.dispose()
        this.drawn.set(key, { holes, mesh, placed: placed(mesh, draw.tile, this.options.floorY) })
        this.redraw()
      })
      .catch((failure: Error) => this.options.onError(failure.message))
      .finally(() => this.building.delete(signature))
  }

  private bandShares(): Share[] {
    const counts = new Map<string, number>()
    let total = 0
    for (const draw of this.draws) {
      const scene = this.carved.get(tileKey(draw.tile))?.scene
      if (scene === undefined) {
        continue
      }
      const cellArea = blocksPerColumn(draw.tile.level) ** 2
      for (let offset = 3; offset < scene.blocks.length; offset += INTS_PER_BLOCK) {
        const block = scene.palette[scene.blocks[offset]]
        counts.set(block, (counts.get(block) ?? 0) + cellArea)
        total += cellArea
      }
    }
    return CAVE_BANDS.flatMap((band) => {
      const count = counts.get(band.block) ?? 0
      return count === 0 ? [] : [{ subject: { kind: 'HEIGHT' as const, key: band.block, name: band.name }, color: band.color, fraction: count / total }]
    })
  }

  private forgetOldest(): void {
    const inSight = new Set(this.draws.map((draw) => tileKey(draw.tile)))
    const spare = [...this.carved.entries()].filter(([key]) => !inSight.has(key)).sort(([, a], [, b]) => a.usedAt - b.usedAt)
    for (const [key] of spare.slice(0, Math.max(0, spare.length - KEPT_TILES))) {
      this.carved.delete(key)
    }
  }
}

/** The scene without the cells in {@code holes}, which finer tiles draw. */
export function withoutColumns(scene: BlockScene, holes: ColumnArea[]): BlockScene {
  if (holes.length === 0) {
    return scene
  }
  const kept: number[] = []
  for (let offset = 0; offset < scene.blocks.length; offset += INTS_PER_BLOCK) {
    const x = scene.blocks[offset]
    const z = scene.blocks[offset + 2]
    const inHole = holes.some((hole) => x >= hole.fromColumn && x < hole.toColumn && z >= hole.fromRow && z < hole.toRow)
    if (!inHole) {
      kept.push(x, scene.blocks[offset + 1], z, scene.blocks[offset + 3])
    }
  }
  return { ...scene, blocks: Int32Array.from(kept) }
}

/** The mesh of a tile's scene where its tile lies, its cells scaled to the blocks they stand for. */
function placed(mesh: SceneMesh, tile: TerrainTile, floorY: number): Group {
  const holder = new Group()
  holder.add(mesh.content.object)
  holder.position.set(originXOf(tile), floorY, originZOf(tile))
  holder.scale.setScalar(blocksPerColumn(tile.level))
  return holder
}
