import { useEffect, useRef, useState } from 'react'
import { ContextMenu, ContextMenuContent, ContextMenuTrigger } from '@/components/ui/context-menu'
import { Box3, ColorManagement, LinearSRGBColorSpace, MOUSE, PerspectiveCamera, Ray, Raycaster, Scene, Sphere, Vector2, Vector3, type Object3D } from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { WebGPURenderer } from 'three/webgpu'
import type { SightView } from '../scene/cameraSight'
import { studioGpu } from '../scene/studioGpu'
import { surfaceAlong } from '../scene/surfacePick'

// Colours are worked out as Minecraft does, on the values a screen shows: a texture times its tint times the light
// on its face. Left to manage colours, three.js would take those values for linear light and encode them again, which
// pales every colour and flattens the shading.
ColorManagement.enabled = false

const FIELD_OF_VIEW_DEGREES = 45
// Looking down at the scene from the south east.
const VIEW_DIRECTION = new Vector3(1, 0.8, 1.2).normalize()
const FRAMING_MARGIN = 1.15
const NEAREST_CLIP = 0.05
// Sizing the drawing buffer anew costs more than a frame, and so can drawing a whole world again, so while a pane is
// resized the last frame is stretched to fit and the view is only drawn anew once the size has held this long.
const BUFFER_FIT_DELAY_MILLIS = 150
// The near plane follows the orbit distance: a fixed tiny one leaves too little depth precision far away, so surfaces a block apart flicker.
const NEAR_CLIP_PER_ORBIT_DISTANCE = 0.01
// The far plane keeps up with zooming out, so ground reaching to the horizon stays in view.
const FAR_CLIP_PER_ORBIT_DISTANCE = 20

// A press that moves further than this between pressing and releasing is a drag, not a click.
const CLICK_SLOP_PIXELS = 4
// What is under the pointer is looked up once it rests this long, so sweeping across the view casts no rays.
const HOVER_REST_MILLIS = 90

// Ground is looked at from above: the camera stops a little over the horizon instead of going under it.
const LOWEST_OVER_GROUND_RADIANS = Math.PI / 2 - 0.05
const TURNS_ON_DRAG = { LEFT: MOUSE.ROTATE, MIDDLE: MOUSE.PAN, RIGHT: MOUSE.PAN }
const MOVES_ON_DRAG = { LEFT: MOUSE.PAN, MIDDLE: MOUSE.ROTATE, RIGHT: MOUSE.ROTATE }

const LEFT_BUTTON = 0
const RIGHT_BUTTON = 2
const NO_WEBGPU_TEXT = '3D needs WebGPU, which this machine does not offer'

function picks(event: PointerEvent): boolean {
  return event.button === LEFT_BUTTON && !event.shiftKey && !event.ctrlKey && !event.metaKey
}

// As on the map: a right click, or a click while holding Ctrl.
function asksAboutSpot(event: PointerEvent): boolean {
  return event.button === RIGHT_BUTTON || (event.button === LEFT_BUTTON && (event.ctrlKey || event.metaKey))
}

/** The camera of a viewport, for content that draws only what the camera looks at. */
export interface CameraLink {
  /** Where the camera is and how it looks now. */
  view(): SightView
  /** Tells the listener whenever the camera moves or the viewport changes size; returns how to stop. */
  onMoved(listener: () => void): () => void
  /** Draws the viewport again, after the content changed by itself. */
  redraw(): void
}

/** What a viewport shows: one object, and the box the camera frames when it is first shown. */
export interface ViewportContent {
  object: Object3D
  bounds: Box3
  /** Ground to travel over: a drag moves it as the map does and a right drag turns the view; anything else turns on a drag. */
  isGround?: boolean
  /** Where a ray first meets what is drawn within {@code reach}, or null; without it the viewport casts the ray at the object's meshes. */
  surfaceAlong?(ray: Ray, reach: number): Vector3 | null
  /** Called when the content is shown, so it can follow the camera; returns how to stop following when it goes. */
  follow?(camera: CameraLink): () => void
}

/** Where a click met the content, and the way it was looking; null when the click met nothing. */
export type PickedSurface = { point: Vector3; direction: Vector3 } | null

/** Where the resting pointer meets the content, and where the pointer is in the viewport, in pixels from its top left. */
export interface HoveredSurface {
  point: Vector3
  direction: Vector3
  x: number
  y: number
}

