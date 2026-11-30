/** One answer from the server's editor link: its status and JSON body, and its headers by lower-case name. */
export interface LinkAnswer {
  status: number
  headers: Record<string, string>
  body: unknown
}

export interface LinkRequest {
  method: 'GET' | 'POST'
  /** From {@code /v1/}, with its query. */
  path: string
  headers: Record<string, string>
  body?: unknown
  /** Ends the request early; the transport then rejects with a {@link cancelledError}. */
  signal?: AbortSignal
}

/** An open event stream; closing it is safe more than once. */
export interface LinkStream {
  close(): void
}

export interface LinkStreamHandlers {
  onEvent(event: Record<string, unknown>): void
  onClosed(): void
}

/** How the app reaches a paired server: straight to its listener, or through the relay. */
export interface LinkTransport {
  readonly kind: 'direct' | 'relay'
  request(request: LinkRequest): Promise<LinkAnswer>
  /** Opens {@code GET /v1/events}; resolves once the server accepted it. */
  openEvents(path: string, token: string, handlers: LinkStreamHandlers): Promise<LinkStream>
  close(): void
}

export class LinkError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string
  ) {
    super(message)
  }
}

const CANCELLED = 'cancelled'

export function cancelledError(): LinkError {
  return new LinkError(0, CANCELLED, 'The request was cancelled')
}

export function isCancelled(failure: unknown): boolean {
  return failure instanceof LinkError && failure.code === CANCELLED
}

/** The error an editor link answer carries, as {@code {"error":{"code","message"}}}. */
export function answerError(answer: LinkAnswer): LinkError {
  const error = (answer.body as { error?: { code?: unknown; message?: unknown } } | null)?.error
  const code = typeof error?.code === 'string' ? error.code : 'error'
  const message = typeof error?.message === 'string' ? error.message : `The server answered ${answer.status}`
  return new LinkError(answer.status, code, message)
}
