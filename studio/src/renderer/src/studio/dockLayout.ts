/** The edges of the window a tool window docks to. */
export type DockEdge = 'left' | 'right' | 'top' | 'bottom'

export type ToolWindowId = 'views' | 'contents' | 'details'

export const DOCK_EDGES: readonly DockEdge[] = ['left', 'right', 'top', 'bottom']
const TOOL_WINDOW_IDS: readonly ToolWindowId[] = ['views', 'contents', 'details']

export interface DockedWindow {
  id: ToolWindowId
  open: boolean
  /** Its part of the edge's length, against the shares of the edge's other open windows. */
  share: number
}

/** Which tool windows sit on each edge, in order from its start, and how far each edge reaches into the window. */
export interface DockLayout {
  edges: Record<DockEdge, DockedWindow[]>
  /** Pixels across for the left and right edges, pixels high for the top and bottom ones. */
  sizes: Record<DockEdge, number>
}

export const SMALLEST_EDGE_PIXELS = 140
const LARGEST_EDGE_PIXELS = 640
const EVEN_SHARE = 1

export const DEFAULT_LAYOUT: DockLayout = {
  edges: {
    left: [
      { id: 'views', open: true, share: EVEN_SHARE },
      { id: 'contents', open: true, share: EVEN_SHARE }
    ],
    right: [{ id: 'details', open: true, share: EVEN_SHARE }],
    top: [],
    bottom: []
  },
  sizes: { left: 240, right: 250, top: 200, bottom: 220 }
}

export function isAcross(edge: DockEdge): boolean {
  return edge === 'top' || edge === 'bottom'
}

export function edgeOf(layout: DockLayout, id: ToolWindowId): DockEdge {
  return DOCK_EDGES.find((edge) => layout.edges[edge].some((window) => window.id === id)) ?? 'left'
}

/**
 * Docks a tool window to an edge at an index among the other windows there, opening it; the index counts those windows
 * without it, as they stand while it is dragged.
 */
export function moveWindow(layout: DockLayout, id: ToolWindowId, edge: DockEdge, index: number): DockLayout {
  const without = mapEdges(layout, (windows) => windows.filter((window) => window.id !== id))
  const staying = without[edge]
  const at = Math.max(0, Math.min(index, staying.length))
  return { ...layout, edges: { ...without, [edge]: [...staying.slice(0, at), { id, open: true, share: EVEN_SHARE }, ...staying.slice(at)] } }
}

export function toggleWindow(layout: DockLayout, id: ToolWindowId): DockLayout {
  return { ...layout, edges: mapEdges(layout, (windows) => windows.map((window) => (window.id === id ? { ...window, open: !window.open } : window))) }
}

export function resizeEdge(layout: DockLayout, edge: DockEdge, size: number): DockLayout {
  return { ...layout, sizes: { ...layout.sizes, [edge]: Math.round(Math.max(SMALLEST_EDGE_PIXELS, Math.min(LARGEST_EDGE_PIXELS, size))) } }
}

/**
 * Flex grow factors in proportion to the windows' shares, none below 1: CSS hands out only part of the free room while
 * the factors that grow add up to less than 1, as a lone window with a small share would.
 */
export function growthsOf(windows: DockedWindow[]): number[] {
  const smallest = Math.min(...windows.map((window) => window.share))
  return windows.map((window) => window.share / smallest)
}

/** Splits the length two neighbouring windows on an edge have between them as the pixels given, leaving the others. */
export function splitWindows(layout: DockLayout, edge: DockEdge, before: ToolWindowId, after: ToolWindowId, beforePixels: number, afterPixels: number): DockLayout {
  const windows = layout.edges[edge]
  const shareOf = (id: ToolWindowId): number => windows.find((window) => window.id === id)?.share ?? EVEN_SHARE
  const pair = shareOf(before) + shareOf(after)
  const beforeShare = (pair * beforePixels) / (beforePixels + afterPixels)
  const shares: Partial<Record<ToolWindowId, number>> = { [before]: beforeShare, [after]: pair - beforeShare }
  return { ...layout, edges: { ...layout.edges, [edge]: windows.map((window) => ({ ...window, share: shares[window.id] ?? window.share })) } }
}

/** A layout as it was stored, or the default one where it is not a whole layout of today's tool windows. */
export function layoutFrom(stored: unknown): DockLayout {
  if (!isLayout(stored)) {
    return DEFAULT_LAYOUT
  }
  const placed = DOCK_EDGES.flatMap((edge) => stored.edges[edge].map((window) => window.id))
  const placesEachOnce = placed.length === TOOL_WINDOW_IDS.length && TOOL_WINDOW_IDS.every((id) => placed.includes(id))
  return placesEachOnce ? { ...stored, edges: mapEdges(stored, (windows) => windows.map(withShare)) } : DEFAULT_LAYOUT
}

/** Layouts stored before windows had shares split their edges evenly. */
function withShare(window: DockedWindow): DockedWindow {
  return { ...window, share: window.share ?? EVEN_SHARE }
}

function mapEdges(layout: DockLayout, change: (windows: DockedWindow[]) => DockedWindow[]): Record<DockEdge, DockedWindow[]> {
  return { left: change(layout.edges.left), right: change(layout.edges.right), top: change(layout.edges.top), bottom: change(layout.edges.bottom) }
}

function isLayout(value: unknown): value is DockLayout {
  if (typeof value !== 'object' || value === null) {
    return false
  }
  const { edges, sizes } = value as Partial<DockLayout>
  return (
    typeof edges === 'object' &&
    edges !== null &&
    typeof sizes === 'object' &&
    sizes !== null &&
    DOCK_EDGES.every((edge) => Array.isArray(edges[edge]) && edges[edge].every(isDockedWindow) && typeof sizes[edge] === 'number')
  )
}

function isDockedWindow(value: unknown): value is DockedWindow {
  const window = value as Partial<DockedWindow> | null
  return (
    typeof window === 'object' &&
    window !== null &&
    TOOL_WINDOW_IDS.includes(window.id as ToolWindowId) &&
    typeof window.open === 'boolean' &&
    (window.share === undefined || (Number.isFinite(window.share) && window.share > 0))
  )
}
