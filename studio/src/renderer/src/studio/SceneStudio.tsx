import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Group, type Vector3 } from 'three'
import { Button } from '@/components/ui/button'
import { ContextMenuItem } from '@/components/ui/context-menu'
import { ScrollArea } from '@/components/ui/scroll-area'
import { Toggle } from '@/components/ui/toggle'
import type { BridgeClient } from '../bridge/BridgeClient'
import { NO_PART, type JsonPath, type ProfileFormState, type SceneEntry, type SceneViewInfo } from '../bridge/types'
import { parsedText } from '../editor/jsonValues'
import { nodeDrawingPart, nodeWithPath } from '../editor/nodeLayout'
import { SuggestionStore } from '../editor/suggestionStore'
import { useNodeEditor } from '../editor/useNodeEditor'
import { BlockColors } from '../scene/blockColors'
import { BlockIndex, blockAtHit, NO_BLOCK } from '../scene/blockPick'
import { BlockModels } from '../scene/blockModels'
import { BridgeAssets } from '../scene/BridgeAssets'
import { countFarLeaves } from '../scene/farLeaves'
import { blocksInPart, blocksOutsidePart } from '../scene/partFocus'
import { INTS_PER_BLOCK, type BlockScene, type MarkTone, type ScenePartInfo } from '../scene/sceneDecoding'
import { buildMarkLines, TONE_COLORS, TONE_LABELS, TONE_ORDER } from '../scene/sceneMarks'
import { buildSceneMesh, type SceneMesh } from '../scene/sceneMesh'
import { BakeMeter, useBakeTiming } from './BakeMeter'
import { BlockIcon } from './BlockIcon'
import { hexColor } from './colors'
import { EntryBrowser } from './EntryBrowser'
import { useEntryFiles } from './EntryFileDialogs'
import { NodePane } from './NodePane'
import { ProfileFormPanel } from './ProfileFormPanel'
import { DetailPanel, HEADER_CHOICE, SidebarPanel, SizeChoice, Stepper, ViewIsland } from './Sidebar'
import { useSettledEntry, useTab, type TabHandle } from './tabContext'
import { SceneViewport, type HoveredSurface, type PickedSurface, type SpotActions, type ViewportContent } from './SceneViewport'

const NUMBER = new Intl.NumberFormat('en-US')
const DEFAULT_NAMESPACE_PREFIX = 'minecraft:'
const FAR_LEAVES_HINT = 'Leaves more than 6 blocks from wood. Vanilla would let them decay, so they are made persistent.'

interface SceneStudioProps {
  client: BridgeClient
  view: SceneViewInfo
  /** Changes when the pack reloads, so the entries and the scene are read again. */
  packRevision: number
  /** What the status bar says about the scene, or null while none is shown. */
  onSummary(summary: string | null): void
  tell(message: string): void
}

/**
 * A scene view: its entries on the right, the chosen one in 3D in the middle, with the blocks it is made of. An
 * editable view shows the entry's file as nodes under the scene, each with its settings edited in place.
 */
