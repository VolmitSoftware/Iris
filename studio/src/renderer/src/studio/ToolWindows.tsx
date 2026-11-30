import { Fragment, useEffect, useRef, useState, type ReactNode } from 'react'
import { Minus, type LucideIcon } from 'lucide-react'
import { Button } from '@/components/ui/button'
import {
  ContextMenu,
  ContextMenuContent,
  ContextMenuItem,
  ContextMenuSeparator,
  ContextMenuSub,
  ContextMenuSubContent,
  ContextMenuSubTrigger,
  ContextMenuTrigger
} from '@/components/ui/context-menu'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { cn } from '@/lib/utils'
import {
  DEFAULT_LAYOUT,
  DOCK_EDGES,
  edgeOf,
  isAcross,
  layoutFrom,
  moveWindow,
  resizeEdge,
  SMALLEST_EDGE_PIXELS,
  growthsOf,
  splitWindows,
  toggleWindow,
  type DockEdge,
  type DockedWindow,
  type DockLayout,
  type ToolWindowId
} from './dockLayout'

const LAYOUT_KEY = 'studio.dockLayout'
/** How long the layout rests before it is saved, so dragging a splitter does not write it at every pointer move. */
const SAVE_DELAY_MILLIS = 400
/** The room the panes keep each way however large the edges were made; the edges shrink to leave it. */
const SMALLEST_PANES_PIXELS = 240
/** How far the pointer moves on a window's header before it drags the window instead of clicking it. */
const DRAG_START_PIXELS = 4
/** The shortest a splitter between two windows on an edge leaves either of them. */
const SMALLEST_WINDOW_PIXELS = 72
const EDGE_LABELS: Record<DockEdge, string> = { left: 'Left', right: 'Right', top: 'Top', bottom: 'Bottom' }
/** Inset, because the stripe scrolls and so clips anything drawn outside its buttons. */
const STRIPE_BUTTON = 'flex size-[30px] shrink-0 items-center justify-center rounded-lg outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset'

export interface ToolWindowSpec {
  label: string
  Icon: LucideIcon
  /** Whether the window shrinks to its header while the view shown gives it nothing. */
  collapsesWhenEmpty: boolean
}

/** The tool windows' layout, kept for the next time the studio opens. */
export function useDockLayout(): [DockLayout, (layout: DockLayout) => void] {
  const [layout, setLayout] = useState(() => layoutFrom(storedLayout()))
  const latest = useRef(layout)
  latest.current = layout
  useEffect(() => {
    const timer = setTimeout(() => storeLayout(layout), SAVE_DELAY_MILLIS)
    return () => clearTimeout(timer)
  }, [layout])
  useEffect(() => {
    const flush = (): void => storeLayout(latest.current)
    window.addEventListener('beforeunload', flush)
    return () => {
      window.removeEventListener('beforeunload', flush)
      flush()
    }
  }, [])
  return [layout, setLayout]
}

function storeLayout(layout: DockLayout): void {
  localStorage.setItem(LAYOUT_KEY, JSON.stringify(layout))
}

function storedLayout(): unknown {
  try {
    return JSON.parse(localStorage.getItem(LAYOUT_KEY) ?? 'null')
  } catch {
    return null
  }
}

/** Where a dragged window lands, and what shows it, in pixels from the docking area's corner. */
interface DropTarget {
  edge: DockEdge
  index: number
  area: Box
  /** The line between two windows where it goes in, when the edge has others. */
  gap: Box | null
}

interface Box {
  left: number
  top: number
  width: number
  height: number
}

interface WindowDrag {
  id: ToolWindowId
  x: number
  y: number
  target: DropTarget
}

interface DockedLayoutProps {
  layout: DockLayout
  onLayout(layout: DockLayout): void
  windows: Record<ToolWindowId, ToolWindowSpec>
  /** What a tool window shows under its header on an edge. */
  renderBody(id: ToolWindowId, edge: DockEdge): ReactNode
  /** Drawn over everything between the toolbar and the status bar. */
  overlays?: ReactNode
  /** The panes, which take the room the edges leave. */
  children: ReactNode
}

