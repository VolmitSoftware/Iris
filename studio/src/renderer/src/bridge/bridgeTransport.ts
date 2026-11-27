import type { BridgeConnection, LocalBridge, RemoteBridge } from '../../../shared/bridge'

const EVENT_SEPARATOR = '\n\n'
/** Statuses whose responses carry no body, which a Response refuses one for. */
const BODILESS_STATUSES = new Set([204, 205, 304])

let nextRemoteRequestId = 1

export type BridgeEventListener = (name: string, data: unknown) => void

/** How a client reaches its world's bridge: over loopback HTTP, or through the main process to a paired server. */
export interface BridgeTransport {
  fetch(endpoint: string, init: RequestInit): Promise<Response>
  /** Delivers the bridge's events until {@code signal} aborts or the bridge ends them; never throws. */
  listen(onEvent: BridgeEventListener, signal: AbortSignal): Promise<void>
}

export function transportFor(connection: BridgeConnection): BridgeTransport {
  return connection.kind === 'local' ? new LoopbackTransport(connection) : new PairedServerTransport(connection)
}

class LoopbackTransport implements BridgeTransport {
  private readonly base: string
  private readonly authorization: string

  constructor(connection: LocalBridge) {
    this.base = `http://127.0.0.1:${connection.port}/v1/`
    this.authorization = `Bearer ${connection.token}`
  }

  fetch(endpoint: string, init: RequestInit): Promise<Response> {
    return fetch(this.base + endpoint, { ...init, headers: { Authorization: this.authorization } })
  }

  async listen(onEvent: BridgeEventListener, signal: AbortSignal): Promise<void> {
    try {
      const response = await this.fetch('events', { signal })
      const reader = response.body!.pipeThrough(new TextDecoderStream()).getReader()
      let pending = ''
      for (;;) {
        const { value, done } = await reader.read()
        if (done) {
          return
        }
        pending += value
        let end: number
        while ((end = pending.indexOf(EVENT_SEPARATOR)) >= 0) {
          deliverServerSentEvent(pending.slice(0, end), onEvent)
          pending = pending.slice(end + EVENT_SEPARATOR.length)
        }
      }
    } catch (error) {
      if (!signal.aborted) {
        console.warn('Studio events stopped', error)
      }
    }
  }
}

class PairedServerTransport implements BridgeTransport {
  constructor(private readonly connection: RemoteBridge) {}

  async fetch(endpoint: string, init: RequestInit): Promise<Response> {
    init.signal?.throwIfAborted()
    const method = init.method === 'POST' ? 'POST' : 'GET'
    const body = typeof init.body === 'string' ? JSON.parse(init.body) : undefined
    const requestId = nextRemoteRequestId++
    const answering = window.studio.remoteFetch(this.connection.serverId, this.connection.world, endpoint, method, body, requestId)
    const answer = await (init.signal ? untilAborted(answering, init.signal, () => window.studio.remoteCancel(requestId)) : answering)
    // IPC copies the bytes into an ArrayBuffer of their own, never a shared one.
    const bytes = answer.body as Uint8Array<ArrayBuffer>
    return new Response(BODILESS_STATUSES.has(answer.status) ? null : bytes, { status: answer.status, headers: { 'Content-Type': answer.type } })
  }

  listen(onEvent: BridgeEventListener, signal: AbortSignal): Promise<void> {
    return new Promise((resolve) => {
      void window.studio.remoteListen(this.connection.serverId, this.connection.world, onEvent, resolve).then((opened) => {
        if (!opened.ok) {
          console.warn('Studio events did not open', opened.error)
          resolve()
          return
        }
        const stop = (): void => {
          opened.value()
          resolve()
        }
        if (signal.aborted) {
          stop()
          return
        }
        signal.addEventListener('abort', stop, { once: true })
      })
    })
  }
}

/** The answer, or an AbortError as soon as {@code signal} aborts; the answer that comes later is dropped. */
/** The answer, or an abort error once {@code signal} aborts; {@code onAbort} then tells whoever works on the answer to stop. */
function untilAborted<T>(answer: Promise<T>, signal: AbortSignal, onAbort: () => void): Promise<T> {
  return new Promise((resolve, reject) => {
    const abort = (): void => {
      onAbort()
      reject(signal.reason ?? new DOMException('Aborted', 'AbortError'))
    }
    signal.addEventListener('abort', abort, { once: true })
    answer.then(resolve, reject).finally(() => signal.removeEventListener('abort', abort))
  })
}

function deliverServerSentEvent(block: string, onEvent: BridgeEventListener): void {
  let name = 'message'
  let data = ''
  for (const line of block.split('\n')) {
    if (line.startsWith('event: ')) {
      name = line.slice('event: '.length)
    } else if (line.startsWith('data: ')) {
      data += line.slice('data: '.length)
    }
  }
  if (data !== '') {
    onEvent(name, JSON.parse(data))
  }
}