export function SceneStudio({ client, view, packRevision, onSummary, tell }: SceneStudioProps): React.JSX.Element {
  const [waiting, setWaiting] = useState<string | null>(null)
  const images = useMemo(() => new BridgeAssets(client, setWaiting), [client])
  const models = useMemo(() => new BlockModels(images), [images])
  const blockLooks = useMemo(() => new BlockColors(models, images), [models, images])
  const entries = useSceneEntries(client, view.id, packRevision, tell)
  const tab = useTab()
  const [chosen, setChosen] = useState<{ key: string; variant: number } | null>(null)
  const entry = entries.find((candidate) => candidate.key === tab.entry) ?? entries[0] ?? null
  useSettledEntry(tab, entry?.key ?? null, entry?.name ?? null)
  const variant = entry !== null && chosen?.key === entry.key ? Math.min(chosen.variant, entry.variants - 1) : 0
  const entryKeys = useMemo(() => entries.map((candidate) => candidate.key), [entries])
  const files = useEntryFiles(client, view.id, entryKeys, (key) => tab.choose(key, true), tell)
  const [farLeavesOnly, setFarLeavesOnly] = useState(false)
  const [chosenSize, setChosenSize] = useState<{ viewId: string; size: number } | null>(null)
  const size = chosenSize?.viewId === view.id ? chosenSize.size : (view.sizes?.opening ?? null)
  const chooseVariant = (next: number): void => {
    if (entry !== null) {
      setChosen({ key: entry.key, variant: (next + entry.variants) % entry.variants })
    }
  }

  const bakeTiming = useBakeTiming(client, view.id, entry?.key ?? null, view.baked, packRevision, tell)

  const openEditor = useNodeEditor(client, view.id, view.editable ? (entry?.key ?? null) : null, packRevision, tell)
  const { keep } = tab
  const editor = useMemo(
    () => ({
      ...openEditor,
      edit: (...change: Parameters<typeof openEditor.edit>) => {
        keep()
        return openEditor.edit(...change)
      }
    }),
    [openEditor, keep]
  )
  const [selectedPath, setSelectedPath] = useState<JsonPath | null>(null)
  const selected = editor.state?.roots != null && selectedPath !== null ? nodeWithPath(editor.state.roots, selectedPath) : null
  const values = useMemo(() => (editor.state === null ? undefined : parsedText(editor.state.text)), [editor.state])
  const suggestions = useMemo(() => new SuggestionStore((of) => client.suggestions(of)), [client, packRevision])

  const [pickedPart, setPickedPart] = useState(NO_PART)
  const highlightedPart = view.parts ? (selected?.partId ?? pickedPart) : NO_PART
  const [typed, setTyped] = useState<{ owner: string; values: Record<string, string> }>({ owner: '', values: NO_OVERRIDES })
  const typedOwner = `${view.id}:${entry?.key ?? ''}`
  const overrides = typed.owner === typedOwner ? typed.values : NO_OVERRIDES
  const changeSetting = (name: string, value: string | null): void => {
    keep()
    setTyped((current) => {
      const next = { ...(current.owner === typedOwner ? current.values : NO_OVERRIDES) }
      if (value === null) {
        delete next[name]
      } else {
        next[name] = value
      }
      return { owner: typedOwner, values: next }
    })
  }
  const profileForm = useProfileForm(client, view, entry?.key ?? null, overrides, packRevision, tell)
  const { scene, shown, sceneParts, building } = useSceneMesh(client, view, entry, variant, size, overrides, packRevision, models, images, farLeavesOnly, highlightedPart, tell)
  const shownScene = shown?.scene ?? null
  const blockIndex = useMemo(() => (shownScene === null ? null : new BlockIndex(shownScene)), [shownScene])
  const shownParts = partsOf(sceneParts, shownScene)
  const blockUnder = (point: Vector3, direction: Vector3): number => (blockIndex === null ? NO_BLOCK : blockAtHit(blockIndex, point, direction))
  const partUnder = (point: Vector3, direction: Vector3): number => {
    const block = blockUnder(point, direction)
    return block === NO_BLOCK || shownParts === null ? NO_PART : shownParts[block]
  }
  const [showsMarks, setShowsMarks] = useState(true)
  const content = useMarkedContent(shown, highlightedPart, showsMarks)
  const hovered = useHoveredPart(partUnder)
  const spotActions = usePartOpening(shownScene, partUnder, tab)
  const pickPart = (picked: PickedSurface): void => {
    const choose = (part: number): void => {
      setPickedPart(part)
      setSelectedPath(part === NO_PART || editor.state?.roots == null ? null : (nodeDrawingPart(editor.state.roots, part)?.path ?? null))
    }
    const block = picked === null ? NO_BLOCK : blockUnder(picked.point, picked.direction)
    if (block === NO_BLOCK) {
      choose(NO_PART)
    } else if (shownParts === null) {
      tell('Still finding which part placed each block')
    } else if (shownParts[block] === NO_PART) {
      choose(NO_PART)
      tell('That block belongs to no part')
    } else {
      choose(shownParts[block])
    }
  }

  const summaryParts = partsOf(sceneParts, scene)
  useEffect(
    () =>
      onSummary(
        entry === null || scene === null ? null : summaryOf(entry, scene, summaryParts === null ? '' : partNote(summaryParts, highlightedPart, scene.parts[String(highlightedPart)]))
      ),
    [entry, scene, summaryParts, highlightedPart, onSummary]
  )
  useEffect(() => () => onSummary(null), [onSummary])
  useEffect(() => {
    setSelectedPath(null)
    setPickedPart(NO_PART)
  }, [entry?.key])

  return (
    <>
      <SidebarPanel className="flex-1">
        <EntryBrowser
          className="flex-1"
          title={view.label}
          entries={entries}
          current={entry?.key ?? null}
          onSelect={(key) => tab.choose(key)}
          onKeep={(key) => tab.choose(key, true)}
          fileActions={view.creatable ? files.actions : undefined}
        />
        {files.dialogs}
      </SidebarPanel>
      <div className="flex min-w-0 flex-1 flex-col gap-1.5">
        <SceneArea
          title={view.label}
          entry={entry}
          variant={variant}
          sizes={view.sizes?.blocksAcross ?? null}
          size={size}
          shown={shown}
          content={content}
          status={building && entry !== null ? (waiting ?? `Building ${entry.name}`) : null}
          onVariant={chooseVariant}
          onSize={(next) => setChosenSize({ viewId: view.id, size: next })}
          onPick={view.parts ? pickPart : undefined}
          marks={shownScene !== null && shownScene.marks.length > 0 ? { shown: showsMarks, tones: tonesOf(shownScene), onShown: setShowsMarks } : null}
          pointedAt={describesParts(shownScene) ? hovered.pointedAt(shownScene!) : null}
          onHover={describesParts(shownScene) ? hovered.onHover : undefined}
          spotActions={spotActions}
        />
        {view.editable && entry !== null && (
          <NodePane
            editor={editor}
            entryKey={entry.key}
            values={values}
            suggestions={suggestions}
            selected={selected}
            onSelect={(node) => {
              setSelectedPath(node?.path ?? null)
              setPickedPart(NO_PART)
            }}
          />
        )}
      </div>
      <DetailPanel>
        {view.form === true && <ProfileFormPanel className="flex-[5]" state={profileForm} onChange={changeSetting} onResetAll={() => setTyped({ owner: typedOwner, values: NO_OVERRIDES })} />}
        {view.baked && entry !== null && <BakeMeter timing={bakeTiming} />}
        <BlockList scene={scene} blocks={blockLooks} farLeavesOnly={farLeavesOnly} onFarLeavesOnly={setFarLeavesOnly} />
      </DetailPanel>
    </>
  )
}

