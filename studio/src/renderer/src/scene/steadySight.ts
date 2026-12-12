import type { PerspectiveCamera } from 'three'
import type { SightView } from './cameraSight'

interface ViewSize {
  width: number
  height: number
}

/**
 * The view to plan the terrain for. Resizing the viewport leaves the camera where it was, so until the camera moves
 * the plan keeps the widest shape the viewport has had: a narrower viewport shows less of the same tiles instead of
 * spending the tiles it no longer shows on finer ones. A viewport wider than before is planned as it is.
 */
export class SteadySight {
  private pose: string | null = null
  private widest: ViewSize | null = null

  viewToPlan(view: SightView): SightView {
    const pose = poseOf(view.camera, view.orbitDistance)
    const size = { width: view.width, height: view.height }
    if (pose !== this.pose || this.widest === null || aspectOf(size) >= aspectOf(this.widest)) {
      this.pose = pose
      this.widest = size
      return view
    }
    const camera = view.camera.clone()
    camera.aspect = aspectOf(this.widest)
    camera.updateProjectionMatrix()
    return { ...view, ...this.widest, camera }
  }
}

function aspectOf(size: ViewSize): number {
  return size.width / size.height
}

// Where the camera stands, where it looks and how far it sees; the shape of the viewport is not part of it.
function poseOf(camera: PerspectiveCamera, orbitDistance: number): string {
  camera.updateMatrixWorld()
  return [...camera.matrixWorld.elements, camera.fov, camera.zoom, orbitDistance].join(',')
}
