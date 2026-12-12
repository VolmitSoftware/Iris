import { describe, expect, it } from 'vitest'
import { DEFAULT_LAYOUT, edgeOf, growthsOf, layoutFrom, moveWindow, resizeEdge, splitWindows, toggleWindow } from './dockLayout'

const ids = (windows: { id: string }[]): string[] => windows.map((window) => window.id)

describe('dockLayout', () => {
  it('docks a window to another edge and leaves its old one', () => {
    const moved = moveWindow(DEFAULT_LAYOUT, 'contents', 'bottom', 0)
    expect(ids(moved.edges.left)).toEqual(['views'])
    expect(ids(moved.edges.bottom)).toEqual(['contents'])
    expect(edgeOf(moved, 'contents')).toBe('bottom')
  })

  it('puts a window between the others of an edge, counting them without it', () => {
    const moved = moveWindow(DEFAULT_LAYOUT, 'details', 'left', 1)
    expect(ids(moved.edges.left)).toEqual(['views', 'details', 'contents'])
    expect(ids(moveWindow(moved, 'views', 'left', 2).edges.left)).toEqual(['details', 'contents', 'views'])
  })

  it('opens a window it docks', () => {
    const hidden = toggleWindow(DEFAULT_LAYOUT, 'details')
    expect(hidden.edges.right[0].open).toBe(false)
    expect(moveWindow(hidden, 'details', 'top', 0).edges.top[0].open).toBe(true)
  })

  it('splits the length of two neighbours as dragged, keeping what they share', () => {
    const split = splitWindows(DEFAULT_LAYOUT, 'left', 'views', 'contents', 300, 100)
    expect(split.edges.left.map((window) => window.share)).toEqual([1.5, 0.5])
    expect(split.edges.right).toEqual(DEFAULT_LAYOUT.edges.right)
  })

  it('grows each window at least as much as CSS needs to fill the edge with it alone', () => {
    const split = splitWindows(DEFAULT_LAYOUT, 'left', 'views', 'contents', 300, 100)
    expect(growthsOf(split.edges.left)).toEqual([3, 1])
  })

  it('splits evenly a stored layout from before windows had shares', () => {
    const stored = { ...DEFAULT_LAYOUT, edges: { ...DEFAULT_LAYOUT.edges, left: [{ id: 'views', open: true }, { id: 'contents', open: false }] } }
    expect(layoutFrom(stored).edges.left).toEqual([
      { id: 'views', open: true, share: 1 },
      { id: 'contents', open: false, share: 1 }
    ])
  })

  it('keeps an edge between its smallest and largest size', () => {
    expect(resizeEdge(DEFAULT_LAYOUT, 'left', 20).sizes.left).toBe(140)
    expect(resizeEdge(DEFAULT_LAYOUT, 'bottom', 9000).sizes.bottom).toBe(640)
  })

  it('falls back to the default for a stored layout that misses or repeats a window', () => {
    expect(layoutFrom(null)).toBe(DEFAULT_LAYOUT)
    const missing = { ...DEFAULT_LAYOUT, edges: { ...DEFAULT_LAYOUT.edges, right: [] } }
    expect(layoutFrom(missing)).toBe(DEFAULT_LAYOUT)
    const repeated = { ...DEFAULT_LAYOUT, edges: { ...DEFAULT_LAYOUT.edges, top: [{ id: 'views', open: true }] } }
    expect(layoutFrom(repeated)).toBe(DEFAULT_LAYOUT)
    const moved = moveWindow(DEFAULT_LAYOUT, 'views', 'right', 0)
    expect(layoutFrom(JSON.parse(JSON.stringify(moved)))).toEqual(moved)
  })
})
