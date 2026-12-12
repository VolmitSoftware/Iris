import { createHash } from 'node:crypto'
import { PAIRING_CODE_PREFIX } from '../../shared/bridge'
const KEY_PATTERN = /^[A-Za-z0-9_-]{43}$/
const TOKEN_ID_PATTERN = /^tok_[A-Za-z0-9_-]{8,60}$/
const LOOPBACK_HOSTS = new Set(['127.0.0.1', 'localhost', '[::1]'])

/** What {@code /iris studio pair} hands over: where the server is, the key it proves, and a one-time secret. */
export interface PairingCode {
  directUrl: string | null
  relayUrl: string | null
  fingerprint: string
  serverKey: string
  tokenId: string
  secret: string
  expiresAt: Date
  label: string | null
  serverName: string | null
}

/** The code's fields; throws with a message to show when the code is damaged or not an Iris pairing code. */
export function decodePairingCode(text: string): PairingCode {
  const trimmed = text.trim()
  if (!trimmed.startsWith(PAIRING_CODE_PREFIX)) {
    throw new Error('That is not an Iris pairing code')
  }
  let payload: Record<string, unknown>
  try {
    payload = JSON.parse(Buffer.from(trimmed.slice(PAIRING_CODE_PREFIX.length), 'base64url').toString('utf8'))
  } catch {
    throw new Error('The pairing code is damaged; copy it again')
  }
  const code: PairingCode = {
    directUrl: optionalText(payload.directUrl),
    relayUrl: optionalText(payload.relayUrl),
    fingerprint: requiredText(payload.fingerprint),
    serverKey: requiredText(payload.serverKey),
    tokenId: requiredText(payload.tokenId),
    secret: requiredText(payload.secret),
    expiresAt: new Date(requiredText(payload.expiresAt)),
    label: optionalText(payload.label),
    serverName: optionalText(payload.serverName)
  }
  checkPairingCode(code)
  return code
}

/** {@code sha256:<hex>} of the raw Ed25519 key, as the server and the relay name it. */
export function fingerprintOf(serverKey: string): string {
  return 'sha256:' + createHash('sha256').update(Buffer.from(serverKey, 'base64url')).digest('hex')
}

function checkPairingCode(code: PairingCode): void {
  if (code.directUrl === null && code.relayUrl === null) {
    throw new Error('The pairing code names no way to reach the server')
  }
  if (!KEY_PATTERN.test(code.serverKey) || fingerprintOf(code.serverKey) !== code.fingerprint) {
    throw new Error("The pairing code's server key does not match its fingerprint")
  }
  if (!TOKEN_ID_PATTERN.test(code.tokenId) || !KEY_PATTERN.test(code.secret) || Number.isNaN(code.expiresAt.getTime())) {
    throw new Error('The pairing code is damaged; copy it again')
  }
  if (code.directUrl !== null) {
    checkUrl(code.directUrl, 'https:', 'http:')
  }
  if (code.relayUrl !== null) {
    checkUrl(code.relayUrl, 'wss:', 'ws:')
  }
}

/** Plain HTTP and WebSocket only on loopback, where nothing else on the network can read the token. */
function checkUrl(text: string, secure: string, plain: string): void {
  const url = new URL(text)
  if (url.protocol === secure || (url.protocol === plain && LOOPBACK_HOSTS.has(url.hostname))) {
    return
  }
  throw new Error(`The pairing code's address ${text} is not secure`)
}

function requiredText(value: unknown): string {
  if (typeof value !== 'string' || value === '') {
    throw new Error('The pairing code is damaged; copy it again')
  }
  return value
}

function optionalText(value: unknown): string | null {
  return typeof value === 'string' && value !== '' ? value : null
}
