import type { CaveCells, CaveFaces } from './caveMesh'
import type { CaveMeshRequest } from './caveMeshWorker'
import type { ColumnArea } from './terrainTiles'

const MOST_WORKERS = 4

interface Job {
  request: CaveMeshRequest
  resolve(faces: CaveFaces): void
  reject(error: Error): void
}

/** Cave tiles' faces built on worker threads, so a tile arriving never holds up a frame. Built in the order asked. */
export class CaveMeshWorkers {
  private readonly workers: Worker[] = []
  private readonly idle: Worker[] = []
  private readonly queue: Job[] = []
  private readonly running = new Map<Worker, Job>()
  private nextId = 0

  constructor() {
    const count = Math.max(1, Math.min(MOST_WORKERS, (navigator.hardwareConcurrency || 2) - 1))
    for (let index = 0; index < count; index++) {
      const worker = new Worker(new URL('./caveMeshWorker.ts', import.meta.url), { type: 'module' })
      worker.onmessage = (event: MessageEvent<{ faces: CaveFaces }>) => this.settle(worker, (job) => job.resolve(event.data.faces))
      worker.onerror = (event) => this.settle(worker, (job) => job.reject(new Error(event.message)))
      this.workers.push(worker)
      this.idle.push(worker)
    }
  }

  build(cells: CaveCells, holes: ColumnArea[]): Promise<CaveFaces> {
    return new Promise((resolve, reject) => {
      this.queue.push({ request: { id: this.nextId++, cells, holes }, resolve, reject })
      this.startNext()
    })
  }

  dispose(): void {
    this.workers.forEach((worker) => worker.terminate())
    this.queue.forEach((job) => job.reject(new Error('The caves are no longer drawn')))
    this.queue.length = 0
  }

  private startNext(): void {
    while (this.idle.length > 0 && this.queue.length > 0) {
      const worker = this.idle.pop()!
      const job = this.queue.shift()!
      this.running.set(worker, job)
      worker.postMessage(job.request)
    }
  }

  private settle(worker: Worker, finish: (job: Job) => void): void {
    const job = this.running.get(worker)
    this.running.delete(worker)
    this.idle.push(worker)
    if (job !== undefined) {
      finish(job)
    }
    this.startNext()
  }
}
