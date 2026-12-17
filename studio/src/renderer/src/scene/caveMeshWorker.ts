import { caveFaces, type CaveCells } from './caveMesh'

export interface CaveMeshRequest {
  id: number
  cells: CaveCells
}

self.onmessage = (event: MessageEvent<CaveMeshRequest>) => {
  const { id, cells } = event.data
  const quads = caveFaces(cells)
  self.postMessage({ id, quads }, { transfer: [quads.buffer] })
}