/** Whether the marks over the scene are drawn, and which tones they come in. */
interface MarkChoice {
  shown: boolean
  tones: MarkTone[]
  onShown(shown: boolean): void
}

/** The part the pointer rests on, and where in the viewport. */
interface PointedPart {
  about: ScenePartInfo
  x: number
  y: number
}

interface SceneAreaProps {
  /** What the island is called while no entry is chosen. */
  title: string
  entry: SceneEntry | null
  variant: number
  /** The sizes the scenes can be built at, or null when each entry has its own. */
  sizes: readonly number[] | null
  size: number | null
  shown: ShownScene | null
  /** What the viewport draws: the scene's mesh, with its marks when they are shown. */
  content: ViewportContent | null
  /** What is being built, or null when nothing is. */
  status: string | null
  onVariant(variant: number): void
  onSize(size: number): void
  /** Called when a block is clicked; absent when the scene has no parts to pick. */
  onPick?(picked: PickedSurface): void
  /** Null for a scene without marks. */
  marks: MarkChoice | null
  pointedAt: PointedPart | null
  onHover?(hovered: HoveredSurface | null): void
  spotActions?: SpotActions
}

const POINTER_LABEL_OFFSET_PIXELS = 14

function SceneArea({ title, entry, variant, sizes, size, shown, content, status, onVariant, onSize, onPick, marks, pointedAt, onHover, spotActions }: SceneAreaProps): React.JSX.Element {
  return (
    <ViewIsland
      className="flex-[11]"
      title={title}
      subtitle={entry?.name}
      tools={
        <>
          {marks !== null && (
            <Toggle size="sm" className={HEADER_CHOICE} pressed={marks.shown} title="Boxes around pieces and arrows out of connectors" onPressedChange={marks.onShown}>
              Outlines
            </Toggle>
          )}
          {sizes !== null && size !== null && <SizeChoice sizes={sizes} size={size} onSize={onSize} />}
          {entry !== null && entry.variants > 1 && (
            <Stepper
              label={`Variant ${variant + 1} of ${entry.variants}`}
              backHint="Previous variant"
              onHint="Next variant"
              onBack={() => onVariant(variant - 1)}
              onOn={() => onVariant(variant + 1)}
            />
          )}
        </>
      }
    >
      <SceneViewport content={content} framing={shown?.scene} onPick={onPick} onHover={onHover} spotActions={spotActions} />
        {marks !== null && marks.shown && <MarkLegend tones={marks.tones} />}
        {pointedAt !== null && (
          <div
            className="pointer-events-none absolute max-w-[360px] rounded-md border border-overlay-border bg-card px-2 py-1 text-[12px] shadow-sm"
            style={{ left: pointedAt.x + POINTER_LABEL_OFFSET_PIXELS, top: pointedAt.y + POINTER_LABEL_OFFSET_PIXELS }}
          >
            <div className="truncate">{pointedAt.about.name}</div>
            {pointedAt.about.view !== undefined && <div className="text-[11px] text-muted-foreground">Ctrl+click to open</div>}
          </div>
        )}
        {status !== null && (
          <div className="pointer-events-none absolute top-3 left-1/2 -translate-x-1/2 rounded-md border border-overlay-border bg-card px-3 py-1.5 text-[12px] text-secondary-text">
            {status}
          </div>
        )}
    </ViewIsland>
  )
}