/**
 * The tool windows docked to the edges around the panes, as Blockbench and IntelliJ dock theirs: each is dragged by its
 * header to the edge nearest the pointer, at the place among that edge's windows the pointer is, and each edge is
 * resized from its inner side. Their icons sit on the stripe on their side: the left and bottom ones on the left.
 */
export function DockedLayout({ layout, onLayout, windows, renderBody, overlays, children }: DockedLayoutProps): React.JSX.Element {
  const area = useRef<HTMLDivElement>(null)
  const [drag, setDrag] = useState<WindowDrag | null>(null)
  const stopDrag = useRef<(() => void) | null>(null)
  useEffect(() => () => stopDrag.current?.(), [])
  const menu = (id: ToolWindowId): ReactNode => (
    <WindowMenu
      edge={edgeOf(layout, id)}
      open={isOpen(layout, id)}
      onMove={(edge) => onLayout(moveWindow(layout, id, edge, layout.edges[edge].length))}
      onToggle={() => onLayout(toggleWindow(layout, id))}
      onReset={() => onLayout(DEFAULT_LAYOUT)}
    />
  )

  const startDrag = (id: ToolWindowId, start: React.PointerEvent): void => {
    if (start.button !== 0 || area.current === null) {
      return
    }
    const box = area.current
    let moved = false
    const targetAt = (event: PointerEvent): DropTarget => dropTargetAt(box, layout, id, event.clientX, event.clientY)
    const move = (event: PointerEvent): void => {
      moved ||= Math.hypot(event.clientX - start.clientX, event.clientY - start.clientY) >= DRAG_START_PIXELS
      if (moved) {
        setDrag({ id, x: event.clientX, y: event.clientY, target: targetAt(event) })
      }
    }
    const drop = (event: PointerEvent): void => {
      stop()
      if (moved) {
        const target = targetAt(event)
        onLayout(moveWindow(layout, id, target.edge, target.index))
      }
    }
    const cancelOnEscape = (event: KeyboardEvent): void => {
      if (event.key === 'Escape') {
        stop()
      }
    }
    const stop = (): void => {
      window.removeEventListener('pointermove', move)
      window.removeEventListener('pointerup', drop)
      window.removeEventListener('pointercancel', stop)
      window.removeEventListener('blur', stop)
      window.removeEventListener('keydown', cancelOnEscape, true)
      stopDrag.current = null
      setDrag(null)
    }
    stopDrag.current?.()
    stopDrag.current = stop
    window.addEventListener('pointermove', move)
    window.addEventListener('pointerup', drop)
    window.addEventListener('pointercancel', stop)
    window.addEventListener('blur', stop)
    window.addEventListener('keydown', cancelOnEscape, true)
  }

  const edgeArea = (edge: DockEdge): ReactNode => (
    <EdgeArea edge={edge} layout={layout} onLayout={onLayout}>
      {({ id }, growth) => (
        <WindowFrame
          id={id}
          spec={windows[id]}
          growth={growth}
          menu={menu(id)}
          dragged={drag?.id === id}
          onDragStart={(event) => startDrag(id, event)}
          onHide={() => onLayout(toggleWindow(layout, id))}
        >
          {renderBody(id, edge)}
        </WindowFrame>
      )}
    </EdgeArea>
  )
  const stripe = (side: 'left' | 'right'): ReactNode => (
    <Stripe side={side} layout={layout} windows={windows} menu={menu} onToggle={(id) => onLayout(toggleWindow(layout, id))} />
  )
  const hasLeftStripe = layout.edges.left.length + layout.edges.bottom.length > 0
  const hasRightStripe = layout.edges.right.length + layout.edges.top.length > 0

  return (
    <div ref={area} className={cn('relative flex min-h-0 flex-1 gap-1.5', !hasLeftStripe && 'pl-1.5', !hasRightStripe && 'pr-1.5', drag !== null && 'cursor-grabbing select-none')}>
      {overlays}
      {hasLeftStripe && stripe('left')}
      {edgeArea('left')}
      <div data-dock-center className="flex min-h-0 flex-1 flex-col gap-1.5" style={{ minWidth: SMALLEST_PANES_PIXELS }}>
        {edgeArea('top')}
        <div className="flex min-w-0 flex-1 flex-col" style={{ minHeight: SMALLEST_PANES_PIXELS }}>
          {children}
        </div>
        {edgeArea('bottom')}
      </div>
      {edgeArea('right')}
      {hasRightStripe && stripe('right')}
      {drag !== null && <DropPreview drag={drag} label={windows[drag.id].label} />}
    </div>
  )
}

