import { describe, expect, it } from 'vitest'
import { runsOnX11, withX11 } from './dedicatedGpu'

describe('display platform', () => {
  it('tells a studio started on X11 from one left to pick its platform', () => {
    expect(runsOnX11(['/app', '--ozone-platform=x11'])).toBe(true)
    expect(runsOnX11(['/app', '--ozone-platform-hint=auto'])).toBe(false)
  })

  it('swaps any platform choice for X11 and keeps the other arguments', () => {
    expect(withX11(['/app', '--ozone-platform-hint=auto', '--ozone-platform=wayland', 'iris-studio://open'])).toEqual(['/app', 'iris-studio://open', '--ozone-platform=x11'])
  })
})