/** What each colour of the marks means, for the tones the scene uses. */
function MarkLegend({ tones }: { tones: MarkTone[] }): React.JSX.Element {
  return (
    <div className="pointer-events-none absolute bottom-2 left-2 flex flex-wrap gap-x-3 gap-y-1 rounded-md border border-overlay-border bg-card px-2 py-1 text-[11px] text-secondary-text">
      {tones.map((tone) => (
        <span key={tone} className="flex items-center gap-1.5">
          <span className="h-0.5 w-3 rounded-full" style={{ backgroundColor: hexColor(TONE_COLORS[tone]) }} />
          {TONE_LABELS[tone]}
        </span>
      ))}
    </div>
  )
}

function tonesOf(scene: BlockScene): MarkTone[] {
  return TONE_ORDER.filter((tone) => scene.marks.some((mark) => mark.tone === tone))
}

function describesParts(scene: BlockScene | null): boolean {
  return scene !== null && Object.keys(scene.parts).length > 0
}

/** The mesh with the scene's marks drawn over it, lit for the highlighted part; the marks are freed when replaced. */
function useMarkedContent(shown: ShownScene | null, highlightedPart: number, showsMarks: boolean): ViewportContent | null {
  const marks = shown?.scene.marks ?? NO_MARKS
  const lines = useMemo(() => (showsMarks && marks.length > 0 ? buildMarkLines(marks, highlightedPart) : null), [marks, highlightedPart, showsMarks])
  useEffect(() => () => lines?.dispose(), [lines])
  const meshContent = shown?.mesh.content ?? null
  return useMemo(() => {
    if (meshContent === null || lines === null) {
      return meshContent
    }
    return { object: new Group().add(meshContent.object, lines.object), bounds: meshContent.bounds }
  }, [meshContent, lines])
}