interface SceneViewportProps {
  content: ViewportContent | null
  /** Changes when the camera should frame the content again; the same content keeps the camera where it is. */
  framing?: unknown
  /** Called when the content is clicked, not dragged. */
  onPick?(picked: PickedSurface): void
  /** Called with what the pointer rests on, and with null once it rests on nothing, leaves, or drags. */
  onHover?(hovered: HoveredSurface | null): void
  /** What a spot on the content offers, as the map does for a spot on it. */
  spotActions?: SpotActions
}

/** What a spot offers; each is told the spot and the way the view looked at it. */
export interface SpotActions {
  /** Called when a spot is clicked while holding Ctrl. */
  onCtrlClick(spot: Vector3, direction: Vector3): void
  /** The items of the menu a right click on a spot opens, or null when the spot offers none and no menu opens. */
  menuItems(spot: Vector3, direction: Vector3): React.ReactNode | null
}

/** A spot the user asked about, and where on the screen they did. */
interface AskedSpot {
  spot: Vector3
  direction: Vector3
  gesture: 'ctrlClick' | 'rightClick'
  clientX: number
  clientY: number
}

/**
 * Something in 3D. An object turns on a drag and moves on a right drag; ground moves on a drag, as the map does, and
 * turns on a right drag. Either turns around what is in the middle, and scrolling comes closer to the cursor. The
 * camera stops with the mouse, and the view is drawn only when it changes.
 */
export function SceneViewport({ content, framing, onPick, onHover, spotActions }: SceneViewportProps): React.JSX.Element {
  const host = useRef<HTMLDivElement>(null)
  const stage = useRef<Stage | null>(null)
  const [menuSpot, setMenuSpot] = useState<{ spot: Vector3; direction: Vector3 } | null>(null)
  const latestSpotActions = useRef(spotActions)
  latestSpotActions.current = spotActions
  // A hidden tab lets go of its renderer and its view builds what it shows again; the camera comes back where it was
  // for as long as what is shown takes up the same box, until the camera is moved.
  const lastPose = useRef<CameraPose | null>(null)

  useEffect(() => {
    const created = new Stage(host.current!)
    stage.current = created
    return () => {
      lastPose.current = created.pose()
      created.dispose()
      stage.current = null
    }
  }, [])

  useEffect(() => {
    const current = stage.current
    if (current === null) {
      return
    }
    current.show(content)
    const pose = lastPose.current
    if (pose !== null && current.shows(pose.bounds)) {
      current.restorePose(pose)
    }
  }, [content])
  useEffect(() => {
    const current = stage.current
    const pose = lastPose.current
    if (current === null) {
      return
    }
    if (pose !== null && current.shows(pose.bounds)) {
      current.restorePose(pose)
      return
    }
    lastPose.current = null
    current.frameShown()
  }, [framing])
  useEffect(() => {
    const forgetPose = (): void => {
      lastPose.current = null
    }
    const element = host.current!
    element.addEventListener('pointerdown', forgetPose)
    element.addEventListener('wheel', forgetPose)
    return () => {
      element.removeEventListener('pointerdown', forgetPose)
      element.removeEventListener('wheel', forgetPose)
    }
  }, [])
  useEffect(() => stage.current?.onPick(onPick ?? null), [onPick])
  useEffect(() => stage.current?.onHover(onHover ?? null), [onHover])

  const offersSpotActions = spotActions !== undefined
  useEffect(() => {
    if (!offersSpotActions) {
      return
    }
    stage.current?.onSpotAsked((asked) => {
      if (asked.gesture === 'ctrlClick') {
        latestSpotActions.current?.onCtrlClick(asked.spot, asked.direction)
        return
      }
      if (latestSpotActions.current?.menuItems(asked.spot, asked.direction) == null) {
        return
      }
      setMenuSpot({ spot: asked.spot, direction: asked.direction })
      stage.current?.openMenuAt(asked.clientX, asked.clientY)
    })
    return () => stage.current?.onSpotAsked(null)
  }, [offersSpotActions])
  useEffect(() => keepPressFromOpeningMenu(host.current!), [])

  return (
    <ContextMenu onOpenChange={(open) => !open && setMenuSpot(null)}>
      <ContextMenuTrigger asChild>
        <div ref={host} className="absolute inset-0 bg-map-background" />
      </ContextMenuTrigger>
      <ContextMenuContent className="min-w-56">{menuSpot !== null && spotActions?.menuItems(menuSpot.spot, menuSpot.direction)}</ContextMenuContent>
    </ContextMenu>
  )
}

