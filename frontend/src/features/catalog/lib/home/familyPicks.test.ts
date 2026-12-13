import { describe, expect, it } from 'vitest'
import type { MovieSummary } from '../../api/types'
import { dedupeSeasons, mostKnownFirst, pickKnown, seasonlessTitle } from './familyPicks'

const movie = (movieId: string, title: string, ratingCount: number | null = null): MovieSummary => ({
  providerKey: 'kkphim',
  movieId,
  title,
  type: 'SERIES',
  ratingCount,
})

describe('seasonlessTitle', () => {
  it('cuts the season from the end of a title', () => {
    expect(seasonlessTitle('Phòng Thí Nghiệm Crunch (Phần 6)')).toBe('phòng thí nghiệm crunch')
    expect(seasonlessTitle('Hương Vị Của Biển (Mùa 3)')).toBe('hương vị của biển')
    expect(seasonlessTitle('Aoashi (Season 2)')).toBe('aoashi')
    expect(seasonlessTitle('Thế Thần: Ngự Khí Sư Cuối Cùng (Phần 2)')).toBe('thế thần: ngự khí sư cuối cùng')
  })

  it('leaves a title without a season, or with other brackets, as it is (only trimmed and in lower case)', () => {
    expect(seasonlessTitle('  Xóm Nhỏ ')).toBe('xóm nhỏ')
    expect(seasonlessTitle('Hương Vị Của Biển (Hương Vị Của Biển Ở Châu Âu)')).toBe('hương vị của biển (hương vị của biển ở châu âu)')
  })
})

describe('dedupeSeasons', () => {
  it('keeps one movie for the seasons of the same show: the first, which is the most recently updated', () => {
    const list = [
      movie('crunch-6', 'Phòng Thí Nghiệm Crunch (Phần 6)'),
      movie('crunch-5', 'Phòng Thí Nghiệm Crunch (Phần 5)'),
      movie('xom-nho', 'Xóm Nhỏ'),
      movie('crunch-4', 'Phòng Thí Nghiệm Crunch (Phần 4)'),
    ]

    expect(dedupeSeasons(list).map((m) => m.movieId)).toEqual(['crunch-6', 'xom-nho'])
  })

  it('does not merge different shows', () => {
    const list = [movie('a', 'Phim A'), movie('b', 'Phim B')]
    expect(dedupeSeasons(list)).toHaveLength(2)
  })
})

describe('mostKnownFirst', () => {
  it('puts the most rated first, and keeps the order of the list among equals', () => {
    const list = [movie('new-1', 'Mới 1', 0), movie('famous', 'Nổi tiếng', 50_000), movie('new-2', 'Mới 2', null), movie('known', 'Biết đến', 59)]

    expect(mostKnownFirst(list).map((m) => m.movieId)).toEqual(['famous', 'known', 'new-1', 'new-2'])
  })

  it('does not change the list it is given', () => {
    const list = [movie('a', 'A', 1), movie('b', 'B', 2)]
    mostKnownFirst(list)
    expect(list.map((m) => m.movieId)).toEqual(['a', 'b'])
  })
})

describe('pickKnown', () => {
  it('gives the best known movies of this year, one per show', () => {
    const thisYear = [
      movie('crunch-6', 'Crunch (Phần 6)', 59),
      movie('crunch-5', 'Crunch (Phần 5)', 59),
      movie('mario', 'Mario', 55_972),
      movie('unrated', 'Chưa ai chấm', 0),
    ]

    expect(pickKnown(thisYear, [], 3).map((m) => m.movieId)).toEqual(['mario', 'crunch-6', 'unrated'])
  })

  it("fills a short list with last year's, without repeating a movie, and this year's stay first", () => {
    const thisYear = [movie('a', 'A', 10)]
    const lastYear = [movie('a', 'A', 10), movie('big', 'Big', 99_999), movie('b', 'B', 5)]

    expect(pickKnown(thisYear, lastYear, 3).map((m) => m.movieId)).toEqual(['a', 'big', 'b'])
  })

  it('is no longer than asked', () => {
    const thisYear = Array.from({ length: 20 }, (_, i) => movie(`m${i}`, `Phim ${i}`, i))
    expect(pickKnown(thisYear, [], 14)).toHaveLength(14)
  })
})