const NO_MARKS: BlockScene['marks'] = []

/**
 * The part the pointer rests on. The viewport keeps the first listener it is given, so the one handed out stays the same
 * and reads the newest way of finding a part.
 */
function useHoveredPart(partUnder: (point: Vector3, direction: Vector3) => number): {
  onHover(hovered: HoveredSurface | null): void
  pointedAt(scene: BlockScene): PointedPart | null
} {
  const [pointed, setPointed] = useState<{ part: number; x: number; y: number } | null>(null)
  const latestPartUnder = useRef(partUnder)
  latestPartUnder.current = partUnder
  const onHover = useCallback((hovered: HoveredSurface | null) => {
    setPointed(hovered === null ? null : { part: latestPartUnder.current(hovered.point, hovered.direction), x: hovered.x, y: hovered.y })
  }, [])
  const pointedAt = (scene: BlockScene): PointedPart | null => {
    const about = pointed === null || pointed.part === NO_PART ? undefined : scene.parts[String(pointed.part)]
    return about === undefined || pointed === null ? null : { about, x: pointed.x, y: pointed.y }
  }
  return { onHover, pointedAt }
}

/** Ctrl+click on a part, or its menu, opens the entry the part names, such as the piece a placed piece was made from. */
function usePartOpening(scene: BlockScene | null, partUnder: (point: Vector3, direction: Vector3) => number, tab: TabHandle): SpotActions | undefined {
  if (!describesParts(scene)) {
    return undefined
  }
  const openingAt = (spot: Vector3, direction: Vector3): Required<ScenePartInfo> | null => {
    const part = partUnder(spot, direction)
    const about = part === NO_PART ? undefined : scene!.parts[String(part)]
    return about?.view === undefined || about.key === undefined ? null : (about as Required<ScenePartInfo>)
  }
  return {
    onCtrlClick: (spot, direction) => {
      const opening = openingAt(spot, direction)
      if (opening !== null) {
        tab.open(opening.view, opening.key)
      }
    },
    menuItems: (spot, direction) => {
      const opening = openingAt(spot, direction)
      return opening === null ? null : <ContextMenuItem onSelect={() => tab.open(opening.view, opening.key)}>Open {opening.name}</ContextMenuItem>
    }
  }
}

function summaryOf(entry: SceneEntry, scene: BlockScene, partNote: string): string {
  const [width, height, depth] = [0, 1, 2].map((axis) => scene.max[axis] - scene.min[axis])
  const blocks = scene.blocks.length / INTS_PER_BLOCK
  return `${entry.key} · ${NUMBER.format(blocks)} blocks${partNote} · ${width} × ${height} × ${depth}`
}

// A part that only carves has no blocks of its own, which is why nothing lights up.
function partNote(parts: Int32Array, part: number, about: ScenePartInfo | undefined): string {
  if (part === NO_PART) {
    return ''
  }
  const blocks = blocksInPart(parts, part)
  if (about !== undefined) {
    return ` · ${about.name}: ${NUMBER.format(blocks)} blocks`
  }
  return blocks === 0 ? ' · part has no blocks here' : ` · part has ${NUMBER.format(blocks)}`
}

const NO_OVERRIDES: Record<string, string> = {}

