/** The shapes the Iris bridge answers with (Iris core, art.arcane.iris.core.studio). */

import type { BlockLook } from '../scene/blockLooks'
import type { CoverLook } from '../scene/coverLooks'

/** WATER is a hydrology feature in the river view, such as a stream or a lake. */
export type LabelKind = 'BIOME' | 'REGION' | 'WATER'

export interface MapLabel {
  kind: LabelKind
  key: string
  name: string
  /** 0xRRGGBB */
  color: number
}

export interface ViewInfo {
  id: string
  label: string
  description: string
  group: string
  groupLabel: string
}

/** A studio view a module of the pack shows (IrisApi StudioView): block scenes such as its objects, or patterns such as its palettes. */
export interface ModuleViewInfo {
  id: string
  label: string
  description: string
}

export interface SceneEntry {
  key: string
  name: string
  /** The folder it is listed under; empty for none. */
  group: string
  variants: number
}

/** A scene view as the server lists it; `editable` when its entries can be edited as nodes, `creatable` when they can also be created and deleted, `baked` when their bake can be timed, `parts` when a block can be traced to the part that placed it. */
export interface SceneViewInfo extends ModuleViewInfo {
  editable: boolean
  creatable: boolean
  baked: boolean
  parts: boolean
  /** The sizes the scenes can be built at, or null when each entry has its own. */
  sizes: SceneSizes | null
  /** Whether each entry has a settings form (a config profile view); absent for the module views. */
  form?: boolean
}

/** One setting of a profile form: its value as the preview uses it, and what it is when nothing is typed. */
export interface ProfileField {
  name: string
  description: string
  kind: 'boolean' | 'integer' | 'decimal' | 'enum'
  value: string | number | boolean
  defaultValue: string | number | boolean
  minimum: number | null
  maximum: number | null
  /** An enum's constants. */
  choices: string[]
  /** Whether the value was typed into the form. */
  changed: boolean
}

/** The settings of a profile as a form, with short lines about it. */
export interface ProfileFormState {
  title: string
  fields: ProfileField[]
  notes: string[]
}

/** The sizes a scene view builds its scenes at, as blocks across, smallest first, and the one shown first (IrisApi SceneSizes). */
export interface SceneSizes {
  blocksAcross: number[]
  opening: number
}

/** One timed bake of a scene entry (IrisApi BakeRun): a time per step, added up over every variant. */
export interface BakeRun {
  variantCount: number
  stages: { label: string; nanos: number }[]
}

/** Where a value sits in a JSON file: member names and element indices from the root. */
export type JsonPath = (string | number)[]

/** An entry's file as the node editor shows it (StudioEditors.EditorState). */
export interface EditorState {
  /** Where it is below the pack folder. */
  file: string
  /** Tells this text from any other; an edit sent with an older one is refused. */
  revision: string
  text: string
  /** The file as nodes, or null when it can't be read as nodes and `problem` says why. */
  roots: GraphNode[] | null
  problem: string | null
  /** Why the file can't be edited here, such as outside a studio world; null when it can. */
  locked: string | null
  types: Record<string, SettingsType>
}

export interface GraphNode {
  kind: string
  title: string
  path: JsonPath
  /** The scene part it draws, or NO_PART. */
  partId: number
  roles: string[]
  settings: NodeSettings[]
  children: { wire: string; node: GraphNode }[]
  /** The array a node moved under this one joins; null when nothing can move here. */
  childList: JsonPath | null
  movable: boolean
  duplicable: boolean
  additions: { label: string; list: JsonPath; literal: string }[]
}

export const NO_PART = -1

/** The settings of the object at `path`, of schema type `type`, without the members shown as nodes. */
export interface NodeSettings {
  title: string
  path: JsonPath
  type: string
  shownAsNodes: string[]
}

/** A settings type of the pack's schema (SchemaTypes.TypeWire). */
export interface SettingsType {
  description: string
  options: SettingOption[]
}

export interface SettingOption {
  name: string
  description: string
  required: boolean
  minimum: number | null
  maximum: number | null
  minItems: number | null
  defaultValue: unknown
  kind: ValueKind
}

export type ValueKind =
  | { kind: 'boolean' }
  | { kind: 'integer' }
  | { kind: 'decimal' }
  | { kind: 'text'; format: string }
  | { kind: 'reference'; reference: string; format: string }
  | { kind: 'resource'; resource: string }
  | { kind: 'enum'; constants: { name: string; description: string }[] }
  | { kind: 'list'; element: ValueKind; unique: boolean }
  | { kind: 'map'; value: ValueKind }
  | { kind: 'object'; type: string }
  | { kind: 'host'; type: string }
  | { kind: 'any' }

