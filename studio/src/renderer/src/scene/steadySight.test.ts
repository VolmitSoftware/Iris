import { PerspectiveCamera, Vector3 } from 'three'
import { describe, expect, it } from 'vitest'
import { CameraSight, type SightView } from './cameraSight'
import { planCover } from './terrainCover'
import { tileKey } from './terrainTiles'
import { SteadySight } from './steadySight'

const COARSEST_LEVEL = 12
const LOOKED_AT = new Vector3(0, 64, 0)
const HEIGHT_ABOVE_GROUND = 2000

// Looks down at the ground around the origin from the south, as the viewport's camera does.
function cameraLookingDown(): PerspectiveCamera {
  const camera = new PerspectiveCamera(45, 1, 20, HEIGHT_ABOVE_GROUND * 20)
  camera.position.set(0, 64 + HEIGHT_ABOVE_GROUND, HEIGHT_ABOVE_GROUND * 0.6)
  camera.lookAt(LOOKED_AT)
  return camera
}

// The viewport sized anew, as it fits its camera to it.
function viewOf(camera: PerspectiveCamera, width: number, height: number): SightView {
  camera.aspect = width / height
  camera.updateProjectionMatrix()
  return { camera, width, height, orbitDistance: camera.position.distanceTo(LOOKED_AT) }
}

function wantedFor(view: SightView): string[] {
  return planCover(new CameraSight(view, 0, 128), () => 'none', COARSEST_LEVEL).wanted.map(tileKey)
}

describe('steady sight', () => {
  it('asks for the same tiles in a narrower viewport while the camera stays', () => {
    const camera = cameraLookingDown()
    const steady = new SteadySight()
    const wide = wantedFor(steady.viewToPlan(viewOf(camera, 889, 812)))

    const narrower = viewOf(camera, 680, 670)

    expect(wantedFor(narrower)).not.toEqual(wide)
    expect(wantedFor(steady.viewToPlan(narrower))).toEqual(wide)
  })

  it('plans a wider viewport as it is', () => {
    const camera = cameraLookingDown()
    const steady = new SteadySight()
    steady.viewToPlan(viewOf(camera, 680, 670))

    const wider = viewOf(camera, 889, 812)

    expect(steady.viewToPlan(wider)).toBe(wider)
  })

  it('plans the viewport as it is once the camera moved', () => {
    const camera = cameraLookingDown()
    const steady = new SteadySight()
    steady.viewToPlan(viewOf(camera, 889, 812))
    steady.viewToPlan(viewOf(camera, 680, 670))

    camera.position.x += 100
    const moved = viewOf(camera, 680, 670)

    expect(steady.viewToPlan(moved)).toBe(moved)
  })
})