/** The settings form of the chosen profile with the typed values applied, for a view that has one; read again after the pack reloads. */
function useProfileForm(
  client: BridgeClient,
  view: SceneViewInfo,
  key: string | null,
  overrides: Record<string, string>,
  packRevision: number,
  tell: (message: string) => void
): ProfileFormState | null {
  const [form, setForm] = useState<ProfileFormState | null>(null)
  const overridesKey = JSON.stringify(overrides)
  const hasForm = view.form === true
  useEffect(() => {
    if (!hasForm || key === null) {
      setForm(null)
      return
    }
    const stop = new AbortController()
    client
      .profileForm(view.id, key, JSON.parse(overridesKey) as Record<string, string>, stop.signal)
      .then((found) => !stop.signal.aborted && setForm(found))
      .catch((failure: Error) => !stop.signal.aborted && tell(failure.message))
    return () => stop.abort()
  }, [client, view.id, hasForm, key, overridesKey, packRevision, tell])
  return form
}

function useSceneEntries(client: BridgeClient, viewId: string, packRevision: number, tell: (message: string) => void): SceneEntry[] {
  const [entries, setEntries] = useState<SceneEntry[]>([])
  useEffect(() => {
    let active = true
    client
      .sceneEntries(viewId)
      .then((found) => active && setEntries(found))
      .catch((failure: Error) => active && tell(failure.message))
    return () => {
      active = false
    }
  }, [client, viewId, packRevision, tell])
  return entries
}

interface ShownScene {
  scene: BlockScene
  mesh: SceneMesh
}

/** The part of each block of {@code scene}, when the parts were read for that scene. */
interface SceneParts {
  scene: BlockScene
  parts: Int32Array
}

function partsOf(sceneParts: SceneParts | null, scene: BlockScene | null): Int32Array | null {
  return sceneParts !== null && sceneParts.scene === scene ? sceneParts.parts : null
}

/**
 * The chosen entry's scene, and its mesh, with only the far leaves drawn when asked and every block outside the
 * highlighted part drawn faintly; a newer choice abandons an older one, and a replaced mesh is freed. Asking for the
 * far leaves or another part builds the mesh again from the scene already read. A view with parts also reads which
 * part placed each block, once the scene is in.
 */
function useSceneMesh(
  client: BridgeClient,
  view: SceneViewInfo,
  entry: SceneEntry | null,
  variant: number,
  size: number | null,
  overrides: Record<string, string>,
  packRevision: number,
  models: BlockModels,
  images: BridgeAssets,
  farLeavesOnly: boolean,
  highlightedPart: number,
  tell: (message: string) => void
): { scene: BlockScene | null; shown: ShownScene | null; sceneParts: SceneParts | null; building: boolean } {
  const [scene, setScene] = useState<BlockScene | null>(null)
  const [sceneParts, setSceneParts] = useState<SceneParts | null>(null)
  const [shown, setShown] = useState<ShownScene | null>(null)
  const [building, setBuilding] = useState(false)
  const unknownStatesTold = useRef<BlockScene | null>(null)
  const key = entry?.key ?? null
  const viewId = view.id
  const hasParts = view.parts
  const overridesKey = JSON.stringify(overrides)

  useEffect(() => {
    if (key === null) {
      return
    }
    const stop = new AbortController()
    const place = { key, variant, size, overrides: JSON.parse(overridesKey) as Record<string, string> }
    setBuilding(true)
    client
      .scene(viewId, place, stop.signal)
      .then((found) => {
        if (stop.signal.aborted) {
          return
        }
        setScene(found)
        if (hasParts) {
          client
            .sceneParts(viewId, place, stop.signal)
            .then((parts) => !stop.signal.aborted && setSceneParts({ scene: found, parts }))
            .catch((failure: Error) => !stop.signal.aborted && tell(failure.message))
        }
      })
      .catch((failure: Error) => {
        if (stop.signal.aborted) {
          return
        }
        tell(failure.message)
        setBuilding(false)
      })
    return () => stop.abort()
  }, [client, viewId, hasParts, key, variant, size, overridesKey, packRevision, tell])

  const faint = useMemo(() => {
    const parts = partsOf(sceneParts, scene)
    return parts === null ? null : blocksOutsidePart(parts, highlightedPart)
  }, [sceneParts, scene, highlightedPart])

  useEffect(() => {
    if (scene === null) {
      return
    }
    const stop = new AbortController()
    setBuilding(true)
    buildSceneMesh(scene, models, images, farLeavesOnly, faint)
      .then((built) => {
        if (stop.signal.aborted) {
          disposeMesh(built)
          return
        }
        setShown({ scene, mesh: built })
        if (!farLeavesOnly && built.unknownStates.length > 0 && unknownStatesTold.current !== scene) {
          unknownStatesTold.current = scene
          tell(`No model for ${built.unknownStates.length === 1 ? built.unknownStates[0] : `${built.unknownStates.length} block states`}`)
        }
      })
      .catch((failure: Error) => !stop.signal.aborted && tell(failure.message))
      .finally(() => !stop.signal.aborted && setBuilding(false))
    return () => stop.abort()
  }, [scene, farLeavesOnly, faint, models, images, tell])

  useEffect(() => () => disposeMesh(shown?.mesh ?? null), [shown])

  return { scene, shown, sceneParts, building }
}

