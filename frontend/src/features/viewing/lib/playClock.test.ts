import { describe, expect, it } from 'vitest'
import { createPlayClock, viewingBody } from './playClock'

describe('createPlayClock', () => {
  it('counts the time the video plays', () => {
    const clock = createPlayClock()
    clock.start(0)
    clock.stop(10_000)

    expect(clock.take(10_000)).toEqual({ seconds: 10, sessionSeconds: 10 })
  })

  it('counts nothing while the video does not play', () => {
    const clock = createPlayClock()

    expect(clock.take(60_000)).toEqual({ seconds: 0, sessionSeconds: 0 })
  })

  // Seeking stops the video for a moment and moves the position: the time of the seek is not watching, and the distance is not either.
  it('does not count the time of a seek nor the distance it covers', () => {
    const clock = createPlayClock()
    clock.start(0)
    clock.stop(5_000) // seeking
    clock.start(9_000) // playing again, far from where it was
    clock.stop(14_000)

    expect(clock.take(14_000)).toEqual({ seconds: 10, sessionSeconds: 10 })
  })

  it('does not count the time of buffering or of a pause', () => {
    const clock = createPlayClock()
    clock.start(0)
    clock.stop(3_000) // waiting for data
    clock.start(8_000)
    clock.stop(10_000) // paused

    expect(clock.take(60_000)).toEqual({ seconds: 5, sessionSeconds: 5 })
  })

  it('reports what has played so far while the video keeps playing', () => {
    const clock = createPlayClock()
    clock.start(0)

    expect(clock.take(10_000)).toEqual({ seconds: 10, sessionSeconds: 10 })
    expect(clock.take(20_000)).toEqual({ seconds: 10, sessionSeconds: 20 })
  })

  it('keeps the part of a second for the next report', () => {
    const clock = createPlayClock()
    clock.start(0)
    expect(clock.take(1_500)).toEqual({ seconds: 1, sessionSeconds: 1 })

    clock.stop(2_000)

    expect(clock.take(2_000)).toEqual({ seconds: 1, sessionSeconds: 2 })
  })

  it('ignores a second start while it is already playing, and a stop while it is not', () => {
    const clock = createPlayClock()
    clock.stop(1_000)
    clock.start(2_000)
    clock.start(8_000)
    clock.stop(12_000)

    expect(clock.take(12_000)).toEqual({ seconds: 10, sessionSeconds: 10 })
  })

  // A page that was frozen (a closed laptop, a tab put to sleep) keeps "playing" while time goes by: that time is not watching.
  it('does not count a long gap between two reports', () => {
    const clock = createPlayClock()
    clock.start(0)

    const first = clock.take(600_000)

    expect(first.seconds).toBeLessThanOrEqual(15)
  })
})

describe('viewingBody', () => {
  const target = {
    providerKey: 'kkphim',
    movieId: 'ao-ashi',
    title: 'Ao Ashi',
    originalTitle: 'Aoashi',
    posterUrl: 'https://img.example/p.jpg',
    releaseYear: 2026,
    type: 'SERIES' as const,
  }

  it('says which movie (with its year and its type) and how long it played', () => {
    expect(viewingBody(target, 10, 45)).toEqual({ ...target, seconds: 10, sessionSeconds: 45 })
  })

  it('leaves out a poster that is not an https link, which the backend refuses', () => {
    expect(viewingBody({ ...target, posterUrl: 'http://img.example/p.jpg' }, 1, 1).posterUrl).toBeNull()
    expect(viewingBody({ ...target, posterUrl: null }, 1, 1).posterUrl).toBeNull()
  })

  it('cuts the texts to the length the backend accepts', () => {
    const body = viewingBody({ ...target, title: 'x'.repeat(400), originalTitle: 'y'.repeat(400) }, 1, 1)
    expect(body.title).toHaveLength(300)
    expect(body.originalTitle).toHaveLength(300)
  })
})