/** One change the node editor makes (GraphEditRequest). */
export type GraphEdit =
  | { op: 'set'; object: JsonPath; key: string; literal: string }
  | { op: 'unset'; object: JsonPath; key: string }
  | { op: 'append'; list: JsonPath; literal: string }
  | { op: 'addItem'; list: JsonPath }
  | { op: 'delete'; path: JsonPath }
  | { op: 'duplicate'; path: JsonPath }
  | { op: 'move'; path: JsonPath; toList: JsonPath }

/** Something a pattern view lays out, such as one of a biome's palettes (IrisApi PatternEntry). */
export interface PatternEntry {
  key: string
  name: string
  /** The heading it is listed under, such as its biome. */
  group: string
  /** How many depths below the top it has a pick for; at least 1. */
  depths: number
  /** Short lines about it, such as its blocks and noise. */
  facts: string[]
}

/** What a pattern entry places across a square of columns, row by row from the north west. */
export interface PatternTile {
  columns: number
  blocksPerColumn: number
  /** The block states the picks index, as BlockState keys; a plugin's block by the name the pack gives it. */
  blocks: string[]
  /** Per block, the state players see and the studio draws: the block itself, or the vanilla state a plugin block borrows. */
  drawnAs: string[]
  /** Each column's block, or NO_PATTERN_BLOCK where the pattern places none. */
  picks: Int16Array
}

export const NO_PATTERN_BLOCK = -1

/** How far the running pregeneration is; times are in milliseconds. */
export interface PregenProgress {
  percent: number
  generated: number
  totalChunks: number
  chunksPerSecond: number
  overallChunksPerSecond: number
  thirtySecondChunksPerSecond: number
  sixtySecondChunksPerSecond: number
  chunksRemaining: number
  chunksInFlight: number
  eta: number
  elapsed: number
  method: string
  paused: boolean
  failed: number
  worldName: string
}

export type PregenPhase = 'INITIALIZING' | 'GENERATING' | 'PAUSED' | 'SAVING' | 'STOPPING' | 'COMPLETED' | 'ERROR'

export interface PregenSnapshot {
  bounds: { minX: number; minZ: number; maxX: number; maxZ: number }
  progress: PregenProgress
  phase: PregenPhase
  cached: boolean
  usedMemoryBytes: number
  memoryUsage: number
  failure: string | null
}

/** The server's pregeneration; `snapshot` is null while none runs. */
export interface PregenStatus {
  active: boolean
  snapshot: PregenSnapshot | null
}

/** An image map of the pack and what it covers. */
export interface ImageMapDetails {
  key: string
  type: string
  source: string
  width: number
  height: number
  blocksPerPixel: number
  /** The world area it covers: minimum X, minimum Z, maximum X, maximum Z. */
  bounds: [number, number, number, number]
  facts: string[]
}

/** A world saved on the server's disk, a dimension folder of region files. */
export interface SavedWorldInfo {
  /** Its folder below the server's level folder. */
  id: string
  name: string
  /** Who added the dimension, such as minecraft or iris. */
  namespace: string
}

/** One noise the noise view can show. */
export interface NoiseSource {
  id: string
  name: string
  category: string
  /** Whether the view's seed changes it; the dimension's overlay keeps the world's. */
  usesSeed: boolean
  /** What the noise spans where it is measured in blocks above the fluid; null for noise of 0 to 1. */
  blockRange: { lowest: number; highest: number } | null
}

/** A square of noise values, a pixel's value taken at its north west corner, row by row from the north west. */
export interface NoiseTile {
  size: number
  values: Float32Array
}

/** Where a saved world's view opens: the middle of the region nearest the origin, and how its ground lies there. */
export interface SavedStart {
  centerX: number
  centerZ: number
  minY: number
  lowestGround: number
  highestGround: number
  /** The water surface most water lies at, or null where the region holds none. */
  seaLevel: number | null
}

