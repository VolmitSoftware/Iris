import { cancelledError } from './linkTransport'

interface Waiting {
  start(): void
}

/** Runs at most a given number of tasks at once; the rest wait their turn in order, and one cancelled while waiting never runs. */
export class RequestGate {
  private running = 0
  private readonly waiting: Waiting[] = []

  constructor(private readonly limit: number) {}

  async run<T>(task: () => Promise<T>, signal?: AbortSignal): Promise<T> {
    await this.turn(signal)
    try {
      return await task()
    } finally {
      this.running--
      this.waiting.shift()?.start()
    }
  }

  private turn(signal: AbortSignal | undefined): Promise<void> {
    if (signal?.aborted) {
      return Promise.reject(cancelledError())
    }
    if (this.running < this.limit) {
      this.running++
      return Promise.resolve()
    }
    return new Promise((resolve, reject) => {
      const waiting: Waiting = {
        start: () => {
          signal?.removeEventListener('abort', leave)
          this.running++
          resolve()
        }
      }
      const leave = (): void => {
        this.waiting.splice(this.waiting.indexOf(waiting), 1)
        reject(cancelledError())
      }
      signal?.addEventListener('abort', leave, { once: true })
      this.waiting.push(waiting)
    })
  }
}
