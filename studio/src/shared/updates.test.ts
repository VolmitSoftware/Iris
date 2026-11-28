import { describe, expect, it } from 'vitest'
import { DEFAULT_UPDATE_SETTINGS, readUpdateSettings, updateFeed } from './updates'

describe('updateFeed', () => {
  it('reads owner/repo as a GitHub repository', () => {
    expect(updateFeed('VolmitSoftware/Iris')).toEqual({ provider: 'github', owner: 'VolmitSoftware', repo: 'Iris' })
  })

  it('reads a github.com repository URL as that repository', () => {
    expect(updateFeed('https://github.com/someone/iris-fork.git')).toEqual({ provider: 'github', owner: 'someone', repo: 'iris-fork' })
  })

  it('refuses a github.com URL that names no repository', () => {
    expect(updateFeed('https://github.com/someone')).toBeNull()
  })

  it('reads any other https URL as a folder of release files', () => {
    expect(updateFeed(' https://downloads.example.net/studio/ ')).toEqual({ provider: 'generic', url: 'https://downloads.example.net/studio/' })
  })

  it('takes plain http only from this machine', () => {
    expect(updateFeed('http://127.0.0.1:8080/studio')).toEqual({ provider: 'generic', url: 'http://127.0.0.1:8080/studio' })
    expect(updateFeed('http://downloads.example.net/studio')).toBeNull()
  })

  it('refuses text that is neither', () => {
    expect(updateFeed('')).toBeNull()
    expect(updateFeed('not a remote')).toBeNull()
    expect(updateFeed('file:///tmp/studio')).toBeNull()
  })
})

describe('readUpdateSettings', () => {
  it('starts from the defaults when nothing is saved', () => {
    expect(readUpdateSettings(undefined)).toEqual(DEFAULT_UPDATE_SETTINGS)
  })

  it('keeps what is valid and puts back what is not', () => {
    const settings = readUpdateSettings({ remote: 'http://example.net', channel: 'beta', checkAutomatically: false, installOnQuit: 'yes' })
    expect(settings).toEqual({ ...DEFAULT_UPDATE_SETTINGS, channel: 'beta', checkAutomatically: false })
  })
})