function isOpen(layout: DockLayout, id: ToolWindowId): boolean {
  return DOCK_EDGES.some((edge) => layout.edges[edge].some((window) => window.id === id && window.open))
}

/**
 * The edge nearest the pointer, and the place among that edge's other windows before the first whose middle lies past
 * the pointer. An edge without other windows shows where it opens inside the panes' room.
 */
function dropTargetAt(area: HTMLElement, layout: DockLayout, id: ToolWindowId, x: number, y: number): DropTarget {
  const box = area.getBoundingClientRect()
  const distances: Record<DockEdge, number> = { left: x - box.left, right: box.right - x, top: y - box.top, bottom: box.bottom - y }
  const edge = DOCK_EDGES.reduce((nearest, candidate) => (distances[candidate] < distances[nearest] ? candidate : nearest))
  const across = isAcross(edge)
  const along = across ? x : y
  const others = [...area.querySelectorAll<HTMLElement>(`[data-dock-edge="${edge}"] > [data-dock-window]`)].filter((element) => element.dataset.dockWindow !== id)
  const staying = layout.edges[edge].filter((window) => window.id !== id)
  const relative = (rect: DOMRect): Box => ({ left: rect.left - box.left, top: rect.top - box.top, width: rect.width, height: rect.height })
  if (others.length === 0) {
    const center = area.querySelector<HTMLElement>('[data-dock-center]')?.getBoundingClientRect() ?? box
    return { edge, index: staying.length, area: stripAt(relative(center), edge, layout.sizes[edge]), gap: null }
  }
  const middleOf = (element: HTMLElement): number => {
    const rect = element.getBoundingClientRect()
    return across ? rect.left + rect.width / 2 : rect.top + rect.height / 2
  }
  const next = others.find((element) => middleOf(element) > along)
  const index = next === undefined ? staying.length : staying.findIndex((window) => window.id === next.dataset.dockWindow)
  const edgeBox = relative(others[0].parentElement!.getBoundingClientRect())
  const besideRect = (next ?? others[others.length - 1]).getBoundingClientRect()
  const beside = relative(besideRect)
  const gapAt = next === undefined ? (across ? beside.left + beside.width : beside.top + beside.height) + 1 : (across ? beside.left : beside.top) - 4
  const gap = across ? { left: gapAt, top: edgeBox.top, width: 3, height: edgeBox.height } : { left: edgeBox.left, top: gapAt, width: edgeBox.width, height: 3 }
  return { edge, index, area: edgeBox, gap }
}

function stripAt(room: Box, edge: DockEdge, size: number): Box {
  const width = Math.min(size, room.width)
  const height = Math.min(size, room.height)
  switch (edge) {
    case 'left':
      return { ...room, width }
    case 'right':
      return { ...room, left: room.left + room.width - width, width }
    case 'top':
      return { ...room, height }
    case 'bottom':
      return { ...room, top: room.top + room.height - height, height }
  }
}

