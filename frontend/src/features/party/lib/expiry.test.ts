import { describe, expect, it } from 'vitest'
import { formatLeft, shouldWarn, timeLeftMs, WARN_BEFORE_MS } from './expiry'

describe('timeLeftMs', () => {
  it('counts on the server clock', () => {
    expect(timeLeftMs('2026-01-01T12:10:00Z', Date.parse('2026-01-01T12:00:00Z'), 60_000)).toBe(9 * 60_000)
  })
  it('is never negative', () => {
    expect(timeLeftMs('2026-01-01T12:00:00Z', Date.parse('2026-01-01T13:00:00Z'), 0)).toBe(0)
  })
})

describe('shouldWarn', () => {
  it('starts fifteen minutes before the end', () => {
    expect(shouldWarn(WARN_BEFORE_MS)).toBe(true)
    expect(shouldWarn(WARN_BEFORE_MS + 1)).toBe(false)
  })
})

describe('formatLeft', () => {
  it('rounds up to whole minutes', () => {
    expect(formatLeft(14 * 60_000 + 1)).toBe('15 phút')
    expect(formatLeft(60_000)).toBe('1 phút')
  })
  it('says less than a minute at the end', () => {
    expect(formatLeft(0)).toBe('dưới 1 phút')
  })
})
