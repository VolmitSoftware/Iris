import { Fragment, useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { Kbd } from '@/components/ui/kbd'
import type { MapHover, MapLabel } from '../bridge/types'
import { hexColor } from './colors'
import type { CanvasPoint } from './MapCanvas'
import { PickRows, replacedParent } from './PickRows'
import { useKeyText } from './useBindings'

interface HoverCardProps {
  hover: MapHover
  point: CanvasPoint
  viewId: string
  /** The region view fills the map with one region's biomes, so the spot is described by its previewed biome. */
  previewing: boolean
  detailed: boolean
  minY: number
}

const CURSOR_GAP_PIXELS = 18
const EDGE_MARGIN_PIXELS = 8

interface Row {
  label: string
  value: ReactNode
}

/** The spot under the cursor: its biome and ground, and with Shift held, the rest of what the server knows. */
export function HoverCard({ hover, point, viewId, previewing, detailed, minY }: HoverCardProps): React.JSX.Element {
  const card = useRef<HTMLDivElement>(null)
  const highlightKey = useKeyText()('highlight')
  const [position, setPosition] = useState({ left: point.x + CURSOR_GAP_PIXELS, top: point.y + CURSOR_GAP_PIXELS })

  useLayoutEffect(() => {
    const element = card.current
    const parent = element?.parentElement
    if (!element || !parent) {
      return
    }
    const fitsRight = point.x + CURSOR_GAP_PIXELS + element.offsetWidth + EDGE_MARGIN_PIXELS <= parent.clientWidth
    const fitsBelow = point.y + CURSOR_GAP_PIXELS + element.offsetHeight + EDGE_MARGIN_PIXELS <= parent.clientHeight
    setPosition({
      left: fitsRight ? point.x + CURSOR_GAP_PIXELS : Math.max(EDGE_MARGIN_PIXELS, point.x - CURSOR_GAP_PIXELS - element.offsetWidth),
      top: fitsBelow ? point.y + CURSOR_GAP_PIXELS : Math.max(EDGE_MARGIN_PIXELS, point.y - CURSOR_GAP_PIXELS - element.offsetHeight)
    })
  }, [point, hover, detailed])

  const labelsRegions = viewId === 'regions' && !previewing
  const subject = labelsRegions ? hover.region : hover.biome
  const groups = detailed ? detailGroups(hover) : []
  const parent = replacedParent(hover.pickPath)
  return (
    <div ref={card} data-hover-card className="pointer-events-none absolute z-10 w-72 overflow-hidden popup" style={position}>
      <div className="px-3 pt-2.5 pb-2.5">
        <Header subject={subject} region={labelsRegions ? null : hover.region} />
        {parent !== null && <p className="truncate text-[12px] text-secondary-text">child of {parent}</p>}
        <p className="truncate text-[12px] text-secondary-text tabular-nums">{ground(hover, minY)}</p>
        <div className="mt-2 grid grid-cols-[4.5rem_minmax(0,1fr)_auto] items-center gap-x-2.5 gap-y-1 text-[12px]">
          <PickRows path={hover.pickPath} />
          {groups.map((rows, index) => (
            <Fragment key={index}>
              <div className="col-span-3 my-1 h-px bg-border" />
              {rows.map((row) => (
                <Fragment key={row.label}>
                  <span className="text-muted-foreground">{row.label}</span>
                  <span className="col-span-2 flex min-w-0 tabular-nums">{row.value}</span>
                </Fragment>
              ))}
            </Fragment>
          ))}
        </div>
      </div>
      <div className="flex gap-3 border-t px-3 py-1.5 text-[11px] text-muted-foreground">
        {!detailed && <Hint keyText="Shift" label="More" />}
        {highlightKey !== '' && <Hint keyText={highlightKey} label="Highlight" />}
        <Hint keyText="Alt+Click" label="Open file" />
      </div>
    </div>
  )
}

function Header({ subject, region }: { subject: MapLabel | null; region: MapLabel | null }): React.JSX.Element {
  return (
    <div className="flex items-center gap-2">
      {subject !== null && <span className="size-2.5 shrink-0 rounded-[3px]" style={{ backgroundColor: hexColor(subject.color) }} />}
      <span className="min-w-0 flex-1 truncate text-[13px] font-semibold">{subject?.name ?? 'Nothing here'}</span>
      {region !== null && <span className="shrink-0 truncate text-[12px] text-secondary-text">{region.name}</span>}
    </div>
  )
}

function Hint({ keyText, label }: { keyText: string; label: string }): React.JSX.Element {
  return (
    <span className="flex items-center gap-1">
      <Kbd className="h-4 min-w-0 bg-transparent px-0 text-[11px] font-semibold text-secondary-text">{keyText}</Kbd>
      {label}
    </span>
  )
}

/** Height as the world's Y, how far above or below the water, and how steep. */
function ground(hover: MapHover, minY: number): string {
  const aboveWater = Math.round(hover.height - hover.fluidHeight)
  const signed = aboveWater > 0 ? `+${aboveWater}` : String(aboveWater)
  return `Y ${Math.round(hover.height + minY)} · ${signed} from water · ${Math.round(hover.slopeDegrees)}°`
}

/** The rows Shift adds, in groups a rule divides: what the ground is, where it is, and the files that made it. */
function detailGroups(hover: MapHover): Row[][] {
  const blockX = Math.floor(hover.worldX)
  const blockZ = Math.floor(hover.worldZ)
  const terrain: Row[] = []
  if (hover.caveBiome !== null && hover.caveBiome.key !== hover.biome?.key) {
    terrain.push({ label: 'Cave biome', value: hover.caveBiome.name })
  }
  if (hover.vanillaBiome !== null) {
    terrain.push({ label: 'Minecraft', value: hover.vanillaBiome.replace('minecraft:', '').replaceAll('_', ' ') })
  }
  const location: Row[] = [
    { label: 'Block', value: `${blockX}, ${blockZ}` },
    { label: 'Chunk', value: <ChunkValue chunkX={blockX >> 4} chunkZ={blockZ >> 4} /> }
  ]
  const files: Row[] = []
  if (hover.biomeFile !== null) {
    files.push({ label: 'Biome', value: <FilePath path={hover.biomeFile} /> })
  }
  if (hover.regionFile !== null) {
    files.push({ label: 'Region', value: <FilePath path={hover.regionFile} /> })
  }
  return [terrain, location, files].filter((rows) => rows.length > 0)
}

/** The chunk, and after it the region file that holds it, as both say where on disk the spot is. */
function ChunkValue({ chunkX, chunkZ }: { chunkX: number; chunkZ: number }): React.JSX.Element {
  return (
    <>
      <span>{`${chunkX}, ${chunkZ}`}</span>
      <span className="ml-2 truncate text-muted-foreground">{`r.${chunkX >> 5}.${chunkZ >> 5}.mca`}</span>
    </>
  )
}

/** A pack file with its folder dimmed; a long folder gives way first, so the file's own name stays readable. */
function FilePath({ path }: { path: string }): React.JSX.Element {
  const slash = path.lastIndexOf('/')
  return (
    <>
      <span className="min-w-0 truncate text-muted-foreground">{path.slice(0, slash + 1)}</span>
      <span className="shrink-0">{path.slice(slash + 1)}</span>
    </>
  )
}
