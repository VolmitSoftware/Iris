import { gunzipSync } from 'node:zlib'
import { DirectTransport } from './directTransport'
import { answerError, isCancelled, LinkError, type LinkAnswer, type LinkStream, type LinkStreamHandlers, type LinkTransport } from './linkTransport'
import type { PairingCode } from './pairingCode'
import { RelayTransport } from './relayTransport'
import { RequestGate } from './requestGate'
import { CHALLENGE_HEADER, newChallenge, PROOF_HEADER, provesKey, SERVER_KEY_HEADER } from './serverProof'

/** How long the app waits for the listener before it tries the relay. */
const DIRECT_HELLO_TIMEOUT_MILLIS = 3_000
const CLIENT_NAME = 'Iris Studio'
// The server's listener lets one address hold 16 connections; staying below that leaves room for the event stream.
const MAXIMUM_BRIDGE_REQUESTS = 12

/** A server this app paired with, as the app keeps it. */
export interface PairedServerRecord {
  fingerprint: string
  serverKey: string
  name: string
  directUrl: string | null
  relayUrl: string | null
  token: string
  expiresAt: string
}

/** A world bridge's answer, unwrapped from the editor link's JSON: its status, content type and bytes. */
export interface BridgeAnswer {
  status: number
  type: string
  body: Uint8Array
}

/** Trades a pairing code's one-time secret for a token, after the server proves it holds the code's key. */
export async function pairWithServer(code: PairingCode): Promise<PairedServerRecord> {
  const reached = await reachServer(code)
  try {
    const answer = await reached.request({ method: 'POST', path: '/v1/pair', headers: {}, body: { tokenId: code.tokenId, secret: code.secret, client: CLIENT_NAME } })
    if (answer.status !== 200) {
      throw answerError(answer)
    }
    const paired = answer.body as { token: string; expiresAt: string }
    return {
      fingerprint: code.fingerprint,
      serverKey: code.serverKey,
      name: code.serverName ?? `Iris server ${code.fingerprint.slice('sha256:'.length, 'sha256:'.length + 8)}`,
      directUrl: code.directUrl,
      relayUrl: code.relayUrl,
      token: paired.token,
      expiresAt: paired.expiresAt
    }
  } finally {
    reached.close()
  }
}

/**
 * One paired server. It is reached on first use, over its listener when that answers and else through the relay, and
 * reached again after the connection drops. Over the relay it holds a quiet event stream, which the relay requires of
 * an app that stays subscribed.
 */
export class RemoteServer {
  private transport: Promise<LinkTransport> | null = null
  private quietStream: LinkStream | null = null
  private readonly bridgeRequests = new RequestGate(MAXIMUM_BRIDGE_REQUESTS)

  constructor(readonly record: PairedServerRecord) {}

  async worlds(): Promise<string[]> {
    const answer = await this.request('GET', '/v1/worlds')
    if (answer.status !== 200) {
      throw answerError(answer)
    }
    return answer.body as string[]
  }

  async bridgeRequest(world: string, endpoint: string, method: 'GET' | 'POST', body: unknown, signal?: AbortSignal): Promise<BridgeAnswer> {
    const path = `/v1/worlds/${encodeURIComponent(world)}/${endpoint}`
    try {
      return bridgeAnswer(await this.bridgeRequests.run(() => this.request(method, path, body, signal), signal))
    } catch (failure) {
      return errorAnswer(failure instanceof LinkError && failure.status > 0 ? failure.status : 503, (failure as Error).message)
    }
  }

  async listen(world: string, handlers: LinkStreamHandlers): Promise<LinkStream> {
    const transport = await this.connected()
    return transport.openEvents(`/v1/events?world=${encodeURIComponent(world)}`, this.record.token, handlers)
  }

  close(): void {
    this.quietStream?.close()
    void this.transport?.then((transport) => transport.close()).catch(() => {})
    this.transport = null
  }

