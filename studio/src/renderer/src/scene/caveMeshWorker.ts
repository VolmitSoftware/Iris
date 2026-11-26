import { caveFaces, type CaveCells } from './caveMesh'
import type { ColumnArea } from './terrainTiles'

export interface CaveMeshRequest {
  id: number
  cells: CaveCells
  holes: ColumnArea[]
}

self.onmessage = (event: MessageEvent<CaveMeshRequest>) => {
  const { id, cells, holes } = event.data
  const faces = caveFaces(cells, holes)
  self.postMessage({ id, faces }, { transfer: [faces.positions.buffer, faces.colors.buffer, faces.indices.buffer] })
}