function DropPreview({ drag, label }: { drag: WindowDrag; label: string }): React.JSX.Element {
  const { area, gap } = drag.target
  return (
    <>
      <div className="pointer-events-none absolute inset-0 z-50">
        <div className="absolute rounded-[10px] border border-primary/70 bg-primary/15" style={area} />
        {gap !== null && <div className="absolute rounded-full bg-primary" style={gap} />}
      </div>
      <div className="pointer-events-none fixed z-50 popup px-2.5 py-1 text-xs" style={{ left: drag.x + 14, top: drag.y + 14 }}>
        {label} · {EDGE_LABELS[drag.target.edge]}
      </div>
    </>
  )
}

interface EdgeAreaProps {
  edge: DockEdge
  layout: DockLayout
  onLayout(layout: DockLayout): void
  children(window: DockedWindow, growth: number): ReactNode
}

/**
 * An edge's open windows side by side along it with splitters between them, the size of the edge, under the handle that
 * resizes it. An edge larger than the window leaves room for shrinks to fit, down to the smallest edge, keeping its size
 * for a larger window.
 */
function EdgeArea({ edge, layout, onLayout, children }: EdgeAreaProps): React.JSX.Element | null {
  const open = layout.edges[edge].filter((window) => window.open)
  if (open.length === 0) {
    return null
  }
  const across = isAcross(edge)
  const size = layout.sizes[edge]
  const growths = growthsOf(open)
  return (
    <div
      data-dock-edge={edge}
      className={cn('relative flex gap-1.5', across ? 'min-w-0 flex-row' : 'min-h-0 flex-col')}
      style={{ flex: `0 1 ${size}px`, ...(across ? { minHeight: SMALLEST_EDGE_PIXELS } : { minWidth: SMALLEST_EDGE_PIXELS }) }}
    >
      {open.map((window, index) => (
        <Fragment key={window.id}>
          {index > 0 && (
            <WindowSplitter across={across} onSplit={(before, after) => onLayout(splitWindows(layout, edge, open[index - 1].id, window.id, before, after))} />
          )}
          {children(window, growths[index])}
        </Fragment>
      ))}
      <EdgeResizer edge={edge} onResize={(resized) => onLayout(resizeEdge(layout, edge, resized))} />
    </div>
  )
}

const RESIZER_PLACES: Record<DockEdge, string> = {
  left: 'inset-y-0 -right-1.5 w-1.5 cursor-col-resize',
  right: 'inset-y-0 -left-1.5 w-1.5 cursor-col-resize',
  top: 'inset-x-0 -bottom-1.5 h-1.5 cursor-row-resize',
  bottom: 'inset-x-0 -top-1.5 h-1.5 cursor-row-resize'
}
/** Which way the pointer moves to grow each edge. */
const GROWS_TOWARD: Record<DockEdge, number> = { left: 1, right: -1, top: 1, bottom: -1 }

/** The gap on an edge's inner side, dragged to grow or shrink it; tells the edge's size from where the drag started. */
function EdgeResizer({ edge, onResize }: { edge: DockEdge; onResize(size: number): void }): React.JSX.Element {
  const drag = useRef<{ pointer: number; size: number } | null>(null)
  const across = isAcross(edge)
  const end = (): void => {
    drag.current = null
  }
  return (
    <div
      role="separator"
      aria-orientation={across ? 'horizontal' : 'vertical'}
      className={cn('group absolute z-10', RESIZER_PLACES[edge])}
      onPointerDown={(event) => {
        const shown = event.currentTarget.parentElement?.getBoundingClientRect()
        if (event.button !== 0 || shown === undefined) {
          return
        }
        event.currentTarget.setPointerCapture(event.pointerId)
        drag.current = { pointer: across ? event.clientY : event.clientX, size: across ? shown.height : shown.width }
      }}
      onPointerMove={(event) => {
        const started = drag.current
        if (started === null) {
          return
        }
        const moved = (across ? event.clientY : event.clientX) - started.pointer
        onResize(started.size + moved * GROWS_TOWARD[edge])
      }}
      onPointerUp={end}
      onPointerCancel={end}
      onLostPointerCapture={end}
    >
      <span className={cn('absolute rounded-full bg-primary opacity-0 transition-opacity group-hover:opacity-60', across ? 'inset-x-2 top-0.5 h-0.5' : 'inset-y-2 left-0.5 w-0.5')} />
    </div>
  )
}