/** A square of a saved world, one column per pixel, row by row from the north west. */
export interface SavedTile {
  size: number
  blocksPerPixel: number
  /** The top block of the ground under any water; {@link noGround} where nothing finished is saved. */
  groundY: Int16Array
  /** The top water block over the ground; {@link noWater} where it is dry. */
  waterSurfaceY: Int16Array
  /** Indices into {@link blockNames}, {@link blocksDrawnAs} and {@link biomeLabels}. */
  blocks: Int16Array
  biomes: Int16Array
  /** Each block without its properties; a plugin's block by the name its plugin gives it. */
  blockNames: string[]
  /** Per block, the state it was saved as, which players see and the studio draws; a plugin block's is the vanilla state it borrows. */
  blocksDrawnAs: string[]
  biomeLabels: MapLabel[]
  noGround: number
  noWater: number
}

/** A pack the server can open the studio on. */
export interface StudioPack {
  /** The pack's folder, which names its dimension too. */
  key: string
  name: string
  version: number
}

export interface WorldInfo {
  /** The bridge protocol the server speaks; absent from a server from before protocols were numbered. */
  protocol?: number
  world: string
  dimension: string
  dimensionName: string
  /** The dimension's `version`; absent from a server that does not send it. */
  packVersion?: number
  seed: string
  minY: number
  height: number
  fluidHeight: number
  tileSize: number
  hasPlayers: boolean
  /** Whether the dimension plans water; without it the river view has nothing to show. */
  hydrology: boolean
  views: ViewInfo[]
  /** What the server serves beyond the views; absent or empty from one that serves only the views. */
  features?: WorldFeature[]
}

/** Parts of the studio a server serves only when it names them in {@link WorldInfo.features}. */
export type WorldFeature = 'caves' | 'blockTiles' | 'openInEditor'

export function serves(world: WorldInfo, feature: WorldFeature): boolean {
  return world.features?.includes(feature) ?? false
}

export interface MapHover {
  worldX: number
  worldZ: number
  biome: MapLabel | null
  caveBiome: MapLabel | null
  region: MapLabel | null
  vanillaBiome: string | null
  height: number
  fluidHeight: number
  slopeDegrees: number
  biomeFile: string | null
  regionFile: string | null
  /** How the spot got its region and the biome the view shows, region first. */
  pickPath: PickStep[]
}

/** REGION, BIOME and CHILD were picked by noise; IMAGE_MAP, FOCUS and PREVIEW were set without a pick. */
export type PickKind = 'REGION' | 'BIOME' | 'CHILD' | 'IMAGE_MAP' | 'FOCUS' | 'PREVIEW'

export interface PickStep {
  kind: PickKind
  picked: MapLabel
  /** The biome list a BIOME step picked from, such as "land". */
  list: string | null
  /** The parent name a CHILD step replaced; null when the parent kept the spot. */
  replaced: string | null
  /** 0 to 1; null when nothing was picked. */
  noise: number | null
  bands: PickBand[]
}

/** One option's share of a pick noise: picked from `from` up to `to`. */
export interface PickBand {
  option: MapLabel
  from: number
  to: number
}

/** How the noise picks what an area of the map shows (MapPickInspection). */
export interface PickInspection {
  detail: string
  sections: PickSection[]
}

/** The picks on one region's ground; `region` is null in the region view, where the regions themselves are picked. */
export interface PickSection {
  region: MapLabel | null
  /** How much of the area's picked ground the region holds. */
  share: number
  biomeCount: number
  spreads: PickSpread[]
}

/** One noise in the area: its values in 50 equal steps from 0 to 1, and each option's share of it. */
export interface PickSpread {
  title: string
  bands: PickBand[]
  histogram: number[]
  samples: number
  rows: PickShare[]
}

/** `weight`: how much of the noise picks the option; `inView`: how much of the area's values do. */
export interface PickShare {
  option: MapLabel
  weight: number
  inView: number
}

/** How the region and biome views draw their picks: the labels, the noise that picked them, or the labels by noise. */
export type PickDisplay = 'picks' | 'noise' | 'both'

export interface Marker {
  label: string
  worldX: number
  worldY: number
  worldZ: number
  /** The way it faces, in Minecraft's degrees: 0 is south, 90 is west; 0 for entities. */
  yaw: number
  health: number
  maxHealth: number
}

/** What the server asks of its machine, as it sends it every second. */
export interface ServerUsage {
  /** The server's CPU use with 100 per busy thread, or null when the JVM cannot tell. */
  cpuPercent: number | null
  /** The threads the server's CPU has, so the CPU can reach 100 times this. */
  threads: number
  heapUsedBytes: number
  heapMaxBytes: number
}

/**
 * A decoded map tile. Grids hold (size + 2)² cells, the tile's pixels inside a ring of its neighbours' edge pixels.
 */