// A right press turns the view, so the menu waits for a right click that did not: the browser's own request for a menu,
// which comes with the press, is kept from the menu, and the viewport asks for it itself.
function keepPressFromOpeningMenu(host: HTMLElement): () => void {
  const swallow = (event: MouseEvent): void => {
    if (event.isTrusted) {
      event.preventDefault()
      event.stopPropagation()
    }
  }
  host.addEventListener('contextmenu', swallow, { capture: true })
  return () => host.removeEventListener('contextmenu', swallow, { capture: true })
}


interface CameraPose {
  position: Vector3
  target: Vector3
  framedFar: number
  /** The box of what was shown, null when nothing was. */
  bounds: Box3 | null
}

/**
 * The renderer, camera and controls of one viewport. What it shows belongs to whoever built it, who frees it. The
 * renderer comes once the GPU device does; until then the controls already follow the mouse and nothing is drawn.
 */
class Stage {
  private renderer: WebGPURenderer | null = null
  private disposed = false
  private readonly camera = new PerspectiveCamera(FIELD_OF_VIEW_DEGREES, 1, NEAREST_CLIP, 10_000)
  private readonly scene = new Scene()
  private readonly controls: OrbitControls
  private readonly resizes: ResizeObserver
  private readonly moveListeners = new Set<() => void>()
  private shown: ViewportContent | null = null
  private stopFollowing: (() => void) | null = null
  private framed = false
  private framedFar = this.camera.far
  private frameRequested = false
  private bufferFitted = false
  private bufferFitTimer: number | undefined
  private pickListener: ((picked: PickedSurface) => void) | null = null
  private pressedAt: { x: number; y: number } | null = null
  private spotListener: ((asked: AskedSpot) => void) | null = null
  private spotPressedAt: { x: number; y: number } | null = null
  private hoverListener: ((hovered: HoveredSurface | null) => void) | null = null
  private hoverTimer: number | undefined
  private hovering = false

  constructor(private readonly host: HTMLDivElement) {
    // Nothing moves the scene itself; left to update, it would recompute every object's place each frame.
    this.scene.matrixAutoUpdate = false
    this.controls = new OrbitControls(this.camera, host)
    this.controls.zoomToCursor = true
    this.navigateAs(false)
    host.addEventListener('pointerdown', (event) => {
      this.pressedAt = picks(event) ? { x: event.clientX, y: event.clientY } : null
      this.spotPressedAt = asksAboutSpot(event) ? { x: event.clientX, y: event.clientY } : null
      this.pivotOnSurfaceInMiddle()
    })
    host.addEventListener('pointerup', (event) => {
      this.pickIfClicked(event)
      this.askAboutSpotIfClicked(event)
    })
    host.addEventListener('pointermove', (event) => this.hoverOnceResting(event))
    host.addEventListener('pointerleave', () => this.endHover())
    this.controls.addEventListener('change', () => {
      this.fitClipToOrbit()
      this.notifyMoved()
      this.requestFrame()
    })
    this.resizes = new ResizeObserver(() => this.stretchToHost())
    this.resizes.observe(host)
    void this.startRenderer()
  }

  private async startRenderer(): Promise<void> {
    let device: GPUDevice
    try {
      device = await studioGpu()
    } catch {
      this.showWithoutWebGpu()
      return
    }
    const renderer = new WebGPURenderer({ device, antialias: true, alpha: true })
    await renderer.init()
    if (this.disposed) {
      renderer.dispose()
      return
    }
    renderer.outputColorSpace = LinearSRGBColorSpace
    renderer.setPixelRatio(window.devicePixelRatio)
    renderer.setClearAlpha(0)
    renderer.domElement.style.cssText = 'display:block;width:100%;height:100%'
    this.host.appendChild(renderer.domElement)
    this.renderer = renderer
    this.fitBufferToHost()
  }

  private showWithoutWebGpu(): void {
    const note = document.createElement('div')
    note.className = 'flex h-full items-center justify-center text-sm text-muted-foreground'
    note.textContent = NO_WEBGPU_TEXT
    this.host.appendChild(note)
  }

  show(content: ViewportContent | null): void {
    this.endHover()
    this.removeShown()
    this.shown = content
    if (content !== null) {
      this.scene.add(content.object)
      this.navigateAs(content.isGround === true)
      if (!this.framed) {
        this.frameShown()
      }
      this.stopFollowing = content.follow?.(this.cameraLink()) ?? null
    }
    this.requestFrame()
  }

