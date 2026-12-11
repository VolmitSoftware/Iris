import { describe, expect, it } from 'vitest'
import { NEWEST_SUPPORTED_PROTOCOL, OLDEST_SUPPORTED_PROTOCOL, protocolProblem } from './protocol'

describe('protocolProblem', () => {
  it('opens servers speaking a supported protocol', () => {
    expect(protocolProblem(OLDEST_SUPPORTED_PROTOCOL)).toBeNull()
    expect(protocolProblem(NEWEST_SUPPORTED_PROTOCOL)).toBeNull()
  })

  it('opens servers from before protocols were numbered', () => {
    expect(protocolProblem(undefined)).toBeNull()
  })

  it('asks for a newer studio when the server is ahead', () => {
    expect(protocolProblem(NEWEST_SUPPORTED_PROTOCOL + 1)).toContain('Update the app')
  })

  it('asks for a newer server when the server is behind', () => {
    expect(protocolProblem(OLDEST_SUPPORTED_PROTOCOL - 1)).toContain('Update Iris on the server')
  })
})
