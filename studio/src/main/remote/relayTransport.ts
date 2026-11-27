import { answerError, cancelledError, LinkError, type LinkAnswer, type LinkRequest, type LinkStream, type LinkStreamHandlers, type LinkTransport } from './linkTransport'

/**
 * The Origin the relay accepts from the studio app. The page is a file:// document, which has no origin a relay can
 * list, so this connection runs in the main process and names the reserved .invalid host no web page can carry.
 */
export const STUDIO_APP_ORIGIN = 'https://iris-studio.invalid'
const RELAY_PROTOCOL = 1
const SUBSCRIBE_TIMEOUT_MILLIS = 10_000

interface Waiting {
  resolve(answer: LinkAnswer): void
  reject(error: Error): void
}

interface OpenStream {
  handlers: LinkStreamHandlers
  opening: Waiting | null
}

type RelayFrame = Record<string, unknown> & { type?: unknown; id?: unknown }

/** The relay's app side: one WebSocket subscribed to one server's fingerprint, carrying requests and event streams. */
export class RelayTransport implements LinkTransport {
  readonly kind = 'relay'
  private socket: WebSocket | null = null
  private subscribed: Promise<void> | null = null
  private nextId = 1
  private readonly waiting = new Map<number, Waiting>()
  private readonly streams = new Map<number, OpenStream>()

  constructor(
    private readonly relayUrl: string,
    private readonly fingerprint: string
  ) {}

  async request(request: LinkRequest): Promise<LinkAnswer> {
    await this.subscribe()
    if (request.signal?.aborted) {
      throw cancelledError()
    }
    const id = this.nextId++
    const answer = new Promise<LinkAnswer>((resolve, reject) => this.waiting.set(id, { resolve, reject }))
    const stopWaiting = (): void => {
      this.waiting.get(id)?.reject(cancelledError())
      this.waiting.delete(id)
    }
    request.signal?.addEventListener('abort', stopWaiting, { once: true })
    this.send(requestFrame(id, request.method, request.path, request.headers, request.body))
    try {
      return await answer
    } finally {
      request.signal?.removeEventListener('abort', stopWaiting)
    }
  }

  async openEvents(path: string, token: string, handlers: LinkStreamHandlers): Promise<LinkStream> {
    await this.subscribe()
    const id = this.nextId++
    const opened = new Promise<LinkAnswer>((resolve, reject) => this.streams.set(id, { handlers, opening: { resolve, reject } }))
    this.send(requestFrame(id, 'GET', path, { Authorization: `Bearer ${token}` }, undefined))
    const answer = await opened
    if (answer.status < 200 || answer.status >= 300) {
      this.streams.delete(id)
      throw answerError(answer)
    }
    return {
      close: () => {
        if (this.streams.delete(id)) {
          this.send({ type: 'close', id })
        }
      }
    }
  }

  close(): void {
    this.socket?.close()
  }

  private subscribe(): Promise<void> {
    if (this.subscribed !== null) {
      return this.subscribed
    }
    this.subscribed = new Promise((resolve, reject) => {
      // Node's WebSocket takes headers in place of protocols; the page's WebSocket could not set Origin.
      const socket = new WebSocket(appUrl(this.relayUrl), { headers: { Origin: STUDIO_APP_ORIGIN } } as unknown as string[])
      this.socket = socket
      const timer = setTimeout(() => {
        reject(new LinkError(0, 'timeout', 'The relay did not answer'))
        socket.close()
      }, SUBSCRIBE_TIMEOUT_MILLIS)
      socket.onopen = () => this.send({ type: 'subscribe', protocol: RELAY_PROTOCOL, fingerprint: this.fingerprint })
      socket.onmessage = (message) => {
        const frame = JSON.parse(String(message.data)) as RelayFrame
        if (frame.type === 'subscribed') {
          clearTimeout(timer)
          frame.online === true ? resolve() : reject(new LinkError(503, 'server-offline', 'The server is not connected to the relay'))
          return
        }
        this.receive(frame)
      }
      socket.onerror = () => {
        clearTimeout(timer)
        reject(new LinkError(0, 'unreachable', `Could not reach the relay at ${this.relayUrl}`))
      }
      socket.onclose = (closing) => {
        clearTimeout(timer)
        this.lost(closing.reason || 'The relay connection closed')
      }
    })
    this.subscribed.catch(() => this.close())
    return this.subscribed
  }

  private receive(frame: RelayFrame): void {
    const id = typeof frame.id === 'number' ? frame.id : -1
    if (frame.type === 'response') {
      this.answered(id, { status: Number(frame.status), headers: lowerCased(frame.headers), body: frame.body ?? null })
    } else if (frame.type === 'event') {
      this.streams.get(id)?.handlers.onEvent(frame.event as Record<string, unknown>)
    } else if (frame.type === 'close') {
      const stream = this.streams.get(id)
      this.streams.delete(id)
      stream?.handlers.onClosed()
    } else if (frame.type === 'error') {
      this.lost(typeof frame.message === 'string' ? frame.message : 'The relay refused the connection')
    }
  }

  private answered(id: number, answer: LinkAnswer): void {
    const stream = this.streams.get(id)
    if (stream?.opening) {
      stream.opening.resolve(answer)
      stream.opening = null
      return
    }
    this.waiting.get(id)?.resolve(answer)
    this.waiting.delete(id)
  }

  private lost(reason: string): void {
    this.socket = null
    this.subscribed = null
    const failure = new LinkError(0, 'relay-closed', reason)
    this.waiting.forEach((waiting) => waiting.reject(failure))
    this.waiting.clear()
    const streams = [...this.streams.values()]
    this.streams.clear()
    for (const stream of streams) {
      stream.opening ? stream.opening.reject(failure) : stream.handlers.onClosed()
    }
  }

  private send(frame: Record<string, unknown>): void {
    this.socket?.send(JSON.stringify(frame))
  }
}

/** The relay refuses a GET that carries a body key at all, even a null one. */
function requestFrame(id: number, method: string, path: string, headers: Record<string, string>, body: unknown): Record<string, unknown> {
  const frame: Record<string, unknown> = { type: 'request', id, method, path, headers }
  if (body !== undefined) {
    frame.body = body
  }
  return frame
}

function appUrl(relayUrl: string): string {
  return relayUrl.replace(/\/+$/, '') + '/app'
}

function lowerCased(headers: unknown): Record<string, string> {
  const result: Record<string, string> = {}
  if (typeof headers === 'object' && headers !== null) {
    for (const [name, value] of Object.entries(headers)) {
      result[name.toLowerCase()] = String(value)
    }
  }
  return result
}