  private navigateAs(ground: boolean): void {
    this.controls.mouseButtons = ground ? MOVES_ON_DRAG : TURNS_ON_DRAG
    // Ground moves along itself, so dragging up brings what is further away closer instead of lifting the camera.
    this.controls.screenSpacePanning = !ground
    this.controls.maxPolarAngle = ground ? LOWEST_OVER_GROUND_RADIANS : Math.PI
  }

  private removeShown(): void {
    this.stopFollowing?.()
    this.stopFollowing = null
    if (this.shown !== null) {
      this.scene.remove(this.shown.object)
    }
  }

  private cameraLink(): CameraLink {
    return {
      view: () => ({
        camera: this.camera,
        width: this.host.clientWidth,
        height: this.host.clientHeight,
        orbitDistance: this.camera.position.distanceTo(this.controls.target)
      }),
      onMoved: (listener) => {
        this.moveListeners.add(listener)
        return () => this.moveListeners.delete(listener)
      },
      redraw: () => this.requestFrame()
    }
  }

  private notifyMoved(): void {
    this.moveListeners.forEach((listener) => listener())
  }

  frameShown(): void {
    if (this.shown === null) {
      this.framed = false
      return
    }
    this.framed = true
    const bounds = this.shown.bounds
    const sphere = bounds.isEmpty() ? new Sphere(new Vector3(), 1) : bounds.getBoundingSphere(new Sphere())
    const halfVertical = (FIELD_OF_VIEW_DEGREES * Math.PI) / 360
    const halfHorizontal = Math.atan(Math.tan(halfVertical) * this.camera.aspect)
    const distance = (sphere.radius * FRAMING_MARGIN) / Math.sin(Math.min(halfVertical, halfHorizontal))
    this.controls.target.copy(sphere.center)
    this.camera.position.copy(sphere.center).addScaledVector(VIEW_DIRECTION, distance)
    this.framedFar = distance * 10 + sphere.radius * 4
    this.controls.update()
    this.fitClipToOrbit()
    this.notifyMoved()
    this.requestFrame()
  }

  pose(): CameraPose {
    return { position: this.camera.position.clone(), target: this.controls.target.clone(), framedFar: this.framedFar, bounds: this.shown?.bounds.clone() ?? null }
  }

  /** Whether what is shown takes up {@code bounds}, or nothing is shown yet to say otherwise. */
  shows(bounds: Box3 | null): boolean {
    return this.shown === null || (bounds !== null && this.shown.bounds.equals(bounds))
  }

  restorePose(pose: CameraPose): void {
    this.framed = true
    this.framedFar = pose.framedFar
    this.camera.position.copy(pose.position)
    this.controls.target.copy(pose.target)
    this.controls.update()
    this.fitClipToOrbit()
    this.notifyMoved()
    this.requestFrame()
  }

  onPick(listener: ((picked: PickedSurface) => void) | null): void {
    this.pickListener = listener
  }

  // A press that stays where it was is a click; one that moved turned the view.
  private pickIfClicked(event: PointerEvent): void {
    const pressed = this.pressedAt
    this.pressedAt = null
    if (pressed === null || this.shown === null || this.pickListener === null) {
      return
    }
    if (Math.hypot(event.clientX - pressed.x, event.clientY - pressed.y) > CLICK_SLOP_PIXELS) {
      return
    }
    this.pickListener(this.surfaceUnder(event))
  }

  onSpotAsked(listener: ((asked: AskedSpot) => void) | null): void {
    this.spotListener = listener
  }

  private askAboutSpotIfClicked(event: PointerEvent): void {
    const pressed = this.spotPressedAt
    this.spotPressedAt = null
    if (pressed === null || this.spotListener === null) {
      return
    }
    if (Math.hypot(event.clientX - pressed.x, event.clientY - pressed.y) > CLICK_SLOP_PIXELS) {
      return
    }
    const surface = this.surfaceUnder(event)
    if (surface === null) {
      return
    }
    const gesture = event.button === RIGHT_BUTTON ? 'rightClick' : 'ctrlClick'
    this.spotListener({ spot: surface.point, direction: surface.direction, gesture, clientX: event.clientX, clientY: event.clientY })
  }