  private async request(method: 'GET' | 'POST', path: string, body?: unknown, signal?: AbortSignal): Promise<LinkAnswer> {
    const transport = await this.connected()
    try {
      return await transport.request({ method, path, headers: { Authorization: `Bearer ${this.record.token}` }, body, signal })
    } catch (failure) {
      if (!isCancelled(failure)) {
        this.dropConnection()
      }
      throw failure
    }
  }

  private connected(): Promise<LinkTransport> {
    if (this.transport === null) {
      this.transport = this.connect()
      this.transport.catch(() => (this.transport = null))
    }
    return this.transport
  }

  private async connect(): Promise<LinkTransport> {
    const transport = await reachServer(this.record)
    if (transport.kind === 'relay') {
      this.quietStream = await transport.openEvents('/v1/events', this.record.token, { onEvent: () => {}, onClosed: () => this.dropConnection() })
    }
    return transport
  }

  private dropConnection(): void {
    this.quietStream = null
    const dropped = this.transport
    this.transport = null
    void dropped?.then((transport) => transport.close()).catch(() => {})
  }
}

/** The first way in that answers and proves the server holds {@code serverKey}: the listener, then the relay. */
async function reachServer(server: Pick<PairedServerRecord, 'directUrl' | 'relayUrl' | 'fingerprint' | 'serverKey'>): Promise<LinkTransport> {
  const failures: string[] = []
  if (server.directUrl !== null) {
    const direct = new DirectTransport(server.directUrl)
    try {
      await proveIdentity(direct, server.serverKey, (challenge) => direct.request(helloRequest(challenge), DIRECT_HELLO_TIMEOUT_MILLIS))
      return direct
    } catch (failure) {
      failures.push((failure as Error).message)
    }
  }
  if (server.relayUrl !== null) {
    const relay = new RelayTransport(server.relayUrl, server.fingerprint)
    try {
      await proveIdentity(relay, server.serverKey, (challenge) => relay.request(helloRequest(challenge)))
      return relay
    } catch (failure) {
      relay.close()
      failures.push((failure as Error).message)
    }
  }
  throw new LinkError(0, 'unreachable', failures.join('; ') || 'The server names no way to reach it')
}

function helloRequest(challenge: string): { method: 'GET'; path: string; headers: Record<string, string> } {
  return { method: 'GET', path: '/v1/hello', headers: { [CHALLENGE_HEADER]: challenge } }
}

async function proveIdentity(transport: LinkTransport, serverKey: string, hello: (challenge: string) => Promise<LinkAnswer>): Promise<void> {
  const challenge = newChallenge()
  const answer = await hello(challenge)
  if (answer.status !== 200) {
    throw answerError(answer)
  }
  const key = answer.headers[SERVER_KEY_HEADER.toLowerCase()]
  const proof = answer.headers[PROOF_HEADER.toLowerCase()]
  if (key !== serverKey || proof === undefined || !provesKey(serverKey, challenge, proof)) {
    throw new LinkError(0, 'wrong-server', `The server at ${transport.kind === 'direct' ? 'its address' : 'the relay'} is not the one this app paired with`)
  }
}

/** Unwraps the bridge's bytes; an error from the link or the relay becomes the {@code {"error": message}} a bridge sends. */
export function bridgeAnswer(answer: LinkAnswer): BridgeAnswer {
  const body = answer.body as { type?: unknown; gzip?: unknown } | null
  if (typeof body?.gzip === 'string') {
    return { status: answer.status, type: typeof body.type === 'string' ? body.type : 'application/octet-stream', body: gunzipSync(Buffer.from(body.gzip, 'base64')) }
  }
  return errorAnswer(answer.status, answerError(answer).message)
}

function errorAnswer(status: number, message: string): BridgeAnswer {
  return { status, type: 'application/json', body: Buffer.from(JSON.stringify({ error: message }), 'utf8') }
}