/**
 * The gap between two windows on an edge, dragged to move the line between them; tells their lengths along the edge.
 * Styles hide it beside a window that shrank to its header, as that one has no length to give.
 */
function WindowSplitter({ across, onSplit }: { across: boolean; onSplit(beforePixels: number, afterPixels: number): void }): React.JSX.Element {
  const drag = useRef<{ start: number; before: number; total: number } | null>(null)
  const end = (): void => {
    drag.current = null
  }
  const lengthOf = (element: Element | null): number => {
    const rect = element?.getBoundingClientRect()
    return rect === undefined ? 0 : across ? rect.width : rect.height
  }
  return (
    <div
      role="separator"
      data-dock-splitter
      aria-orientation={across ? 'vertical' : 'horizontal'}
      className={cn('group relative z-10 shrink-0', across ? '-mx-1.5 w-1.5 cursor-col-resize' : '-my-1.5 h-1.5 cursor-row-resize')}
      onPointerDown={(event) => {
        const before = lengthOf(event.currentTarget.previousElementSibling)
        const total = before + lengthOf(event.currentTarget.nextElementSibling)
        if (event.button !== 0 || total < 2 * SMALLEST_WINDOW_PIXELS) {
          return
        }
        event.currentTarget.setPointerCapture(event.pointerId)
        drag.current = { start: across ? event.clientX : event.clientY, before, total }
      }}
      onPointerMove={(event) => {
        const started = drag.current
        if (started === null) {
          return
        }
        const moved = (across ? event.clientX : event.clientY) - started.start
        const before = Math.max(SMALLEST_WINDOW_PIXELS, Math.min(started.total - SMALLEST_WINDOW_PIXELS, started.before + moved))
        onSplit(before, started.total - before)
      }}
      onPointerUp={end}
      onPointerCancel={end}
      onLostPointerCapture={end}
    >
      <span className={cn('absolute rounded-full bg-primary opacity-0 transition-opacity group-hover:opacity-60', across ? 'inset-y-2 left-0.5 w-0.5' : 'inset-x-2 top-0.5 h-0.5')} />
    </div>
  )
}

interface WindowFrameProps {
  id: ToolWindowId
  spec: ToolWindowSpec
  /** How much of the edge's free length it takes against the others there. */
  growth: number
  menu: ReactNode
  dragged: boolean
  onDragStart(event: React.PointerEvent): void
  onHide(): void
  children: ReactNode
}

/** A docked tool window: a card under a header that drags it, with its menu on a right click. */
function WindowFrame({ id, spec, growth, menu, dragged, onDragStart, onHide, children }: WindowFrameProps): React.JSX.Element {
  return (
    <section
      data-dock-window={id}
      data-collapses-when-empty={spec.collapsesWhenEmpty || undefined}
      aria-label={spec.label}
      style={{ '--growth': growth } as React.CSSProperties}
      className={cn(
        'flex min-h-0 min-w-0 flex-[var(--growth)_1_0%] flex-col overflow-hidden rounded-[10px] bg-card transition-opacity',
        spec.collapsesWhenEmpty && 'has-[[data-window-body]:empty]:flex-none',
        dragged && 'opacity-50'
      )}
    >
      <ContextMenu>
        <ContextMenuTrigger asChild>
          <header onPointerDown={onDragStart} className="flex h-8 shrink-0 cursor-grab items-center gap-1 pr-1 pl-3 select-none">
            <h2 className="min-w-0 flex-1 truncate text-[12px] font-semibold">{spec.label}</h2>
            <Button variant="ghost" size="icon-sm" className="size-6" title="Hide" onPointerDown={(event) => event.stopPropagation()} onClick={onHide}>
              <Minus className="size-3.5" />
            </Button>
          </header>
        </ContextMenuTrigger>
        {menu}
      </ContextMenu>
      {children}
    </section>
  )
}

