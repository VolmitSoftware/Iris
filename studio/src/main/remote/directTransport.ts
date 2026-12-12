import { cancelledError, LinkError, type LinkAnswer, type LinkRequest, type LinkStream, type LinkStreamHandlers, type LinkTransport } from './linkTransport'

const BASE_PATH = '/iris'
const EVENTS_OPEN_TIMEOUT_MILLIS = 10_000

/** The server's own listener, at the address the pairing code names. */
export class DirectTransport implements LinkTransport {
  readonly kind = 'direct'

  constructor(private readonly url: string) {}

  async request(request: LinkRequest, timeoutMillis?: number): Promise<LinkAnswer> {
    let response: Response
    let text: string
    try {
      response = await fetch(this.url + BASE_PATH + request.path, {
        method: request.method,
        headers: request.body === undefined ? request.headers : { ...request.headers, 'Content-Type': 'application/json' },
        body: request.body === undefined ? undefined : JSON.stringify(request.body),
        signal: endingSignal(request.signal, timeoutMillis)
      })
      text = await response.text()
    } catch (failure) {
      if (request.signal?.aborted) {
        throw cancelledError()
      }
      throw new LinkError(0, 'unreachable', `Could not reach ${this.url}: ${String((failure as Error).message ?? failure)}`)
    }
    const headers: Record<string, string> = {}
    response.headers.forEach((value, name) => (headers[name.toLowerCase()] = value))
    return { status: response.status, headers, body: text === '' ? null : JSON.parse(text) }
  }

  openEvents(path: string, token: string, handlers: LinkStreamHandlers): Promise<LinkStream> {
    const url = new URL(this.url + BASE_PATH + path)
    url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
    const socket = new WebSocket(url)
    let closed = false
    const stream: LinkStream = {
      close: () => {
        closed = true
        socket.close()
      }
    }
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        reject(new LinkError(0, 'timeout', 'The server did not open the event stream'))
        stream.close()
      }, EVENTS_OPEN_TIMEOUT_MILLIS)
      socket.onopen = () => {
        socket.send(JSON.stringify({ type: 'auth', token }))
        clearTimeout(timer)
        resolve(stream)
      }
      socket.onmessage = (message) => handlers.onEvent(JSON.parse(String(message.data)) as Record<string, unknown>)
      socket.onerror = () => {
        clearTimeout(timer)
        reject(new LinkError(0, 'unreachable', `Could not open events on ${this.url}`))
      }
      socket.onclose = () => {
        clearTimeout(timer)
        if (!closed) {
          handlers.onClosed()
        }
      }
    })
  }

  close(): void {}
}

// Aborting the fetch closes its socket, which is how the listener learns that nobody waits for the answer any more.
function endingSignal(cancel: AbortSignal | undefined, timeoutMillis: number | undefined): AbortSignal | undefined {
  const signals = [cancel, timeoutMillis === undefined ? undefined : AbortSignal.timeout(timeoutMillis)].filter((signal) => signal !== undefined)
  return signals.length === 0 ? undefined : AbortSignal.any(signals)
}
