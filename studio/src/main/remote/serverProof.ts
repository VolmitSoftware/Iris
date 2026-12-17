import { createPublicKey, randomBytes, verify } from 'node:crypto'

const CHALLENGE_BYTES = 32
const PROOF_PREFIX = 'iris-editor-proof/1 '
export const CHALLENGE_HEADER = 'X-Iris-Challenge'
export const SERVER_KEY_HEADER = 'X-Iris-Server-Key'
export const PROOF_HEADER = 'X-Iris-Proof'

export function newChallenge(): string {
  return randomBytes(CHALLENGE_BYTES).toString('base64url')
}

/** Whether {@code proof} is the server key's Ed25519 signature over the challenge, as an Iris server signs it. */
export function provesKey(serverKey: string, challenge: string, proof: string): boolean {
  try {
    const key = createPublicKey({ key: { kty: 'OKP', crv: 'Ed25519', x: serverKey }, format: 'jwk' })
    return verify(null, Buffer.from(PROOF_PREFIX + challenge, 'utf8'), key, Buffer.from(proof, 'base64url'))
  } catch {
    return false
  }
}
