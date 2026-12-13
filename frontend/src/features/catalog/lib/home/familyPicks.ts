import type { MovieSummary } from '../../api/types'

// "Dành cho gia đình" (docs: the provider lists this genre by last update, which put five seasons of one show side by side and buried the
// well-known family films): one entry per show, the best known first.

// The title without its season at the end, in lower case: "Crunch (Phần 6)" and "Crunch (Phần 5)" are the same show.
export const seasonlessTitle = (title: string): string =>
  title
    .trim()
    .replace(/\s*\((?:phần|mùa|season|part)\s*\d+\)$/iu, '')
    .toLowerCase()

// One movie for the seasons of the same show: the first of them, which in the provider's order is the most recently updated.
export function dedupeSeasons(movies: MovieSummary[]): MovieSummary[] {
  const seen = new Set<string>()
  return movies.filter((movie) => {
    const show = seasonlessTitle(movie.title)
    if (seen.has(show)) return false
    seen.add(show)
    return true
  })
}

// The most rated first (how many people rated it tells how well known it is); a movie nobody rated goes last. Equals keep the order they
// came in, so the most recently updated stays ahead. The list given is not changed.
export const mostKnownFirst = (movies: MovieSummary[]): MovieSummary[] =>
  [...movies].sort((a, b) => (b.ratingCount ?? 0) - (a.ratingCount ?? 0))

// The best known movies of this year, one per show; when there are fewer than `size`, last year's best known fill the rest (never a show
// that is already there), and this year's stay ahead of them.
export function pickKnown(thisYear: MovieSummary[], lastYear: MovieSummary[], size: number): MovieSummary[] {
  const current = mostKnownFirst(dedupeSeasons(thisYear))
  const shows = new Set(current.map((movie) => seasonlessTitle(movie.title)))
  const fill = mostKnownFirst(dedupeSeasons(lastYear)).filter((movie) => !shows.has(seasonlessTitle(movie.title)))
  return [...current, ...fill].slice(0, size)
}
