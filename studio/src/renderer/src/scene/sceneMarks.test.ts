import { Raycaster, Vector3 } from 'three'
import { describe, expect, it } from 'vitest'
import { NO_PART } from '../bridge/types'
import type { SceneMark } from './sceneDecoding'
import { buildMarkLines, isLit, segmentsOf } from './sceneMarks'

const BOX: SceneMark = { shape: 'box', tone: 'outline', part: 0, from: [0, 0, 0], to: [2, 1, 3] }
const ARROW: SceneMark = { shape: 'arrow', tone: 'open', part: 1, from: [0.5, 0.5, 0.5], to: [2, 0.5, 0.5] }
const FAILURE: SceneMark = { shape: 'box', tone: 'failure', part: NO_PART, from: [5, 0, 0], to: [6, 1, 1] }

describe('scene marks', () => {
  it('draws a box as its twelve edges between its corners', () => {
    const { positions } = segmentsOf([BOX])
    expect(positions.length).toBe(12 * 2 * 3)
    const xs = new Set(positions.filter((_, index) => index % 3 === 0))
    expect(xs).toEqual(new Set([0, 2]))
  })

  it('draws an arrow as a shaft with four barbs that meet at its head', () => {
    const { positions } = segmentsOf([ARROW])
    expect(positions.length).toBe(5 * 2 * 3)
    expect(positions.slice(0, 6)).toEqual([0.5, 0.5, 0.5, 2, 0.5, 0.5])
    for (let barb = 1; barb < 5; barb++) {
      expect(positions.slice(barb * 6, barb * 6 + 3)).toEqual([2, 0.5, 0.5])
      expect(positions[barb * 6 + 3]).toBeLessThan(2)
    }
  })

  it('lights every mark while no part is highlighted, and then only the part and the failures', () => {
    expect([BOX, ARROW, FAILURE].map((mark) => isLit(mark, NO_PART))).toEqual([true, true, true])
    expect([BOX, ARROW, FAILURE].map((mark) => isLit(mark, 1))).toEqual([false, true, true])
  })

  it('never catches a click', () => {
    const lines = buildMarkLines([BOX], NO_PART)
    const caster = new Raycaster(new Vector3(1, 5, 1.5), new Vector3(0, -1, 0))
    expect(caster.intersectObject(lines.object, true)).toEqual([])
    lines.dispose()
  })
})
