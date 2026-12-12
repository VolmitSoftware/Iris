import { BufferGeometry, Float32BufferAttribute, Group, LineBasicMaterial, LineSegments, Vector3 } from 'three'
import { NO_PART } from '../bridge/types'
import type { MarkTone, SceneMark } from './sceneDecoding'

/** The colour of each tone, as 0xRRGGBB; the reds and the lime follow what Jigsaw Studio draws in game. */
export const TONE_COLORS: Record<MarkTone, number> = {
  outline: 0x7fb2ff,
  open: 0x4ade63,
  linked: 0x7a8494,
  broken: 0xff4d4d,
  failure: 0xffa630,
  limit: 0x5c6675
}

export const TONE_LABELS: Record<MarkTone, string> = {
  outline: 'Piece',
  open: 'Open connector',
  linked: 'Linked connector',
  broken: 'Broken connector',
  failure: 'Failed here',
  limit: 'Size limit'
}

/** The tones in the order a legend lists them. */
export const TONE_ORDER: readonly MarkTone[] = ['outline', 'open', 'linked', 'broken', 'failure', 'limit']

/** Lines of the lit marks where they are in front of the blocks; behind blocks they still show, faintly. */
const LIT_OPACITY = { front: 1, behind: 0.3 }
/** Lines of the marks outside the highlighted part, as its blocks are drawn faintly. */
const DIM_OPACITY = { front: 0.22, behind: 0.06 }
/** How long an arrow's head is, and how far its barbs spread, in blocks. */
const ARROW_HEAD_LENGTH = 0.45
const ARROW_HEAD_SPREAD = 0.22
// After the blocks, so the faint pass of the lines is not hidden by blocks drawn later.
const BEHIND_RENDER_ORDER = 1
const FRONT_RENDER_ORDER = 2
const BOX_EDGES: readonly [number, number][] = [
  [0, 1], [1, 3], [3, 2], [2, 0],
  [4, 5], [5, 7], [7, 6], [6, 4],
  [0, 4], [1, 5], [2, 6], [3, 7]
]

export interface MarkLines {
  object: Group
  dispose(): void
}

/** The segments of the marks, two points each, with a colour per point. */
export interface MarkSegments {
  positions: number[]
  colors: number[]
}

/**
 * The marks drawn as lines over a scene. Those of the highlighted part, the failures, and every mark while no part is
 * highlighted, are lit; the rest are dimmed as the blocks outside the part are. The lines never catch a click.
 */
export function buildMarkLines(marks: readonly SceneMark[], highlightedPart: number): MarkLines {
  const lit = marks.filter((mark) => isLit(mark, highlightedPart))
  const dimmed = marks.filter((mark) => !isLit(mark, highlightedPart))
  const object = new Group()
  const disposers: (() => void)[] = []
  for (const [chosen, opacity] of [
    [lit, LIT_OPACITY],
    [dimmed, DIM_OPACITY]
  ] as const) {
    if (chosen.length === 0) {
      continue
    }
    const geometry = geometryOf(segmentsOf(chosen))
    const behind = lineMaterial(opacity.behind, false)
    const front = lineMaterial(opacity.front, true)
    object.add(unpickable(new LineSegments(geometry, behind), BEHIND_RENDER_ORDER), unpickable(new LineSegments(geometry, front), FRONT_RENDER_ORDER))
    disposers.push(() => {
      geometry.dispose()
      behind.dispose()
      front.dispose()
    })
  }
  return { object, dispose: () => disposers.forEach((dispose) => dispose()) }
}

export function isLit(mark: SceneMark, highlightedPart: number): boolean {
  return highlightedPart === NO_PART || mark.part === highlightedPart || mark.tone === 'failure'
}

/** Every mark as line segments: a box as its twelve edges, an arrow as its shaft and four barbs. */
export function segmentsOf(marks: readonly SceneMark[]): MarkSegments {
  const segments: MarkSegments = { positions: [], colors: [] }
  for (const mark of marks) {
    const color = rgbOf(TONE_COLORS[mark.tone])
    const lines = mark.shape === 'box' ? boxLines(mark.from, mark.to) : arrowLines(mark.from, mark.to)
    for (const point of lines) {
      segments.positions.push(point.x, point.y, point.z)
      segments.colors.push(...color)
    }
  }
  return segments
}

function boxLines(from: readonly number[], to: readonly number[]): Vector3[] {
  const corners = [0, 1, 2, 3, 4, 5, 6, 7].map(
    (corner) => new Vector3(corner & 4 ? to[0] : from[0], corner & 2 ? to[1] : from[1], corner & 1 ? to[2] : from[2])
  )
  return BOX_EDGES.flatMap(([start, end]) => [corners[start], corners[end]])
}

function arrowLines(from: readonly number[], to: readonly number[]): Vector3[] {
  const tail = new Vector3(...from)
  const head = new Vector3(...to)
  const along = head.clone().sub(tail).normalize()
  const [side, up] = perpendicularsOf(along)
  const neck = head.clone().addScaledVector(along, -ARROW_HEAD_LENGTH)
  const barbs = [side, side.clone().negate(), up, up.clone().negate()].map((offset) => neck.clone().addScaledVector(offset, ARROW_HEAD_SPREAD))
  return [tail, head, ...barbs.flatMap((barb) => [head, barb])]
}

function perpendicularsOf(along: Vector3): [Vector3, Vector3] {
  const helper = Math.abs(along.y) > 0.9 ? new Vector3(1, 0, 0) : new Vector3(0, 1, 0)
  const side = new Vector3().crossVectors(along, helper).normalize()
  const up = new Vector3().crossVectors(side, along).normalize()
  return [side, up]
}

function geometryOf(segments: MarkSegments): BufferGeometry {
  const geometry = new BufferGeometry()
  geometry.setAttribute('position', new Float32BufferAttribute(segments.positions, 3))
  geometry.setAttribute('color', new Float32BufferAttribute(segments.colors, 3))
  return geometry
}

// Lines drawn over the blocks write no depth, so one line never hides another.
function lineMaterial(opacity: number, depthTest: boolean): LineBasicMaterial {
  return new LineBasicMaterial({ vertexColors: true, transparent: true, opacity, depthTest, depthWrite: false })
}

function unpickable(lines: LineSegments, renderOrder: number): LineSegments {
  lines.renderOrder = renderOrder
  lines.raycast = () => undefined
  return lines
}

function rgbOf(color: number): [number, number, number] {
  return [((color >> 16) & 0xff) / 255, ((color >> 8) & 0xff) / 255, (color & 0xff) / 255]
}