interface WindowMenuProps {
  edge: DockEdge
  open: boolean
  onMove(edge: DockEdge): void
  onToggle(): void
  onReset(): void
}

/** A tool window's menu, on its stripe icon and its header. */
function WindowMenu({ edge, open, onMove, onToggle, onReset }: WindowMenuProps): React.JSX.Element {
  return (
    <ContextMenuContent>
      <ContextMenuSub>
        <ContextMenuSubTrigger>Move to</ContextMenuSubTrigger>
        <ContextMenuSubContent>
          {DOCK_EDGES.map((target) => (
            <ContextMenuItem key={target} disabled={target === edge} onSelect={() => onMove(target)}>
              {EDGE_LABELS[target]}
            </ContextMenuItem>
          ))}
        </ContextMenuSubContent>
      </ContextMenuSub>
      <ContextMenuItem onSelect={onToggle}>{open ? 'Hide' : 'Show'}</ContextMenuItem>
      <ContextMenuSeparator />
      <ContextMenuItem onSelect={onReset}>Reset layout</ContextMenuItem>
    </ContextMenuContent>
  )
}

interface StripeProps {
  side: 'left' | 'right'
  layout: DockLayout
  windows: Record<ToolWindowId, ToolWindowSpec>
  menu(id: ToolWindowId): ReactNode
  onToggle(id: ToolWindowId): void
}

/** The icons of one side's tool windows: that side's edge first, then the bottom's on the left or the top's on the right. */
function Stripe({ side, layout, windows, menu, onToggle }: StripeProps): React.JSX.Element {
  const beside = layout.edges[side]
  const across = layout.edges[side === 'left' ? 'bottom' : 'top']
  const button = (id: ToolWindowId, open: boolean): ReactNode => {
    const Icon = windows[id].Icon
    return (
      <ContextMenu key={id}>
        <Tooltip>
          <TooltipTrigger asChild>
            <ContextMenuTrigger asChild>
              <button aria-label={windows[id].label} aria-pressed={open} onClick={() => onToggle(id)} className={cn(STRIPE_BUTTON, open ? 'bg-secondary' : 'hover:bg-accent')}>
                <Icon className="size-5" />
              </button>
            </ContextMenuTrigger>
          </TooltipTrigger>
          <TooltipContent side={side === 'left' ? 'right' : 'left'}>{windows[id].label}</TooltipContent>
        </Tooltip>
        {menu(id)}
      </ContextMenu>
    )
  }
  return (
    <nav aria-label={side === 'left' ? 'Left tool windows' : 'Right tool windows'} className="flex w-10 shrink-0 flex-col items-center gap-2.5 overflow-y-auto pt-1 pb-1.5">
      {beside.map((window) => button(window.id, window.open))}
      {beside.length > 0 && across.length > 0 && <span className="my-0.5 h-px w-5 shrink-0 bg-input" />}
      {across.map((window) => button(window.id, window.open))}
    </nav>
  )
}

interface SlotBodyProps {
  slotRef(element: HTMLElement | null): void
  across: boolean
}

/** A tool window's room for what the shown view puts there, its sections side by side on the top or bottom edge. */
export function SlotBody({ slotRef, across }: SlotBodyProps): React.JSX.Element {
  return <div ref={slotRef} data-window-body className={cn('flex min-h-0 min-w-0 flex-1 empty:hidden', across ? 'flex-row [&>*+*]:border-l' : 'flex-col [&>*+*]:border-t')} />
}
