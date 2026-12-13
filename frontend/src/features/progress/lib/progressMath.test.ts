import { describe, expect, it } from 'vitest'
import { MIN_POSITION_MS, clockLabel, progressPercent, resumeSeconds, saveBody, worthSending } from './progressMath'

describe('worthSending', () => {
  it('does not send the first seconds, which the backend would ignore', () => {
    expect(worthSending(0, null)).toBe(false)
    expect(worthSending(MIN_POSITION_MS - 1, null)).toBe(false)
  })

  it('sends the first position that is worth remembering', () => {
    expect(worthSending(MIN_POSITION_MS, null)).toBe(true)
    expect(worthSending(600_000, null)).toBe(true)
  })

  it('does not send the same place again, but sends when it moved a little', () => {
    expect(worthSending(600_000, 600_000)).toBe(false)
    expect(worthSending(601_999, 600_000)).toBe(false)
    expect(worthSending(602_000, 600_000)).toBe(true)
    expect(worthSending(590_000, 600_000)).toBe(true)
  })
})

describe('progressPercent', () => {
  it('is the share of the movie watched, kept between 0 and 100', () => {
    expect(progressPercent(0, 1_000)).toBe(0)
    expect(progressPercent(250, 1_000)).toBe(25)
    expect(progressPercent(2_000, 1_000)).toBe(100)
    expect(progressPercent(-5, 1_000)).toBe(0)
  })

  it('is 0 when the duration is not known', () => {
    expect(progressPercent(500, 0)).toBe(0)
    expect(progressPercent(500, Number.NaN)).toBe(0)
  })
})

// The same way the player writes the time, so the card and the player always agree.
describe('clockLabel', () => {
  it('shows minutes and seconds', () => {
    expect(clockLabel(0)).toBe('0:00')
    expect(clockLabel(4 * 60_000 + 45_000)).toBe('4:45')
    expect(clockLabel(24 * 60_000 + 36_000)).toBe('24:36')
  })

  it('cuts the part of a second instead of rounding up, as the player does', () => {
    expect(clockLabel(4 * 60_000 + 45_999)).toBe('4:45')
  })

  it('adds the hours for a long movie', () => {
    expect(clockLabel(60 * 60_000)).toBe('1:00:00')
    expect(clockLabel(97 * 60_000 + 5_000)).toBe('1:37:05')
  })
})

describe('resumeSeconds', () => {
  const saved = { episodeId: 'tap-2', positionMs: 183_000 }

  it('resumes where the user left, when it is the same episode', () => {
    expect(resumeSeconds(saved, 'tap-2')).toBe(183)
  })

  it('starts from the beginning for another episode or when nothing was saved', () => {
    expect(resumeSeconds(saved, 'tap-3')).toBeUndefined()
    expect(resumeSeconds(null, 'tap-2')).toBeUndefined()
  })
})

describe('saveBody', () => {
  const target = {
    providerKey: 'kkphim',
    movieId: 'ao-ashi',
    episodeId: 'tap-2',
    title: 'Ao Ashi',
    originalTitle: 'Aoashi',
    posterUrl: 'https://img.example/p.jpg',
    episodeTitle: 'Tập 2',
  }

  it('describes the movie and the position', () => {
    expect(saveBody(target, 183_400.6, 1_500_000)).toEqual({ ...target, positionMs: 183_401, durationMs: 1_500_000 })
  })

  it('leaves out a poster that is not an https link, which the backend refuses', () => {
    expect(saveBody({ ...target, posterUrl: 'http://img.example/p.jpg' }, 60_000, 1_500_000).posterUrl).toBeNull()
    expect(saveBody({ ...target, posterUrl: null }, 60_000, 1_500_000).posterUrl).toBeNull()
  })

  it('cuts texts to the length the backend accepts', () => {
    const body = saveBody({ ...target, title: 'x'.repeat(400), episodeTitle: 'y'.repeat(300) }, 60_000, 1_500_000)
    expect(body.title).toHaveLength(300)
    expect(body.episodeTitle).toHaveLength(200)
  })

  it('does not report a position past the end', () => {
    expect(saveBody(target, 1_600_000, 1_500_000).positionMs).toBe(1_500_000)
  })
})