export interface MapTile {
  size: number
  blocksPerPixel: number
  subjectKind: LabelKind
  labels: MapLabel[]
  subjects: Int16Array
  regions: Int16Array
  heights: Float32Array | null
  /** The noise value that settled each cell's pick, 0 to 1 and NaN where nothing picked it; null unless asked for. */
  pickNoise: Float32Array | null
  /** The block on top of each cell's column; null unless asked for. */
  blocks: TileBlocks | null
}

/** Where a tile's blocks come from: the chunks the server generates in memory. */
export type BlockSource = 'generated'

/**
 * The top of each cell's column: its ground block, the terrain's top; the block standing on it, such as grass; and the
 * solid blocks raised above it, such as a tree's wood and leaves.
 */
export interface TileBlocks {
  /** The block states the grids index, as BlockState keys. */
  names: string[]
  /** {@link NO_BLOCK} where the column holds no ground. */
  ground: Int16Array
  /** {@link NO_BLOCK} where nothing stands on the ground. */
  cover: Int16Array
  /** Where each cell's raised blocks start in {@link raisedY} and {@link raised}, with one more entry for where the last cell's end. */
  raisedStart: Int32Array
  /** The Y of each raised block, cell after cell and each cell's highest first. */
  raisedY: Int16Array
  /** Each raised block, in the order of {@link raisedY}. */
  raised: Int16Array
  /** The blocks seen from the open air, where the tile is a block a column and they were asked for; else null. */
  voxels: TileVoxels | null
  /** The runs of solid blocks of the area each cell stands for, where the tile is coarser and they were asked for; else null. */
  runs: TileRuns | null
  /** Each named block's model with its pictures placed, for the blocks {@link voxels} names; the tile source fills it in. */
  models: (CoverLook | null)[]
  /** The colour of each named block from above, as 0xRRGGBB; the tile source fills it in. */
  colors: number[]
  /** What each named block looks like on a column, where the tile is fine enough to show textures; else empty. */
  looks: (BlockLook | null)[]
  /** What each named block looks like standing on the ground, for the blocks {@link cover} names, on a tile that shows textures; else empty. */
  covers: (CoverLook | null)[]
}

/**
 * The blocks of a tile that can be seen from the open air, as the server found them in the chunks it generated, with
 * the sides of each that face that air.
 */
export interface TileVoxels {
  /** Each block's column from the tile's west edge. */
  x: Uint8Array
  /** Each block's column from the tile's north edge. */
  z: Uint8Array
  y: Int16Array
  /** Each block's index in the tile's block names. */
  blocks: Int16Array
  /** The sides of each block that face the open air, a bit each in {@link VOXEL_SIDES}' order. */
  faces: Uint8Array
  /** The sky's light each block shows on faces that stand inside it, such as a plant's, 0 to 15. */
  lights: Uint8Array
  /** The shade of each face {@link faces} names, block after block and side after side, as skyLight reads it. */
  shades: Uint16Array
}

/**
 * The ground of a coarser tile in 3D, as Distant Horizons draws far terrain: for each cell, the runs of solid blocks of
 * the area it stands for, highest first. The last run of a cell is its ground, which reaches down out of sight.
 */
export interface TileRuns {
  /** Where each cell's runs start in the arrays below, with one more entry for where the last cell's end. */
  starts: Int32Array
  bottoms: Int16Array
  tops: Int16Array
  /** The index in the tile's block names of the block most of each run's top shows. */
  blocks: Int16Array
  /** The index of the plant most often standing on each run's top, or {@link NO_BLOCK}. */
  covers: Int16Array
  /** How much of each run's top plants stand on, 0 to 255 for all of it. */
  coverShares: Uint8Array
  /** The sky's light on each run's top, the mean of its blocks' tops, in sixteenths of a level. */
  lights: Uint8Array
  /** How many opaque cells stand around each corner of each run's top, the mean of its blocks' tops, in sixty-fourths. */
  occlusions: Uint8Array
}

/** {@link TileRuns.lights} to a light level. */
export const RUN_LIGHT_STEPS = 16
/** {@link TileRuns.occlusions} to a count of opaque cells. */
export const RUN_OCCLUSION_STEPS = 64

/** The order of the sides in {@link TileVoxels.faces}. */
export const VOXEL_SIDES = ['down', 'up', 'north', 'south', 'west', 'east'] as const

export const NO_BLOCK = -1
export const NO_LABEL = -1
