import { generateKeyPairSync, sign } from 'node:crypto'
import { gzipSync } from 'node:zlib'
import { describe, expect, it } from 'vitest'
import { decodePairingCode, fingerprintOf } from './pairingCode'
import { bridgeAnswer } from './remoteServer'
import { newChallenge, provesKey } from './serverProof'

const { publicKey, privateKey } = generateKeyPairSync('ed25519')
const serverKey = publicKey.export({ format: 'jwk' }).x as string
const SECRET = 'c2VjcmV0c2VjcmV0c2VjcmV0c2VjcmV0c2VjcmV0c2U'

function pairingCode(fields: Record<string, unknown>): string {
  const payload = {
    v: 1,
    relayUrl: 'wss://relay.example.test',
    fingerprint: fingerprintOf(serverKey),
    serverKey,
    tokenId: 'tok_abcdefgh12',
    secret: SECRET,
    expiresAt: '2026-11-26T12:00:00Z',
    ...fields
  }
  return 'IRIS1.' + Buffer.from(JSON.stringify(payload)).toString('base64url')
}

describe('pairing codes', () => {
  it('reads where the server is and the key it proves', () => {
    const code = decodePairingCode(pairingCode({ directUrl: 'http://127.0.0.1:25591' }))

    expect(code.relayUrl).toBe('wss://relay.example.test')
    expect(code.directUrl).toBe('http://127.0.0.1:25591')
    expect(code.serverKey).toBe(serverKey)
    expect(code.secret).toBe(SECRET)
  })

  it('refuses a key that does not match the fingerprint', () => {
    expect(() => decodePairingCode(pairingCode({ fingerprint: 'sha256:' + '0'.repeat(64) }))).toThrow(/fingerprint/)
  })

  it('refuses plain HTTP to another machine', () => {
    expect(() => decodePairingCode(pairingCode({ directUrl: 'http://192.168.1.4:25591' }))).toThrow(/not secure/)
  })

  it('refuses text that is not an Iris pairing code', () => {
    expect(() => decodePairingCode('ANM1.abc')).toThrow(/not an Iris pairing code/)
  })
})

describe('server proof', () => {
  it('accepts the server key signing the challenge under the Iris prefix', () => {
    const challenge = newChallenge()
    const proof = sign(null, Buffer.from('iris-editor-proof/1 ' + challenge), privateKey).toString('base64url')

    expect(provesKey(serverKey, challenge, proof)).toBe(true)
  })

  it('refuses a signature made for another product', () => {
    const challenge = newChallenge()
    const proof = sign(null, Buffer.from('animus-editor-proof/1 ' + challenge), privateKey).toString('base64url')

    expect(provesKey(serverKey, challenge, proof)).toBe(false)
  })
})

describe('bridge answers', () => {
  it('unwraps the gzipped bytes and keeps the content type', () => {
    const bytes = Buffer.from([1, 2, 3, 250])
    const answer = bridgeAnswer({ status: 200, headers: {}, body: { type: 'application/octet-stream', gzip: gzipSync(bytes).toString('base64') } })

    expect(answer.type).toBe('application/octet-stream')
    expect([...answer.body]).toEqual([1, 2, 3, 250])
  })

  it('turns a refusal into the error body a bridge sends', () => {
    const answer = bridgeAnswer({ status: 401, headers: {}, body: { error: { code: 'token-revoked', message: 'This token was revoked.' } } })

    expect(answer.status).toBe(401)
    expect(JSON.parse(Buffer.from(answer.body).toString('utf8'))).toEqual({ error: 'This token was revoked.' })
  })
})
