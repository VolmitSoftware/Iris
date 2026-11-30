import { describe, expect, it } from 'vitest'
import { chosenRemote, DEFAULT_UPDATE_SETTINGS, OFFICIAL_UPDATE_REMOTE, readUpdateSettings, updateFeed } from './updates'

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
    const settings = readUpdateSettings({ customRemote: 'http://example.net', channel: 'beta', checkAutomatically: false, installOnQuit: 'yes' })
    expect(settings).toEqual({ ...DEFAULT_UPDATE_SETTINGS, channel: 'beta', checkAutomatically: false })
  })

  it('keeps a check interval it offers and puts back any other', () => {
    expect(readUpdateSettings({ checkIntervalMinutes: 15 }).checkIntervalMinutes).toBe(15)
    expect(readUpdateSettings({ checkIntervalMinutes: 7 }).checkIntervalMinutes).toBe(DEFAULT_UPDATE_SETTINGS.checkIntervalMinutes)
  })

  it('reads the official releases unless a custom remote is chosen', () => {
    const custom = readUpdateSettings({ source: 'custom', customRemote: 'https://downloads.example.net/studio/' })
    const official = readUpdateSettings({ source: 'official', customRemote: 'https://downloads.example.net/studio/' })
    expect(chosenRemote(custom)).toBe('https://downloads.example.net/studio/')
    expect(chosenRemote(official)).toBe(OFFICIAL_UPDATE_REMOTE)
    expect(official.customRemote).toBe('https://downloads.example.net/studio/')
  })

  it('falls back to the official releases when custom has no remote', () => {
    expect(readUpdateSettings({ source: 'custom', customRemote: '' }).source).toBe('official')
  })

  it('takes a lone remote from an older file as the custom one', () => {
    expect(readUpdateSettings({ remote: 'https://downloads.example.net/studio/' })).toMatchObject({ source: 'custom', customRemote: 'https://downloads.example.net/studio/' })
    expect(readUpdateSettings({ remote: OFFICIAL_UPDATE_REMOTE }).source).toBe('official')
  })
})
