import {
  Axis3d,
  Blend,
  Box,
  Castle,
  ChartArea,
  ChartScatter,
  ChartSpline,
  Component,
  FastForward,
  Gauge,
  Grid2x2,
  HardDrive,
  ImageIcon,
  Layers,
  Map,
  Network,
  PanelBottom,
  PanelTop,
  PanelTopBottomDashed,
  Puzzle,
  Spline,
  SquareDashed,
  SwatchBook,
  Triangle,
  Waypoints,
  type LucideIcon
} from 'lucide-react'
import { Kbd } from '@/components/ui/kbd'
import { ScrollArea } from '@/components/ui/scroll-area'
import { cn } from '@/lib/utils'
import type { ViewInfo } from '../bridge/types'
import { viewShortcutId } from './shortcuts'
import { useKeyText } from './useBindings'

const VIEW_ICONS: Record<string, LucideIcon> = {
  biomes: Map,
  regions: Grid2x2,
  rivers: Spline,
  height: ChartArea,
  'land-biomes': PanelTop,
  'sea-biomes': PanelTopBottomDashed,
  'cave-biomes': PanelBottom,
  'object-load': Gauge,
  'decorator-load': Gauge,
  'layer-load': Gauge,
  caves: Waypoints,
  jigsawStructures: Castle,
  jigsawPools: Layers,
  jigsawPieces: Puzzle,
  caveProfiles: Waypoints,
  treeProfiles: Network,
  formationProfiles: Triangle,
  fluidProfiles: Blend,
  world3d: Axis3d,
  savedWorld: HardDrive,
  'iris:terrain/palettes': SwatchBook,
  'iris:decorant/decorators': ChartScatter,
  'iris:objects': Box,
  'iris:objects/procedural': Component,
  proceduralParts: Component,
  noise: ChartSpline,
  imageMaps: ImageIcon,
  pregen: FastForward
}
const FALLBACK_ICON: LucideIcon = SquareDashed
const GROUP_LABEL = 'truncate px-2 pt-2 pb-1 text-[11px] font-semibold text-muted-foreground'

/** The icon a view has on its tabs and in the list of views. */
export function ViewIcon({ viewId, className }: { viewId: string; className: string }): React.JSX.Element {
  const Icon = VIEW_ICONS[viewId] ?? FALLBACK_ICON
  return <Icon className={className} />
}

interface ViewsWindowProps {
  views: ViewInfo[]
  /** The view of the focused tab. */
  current: string
  onOpen(view: string): void
  /** Opens a view in a tab of its own that the next view opened does not reuse. */
  onKeep(view: string): void
}

interface ViewGroup {
  id: string
  label: string
  views: ViewInfo[]
}

function groupsOf(views: ViewInfo[]): ViewGroup[] {
  const ids = [...new Set(views.map((view) => view.group))]
  return ids.map((id) => {
    const members = views.filter((view) => view.group === id)
    return { id, label: members[0].groupLabel, views: members }
  })
}

/** Every view by group; a click shows one, a double click keeps its tab, as IntelliJ's project view opens files. */
export function ViewsWindow({ views, current, onOpen, onKeep }: ViewsWindowProps): React.JSX.Element {
  const keyText = useKeyText()
  return (
    <ScrollArea className="min-h-0 flex-1">
      <div className="px-2 pb-1.5">
        {groupsOf(views).map((group) => (
          <div key={group.id} role="group" aria-label={group.label}>
            <h3 className={GROUP_LABEL}>{group.label}</h3>
            {group.views.map((view) => (
              <button
                key={view.id}
                title={view.description}
                aria-current={view.id === current || undefined}
                onClick={() => onOpen(view.id)}
                onDoubleClick={() => onKeep(view.id)}
                className={cn('flex h-[26px] w-full items-center gap-2 rounded-md px-2 text-left', view.id === current ? 'bg-selection' : 'hover:bg-accent')}
              >
                <ViewIcon viewId={view.id} className="size-3.5 shrink-0" />
                <span className="min-w-0 flex-1 truncate">{view.label}</span>
                {keyText(viewShortcutId(view.id)) !== '' && (
                  <Kbd className="h-4 min-w-4 border border-input/60 bg-transparent text-[10px] uppercase">{keyText(viewShortcutId(view.id))}</Kbd>
                )}
              </button>
            ))}
          </div>
        ))}
      </div>
    </ScrollArea>
  )
}
