import { describe, expect, it } from 'vitest'
import { episodeLabel, parseNewRoom } from './movieChoice'

describe('episodeLabel', () => {
  it('names the episode of a series and says nothing for a single movie', () => {
    expect(episodeLabel('Tập 3', true)).toBe('Tập 3')
    expect(episodeLabel('Full', false)).toBeNull()
    expect(episodeLabel(undefined, true)).toBeNull()
  })
})

describe('parseNewRoom', () => {
  it('reads the provider and the movie, even when the movie id was encoded', () => {
    const value = new URL('/together?newRoom=kkphim~a%2Fb', 'http://x').searchParams.get('newRoom')
    expect(parseNewRoom(value)).toEqual({ providerKey: 'kkphim', movieId: 'a/b' })
  })
  it('is refused when it is not a movie', () => {
    expect(parseNewRoom(null)).toBeNull()
    expect(parseNewRoom('onlyone')).toBeNull()
  })
})
