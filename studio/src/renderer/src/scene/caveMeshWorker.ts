import { caveFaces, type CaveCells } from './caveMesh'

export interface CaveMeshRequest {
  id: number
  cells: CaveCells
}

self.onmessage = (event: MessageEvent<CaveMeshRequest>) => {
  const { id, cells } = event.data
  const faces = caveFaces(cells)
  self.postMessage({ id, faces }, { transfer: [faces.positions.buffer, faces.colors.buffer, faces.indices.buffer] })
}