function disposeMesh(mesh: SceneMesh | null): void {
  mesh?.dispose()
}

interface BlockListProps {
  scene: BlockScene | null
  blocks: BlockColors
  farLeavesOnly: boolean
  onFarLeavesOnly(only: boolean): void
}

/** The blocks of the scene, most used first, each with its count, and how many leaves are too far from wood. */
function BlockList({ scene, blocks, farLeavesOnly, onFarLeavesOnly }: BlockListProps): React.JSX.Element {
  const counts = useMemo(() => (scene === null ? [] : blockCounts(scene)), [scene])
  const farLeaves = useMemo(() => (scene === null ? 0 : countFarLeaves(scene)), [scene])
  return (
    <section className="flex min-h-0 flex-[3] flex-col">
      <h2 className="px-4 pt-2.5 pb-1.5 text-[11px] font-semibold text-muted-foreground">Blocks</h2>
      {farLeaves > 0 && (
        <div className="flex h-[26px] shrink-0 items-center gap-2 px-4 text-[11.5px]" title={FAR_LEAVES_HINT}>
          <span className="min-w-0 flex-1 truncate">
            {NUMBER.format(farLeaves)} {farLeaves === 1 ? 'leaf' : 'leaves'} too far from wood
          </span>
          <Button variant="link" size="xs" className="h-auto p-0 text-[11.5px]" title="Draw only the far leaves" onClick={() => onFarLeavesOnly(!farLeavesOnly)}>
            {farLeavesOnly ? 'Show all' : 'Show only'}
          </Button>
        </div>
      )}
      <ScrollArea className="min-h-0 flex-1">
        <div className="px-4 pb-2">
          {counts.map(({ material, example, count }) => (
            <div key={material} title={material} className="flex h-[26px] items-center gap-2">
              <BlockIcon block={example} blocks={blocks} />
              <span className="min-w-0 flex-1 truncate">{material.replace(DEFAULT_NAMESPACE_PREFIX, '')}</span>
              <span className="shrink-0 text-[11.5px] text-secondary-text tabular-nums">{NUMBER.format(count)}</span>
            </div>
          ))}
        </div>
      </ScrollArea>
    </section>
  )
}

interface BlockUse {
  material: string
  /** One full state of the block, so its icon has a model to come from. */
  example: string
  count: number
}

// Block states that differ only in how they face count as one block, as a builder reads the list.
function blockCounts(scene: BlockScene): BlockUse[] {
  const uses = new Map<string, BlockUse>()
  for (let offset = 3; offset < scene.blocks.length; offset += INTS_PER_BLOCK) {
    const state = scene.palette[scene.blocks[offset]]
    const material = state.includes('[') ? state.slice(0, state.indexOf('[')) : state
    const use = uses.get(material)
    if (use === undefined) {
      uses.set(material, { material, example: state, count: 1 })
    } else {
      use.count++
    }
  }
  return [...uses.values()].sort((first, second) => second.count - first.count)
}