  // The controls cancel every request for a menu on the viewport, and the menu opens only for one not cancelled, so they
  // are off while the viewport asks for its own.
  openMenuAt(clientX: number, clientY: number): void {
    this.controls.enabled = false
    try {
      this.host.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX, clientY }))
    } finally {
      this.controls.enabled = true
    }
  }

  onHover(listener: ((hovered: HoveredSurface | null) => void) | null): void {
    if (listener === null) {
      this.endHover()
    }
    this.hoverListener = listener
  }

  private hoverOnceResting(event: PointerEvent): void {
    window.clearTimeout(this.hoverTimer)
    if (this.hoverListener === null) {
      return
    }
    if (event.buttons !== 0) {
      this.endHover()
      return
    }
    const { clientX, clientY } = event
    this.hoverTimer = window.setTimeout(() => {
      const surface = this.surfaceAt(clientX, clientY)
      const bounds = this.host.getBoundingClientRect()
      this.hovering = surface !== null
      this.hoverListener?.(surface === null ? null : { ...surface, x: clientX - bounds.left, y: clientY - bounds.top })
    }, HOVER_REST_MILLIS)
  }

  private endHover(): void {
    window.clearTimeout(this.hoverTimer)
    if (this.hovering) {
      this.hovering = false
      this.hoverListener?.(null)
    }
  }

  private surfaceUnder(event: PointerEvent): PickedSurface {
    return this.surfaceAt(event.clientX, event.clientY)
  }

  private surfaceAt(clientX: number, clientY: number): PickedSurface {
    if (this.shown === null) {
      return null
    }
    const bounds = this.host.getBoundingClientRect()
    const pointer = new Vector2(((clientX - bounds.left) / bounds.width) * 2 - 1, -((clientY - bounds.top) / bounds.height) * 2 + 1)
    const caster = new Raycaster()
    this.camera.updateMatrixWorld()
    caster.setFromCamera(pointer, this.camera)
    const point = surfaceAlong(this.shown, caster.ray, this.camera.far)
    return point === null ? null : { point, direction: caster.ray.direction.clone() }
  }

  // The pivot slides along the line of sight, so the picture stays put while turning now goes around what is there,
  // and moving keeps pace with it.
  private pivotOnSurfaceInMiddle(): void {
    if (this.shown === null) {
      return
    }
    const ray = new Ray(this.camera.getWorldPosition(new Vector3()), this.camera.getWorldDirection(new Vector3()))
    const hit = surfaceAlong(this.shown, ray, this.camera.far)
    if (hit === null) {
      return
    }
    this.controls.target.copy(hit)
    this.fitClipToOrbit()
    this.notifyMoved()
    this.requestFrame()
  }

  private fitClipToOrbit(): void {
    const orbitDistance = this.camera.position.distanceTo(this.controls.target)
    this.camera.near = Math.max(NEAREST_CLIP, orbitDistance * NEAR_CLIP_PER_ORBIT_DISTANCE)
    this.camera.far = Math.max(this.framedFar, orbitDistance * FAR_CLIP_PER_ORBIT_DISTANCE)
    this.camera.updateProjectionMatrix()
  }

  dispose(): void {
    window.clearTimeout(this.hoverTimer)
    this.removeShown()
    this.resizes.disconnect()
    window.clearTimeout(this.bufferFitTimer)
    this.controls.dispose()
    this.disposed = true
    this.renderer?.dispose()
    this.renderer?.domElement.remove()
    this.renderer = null
  }

  private stretchToHost(): void {
    if (!this.bufferFitted) {
      this.fitBufferToHost()
      return
    }
    window.clearTimeout(this.bufferFitTimer)
    this.bufferFitTimer = window.setTimeout(() => this.fitBufferToHost(), BUFFER_FIT_DELAY_MILLIS)
  }

  private fitBufferToHost(): void {
    const width = this.host.clientWidth
    const height = this.host.clientHeight
    if (width === 0 || height === 0 || this.renderer === null) {
      return
    }
    this.renderer.setSize(width, height, false)
    this.bufferFitted = true
    this.fitCameraTo(width, height)
    this.notifyMoved()
    // Sizing the canvas wipes it, so waiting for the next frame would show it blank.
    this.renderer.render(this.scene, this.camera)
  }

  private fitCameraTo(width: number, height: number): void {
    this.camera.aspect = width / height
    this.camera.updateProjectionMatrix()
  }

  private requestFrame(): void {
    if (this.frameRequested) {
      return
    }
    this.frameRequested = true
    requestAnimationFrame(() => {
      this.frameRequested = false
      this.renderer?.render(this.scene, this.camera)
    })
  }
}
