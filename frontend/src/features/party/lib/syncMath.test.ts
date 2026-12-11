import { describe, expect, it } from 'vitest'
import { clockOffsetMs, COMMAND_THRESHOLD_MS, decideSync, DRIFT_THRESHOLD_MS, expectedPositionMs, STALL_RESCUE_MS, type SyncInput } from './syncMath'

const at = (iso: string) => Date.parse(iso)

describe('clockOffsetMs', () => {
  it('takes the middle of the request as the moment the server stamped', () => {
    // The server says 12:00:10 and we asked at 12:00:00 and heard back at 12:00:02: it is 9 seconds ahead of us.
    expect(clockOffsetMs(at('2026-01-01T12:00:10Z'), at('2026-01-01T12:00:00Z'), at('2026-01-01T12:00:02Z'))).toBe(9000)
  })
  it('is zero for clocks that agree', () => {
    expect(clockOffsetMs(1000, 900, 1100)).toBe(0)
  })
})

describe('expectedPositionMs', () => {
  const reference = '2026-01-01T12:00:00Z'
  it('stays where it was while paused', () => {
    expect(expectedPositionMs({ status: 'PAUSED', positionMs: 5000, referenceAt: reference }, at('2026-01-01T12:05:00Z'), 0)).toBe(5000)
  })
  it('moves on with the clock while playing', () => {
    expect(expectedPositionMs({ status: 'PLAYING', positionMs: 5000, referenceAt: reference }, at('2026-01-01T12:00:03Z'), 0)).toBe(8000)
  })
  it('counts on the server clock, not ours', () => {
    // Our clock is 2 seconds behind the server's, so by the server's time 5 seconds have gone by, not 3.
    expect(expectedPositionMs({ status: 'PLAYING', positionMs: 0, referenceAt: reference }, at('2026-01-01T12:00:03Z'), 2000)).toBe(5000)
  })
  it('never goes back before the reference when our clock is a little behind', () => {
    expect(expectedPositionMs({ status: 'PLAYING', positionMs: 5000, referenceAt: reference }, at('2026-01-01T11:59:59Z'), 0)).toBe(5000)
  })
})

describe('decideSync', () => {
  const base: SyncInput = { status: 'PLAYING', paused: false, currentMs: 10_000, expectedMs: 10_000, fresh: false, stalled: false, stalledForMs: 0, ready: true }

  it('does nothing while the video is not ready', () => {
    expect(decideSync({ ...base, ready: false, paused: true, currentMs: 0, expectedMs: 99_000 })).toEqual({})
  })
  it('leaves a video that is in step alone', () => {
    expect(decideSync(base)).toEqual({})
    expect(decideSync({ ...base, currentMs: 10_000 + DRIFT_THRESHOLD_MS })).toEqual({})
  })
  it('moves a video that drifted too far, ahead or behind', () => {
    expect(decideSync({ ...base, currentMs: 10_000 - DRIFT_THRESHOLD_MS - 1 })).toEqual({ seekToMs: 10_000 })
    expect(decideSync({ ...base, currentMs: 10_000 + DRIFT_THRESHOLD_MS + 1 })).toEqual({ seekToMs: 10_000 })
  })
  it('follows a fresh command more closely', () => {
    expect(decideSync({ ...base, fresh: true, currentMs: 10_000 + COMMAND_THRESHOLD_MS + 1 })).toEqual({ seekToMs: 10_000 })
    expect(decideSync({ ...base, fresh: true, currentMs: 10_000 + COMMAND_THRESHOLD_MS })).toEqual({})
  })
  it('does not seek while the video is stalled', () => {
    expect(decideSync({ ...base, stalled: true, currentMs: 1000 })).toEqual({})
  })
  it('moves a video that has been stuck waiting for data for too long', () => {
    const stuck = { ...base, stalled: true, currentMs: 1000 }
    expect(decideSync({ ...stuck, stalledForMs: STALL_RESCUE_MS - 1 })).toEqual({})
    expect(decideSync({ ...stuck, stalledForMs: STALL_RESCUE_MS })).toEqual({ seekToMs: 10_000 })
  })
  it('plays a paused video when the room plays, and pauses it when the room pauses', () => {
    expect(decideSync({ ...base, paused: true })).toEqual({ play: true })
    expect(decideSync({ ...base, status: 'PAUSED', paused: false })).toEqual({ pause: true })
  })
  it('never asks for a negative position', () => {
    expect(decideSync({ ...base, currentMs: 9000, expectedMs: -5 })).toEqual({ seekToMs: 0 })
  })
})
